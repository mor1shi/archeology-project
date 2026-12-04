-- V8: индексы поиска, явные ON DELETE через пересоздание таблиц,
-- триггеры updated_at, машина состояний раскопа и FTS5.

-- SQLite не умеет ALTER CONSTRAINT, поэтому таблицы пересоздаются с
-- временными именами. Новые дочерние таблицы сразу ссылаются на *_v8,
-- затем старые таблицы удаляются (к этому моменту на них никто не ссылается),
-- а временные имена заменяются финальными. Такой порядок не создаёт даже
-- временных нарушений внешних ключей.
CREATE TABLE monument_v8 (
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
    CONSTRAINT fk_monument_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id) ON DELETE RESTRICT,
    CONSTRAINT uniq_monument_wikidata_id UNIQUE (wikidata_id),
    CONSTRAINT uniq_monument_osm_id UNIQUE (osm_id),
    CONSTRAINT chk_monument_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_monument_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_monument_timestamps CHECK (updated_at >= created_at)
);

INSERT INTO monument_v8 (monument_id, name, site_type, epoch_id, district, latitude, longitude,
                         description, protection_status, wikidata_id, osm_id, created_at, updated_at,
                         deleted_at, deleted_by, sync_uuid, row_version)
SELECT monument_id, name, site_type, epoch_id, district, latitude, longitude,
       description, protection_status, wikidata_id, osm_id, created_at, updated_at,
       deleted_at, deleted_by, sync_uuid, row_version
FROM monument;

CREATE TABLE excavation_v8 (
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
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    status TEXT NOT NULL DEFAULT 'new' CHECK (status IN ('new', 'in_progress', 'completed')),
    sync_uuid TEXT,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT fk_excavation_monument FOREIGN KEY (monument_id) REFERENCES monument_v8 (monument_id) ON DELETE RESTRICT,
    CONSTRAINT fk_excavation_supervisor FOREIGN KEY (supervisor_id) REFERENCES researcher (researcher_id) ON DELETE RESTRICT,
    CONSTRAINT chk_excavation_years CHECK (year_end IS NULL OR year_end >= year_start),
    CONSTRAINT chk_excavation_area CHECK (area_m2 IS NULL OR area_m2 > 0),
    CONSTRAINT uniq_excavation_register_no UNIQUE (register_no)
);

INSERT INTO excavation_v8 (excavation_id, monument_id, supervisor_id, year_start, year_end,
                           area_m2, register_no, description, deleted_at, deleted_by,
                           created_at, updated_at, status, sync_uuid, row_version)
SELECT excavation_id, monument_id, supervisor_id, year_start, year_end,
       area_m2, register_no, description, deleted_at, deleted_by,
       created_at, updated_at, status, sync_uuid, row_version
FROM excavation;

CREATE TABLE artifact_v8 (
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
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    sync_uuid TEXT,
    row_version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT uniq_artifact_inventory_no UNIQUE (inventory_no),
    CONSTRAINT uniq_artifact_source_external UNIQUE (source_api, external_item_id),
    CONSTRAINT fk_artifact_excavation FOREIGN KEY (excavation_id) REFERENCES excavation_v8 (excavation_id) ON DELETE RESTRICT,
    CONSTRAINT fk_artifact_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id) ON DELETE SET NULL,
    CONSTRAINT fk_artifact_collection FOREIGN KEY (collection_id) REFERENCES collection (collection_id) ON DELETE SET NULL
);

INSERT INTO artifact_v8 (artifact_id, inventory_no, name, artifact_type, material, size_cm,
                         excavation_id, epoch_id, collection_id, storage_place, source_api,
                         external_item_id, found_date, description, deleted_at, deleted_by,
                         created_at, updated_at, sync_uuid, row_version)
SELECT artifact_id, inventory_no, name, artifact_type, material, size_cm,
       excavation_id, epoch_id, collection_id, storage_place, source_api,
       external_item_id, found_date, description, deleted_at, deleted_by,
       created_at, updated_at, sync_uuid, row_version
FROM artifact;

CREATE TABLE excavation_member_v8 (
    excavation_id INTEGER NOT NULL,
    researcher_id INTEGER NOT NULL,
    role TEXT NOT NULL DEFAULT 'участник',
    CONSTRAINT pk_excavation_member PRIMARY KEY (excavation_id, researcher_id),
    CONSTRAINT fk_excavation_member_excavation FOREIGN KEY (excavation_id) REFERENCES excavation_v8 (excavation_id) ON DELETE CASCADE,
    CONSTRAINT fk_excavation_member_researcher FOREIGN KEY (researcher_id) REFERENCES researcher (researcher_id),
    CONSTRAINT chk_excavation_member_role CHECK (length(trim(role)) > 0)
);

INSERT INTO excavation_member_v8 (excavation_id, researcher_id, role)
SELECT excavation_id, researcher_id, role FROM excavation_member;

CREATE TABLE artifact_movement_v8 (
    movement_id INTEGER PRIMARY KEY AUTOINCREMENT,
    artifact_id INTEGER NOT NULL,
    from_place TEXT,
    to_place TEXT NOT NULL,
    moved_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    moved_by INTEGER,
    note TEXT,
    CONSTRAINT fk_artifact_movement_artifact FOREIGN KEY (artifact_id) REFERENCES artifact_v8 (artifact_id),
    CONSTRAINT fk_artifact_movement_user FOREIGN KEY (moved_by) REFERENCES app_user (user_id) ON DELETE SET NULL
);

INSERT INTO artifact_movement_v8 (movement_id, artifact_id, from_place, to_place, moved_at, moved_by, note)
SELECT movement_id, artifact_id, from_place, to_place, moved_at, moved_by, note FROM artifact_movement;

DROP TABLE artifact_movement;
DROP TABLE excavation_member;
DROP TABLE artifact;
DROP TABLE excavation;
DROP TABLE monument;

ALTER TABLE monument_v8 RENAME TO monument;
ALTER TABLE excavation_v8 RENAME TO excavation;
ALTER TABLE artifact_v8 RENAME TO artifact;
ALTER TABLE excavation_member_v8 RENAME TO excavation_member;
ALTER TABLE artifact_movement_v8 RENAME TO artifact_movement;

CREATE INDEX idx_excavation_member_researcher_id ON excavation_member (researcher_id);
CREATE INDEX idx_artifact_movement_artifact ON artifact_movement (artifact_id, moved_at);

-- Индексы, удалённые вместе со старыми таблицами, и новые индексы V8.
CREATE INDEX idx_monument_epoch_id ON monument (epoch_id);
CREATE INDEX idx_monument_coordinates ON monument (latitude, longitude);
CREATE INDEX idx_monument_deleted_at ON monument (deleted_at);
CREATE INDEX ix_monument_site_type ON monument (site_type);
CREATE INDEX ix_monument_district ON monument (district);
CREATE INDEX ix_monument_created_at ON monument (created_at);
CREATE INDEX ix_monument_updated_at ON monument (updated_at);

CREATE INDEX idx_excavation_monument_id ON excavation (monument_id);
CREATE INDEX idx_excavation_supervisor_id ON excavation (supervisor_id);
CREATE INDEX idx_excavation_deleted_at ON excavation (deleted_at);
CREATE INDEX idx_excavation_status ON excavation (status);
CREATE INDEX ix_excavation_year_start ON excavation (year_start);
CREATE INDEX ix_excavation_updated_at ON excavation (updated_at);

CREATE INDEX idx_artifact_excavation_id ON artifact (excavation_id);
CREATE INDEX idx_artifact_epoch_id ON artifact (epoch_id);
CREATE INDEX idx_artifact_collection_id ON artifact (collection_id);
CREATE INDEX idx_artifact_type ON artifact (artifact_type);
CREATE INDEX idx_artifact_deleted_at ON artifact (deleted_at);
CREATE INDEX ix_artifact_material ON artifact (material);
CREATE INDEX ix_artifact_created_at ON artifact (created_at);
CREATE INDEX ix_artifact_updated_at ON artifact (updated_at);

CREATE UNIQUE INDEX ux_epoch_sync_uuid ON epoch (sync_uuid);
CREATE UNIQUE INDEX ux_researcher_sync_uuid ON researcher (sync_uuid);
CREATE UNIQUE INDEX ux_collection_sync_uuid ON collection (sync_uuid);
CREATE UNIQUE INDEX ux_monument_sync_uuid ON monument (sync_uuid);
CREATE UNIQUE INDEX ux_excavation_sync_uuid ON excavation (sync_uuid);
CREATE UNIQUE INDEX ux_artifact_sync_uuid ON artifact (sync_uuid);

CREATE INDEX ix_researcher_full_name ON researcher (full_name);
CREATE INDEX ix_collection_museum ON collection (museum);
CREATE INDEX ix_epoch_created_at ON epoch (created_at);
CREATE INDEX ix_researcher_created_at ON researcher (created_at);
CREATE INDEX ix_collection_created_at ON collection (created_at);

CREATE INDEX ix_saved_filter_entity ON saved_filter (entity);
CREATE INDEX ix_notification_created_at ON notification (created_at);
CREATE INDEX ix_import_template_entity ON import_template (entity);
CREATE INDEX ix_export_schedule_enabled ON export_schedule (enabled, next_run_at);

-- Полнотекстовый поиск FTS5. Мягко удалённые строки остаются в индексе,
-- сервисный запрос обязан добавить deleted_at IS NULL.
CREATE VIRTUAL TABLE monument_fts USING fts5(
    name,
    description,
    content='monument',
    content_rowid='monument_id',
    tokenize='unicode61 remove_diacritics 2'
);

CREATE TRIGGER trg_monument_fts_ai AFTER INSERT ON monument BEGIN
    INSERT INTO monument_fts(rowid, name, description)
    VALUES (new.monument_id, new.name, new.description);
END;

CREATE TRIGGER trg_monument_fts_ad AFTER DELETE ON monument BEGIN
    INSERT INTO monument_fts(monument_fts, rowid, name, description)
    VALUES ('delete', old.monument_id, old.name, old.description);
END;

CREATE TRIGGER trg_monument_fts_au AFTER UPDATE OF name, description ON monument BEGIN
    INSERT INTO monument_fts(monument_fts, rowid, name, description)
    VALUES ('delete', old.monument_id, old.name, old.description);
    INSERT INTO monument_fts(rowid, name, description)
    VALUES (new.monument_id, new.name, new.description);
END;

INSERT INTO monument_fts(monument_fts) VALUES ('rebuild');

CREATE VIRTUAL TABLE artifact_fts USING fts5(
    name,
    inventory_no,
    description,
    material,
    artifact_type,
    content='artifact',
    content_rowid='artifact_id',
    tokenize='unicode61 remove_diacritics 2'
);

CREATE TRIGGER trg_artifact_fts_ai AFTER INSERT ON artifact BEGIN
    INSERT INTO artifact_fts(rowid, name, inventory_no, description, material, artifact_type)
    VALUES (new.artifact_id, new.name, new.inventory_no, new.description, new.material, new.artifact_type);
END;

CREATE TRIGGER trg_artifact_fts_ad AFTER DELETE ON artifact BEGIN
    INSERT INTO artifact_fts(artifact_fts, rowid, name, inventory_no, description, material, artifact_type)
    VALUES ('delete', old.artifact_id, old.name, old.inventory_no, old.description, old.material, old.artifact_type);
END;

CREATE TRIGGER trg_artifact_fts_au AFTER UPDATE OF name, inventory_no, description, material, artifact_type ON artifact BEGIN
    INSERT INTO artifact_fts(artifact_fts, rowid, name, inventory_no, description, material, artifact_type)
    VALUES ('delete', old.artifact_id, old.name, old.inventory_no, old.description, old.material, old.artifact_type);
    INSERT INTO artifact_fts(rowid, name, inventory_no, description, material, artifact_type)
    VALUES (new.artifact_id, new.name, new.inventory_no, new.description, new.material, new.artifact_type);
END;

INSERT INTO artifact_fts(artifact_fts) VALUES ('rebuild');

-- updated_at и created_at для новых строк.
CREATE TRIGGER trg_epoch_created_at AFTER INSERT ON epoch
WHEN NEW.created_at = '1970-01-01T00:00:00.000Z'
BEGIN
    UPDATE epoch SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                     updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE epoch_id = NEW.epoch_id;
END;

CREATE TRIGGER trg_epoch_updated_at AFTER UPDATE ON epoch
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE epoch SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE epoch_id = NEW.epoch_id;
END;

CREATE TRIGGER trg_researcher_created_at AFTER INSERT ON researcher
WHEN NEW.created_at = '1970-01-01T00:00:00.000Z'
BEGIN
    UPDATE researcher SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                          updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE researcher_id = NEW.researcher_id;
END;

CREATE TRIGGER trg_researcher_updated_at AFTER UPDATE ON researcher
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE researcher SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE researcher_id = NEW.researcher_id;
END;

CREATE TRIGGER trg_collection_created_at AFTER INSERT ON collection
WHEN NEW.created_at = '1970-01-01T00:00:00.000Z'
BEGIN
    UPDATE collection SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                          updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
    WHERE collection_id = NEW.collection_id;
END;

CREATE TRIGGER trg_collection_updated_at AFTER UPDATE ON collection
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE collection SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE collection_id = NEW.collection_id;
END;

CREATE TRIGGER trg_monument_updated_at AFTER UPDATE ON monument
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE monument SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE monument_id = NEW.monument_id;
END;

CREATE TRIGGER trg_excavation_updated_at AFTER UPDATE ON excavation
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE excavation SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE excavation_id = NEW.excavation_id;
END;

CREATE TRIGGER trg_artifact_updated_at AFTER UPDATE ON artifact
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE artifact SET updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now') WHERE artifact_id = NEW.artifact_id;
END;

-- Машина состояний раскопа.
CREATE TRIGGER trg_excavation_status_insert BEFORE INSERT ON excavation
WHEN NEW.status <> 'new'
BEGIN
    SELECT RAISE(ABORT, 'Раскоп создаётся в статусе new');
END;

CREATE TRIGGER trg_excavation_status_update BEFORE UPDATE OF status ON excavation
WHEN NEW.status <> OLD.status
BEGIN
    SELECT CASE
        WHEN OLD.status = 'completed'
            THEN RAISE(ABORT, 'Завершённый раскоп нельзя вернуть в другой статус')
        WHEN OLD.status = 'new' AND NEW.status <> 'in_progress'
            THEN RAISE(ABORT, 'Допустимый переход: new -> in_progress')
        WHEN OLD.status = 'in_progress' AND NEW.status NOT IN ('new', 'completed')
            THEN RAISE(ABORT, 'Допустимые переходы: in_progress -> new|completed')
        WHEN NEW.status = 'completed' AND (NEW.year_end IS NULL OR NEW.area_m2 IS NULL)
            THEN RAISE(ABORT, 'Завершённый раскоп требует year_end и area_m2')
        WHEN NEW.status = 'completed' AND (SELECT COUNT(*) FROM artifact
             WHERE excavation_id = NEW.excavation_id AND deleted_at IS NULL) = 0
            THEN RAISE(ABORT, 'Завершённый раскоп требует хотя бы один артефакт')
        ELSE NULL
    END;
END;

CREATE TRIGGER trg_excavation_completed_fields BEFORE UPDATE OF year_end, area_m2 ON excavation
WHEN OLD.status = 'completed' AND (NEW.year_end IS NULL OR NEW.area_m2 IS NULL)
BEGIN
    SELECT RAISE(ABORT, 'Завершённый раскоп требует year_end и area_m2');
END;
