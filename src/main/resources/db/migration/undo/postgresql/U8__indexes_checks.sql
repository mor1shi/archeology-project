-- U8: откат индексов, триггеров и политик ON DELETE к состоянию V7.
DROP TRIGGER IF EXISTS trg_excavation_status_update ON excavation;
DROP TRIGGER IF EXISTS trg_excavation_status_insert ON excavation;
DROP FUNCTION IF EXISTS check_excavation_status();

DROP TRIGGER IF EXISTS trg_artifact_updated_at ON artifact;
DROP TRIGGER IF EXISTS trg_excavation_updated_at ON excavation;
DROP TRIGGER IF EXISTS trg_monument_updated_at ON monument;
DROP TRIGGER IF EXISTS trg_collection_updated_at ON collection;
DROP TRIGGER IF EXISTS trg_researcher_updated_at ON researcher;
DROP TRIGGER IF EXISTS trg_epoch_updated_at ON epoch;
DROP FUNCTION IF EXISTS set_updated_at();

ALTER TABLE artifact DROP CONSTRAINT fk_artifact_collection;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_collection
    FOREIGN KEY (collection_id) REFERENCES collection (collection_id);
ALTER TABLE artifact DROP CONSTRAINT fk_artifact_epoch;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_epoch
    FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id);
ALTER TABLE artifact DROP CONSTRAINT fk_artifact_excavation;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_excavation
    FOREIGN KEY (excavation_id) REFERENCES excavation (excavation_id);

ALTER TABLE excavation DROP CONSTRAINT fk_excavation_supervisor;
ALTER TABLE excavation ADD CONSTRAINT fk_excavation_supervisor
    FOREIGN KEY (supervisor_id) REFERENCES researcher (researcher_id);
ALTER TABLE excavation DROP CONSTRAINT fk_excavation_monument;
ALTER TABLE excavation ADD CONSTRAINT fk_excavation_monument
    FOREIGN KEY (monument_id) REFERENCES monument (monument_id);

ALTER TABLE monument DROP CONSTRAINT fk_monument_epoch;
ALTER TABLE monument ADD CONSTRAINT fk_monument_epoch
    FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id);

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
DROP INDEX IF EXISTS ix_researcher_full_name_trgm;
DROP INDEX IF EXISTS ix_researcher_full_name_lower;
DROP INDEX IF EXISTS ix_artifact_inventory_lower;
DROP INDEX IF EXISTS ix_artifact_name_lower;
DROP INDEX IF EXISTS ix_monument_name_lower;
DROP INDEX IF EXISTS ix_excavation_updated_at;
DROP INDEX IF EXISTS ix_excavation_year_start;
DROP INDEX IF EXISTS ix_artifact_inventory_trgm;
DROP INDEX IF EXISTS ix_artifact_name_trgm;
DROP INDEX IF EXISTS ix_artifact_updated_at;
DROP INDEX IF EXISTS ix_artifact_created_at;
DROP INDEX IF EXISTS ix_artifact_material;
DROP INDEX IF EXISTS ix_monument_name_trgm;
DROP INDEX IF EXISTS ix_monument_updated_at;
DROP INDEX IF EXISTS ix_monument_created_at;
DROP INDEX IF EXISTS ix_monument_district;
DROP INDEX IF EXISTS ix_monument_site_type;
