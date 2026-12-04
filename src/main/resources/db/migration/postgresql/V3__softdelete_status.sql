-- V3: мягкое удаление, служебные метки времени и статус раскопа.

ALTER TABLE epoch
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer,
    ADD COLUMN created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE researcher
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer,
    ADD COLUMN created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE collection
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer,
    ADD COLUMN created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE monument
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer;

ALTER TABLE excavation
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer,
    ADD COLUMN created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN status varchar(20) NOT NULL DEFAULT 'new';

UPDATE excavation
SET status = CASE WHEN year_end IS NULL THEN 'in_progress' ELSE 'completed' END;

ALTER TABLE excavation
    ADD CONSTRAINT chk_excavation_status CHECK (status IN ('new', 'in_progress', 'completed'));

ALTER TABLE artifact
    ADD COLUMN deleted_at timestamp with time zone,
    ADD COLUMN deleted_by integer,
    ADD COLUMN created_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN updated_at timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP;

CREATE INDEX idx_epoch_deleted_at ON epoch (deleted_at);
CREATE INDEX idx_researcher_deleted_at ON researcher (deleted_at);
CREATE INDEX idx_collection_deleted_at ON collection (deleted_at);
CREATE INDEX idx_monument_deleted_at ON monument (deleted_at);
CREATE INDEX idx_excavation_deleted_at ON excavation (deleted_at);
CREATE INDEX idx_artifact_deleted_at ON artifact (deleted_at);
CREATE INDEX idx_excavation_status ON excavation (status);
