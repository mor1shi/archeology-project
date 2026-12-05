package de.archaeo.integration;

import de.archaeo.service.ApiCacheService;
import de.archaeo.service.ApiConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * HTTP-клиент с таймаутом, повторами, экспоненциальной задержкой, учётом
 * Retry-After, простым rate limiter и дисковым кешем.
 *
 * <p>Внешний источник не должен валить приложение: при ошибке возвращается
 * устаревший кеш с пометкой stale, а сбой фиксируется в api_request_log.</p>
 */
public final class HttpApiClient {
    private static final Logger log = LoggerFactory.getLogger(HttpApiClient.class);
    private static final String USER_AGENT = "ArchaeoDesktop/0.1 (educational desktop catalogue; contact: admin@example.org)";

    private final ApiConfigService configs;
    private final ApiCacheService cache;
    private final HttpClient http;
    private final Map<String, Deque<Long>> requestTimes = new java.util.concurrent.ConcurrentHashMap<>();

    public HttpApiClient(ApiConfigService configs, ApiCacheService cache) {
        this.configs = configs;
        this.cache = cache;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public ApiResponse get(String source, String cacheKey, URI uri, Map<String, String> headers,
                           long ttlSeconds) {
        ApiCacheService.CacheLookup cached = cache.lookup(source, cacheKey);
        if (cached != null && !cached.expired() && cached.payload() != null
                && !"error".equals(cached.status())) {
            cache.logRequest(source, "GET", uri.toString(), cached.httpStatus(), 0, true, null);
            return new ApiResponse(cached.payload(), true, cached.fetchedAt(), false);
        }
        ApiConfigService.ApiConfig config = configs.get(source);
        int attempts = config == null ? 2 : config.retries() + 1;
        int timeout = config == null ? 20 : config.timeoutSeconds();
        int rate = config == null ? 30 : config.rateLimitPerMinute();
        Exception last = null;
        for (int attempt = 0; attempt < Math.max(1, attempts); attempt++) {
            long started = System.currentTimeMillis();
            try {
                acquire(source, rate);
                HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(timeout))
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "application/json, text/plain, */*")
                        .GET();
                if (headers != null) {
                    headers.forEach(builder::header);
                }
                HttpResponse<String> response = http.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                long duration = System.currentTimeMillis() - started;
                cache.logRequest(source, "GET", uri.toString(), response.statusCode(), duration, false, null);
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    cache.put(source, cacheKey, response.body(), response.statusCode(), ttlSeconds,
                            response.headers().firstValue("ETag").orElse(null));
                    return new ApiResponse(response.body(), false, Instant.now(), false);
                }
                String message = "HTTP " + response.statusCode();
                if (response.statusCode() == 429) {
                    long retryAfter = response.headers().firstValue("Retry-After")
                            .map(HttpApiClient::seconds).orElse(2L);
                    sleep((retryAfter + 1) * 1000);
                    last = new IOException("Слишком много запросов: " + message);
                } else {
                    last = new IOException(message);
                }
                if (response.statusCode() < 500 && response.statusCode() != 429) {
                    break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                last = e;
                break;
            } catch (Exception e) {
                last = e;
                cache.logRequest(source, "GET", uri.toString(), null,
                        System.currentTimeMillis() - started, false, e.getMessage());
            }
            sleep(backoff(attempt));
        }
        cache.markError(source, cacheKey, 0, last == null ? "unknown" : last.getMessage());
        if (cached != null && cached.payload() != null && !cached.payload().isBlank()) {
            log.warn("{} недоступен, используется кеш от {}: {}", source, cached.fetchedAt(),
                    last == null ? "?" : last.getMessage());
            return new ApiResponse(cached.payload(), true, cached.fetchedAt(), true);
        }
        throw new ApiException("Источник " + source + " недоступен: "
                + (last == null ? "неизвестная ошибка" : last.getMessage()), last);
    }

    public ApiResponse get(String source, String cacheKey, String url, long ttlSeconds) {
        return get(source, cacheKey, URI.create(url), Map.of(), ttlSeconds);
    }

    public ApiResponse post(String source, URI uri, String body, String contentType,
                            Map<String, String> headers) {
        ApiConfigService.ApiConfig config = configs.get(source);
        int timeout = config == null ? 30 : config.timeoutSeconds();
        int rate = config == null ? 10 : config.rateLimitPerMinute();
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            long started = System.currentTimeMillis();
            try {
                acquire(source, rate);
                HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(timeout))
                        .header("User-Agent", USER_AGENT)
                        .header("Content-Type", contentType == null ? "application/x-www-form-urlencoded" : contentType)
                        .POST(HttpRequest.BodyPublishers.ofString(body));
                if (headers != null) {
                    headers.forEach(builder::header);
                }
                HttpResponse<String> response = http.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                cache.logRequest(source, "POST", uri.toString(), response.statusCode(),
                        System.currentTimeMillis() - started, false, null);
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    return new ApiResponse(response.body(), false, Instant.now(), false);
                }
                last = new IOException("HTTP " + response.statusCode());
                if (response.statusCode() < 500) {
                    break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                last = e;
                cache.logRequest(source, "POST", uri.toString(), null,
                        System.currentTimeMillis() - started, false, e.getMessage());
            }
            sleep(backoff(attempt));
        }
        throw new ApiException("Источник " + source + " недоступен: "
                + (last == null ? "неизвестная ошибка" : last.getMessage()), last);
    }

    private void acquire(String source, int perMinute) {
        // Nominatim допускает не более одного запроса в секунду; в таблице
        // лимит хранится в запросах/мин.
        int limit = "nominatim".equals(source) ? Math.max(60, perMinute) : Math.max(1, perMinute);
        Deque<Long> times = requestTimes.computeIfAbsent(source, ignored -> new ArrayDeque<>());
        synchronized (times) {
            long now = System.currentTimeMillis();
            while (!times.isEmpty() && now - times.peekFirst() > 60_000) {
                times.pollFirst();
            }
            if (times.size() >= limit) {
                long wait = 60_000 - (now - times.peekFirst()) + 30;
                sleep(wait);
                now = System.currentTimeMillis();
                while (!times.isEmpty() && now - times.peekFirst() > 60_000) {
                    times.pollFirst();
                }
            }
            times.addLast(System.currentTimeMillis());
        }
    }

    private static long backoff(int attempt) {
        long base = Math.min(8_000, 400L * (1L << Math.min(attempt, 4)));
        return base + ThreadLocalRandom.current().nextLong(250);
    }

    private static long seconds(String value) {
        try {
            return Math.max(1, Long.parseLong(value.trim()));
        } catch (RuntimeException e) {
            return 2;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(1, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public record ApiResponse(String body, boolean fromCache, Instant fetchedAt, boolean stale) {
    }

    public static final class ApiException extends RuntimeException {
        public ApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private record HttpStatus(int code) {
    }
}
