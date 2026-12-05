-- V9: публикация памятников и превью из внешних источников.
ALTER TABLE monument ADD COLUMN image_url TEXT;
ALTER TABLE monument ADD COLUMN published INTEGER NOT NULL DEFAULT 1 CHECK (published IN (0, 1));
CREATE INDEX ix_monument_published ON monument (published, deleted_at);
