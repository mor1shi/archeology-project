-- U3: откат мягкого удаления, меток времени и статуса.
DROP INDEX IF EXISTS idx_excavation_status;
DROP INDEX IF EXISTS idx_artifact_deleted_at;
DROP INDEX IF EXISTS idx_excavation_deleted_at;
DROP INDEX IF EXISTS idx_monument_deleted_at;
DROP INDEX IF EXISTS idx_collection_deleted_at;
DROP INDEX IF EXISTS idx_researcher_deleted_at;
DROP INDEX IF EXISTS idx_epoch_deleted_at;

ALTER TABLE excavation DROP CONSTRAINT IF EXISTS chk_excavation_status;

ALTER TABLE artifact DROP COLUMN IF EXISTS updated_at;
ALTER TABLE artifact DROP COLUMN IF EXISTS created_at;
ALTER TABLE artifact DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE artifact DROP COLUMN IF EXISTS deleted_at;

ALTER TABLE excavation DROP COLUMN IF EXISTS status;
ALTER TABLE excavation DROP COLUMN IF EXISTS updated_at;
ALTER TABLE excavation DROP COLUMN IF EXISTS created_at;
ALTER TABLE excavation DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE excavation DROP COLUMN IF EXISTS deleted_at;

ALTER TABLE monument DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE monument DROP COLUMN IF EXISTS deleted_at;

ALTER TABLE collection DROP COLUMN IF EXISTS updated_at;
ALTER TABLE collection DROP COLUMN IF EXISTS created_at;
ALTER TABLE collection DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE collection DROP COLUMN IF EXISTS deleted_at;

ALTER TABLE researcher DROP COLUMN IF EXISTS updated_at;
ALTER TABLE researcher DROP COLUMN IF EXISTS created_at;
ALTER TABLE researcher DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE researcher DROP COLUMN IF EXISTS deleted_at;

ALTER TABLE epoch DROP COLUMN IF EXISTS updated_at;
ALTER TABLE epoch DROP COLUMN IF EXISTS created_at;
ALTER TABLE epoch DROP COLUMN IF EXISTS deleted_by;
ALTER TABLE epoch DROP COLUMN IF EXISTS deleted_at;
