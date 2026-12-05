DROP INDEX IF EXISTS ux_app_user_sync_uuid;
UPDATE epoch SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE researcher SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE collection SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE monument SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE excavation SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE artifact SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
UPDATE app_user SET sync_uuid = NULL WHERE sync_uuid IS NOT NULL;
