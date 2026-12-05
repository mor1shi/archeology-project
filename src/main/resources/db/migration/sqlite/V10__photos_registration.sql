-- V10: фотографии, отключение принудительной смены пароля и настройки регистрации.

ALTER TABLE app_user ADD COLUMN sync_uuid TEXT;
ALTER TABLE app_user ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1;

UPDATE app_user SET must_change_password = 0;

CREATE TABLE entity_photo (
    photo_id INTEGER PRIMARY KEY AUTOINCREMENT,
    sync_uuid TEXT NOT NULL,
    entity TEXT NOT NULL CHECK (entity IN ('monument', 'artifact', 'excavation')),
    entity_id INTEGER NOT NULL,
    file_path TEXT NOT NULL,
    original_name TEXT,
    mime TEXT NOT NULL CHECK (mime IN ('image/jpeg', 'image/png', 'image/webp')),
    size_bytes INTEGER NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 10485760),
    width INTEGER,
    height INTEGER,
    sha256 TEXT NOT NULL,
    caption TEXT,
    is_cover INTEGER NOT NULL DEFAULT 0 CHECK (is_cover IN (0, 1)),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    created_by INTEGER,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT uniq_entity_photo_sync_uuid UNIQUE (sync_uuid),
    CONSTRAINT chk_entity_photo_sha CHECK (length(sha256) = 64),
    CONSTRAINT fk_entity_photo_user FOREIGN KEY (created_by) REFERENCES app_user (user_id) ON DELETE SET NULL
);

CREATE INDEX ix_entity_photo_entity ON entity_photo (entity, entity_id);
CREATE INDEX ix_entity_photo_sha ON entity_photo (sha256);
CREATE UNIQUE INDEX ux_entity_photo_cover ON entity_photo (entity, entity_id)
    WHERE is_cover = 1;

INSERT INTO app_setting (key, value) VALUES
    ('registration.enabled', 'true'),
    ('registration.default_role', 'guest'),
    ('registration.require_approval', 'false')
ON CONFLICT (key) DO NOTHING;
