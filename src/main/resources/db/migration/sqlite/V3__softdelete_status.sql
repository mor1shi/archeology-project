-- V3: мягкое удаление, служебные метки времени и статус раскопа.
-- SQLite не разрешает неконстантный DEFAULT в ALTER TABLE ADD COLUMN,
-- поэтому для существующих строк используется константа-заглушка и UPDATE.
-- Триггеры V8 выставляют реальное время для новых строк.

ALTER TABLE epoch ADD COLUMN deleted_at TEXT;
ALTER TABLE epoch ADD COLUMN deleted_by INTEGER;
ALTER TABLE epoch ADD COLUMN created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE epoch ADD COLUMN updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
UPDATE epoch SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                 updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now');

ALTER TABLE researcher ADD COLUMN deleted_at TEXT;
ALTER TABLE researcher ADD COLUMN deleted_by INTEGER;
ALTER TABLE researcher ADD COLUMN created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE researcher ADD COLUMN updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
UPDATE researcher SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                      updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now');

ALTER TABLE collection ADD COLUMN deleted_at TEXT;
ALTER TABLE collection ADD COLUMN deleted_by INTEGER;
ALTER TABLE collection ADD COLUMN created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE collection ADD COLUMN updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
UPDATE collection SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                      updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now');

ALTER TABLE monument ADD COLUMN deleted_at TEXT;
ALTER TABLE monument ADD COLUMN deleted_by INTEGER;

ALTER TABLE excavation ADD COLUMN deleted_at TEXT;
ALTER TABLE excavation ADD COLUMN deleted_by INTEGER;
ALTER TABLE excavation ADD COLUMN created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE excavation ADD COLUMN updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE excavation ADD COLUMN status TEXT NOT NULL DEFAULT 'new'
    CHECK (status IN ('new', 'in_progress', 'completed'));
UPDATE excavation SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                      updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                      status = CASE WHEN year_end IS NULL THEN 'in_progress' ELSE 'completed' END;

ALTER TABLE artifact ADD COLUMN deleted_at TEXT;
ALTER TABLE artifact ADD COLUMN deleted_by INTEGER;
ALTER TABLE artifact ADD COLUMN created_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
ALTER TABLE artifact ADD COLUMN updated_at TEXT NOT NULL DEFAULT '1970-01-01T00:00:00.000Z';
UPDATE artifact SET created_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now');

CREATE INDEX idx_epoch_deleted_at ON epoch (deleted_at);
CREATE INDEX idx_researcher_deleted_at ON researcher (deleted_at);
CREATE INDEX idx_collection_deleted_at ON collection (deleted_at);
CREATE INDEX idx_monument_deleted_at ON monument (deleted_at);
CREATE INDEX idx_excavation_deleted_at ON excavation (deleted_at);
CREATE INDEX idx_artifact_deleted_at ON artifact (deleted_at);
CREATE INDEX idx_excavation_status ON excavation (status);
