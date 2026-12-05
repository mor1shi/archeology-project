-- V9: публикация памятников и превью из внешних источников.
ALTER TABLE monument ADD COLUMN image_url text;
ALTER TABLE monument ADD COLUMN published boolean NOT NULL DEFAULT true;
CREATE INDEX ix_monument_published ON monument (published, deleted_at);
