-- U7: откат очереди синхронизации и настроек.
DROP TABLE IF EXISTS artifact_movement;
DROP TABLE IF EXISTS notification;
DROP TABLE IF EXISTS saved_filter;
DROP TABLE IF EXISTS app_setting;
DROP TABLE IF EXISTS sync_queue;

ALTER TABLE artifact DROP COLUMN IF EXISTS row_version;
ALTER TABLE artifact DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE excavation DROP COLUMN IF EXISTS row_version;
ALTER TABLE excavation DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE monument DROP COLUMN IF EXISTS row_version;
ALTER TABLE monument DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE collection DROP COLUMN IF EXISTS row_version;
ALTER TABLE collection DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE researcher DROP COLUMN IF EXISTS row_version;
ALTER TABLE researcher DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE epoch DROP COLUMN IF EXISTS row_version;
ALTER TABLE epoch DROP COLUMN IF EXISTS sync_uuid;
