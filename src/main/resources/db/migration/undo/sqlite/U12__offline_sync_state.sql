DROP TABLE IF EXISTS sync_conflict;
DROP TABLE IF EXISTS sync_run;
DROP TABLE IF EXISTS sync_pull_state;
DROP TABLE IF EXISTS sync_state;
DELETE FROM app_setting WHERE key LIKE 'sync.%';
ALTER TABLE sync_queue DROP COLUMN base_row_version;
