DROP TABLE IF EXISTS entity_photo;
DELETE FROM app_setting WHERE key IN
    ('registration.enabled', 'registration.default_role', 'registration.require_approval');
UPDATE app_user SET must_change_password = true;
ALTER TABLE app_user DROP COLUMN IF EXISTS sync_uuid;
ALTER TABLE app_user DROP COLUMN IF EXISTS row_version;
