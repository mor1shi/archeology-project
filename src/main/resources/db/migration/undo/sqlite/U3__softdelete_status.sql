-- U3: откат мягкого удаления, меток времени и статуса.
DROP INDEX IF EXISTS idx_excavation_status;
DROP INDEX IF EXISTS idx_artifact_deleted_at;
DROP INDEX IF EXISTS idx_excavation_deleted_at;
DROP INDEX IF EXISTS idx_monument_deleted_at;
DROP INDEX IF EXISTS idx_collection_deleted_at;
DROP INDEX IF EXISTS idx_researcher_deleted_at;
DROP INDEX IF EXISTS idx_epoch_deleted_at;

ALTER TABLE artifact DROP COLUMN updated_at;
ALTER TABLE artifact DROP COLUMN created_at;
ALTER TABLE artifact DROP COLUMN deleted_by;
ALTER TABLE artifact DROP COLUMN deleted_at;

ALTER TABLE excavation DROP COLUMN status;
ALTER TABLE excavation DROP COLUMN updated_at;
ALTER TABLE excavation DROP COLUMN created_at;
ALTER TABLE excavation DROP COLUMN deleted_by;
ALTER TABLE excavation DROP COLUMN deleted_at;

ALTER TABLE monument DROP COLUMN deleted_by;
ALTER TABLE monument DROP COLUMN deleted_at;

ALTER TABLE collection DROP COLUMN updated_at;
ALTER TABLE collection DROP COLUMN created_at;
ALTER TABLE collection DROP COLUMN deleted_by;
ALTER TABLE collection DROP COLUMN deleted_at;

ALTER TABLE researcher DROP COLUMN updated_at;
ALTER TABLE researcher DROP COLUMN created_at;
ALTER TABLE researcher DROP COLUMN deleted_by;
ALTER TABLE researcher DROP COLUMN deleted_at;

ALTER TABLE epoch DROP COLUMN updated_at;
ALTER TABLE epoch DROP COLUMN created_at;
ALTER TABLE epoch DROP COLUMN deleted_by;
ALTER TABLE epoch DROP COLUMN deleted_at;
