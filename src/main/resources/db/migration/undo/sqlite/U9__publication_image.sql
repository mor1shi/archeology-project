DROP INDEX IF EXISTS ix_monument_published;
ALTER TABLE monument DROP COLUMN image_url;
ALTER TABLE monument DROP COLUMN published;
