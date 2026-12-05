-- V12: состояние, история и конфликты offline-first синхронизации.

ALTER TABLE sync_queue ADD COLUMN base_row_version INTEGER;

CREATE TABLE sync_state (
    id INTEGER NOT NULL PRIMARY KEY CHECK (id = 1),
    status TEXT NOT NULL DEFAULT 'DISABLED'
        CHECK (status IN ('DISABLED', 'OFFLINE', 'ONLINE_IDLE', 'SYNCING', 'PENDING', 'CONFLICT', 'ERROR')),
    last_check_at TEXT,
    last_success_at TEXT,
    last_error TEXT,
    pending_count INTEGER NOT NULL DEFAULT 0,
    next_check_at TEXT,
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

INSERT INTO sync_state (id, status) VALUES (1, 'DISABLED');

CREATE TABLE sync_run (
    run_id INTEGER PRIMARY KEY AUTOINCREMENT,
    started_at TEXT NOT NULL,
    finished_at TEXT,
    trigger TEXT NOT NULL CHECK (trigger IN ('startup', 'auto', 'manual')),
    result TEXT NOT NULL DEFAULT 'running',
    pushed INTEGER NOT NULL DEFAULT 0,
    pulled INTEGER NOT NULL DEFAULT 0,
    conflicts INTEGER NOT NULL DEFAULT 0,
    failed INTEGER NOT NULL DEFAULT 0,
    error TEXT
);
CREATE INDEX ix_sync_run_started ON sync_run (started_at);

CREATE TABLE sync_conflict (
    conflict_id INTEGER PRIMARY KEY AUTOINCREMENT,
    queue_id INTEGER,
    entity TEXT NOT NULL,
    entity_uuid TEXT,
    local_json TEXT NOT NULL,
    server_json TEXT,
    detected_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    resolved_at TEXT,
    resolution TEXT,
    resolved_by INTEGER,
    CONSTRAINT fk_sync_conflict_queue FOREIGN KEY (queue_id) REFERENCES sync_queue (queue_id) ON DELETE SET NULL,
    CONSTRAINT fk_sync_conflict_user FOREIGN KEY (resolved_by) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_sync_conflict_json CHECK (json_valid(local_json))
);
CREATE INDEX ix_sync_conflict_open ON sync_conflict (resolved_at, detected_at);

CREATE TABLE sync_pull_state (
    entity TEXT NOT NULL PRIMARY KEY,
    last_pull_at TEXT
);

INSERT INTO app_setting (key, value) VALUES
    ('sync.enabled', 'false'),
    ('sync.interval_minutes', '10'),
    ('sync.pull.enabled', 'true'),
    ('sync.conflict_policy', 'manual'),
    ('sync.on_exit', 'false'),
    ('sync.initial_done', 'false'),
    ('sync.pg.host', 'localhost'),
    ('sync.pg.port', '5432'),
    ('sync.pg.database', 'archaeo'),
    ('sync.pg.user', 'archaeo'),
    ('sync.pg.password_enc', ''),
    ('sync.pg.sslmode', 'disable')
ON CONFLICT (key) DO NOTHING;
