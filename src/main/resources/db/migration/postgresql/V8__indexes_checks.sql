-- V8: индексы поиска, явные ON DELETE, триггеры updated_at и машина
-- состояний раскопа.

-- pg_trgm даёт быстрый ILIKE/GIN-поиск. В минимальной установке PostgreSQL
-- (без contrib) расширения может не быть: тогда создаём обычные индексы,
-- а приложение продолжает работать. Docker-образ postgres содержит contrib.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'pg_trgm') THEN
        BEGIN
            EXECUTE 'CREATE EXTENSION IF NOT EXISTS pg_trgm';
        EXCEPTION WHEN OTHERS THEN
            RAISE NOTICE 'pg_trgm не установлен: %', SQLERRM;
        END;
    ELSE
        RAISE NOTICE 'Расширение pg_trgm недоступно, используются обычные индексы';
    END IF;
END;
$$;

-- Явные политики удаления (в исходной схеме часть связей была NO ACTION).
ALTER TABLE monument DROP CONSTRAINT fk_monument_epoch;
ALTER TABLE monument ADD CONSTRAINT fk_monument_epoch
    FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id) ON DELETE RESTRICT;

ALTER TABLE excavation DROP CONSTRAINT fk_excavation_monument;
ALTER TABLE excavation ADD CONSTRAINT fk_excavation_monument
    FOREIGN KEY (monument_id) REFERENCES monument (monument_id) ON DELETE RESTRICT;

ALTER TABLE excavation DROP CONSTRAINT fk_excavation_supervisor;
ALTER TABLE excavation ADD CONSTRAINT fk_excavation_supervisor
    FOREIGN KEY (supervisor_id) REFERENCES researcher (researcher_id) ON DELETE RESTRICT;

ALTER TABLE artifact DROP CONSTRAINT fk_artifact_excavation;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_excavation
    FOREIGN KEY (excavation_id) REFERENCES excavation (excavation_id) ON DELETE RESTRICT;

ALTER TABLE artifact DROP CONSTRAINT fk_artifact_epoch;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_epoch
    FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id) ON DELETE SET NULL;

ALTER TABLE artifact DROP CONSTRAINT fk_artifact_collection;
ALTER TABLE artifact ADD CONSTRAINT fk_artifact_collection
    FOREIGN KEY (collection_id) REFERENCES collection (collection_id) ON DELETE SET NULL;

-- Индексы под поиск, фильтры и пагинацию.
CREATE INDEX ix_monument_site_type ON monument (site_type);
CREATE INDEX ix_monument_district ON monument (district);
CREATE INDEX ix_monument_created_at ON monument (created_at);
CREATE INDEX ix_monument_updated_at ON monument (updated_at);
CREATE INDEX ix_artifact_material ON artifact (material);
CREATE INDEX ix_artifact_created_at ON artifact (created_at);
CREATE INDEX ix_artifact_updated_at ON artifact (updated_at);

CREATE INDEX ix_excavation_year_start ON excavation (year_start);
CREATE INDEX ix_excavation_updated_at ON excavation (updated_at);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'pg_trgm') THEN
        EXECUTE 'CREATE INDEX ix_monument_name_trgm ON monument USING gin (name gin_trgm_ops)';
        EXECUTE 'CREATE INDEX ix_artifact_name_trgm ON artifact USING gin (name gin_trgm_ops)';
        EXECUTE 'CREATE INDEX ix_artifact_inventory_trgm ON artifact USING gin (inventory_no gin_trgm_ops)';
        EXECUTE 'CREATE INDEX ix_researcher_full_name_trgm ON researcher USING gin (full_name gin_trgm_ops)';
    ELSE
        EXECUTE 'CREATE INDEX ix_monument_name_lower ON monument (lower(name))';
        EXECUTE 'CREATE INDEX ix_artifact_name_lower ON artifact (lower(name))';
        EXECUTE 'CREATE INDEX ix_artifact_inventory_lower ON artifact (lower(inventory_no))';
        EXECUTE 'CREATE INDEX ix_researcher_full_name_lower ON researcher (lower(full_name))';
    END IF;
END;
$$;
CREATE INDEX ix_collection_museum ON collection (museum);
CREATE INDEX ix_epoch_created_at ON epoch (created_at);
CREATE INDEX ix_researcher_created_at ON researcher (created_at);
CREATE INDEX ix_collection_created_at ON collection (created_at);

CREATE UNIQUE INDEX ux_epoch_sync_uuid ON epoch (sync_uuid);
CREATE UNIQUE INDEX ux_researcher_sync_uuid ON researcher (sync_uuid);
CREATE UNIQUE INDEX ux_collection_sync_uuid ON collection (sync_uuid);
CREATE UNIQUE INDEX ux_monument_sync_uuid ON monument (sync_uuid);
CREATE UNIQUE INDEX ux_excavation_sync_uuid ON excavation (sync_uuid);
CREATE UNIQUE INDEX ux_artifact_sync_uuid ON artifact (sync_uuid);

CREATE INDEX ix_saved_filter_entity ON saved_filter (entity);
CREATE INDEX ix_notification_created_at ON notification (created_at);
CREATE INDEX ix_import_template_entity ON import_template (entity);
CREATE INDEX ix_export_schedule_enabled ON export_schedule (enabled, next_run_at);

-- updated_at поддерживается на стороне БД.
CREATE FUNCTION set_updated_at() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_epoch_updated_at BEFORE UPDATE ON epoch
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_researcher_updated_at BEFORE UPDATE ON researcher
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_collection_updated_at BEFORE UPDATE ON collection
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_monument_updated_at BEFORE UPDATE ON monument
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_excavation_updated_at BEFORE UPDATE ON excavation
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE TRIGGER trg_artifact_updated_at BEFORE UPDATE ON artifact
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Машина состояний раскопа: new -> in_progress -> completed.
-- Возврат in_progress -> new разрешён на уровне БД и ограничивается ролью
-- manager/admin в сервисном слое.
CREATE FUNCTION check_excavation_status() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'new' THEN
            RAISE EXCEPTION 'Раскоп создаётся в статусе new';
        END IF;
        RETURN NEW;
    END IF;

    IF NEW.status = OLD.status THEN
        IF NEW.status = 'completed' AND (NEW.year_end IS NULL OR NEW.area_m2 IS NULL) THEN
            RAISE EXCEPTION 'Завершённый раскоп требует year_end и area_m2';
        END IF;
        RETURN NEW;
    END IF;

    IF OLD.status = 'completed' THEN
        RAISE EXCEPTION 'Завершённый раскоп нельзя вернуть в другой статус';
    ELSIF OLD.status = 'new' AND NEW.status <> 'in_progress' THEN
        RAISE EXCEPTION 'Допустимый переход: new -> in_progress';
    ELSIF OLD.status = 'in_progress' AND NEW.status NOT IN ('new', 'completed') THEN
        RAISE EXCEPTION 'Допустимые переходы: in_progress -> new|completed';
    END IF;

    IF NEW.status = 'completed' THEN
        IF NEW.year_end IS NULL OR NEW.area_m2 IS NULL THEN
            RAISE EXCEPTION 'Завершённый раскоп требует year_end и area_m2';
        END IF;
        IF (SELECT count(*) FROM artifact
            WHERE excavation_id = NEW.excavation_id AND deleted_at IS NULL) = 0 THEN
            RAISE EXCEPTION 'Завершённый раскоп требует хотя бы один артефакт';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_excavation_status_insert
    BEFORE INSERT ON excavation
    FOR EACH ROW EXECUTE FUNCTION check_excavation_status();

CREATE TRIGGER trg_excavation_status_update
    BEFORE UPDATE ON excavation
    FOR EACH ROW EXECUTE FUNCTION check_excavation_status();
