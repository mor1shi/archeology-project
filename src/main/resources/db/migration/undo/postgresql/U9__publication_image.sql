DROP INDEX IF EXISTS ix_monument_published;
ALTER TABLE monument DROP COLUMN IF EXISTS image_url;
ALTER TABLE monument DROP COLUMN IF EXISTS published;
