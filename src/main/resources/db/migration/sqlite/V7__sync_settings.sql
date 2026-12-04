-- V7: очередь синхронизации, настройки, фильтры, уведомления и история
-- перемещений артефактов.

ALTER TABLE epoch ADD COLUMN sync_uuid TEXT;
ALTER TABLE epoch ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE researcher ADD COLUMN sync_uuid TEXT;
ALTER TABLE researcher ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE collection ADD COLUMN sync_uuid TEXT;
ALTER TABLE collection ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE monument ADD COLUMN sync_uuid TEXT;
ALTER TABLE monument ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE excavation ADD COLUMN sync_uuid TEXT;
ALTER TABLE excavation ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE artifact ADD COLUMN sync_uuid TEXT;
ALTER TABLE artifact ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

-- UUID v4-подобная строка: 8-4-4-4-12, версия 4, вариант 8/9/a/b.
UPDATE epoch SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

UPDATE researcher SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

UPDATE collection SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

UPDATE monument SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

UPDATE excavation SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

UPDATE artifact SET sync_uuid = lower(
    hex(randomblob(4)) || '-' ||
    hex(randomblob(2)) || '-' ||
    '4' || substr(hex(randomblob(2)), 2) || '-' ||
    substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' ||
    hex(randomblob(6))
) WHERE sync_uuid IS NULL;

CREATE TABLE sync_queue (
    queue_id INTEGER PRIMARY KEY AUTOINCREMENT,
    event_id TEXT NOT NULL,
    entity TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    entity_uuid TEXT,
    op TEXT NOT NULL,
    payload TEXT NOT NULL,
    base_version INTEGER,
    device_id TEXT,
    user_id INTEGER,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    status TEXT NOT NULL DEFAULT 'pending',
    attempts INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    synced_at TEXT,
    CONSTRAINT uniq_sync_queue_event UNIQUE (event_id),
    CONSTRAINT fk_sync_queue_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_sync_queue_op CHECK (op IN ('create', 'update', 'delete', 'restore')),
    CONSTRAINT chk_sync_queue_status CHECK (status IN ('pending', 'synced', 'conflict', 'failed')),
    CONSTRAINT chk_sync_queue_attempts CHECK (attempts >= 0),
    CONSTRAINT chk_sync_queue_payload CHECK (json_valid(payload))
);

CREATE INDEX idx_sync_queue_status ON sync_queue (status, created_at);
CREATE INDEX idx_sync_queue_entity ON sync_queue (entity, entity_id);

CREATE TABLE app_setting (
    key TEXT NOT NULL,
    value TEXT,
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT pk_app_setting PRIMARY KEY (key)
);

INSERT INTO app_setting (key, value) VALUES
('app.language', 'ru'),
('app.theme', 'light'),
('app.first_run', 'true'),
('window.width', '1440'),
('window.height', '900'),
('window.x', ''),
('window.y', ''),
('window.maximized', 'false'),
('security.max_failed_attempts', '5'),
('security.lock_minutes', '5'),
('backup.retention', '8'),
('sync.auto', 'true');

CREATE TABLE saved_filter (
    filter_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    entity TEXT NOT NULL,
    filter_json TEXT NOT NULL,
    is_default INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0, 1)),
    created_by INTEGER,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT uniq_saved_filter_name UNIQUE (created_by, entity, name),
    CONSTRAINT fk_saved_filter_user FOREIGN KEY (created_by) REFERENCES app_user (user_id) ON DELETE SET NULL,
    CONSTRAINT chk_saved_filter_json CHECK (json_valid(filter_json))
);

CREATE TABLE notification (
    notification_id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER,
    type TEXT NOT NULL DEFAULT 'info',
    title TEXT NOT NULL,
    message TEXT,
    entity TEXT,
    entity_id TEXT,
    is_read INTEGER NOT NULL DEFAULT 0 CHECK (is_read IN (0, 1)),
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    read_at TEXT,
    CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES app_user (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_notification_type CHECK (type IN ('info', 'success', 'warning', 'error'))
);

CREATE INDEX idx_notification_user_read ON notification (user_id, is_read, created_at);

CREATE TABLE artifact_movement (
    movement_id INTEGER PRIMARY KEY AUTOINCREMENT,
    artifact_id INTEGER NOT NULL,
    from_place TEXT,
    to_place TEXT NOT NULL,
    moved_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    moved_by INTEGER,
    note TEXT,
    CONSTRAINT fk_artifact_movement_artifact FOREIGN KEY (artifact_id) REFERENCES artifact (artifact_id),
    CONSTRAINT fk_artifact_movement_user FOREIGN KEY (moved_by) REFERENCES app_user (user_id) ON DELETE SET NULL
);

CREATE INDEX idx_artifact_movement_artifact ON artifact_movement (artifact_id, moved_at);
