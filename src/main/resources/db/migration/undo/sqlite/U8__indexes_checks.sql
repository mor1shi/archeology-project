-- U8: откат FTS, индексов, триггеров и политик ON DELETE к V7.
DROP TRIGGER IF EXISTS trg_artifact_fts_au;
DROP TRIGGER IF EXISTS trg_artifact_fts_ad;
DROP TRIGGER IF EXISTS trg_artifact_fts_ai;
DROP TRIGGER IF EXISTS trg_monument_fts_au;
DROP TRIGGER IF EXISTS trg_monument_fts_ad;
DROP TRIGGER IF EXISTS trg_monument_fts_ai;
DROP TABLE IF EXISTS artifact_fts;
DROP TABLE IF EXISTS monument_fts;

DROP TRIGGER IF EXISTS trg_excavation_completed_fields;
DROP TRIGGER IF EXISTS trg_excavation_status_update;
DROP TRIGGER IF EXISTS trg_excavation_status_insert;
DROP TRIGGER IF EXISTS trg_artifact_updated_at;
DROP TRIGGER IF EXISTS trg_excavation_updated_at;
DROP TRIGGER IF EXISTS trg_monument_updated_at;
DROP TRIGGER IF EXISTS trg_collection_updated_at;
DROP TRIGGER IF EXISTS trg_researcher_updated_at;
DROP TRIGGER IF EXISTS trg_epoch_updated_at;
DROP TRIGGER IF EXISTS trg_collection_created_at;
DROP TRIGGER IF EXISTS trg_researcher_created_at;
DROP TRIGGER IF EXISTS trg_epoch_created_at;

DROP INDEX IF EXISTS ix_export_schedule_enabled;
DROP INDEX IF EXISTS ix_import_template_entity;
DROP INDEX IF EXISTS ix_notification_created_at;
DROP INDEX IF EXISTS ix_saved_filter_entity;
DROP INDEX IF EXISTS ux_artifact_sync_uuid;
DROP INDEX IF EXISTS ux_excavation_sync_uuid;
DROP INDEX IF EXISTS ux_monument_sync_uuid;
DROP INDEX IF EXISTS ux_collection_sync_uuid;
DROP INDEX IF EXISTS ux_researcher_sync_uuid;
DROP INDEX IF EXISTS ux_epoch_sync_uuid;
DROP INDEX IF EXISTS ix_collection_created_at;
DROP INDEX IF EXISTS ix_researcher_created_at;
DROP INDEX IF EXISTS ix_epoch_created_at;
DROP INDEX IF EXISTS ix_collection_museum;
DROP INDEX IF EXISTS ix_researcher_full_name;
DROP INDEX IF EXISTS ix_excavation_updated_at;
DROP INDEX IF EXISTS ix_excavation_year_start;
DROP INDEX IF EXISTS ix_artifact_updated_at;
DROP INDEX IF EXISTS ix_artifact_created_at;
DROP INDEX IF EXISTS ix_artifact_material;
DROP INDEX IF EXISTS ix_monument_updated_at;
DROP INDEX IF EXISTS ix_monument_created_at;
DROP INDEX IF EXISTS ix_monument_district;
DROP INDEX IF EXISTS ix_monument_site_type;
DROP INDEX IF EXISTS idx_artifact_movement_artifact;
DROP INDEX IF EXISTS idx_artifact_deleted_at;
DROP INDEX IF EXISTS idx_artifact_type;
DROP INDEX IF EXISTS idx_artifact_collection_id;
DROP INDEX IF EXISTS idx_artifact_epoch_id;
DROP INDEX IF EXISTS idx_artifact_excavation_id;
DROP INDEX IF EXISTS idx_excavation_status;
DROP INDEX IF EXISTS idx_excavation_deleted_at;
DROP INDEX IF EXISTS idx_excavation_supervisor_id;
DROP INDEX IF EXISTS idx_excavation_monument_id;
DROP INDEX IF EXISTS idx_excavation_member_researcher_id;
DROP INDEX IF EXISTS idx_monument_deleted_at;
DROP INDEX IF EXISTS idx_monument_coordinates;
DROP INDEX IF EXISTS idx_monument_epoch_id;

-- Обратное пересоздание с временными именами, без временных нарушений FK.
CREATE TABLE monument_u8 (
    monument_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    site_type TEXT NOT NULL,
    epoch_id INTEGER NOT NULL,
    district TEXT,
    latitude NUMERIC,
    longitude NUMERIC,
    description TEXT,
    protection_status TEXT,
    wikidata_id TEXT,
    osm_id TEXT,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    deleted_at TEXT,
    deleted_by INTEGER,
    sync_uuid TEXT,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT fk_monument_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id),
    CONSTRAINT uniq_monument_wikidata_id UNIQUE (wikidata_id),
    CONSTRAINT uniq_monument_osm_id UNIQUE (osm_id),
    CONSTRAINT chk_monument_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_monument_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_monument_timestamps CHECK (updated_at >= created_at)
);

INSERT INTO monument_u8 (monument_id, name, site_type, epoch_id, district, latitude, longitude,
                         description, protection_status, wikidata_id, osm_id, created_at, updated_at,
                         deleted_at, deleted_by, sync_uuid, row_version)
SELECT monument_id, name, site_type, epoch_id, district, latitude, longitude,
       description, protection_status, wikidata_id, osm_id, created_at, updated_at,
       deleted_at, deleted_by, sync_uuid, row_version
FROM monument;

CREATE TABLE excavation_u8 (
    excavation_id INTEGER PRIMARY KEY AUTOINCREMENT,
    monument_id INTEGER NOT NULL,
    supervisor_id INTEGER NOT NULL,
    year_start INTEGER NOT NULL,
    year_end INTEGER,
    area_m2 NUMERIC,
    register_no TEXT,
    description TEXT,
    deleted_at TEXT,
    deleted_by INTEGER,
    created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z',
    updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z',
    status TEXT NOT NULL DEFAULT 'new' CHECK (status IN ('new', 'in_progress', 'completed')),
    sync_uuid TEXT,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT fk_excavation_monument FOREIGN KEY (monument_id) REFERENCES monument_u8 (monument_id),
    CONSTRAINT fk_excavation_supervisor FOREIGN KEY (supervisor_id) REFERENCES researcher (researcher_id),
    CONSTRAINT chk_excavation_years CHECK (year_end IS NULL OR year_end >= year_start),
    CONSTRAINT chk_excavation_area CHECK (area_m2 IS NULL OR area_m2 > 0),
    CONSTRAINT uniq_excavation_register_no UNIQUE (register_no)
);

INSERT INTO excavation_u8 (excavation_id, monument_id, supervisor_id, year_start, year_end,
                           area_m2, register_no, description, deleted_at, deleted_by,
                           created_at, updated_at, status, sync_uuid, row_version)
SELECT excavation_id, monument_id, supervisor_id, year_start, year_end,
       area_m2, register_no, description, deleted_at, deleted_by,
       created_at, updated_at, status, sync_uuid, row_version
FROM excavation;

CREATE TABLE artifact_u8 (
    artifact_id INTEGER PRIMARY KEY AUTOINCREMENT,
    inventory_no TEXT NOT NULL,
    name TEXT NOT NULL,
    artifact_type TEXT,
    material TEXT,
    size_cm TEXT,
    excavation_id INTEGER NOT NULL,
    epoch_id INTEGER,
    collection_id INTEGER,
    storage_place TEXT,
    source_api TEXT,
    external_item_id TEXT,
    found_date TEXT,
    description TEXT,
    deleted_at TEXT,
    deleted_by INTEGER,
    created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z',
    updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z',
    sync_uuid TEXT,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT uniq_artifact_inventory_no UNIQUE (inventory_no),
    CONSTRAINT uniq_artifact_source_external UNIQUE (source_api, external_item_id),
    CONSTRAINT fk_artifact_excavation FOREIGN KEY (excavation_id) REFERENCES excavation_u8 (excavation_id),
    CONSTRAINT fk_artifact_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id),
    CONSTRAINT fk_artifact_collection FOREIGN KEY (collection_id) REFERENCES collection (collection_id)
);

INSERT INTO artifact_u8 (artifact_id, inventory_no, name, artifact_type, material, size_cm,
                         excavation_id, epoch_id, collection_id, storage_place, source_api,
                         external_item_id, found_date, description, deleted_at, deleted_by,
                         created_at, updated_at, sync_uuid, row_version)
SELECT artifact_id, inventory_no, name, artifact_type, material, size_cm,
       excavation_id, epoch_id, collection_id, storage_place, source_api,
       external_item_id, found_date, description, deleted_at, deleted_by,
       created_at, updated_at, sync_uuid, row_version
FROM artifact;

CREATE TABLE excavation_member_u8 (
    excavation_id INTEGER NOT NULL,
    researcher_id INTEGER NOT NULL,
    role TEXT NOT NULL DEFAULT 'участник',
    CONSTRAINT pk_excavation_member PRIMARY KEY (excavation_id, researcher_id),
    CONSTRAINT fk_excavation_member_excavation FOREIGN KEY (excavation_id) REFERENCES excavation_u8 (excavation_id) ON DELETE CASCADE,
    CONSTRAINT fk_excavation_member_researcher FOREIGN KEY (researcher_id) REFERENCES researcher (researcher_id),
    CONSTRAINT chk_excavation_member_role CHECK (length(trim(role)) > 0)
);

INSERT INTO excavation_member_u8 (excavation_id, researcher_id, role)
SELECT excavation_id, researcher_id, role FROM excavation_member;

CREATE TABLE artifact_movement_u8 (
    movement_id INTEGER PRIMARY KEY AUTOINCREMENT,
    artifact_id INTEGER NOT NULL,
    from_place TEXT,
    to_place TEXT NOT NULL,
    moved_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    moved_by INTEGER,
    note TEXT,
    CONSTRAINT fk_artifact_movement_artifact FOREIGN KEY (artifact_id) REFERENCES artifact_u8 (artifact_id),
    CONSTRAINT fk_artifact_movement_user FOREIGN KEY (moved_by) REFERENCES app_user (user_id) ON DELETE SET NULL
);

INSERT INTO artifact_movement_u8 (movement_id, artifact_id, from_place, to_place, moved_at, moved_by, note)
SELECT movement_id, artifact_id, from_place, to_place, moved_at, moved_by, note FROM artifact_movement;

DROP TABLE artifact_movement;
DROP TABLE excavation_member;
DROP TABLE artifact;
DROP TABLE excavation;
DROP TABLE monument;

ALTER TABLE monument_u8 RENAME TO monument;
ALTER TABLE excavation_u8 RENAME TO excavation;
ALTER TABLE artifact_u8 RENAME TO artifact;
ALTER TABLE excavation_member_u8 RENAME TO excavation_member;
ALTER TABLE artifact_movement_u8 RENAME TO artifact_movement;

CREATE INDEX idx_monument_epoch_id ON monument (epoch_id);
CREATE INDEX idx_monument_coordinates ON monument (latitude, longitude);
CREATE INDEX idx_monument_deleted_at ON monument (deleted_at);
CREATE INDEX idx_excavation_monument_id ON excavation (monument_id);
CREATE INDEX idx_excavation_supervisor_id ON excavation (supervisor_id);
CREATE INDEX idx_excavation_deleted_at ON excavation (deleted_at);
CREATE INDEX idx_excavation_status ON excavation (status);
CREATE INDEX idx_artifact_excavation_id ON artifact (excavation_id);
CREATE INDEX idx_artifact_epoch_id ON artifact (epoch_id);
CREATE INDEX idx_artifact_collection_id ON artifact (collection_id);
CREATE INDEX idx_artifact_type ON artifact (artifact_type);
CREATE INDEX idx_artifact_deleted_at ON artifact (deleted_at);
CREATE INDEX idx_excavation_member_researcher_id ON excavation_member (researcher_id);
CREATE INDEX idx_artifact_movement_artifact ON artifact_movement (artifact_id, moved_at);
