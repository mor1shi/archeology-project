-- V5: кеш внешних API, журнал запросов и конфигурация источников.

CREATE TABLE api_cache (
    cache_id INTEGER PRIMARY KEY AUTOINCREMENT,
    source TEXT NOT NULL,
    cache_key TEXT NOT NULL,
    payload TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'fresh',
    http_status INTEGER,
    fetched_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    ttl_seconds INTEGER NOT NULL DEFAULT 86400,
    expires_at TEXT NOT NULL,
    etag TEXT,
    error_text TEXT,
    CONSTRAINT uniq_api_cache_key UNIQUE (source, cache_key),
    CONSTRAINT chk_api_cache_status CHECK (status IN ('fresh', 'stale', 'error')),
    CONSTRAINT chk_api_cache_ttl CHECK (ttl_seconds > 0),
    CONSTRAINT chk_api_cache_payload CHECK (json_valid(payload))
);

CREATE INDEX idx_api_cache_expires_at ON api_cache (expires_at);
CREATE INDEX idx_api_cache_source ON api_cache (source);

CREATE TABLE api_request_log (
    request_id INTEGER PRIMARY KEY AUTOINCREMENT,
    source TEXT NOT NULL,
    method TEXT NOT NULL,
    url TEXT,
    status_code INTEGER,
    duration_ms INTEGER,
    cache_hit INTEGER NOT NULL DEFAULT 0 CHECK (cache_hit IN (0, 1)),
    error_text TEXT,
    requested_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT chk_api_request_duration CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

CREATE INDEX idx_api_request_log_source_time ON api_request_log (source, requested_at);
CREATE INDEX idx_api_request_log_time ON api_request_log (requested_at);

CREATE TABLE api_config (
    source TEXT NOT NULL,
    base_url TEXT,
    api_key_enc TEXT,
    timeout_s INTEGER NOT NULL DEFAULT 15,
    retries INTEGER NOT NULL DEFAULT 3,
    rate_limit_per_min INTEGER NOT NULL DEFAULT 30,
    enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0, 1)),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT pk_api_config PRIMARY KEY (source),
    CONSTRAINT chk_api_config_timeout CHECK (timeout_s > 0),
    CONSTRAINT chk_api_config_retries CHECK (retries BETWEEN 0 AND 10),
    CONSTRAINT chk_api_config_rate CHECK (rate_limit_per_min > 0)
);

INSERT INTO api_config (source, base_url, timeout_s, retries, rate_limit_per_min, enabled) VALUES
('wikidata', 'https://query.wikidata.org/sparql', 30, 3, 60, 1),
('wikidata_search', 'https://www.wikidata.org/w/api.php', 20, 3, 60, 1),
('osm_overpass', 'https://overpass-api.de/api/interpreter', 60, 2, 10, 1),
('nominatim', 'https://nominatim.openstreetmap.org', 20, 2, 1, 1),
('museum_api', NULL, 20, 1, 60, 1),
('europeana', 'https://api.europeana.eu/record/v2', 30, 2, 10, 0);
