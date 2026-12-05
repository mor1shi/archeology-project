package de.archaeo.ui;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Executors;

/**
 * Локальный HTTP-сервер для Leaflet: отдаёт HTML, статические ресурсы из
 * classpath и тайлы OSM из дискового кеша. WebView не ходит напрямую в OSM,
 * поэтому тайлы кешируются и переиспользуются офлайн.
 */
public final class TileCacheServer implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(TileCacheServer.class);
    private static final byte[] EMPTY_PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");

    private final Path cacheDir;
    private final HttpServer server;
    private final HttpClient http;
    private final String theme;
    private volatile boolean closed;

    public TileCacheServer(Path dataDir, String theme) throws IOException {
        this.cacheDir = dataDir.resolve("tiles-v2");
        Files.createDirectories(cacheDir);
        this.theme = "dark".equals(theme) ? "dark" : "light";
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/map", this::map);
        this.server.createContext("/leaflet/", this::staticResource);
        this.server.createContext("/tile/", this::tile);
        this.server.setExecutor(Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "archaeo-tiles");
            thread.setDaemon(true);
            return thread;
        }));
        this.server.start();
        log.info("Локальный tile-сервер запущен на порту {}", port());
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String mapUrl() {
        return "http://127.0.0.1:" + port() + "/map";
    }

    private void map(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            send(exchange, 405, "text/plain", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String html = """
                <!doctype html>
                <html lang="ru"><head>
                <meta charset="utf-8"/>
                <meta name="viewport" content="width=device-width, initial-scale=1"/>
                <link rel="stylesheet" href="/leaflet/leaflet.css"/>
                <link rel="stylesheet" href="/leaflet/markercluster/MarkerCluster.css"/>
                <link rel="stylesheet" href="/leaflet/markercluster/MarkerCluster.Default.css"/>
                <style>
                  html,body,#map { margin:0; height:100%%; background:#EDEBE3; font-family:Segoe UI,sans-serif; }
                  body.dark { background:#1E1C17; filter:saturate(.9); }
                  .leaflet-container { background:#D5D2C8; }
                  body.dark .leaflet-container { background:#2B2820; }
                  .leaflet-popup-content { margin:10px 12px; min-width:170px; }
                  .popup-title { font-family:Georgia,serif; font-size:15px; margin-bottom:3px; }
                  .popup-meta { color:#6F6A5A; font-size:11px; }
                  .popup-source { margin-top:6px; font-size:10px; color:#926033; }
                  .attribution { position:absolute; right:12px; bottom:20px; z-index:500;
                                 background:rgba(255,253,245,.9); padding:4px 8px; border-radius:4px;
                                 font-size:10px; color:#2E2B22; }
                  .attribution a { color:#926033; }
                </style></head>
                <body class="%s"><div id="map"></div>
                <div class="attribution">© <a href="https://www.openstreetmap.org/copyright" target="_blank">OpenStreetMap contributors</a></div>
                <script src="/leaflet/leaflet.js"></script>
                <script src="/leaflet/markercluster/leaflet.markercluster.js"></script>
                <script>
                  var map = L.map('map', { zoomControl:true, preferCanvas:true }).setView([51.1, 10.4], 6);
                  L.tileLayer('/tile/{z}/{x}/{y}.png', {
                    maxZoom: 19, minZoom: 4, attribution: '© OpenStreetMap contributors'
                  }).addTo(map);
                  var clusters = L.markerClusterGroup({ showCoverageOnHover:false, maxClusterRadius:46 });
                  map.addLayer(clusters);
                  window.setMonuments = function(json) {
                    clusters.clearLayers();
                    var items = JSON.parse(json);
                    items.forEach(function(item) {
                      if (item.lat === null || item.lon === null) return;
                      var marker = L.marker([item.lat, item.lon]);
                      var source = item.wikidata ? 'Wikidata' : item.osm ? 'OSM' : 'Local';
                      marker.bindPopup('<div class="popup-title">' + escapeHtml(item.name || '') + '</div>' +
                        '<div class="popup-meta">' + escapeHtml(item.epoch || '') + ' · ' + escapeHtml(item.district || '') + '</div>' +
                        '<div class="popup-source">' + source + '</div>');
                      marker.on('click', function() {
                        if (window.javaBridge) window.javaBridge.openMonument(item.id);
                      });
                      clusters.addLayer(marker);
                    });
                    if (items.length) {
                      var bounds = L.latLngBounds(items.filter(function(i){return i.lat!==null&&i.lon!==null;})
                        .map(function(i){return [i.lat,i.lon];}));
                      if (bounds.isValid()) map.fitBounds(bounds.pad(0.18));
                    }
                  };
                  function escapeHtml(s) { return String(s).replace(/[&<>"']/g, function(c) {
                    return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]; }); }
                </script></body></html>
                """.formatted(theme);
        send(exchange, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    private void staticResource(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath().substring("/leaflet/".length());
        if (path.contains("..") || path.isBlank()) {
            send(exchange, 404, "text/plain", new byte[0]);
            return;
        }
        try (InputStream in = TileCacheServer.class.getResourceAsStream("/web/leaflet/" + path)) {
            if (in == null) {
                send(exchange, 404, "text/plain", new byte[0]);
                return;
            }
            String type = path.endsWith(".css") ? "text/css"
                    : path.endsWith(".js") ? "application/javascript"
                    : path.endsWith(".png") ? "image/png" : "application/octet-stream";
            send(exchange, 200, type + "; charset=utf-8", in.readAllBytes());
        }
    }

    private void tile(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String[] parts = path.split("/");
        if (parts.length != 5) {
            send(exchange, 404, "image/png", EMPTY_PNG);
            return;
        }
        String z = parts[2];
        String x = parts[3];
        String y = parts[4].replace(".png", "");
        try {
            int zi = Integer.parseInt(z);
            int xi = Integer.parseInt(x);
            int yi = Integer.parseInt(y);
            if (zi < 0 || zi > 19 || xi < 0 || yi < 0) {
                send(exchange, 404, "image/png", EMPTY_PNG);
                return;
            }
            Path cached = cacheDir.resolve(z).resolve(x).resolve(y + ".png");
            byte[] bytes = null;
            if (Files.isRegularFile(cached)) {
                bytes = Files.readAllBytes(cached);
            }
            if (bytes == null || bytes.length == 0) {
                byte[] downloaded = downloadTile(zi, xi, yi);
                if (downloaded != null) {
                    Files.createDirectories(cached.getParent());
                    Path temp = cached.resolveSibling(y + ".tmp");
                    Files.write(temp, downloaded);
                    Files.move(temp, cached, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    bytes = downloaded;
                } else {
                    // OSM может ответить 403 из-за политики тайлового сервера.
                    // Не показываем чужую страницу ошибки: рисуем нейтральную
                    // офлайн-подложку, маркеры и кластеры остаются рабочими.
                    bytes = fallbackTile(zi, xi, yi);
                }
            }
            send(exchange, 200, "image/png", bytes);
        } catch (NumberFormatException e) {
            send(exchange, 404, "image/png", EMPTY_PNG);
        }
    }

    private byte[] downloadTile(int z, int x, int y) {
        String url = "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "ArchaeoDesktop/0.1 (educational desktop catalogue; contact: admin@example.org)")
                    .GET().build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 200
                    && response.headers().firstValue("Content-Type").orElse("").startsWith("image/")
                    // Блокировочная картинка OSM тоже PNG 256×256, но заметно
                    // легче нормального тайла; такие ответы не кешируем.
                    && response.body().length > 10_000) {
                return response.body();
            }
        } catch (Exception e) {
            log.debug("Тайл {} недоступен: {}", url, e.getMessage());
        }
        return null;
    }

    private static byte[] fallbackTile(int z, int x, int y) {
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                256, 256, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        try {
            g.setColor(new java.awt.Color(0xED, 0xEB, 0xE3));
            g.fillRect(0, 0, 256, 256);
            g.setColor(new java.awt.Color(0xD5, 0xD2, 0xC8));
            for (int i = 0; i <= 256; i += 32) {
                g.drawLine(i, 0, i, 256);
                g.drawLine(0, i, 256, i);
            }
            g.setColor(new java.awt.Color(0xBF, 0x99, 0x59, 0x55));
            g.drawLine(0, 128, 256, 128);
            g.drawLine(128, 0, 128, 256);
            g.setColor(new java.awt.Color(0x6F, 0x6A, 0x5A));
            g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 10));
            g.drawString("offline tile · " + z + "/" + x + "/" + y, 10, 246);
        } finally {
            g.dispose();
        }
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(image, "PNG", out);
            return out.toByteArray();
        } catch (IOException e) {
            return EMPTY_PNG;
        }
    }

    private static void send(HttpExchange exchange, int code, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "public, max-age=86400");
        exchange.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
        exchange.close();
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            server.stop(1);
        }
    }
}
