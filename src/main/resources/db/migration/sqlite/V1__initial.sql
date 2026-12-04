-- V1: исходная предметная схема (7 таблиц) и учебные данные.
-- Порт Гирушев_Антон.sql для SQLite:
--   identity -> INTEGER PRIMARY KEY AUTOINCREMENT;
--   timestamp with time zone -> TEXT (ISO-8601 UTC);
--   date -> TEXT; numeric -> NUMERIC.

CREATE TABLE epoch (
    epoch_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    year_start INTEGER,
    year_end INTEGER,
    periodization TEXT,
    description TEXT,
    CONSTRAINT uniq_epoch_name UNIQUE (name),
    CONSTRAINT chk_epoch_years CHECK (year_end IS NULL OR year_start IS NULL OR year_end >= year_start)
);

CREATE TABLE researcher (
    researcher_id INTEGER PRIMARY KEY AUTOINCREMENT,
    full_name TEXT NOT NULL,
    organization TEXT,
    specialization TEXT,
    degree TEXT,
    email TEXT,
    wikidata_id TEXT,
    CONSTRAINT uniq_researcher_email UNIQUE (email),
    CONSTRAINT uniq_researcher_wikidata_id UNIQUE (wikidata_id)
);

CREATE TABLE collection (
    collection_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    museum TEXT,
    source_api TEXT,
    external_collection_id TEXT,
    url TEXT,
    last_synced_at TEXT,
    CONSTRAINT uniq_collection_source_external UNIQUE (source_api, external_collection_id)
);

CREATE TABLE monument (
    monument_id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    site_type TEXT NOT NULL,
    epoch_id INTEGER NOT NULL,
    district TEXT,
    latitude NUMERIC,
    longitude NUMERIC,
    description TEXT,
    protection_status TEXT,
    wikidata_id TEXT,
    osm_id TEXT,
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CONSTRAINT fk_monument_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id),
    CONSTRAINT uniq_monument_wikidata_id UNIQUE (wikidata_id),
    CONSTRAINT uniq_monument_osm_id UNIQUE (osm_id),
    CONSTRAINT chk_monument_latitude CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    CONSTRAINT chk_monument_longitude CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT chk_monument_timestamps CHECK (updated_at >= created_at)
);

CREATE TABLE excavation (
    excavation_id INTEGER PRIMARY KEY AUTOINCREMENT,
    monument_id INTEGER NOT NULL,
    supervisor_id INTEGER NOT NULL,
    year_start INTEGER NOT NULL,
    year_end INTEGER,
    area_m2 NUMERIC,
    register_no TEXT,
    description TEXT,
    CONSTRAINT fk_excavation_monument FOREIGN KEY (monument_id) REFERENCES monument (monument_id),
    CONSTRAINT fk_excavation_supervisor FOREIGN KEY (supervisor_id) REFERENCES researcher (researcher_id),
    CONSTRAINT chk_excavation_years CHECK (year_end IS NULL OR year_end >= year_start),
    CONSTRAINT chk_excavation_area CHECK (area_m2 IS NULL OR area_m2 > 0),
    CONSTRAINT uniq_excavation_register_no UNIQUE (register_no)
);

CREATE TABLE excavation_member (
    excavation_id INTEGER NOT NULL,
    researcher_id INTEGER NOT NULL,
    role TEXT NOT NULL DEFAULT 'участник',
    CONSTRAINT pk_excavation_member PRIMARY KEY (excavation_id, researcher_id),
    CONSTRAINT fk_excavation_member_excavation FOREIGN KEY (excavation_id) REFERENCES excavation (excavation_id) ON DELETE CASCADE,
    CONSTRAINT fk_excavation_member_researcher FOREIGN KEY (researcher_id) REFERENCES researcher (researcher_id),
    CONSTRAINT chk_excavation_member_role CHECK (length(trim(role)) > 0)
);

CREATE TABLE artifact (
    artifact_id INTEGER PRIMARY KEY AUTOINCREMENT,
    inventory_no TEXT NOT NULL,
    name TEXT NOT NULL,
    artifact_type TEXT,
    material TEXT,
    size_cm TEXT,
    excavation_id INTEGER NOT NULL,
    epoch_id INTEGER,
    collection_id INTEGER,
    storage_place TEXT,
    source_api TEXT,
    external_item_id TEXT,
    found_date TEXT,
    description TEXT,
    CONSTRAINT uniq_artifact_inventory_no UNIQUE (inventory_no),
    CONSTRAINT uniq_artifact_source_external UNIQUE (source_api, external_item_id),
    CONSTRAINT fk_artifact_excavation FOREIGN KEY (excavation_id) REFERENCES excavation (excavation_id),
    CONSTRAINT fk_artifact_epoch FOREIGN KEY (epoch_id) REFERENCES epoch (epoch_id),
    CONSTRAINT fk_artifact_collection FOREIGN KEY (collection_id) REFERENCES collection (collection_id)
);

CREATE INDEX idx_monument_epoch_id ON monument (epoch_id);
CREATE INDEX idx_monument_coordinates ON monument (latitude, longitude);
CREATE INDEX idx_excavation_monument_id ON excavation (monument_id);
CREATE INDEX idx_excavation_supervisor_id ON excavation (supervisor_id);
CREATE INDEX idx_excavation_member_researcher_id ON excavation_member (researcher_id);
CREATE INDEX idx_artifact_excavation_id ON artifact (excavation_id);
CREATE INDEX idx_artifact_epoch_id ON artifact (epoch_id);
CREATE INDEX idx_artifact_collection_id ON artifact (collection_id);
CREATE INDEX idx_artifact_type ON artifact (artifact_type);

INSERT INTO epoch (epoch_id, name, year_start, year_end, periodization, description) VALUES
(1, 'Неолит', -5500, -2200, 'Доисторические эпохи Центральной Европы', 'Приблизительная учебная периодизация для региона современной Германии.'),
(2, 'Бронзовый век', -2200, -800, 'Доисторические эпохи Центральной Европы', 'Приблизительная учебная периодизация.'),
(3, 'Железный век', -800, -1, 'Доисторические эпохи Центральной Европы', 'Приблизительная учебная периодизация.'),
(4, 'Римский период и поздняя античность', 1, 500, 'Античность', 'Обобщённый временной интервал для учебной модели.'),
(5, 'Раннее Средневековье', 500, 1050, 'Средние века', 'Приблизительная учебная периодизация.');

INSERT INTO researcher (researcher_id, full_name, organization, specialization, degree, email, wikidata_id) VALUES
(1, 'Анна Мюллер', 'Учебный археологический институт A', 'Археология железного века', 'кандидат наук', 'anna.mueller@example.org', NULL),
(2, 'Маркус Вебер', 'Учебный университет B', 'Археология античности', 'доктор наук', 'markus.weber@example.org', NULL),
(3, 'Лена Фишер', 'Учебный музей C', 'Средневековая археология', NULL, 'lena.fischer@example.org', NULL),
(4, 'Йонас Беккер', 'Учебный археологический институт A', 'Археометрия', 'магистр', 'jonas.becker@example.org', NULL),
(5, 'София Кляйн', 'Учебный университет D', 'Археология неолита', 'кандидат наук', 'sofia.klein@example.org', NULL);

INSERT INTO collection (collection_id, name, museum, source_api, external_collection_id, url, last_synced_at) VALUES
(1, 'Демо-коллекция Берлин', 'Учебный музей A (демо)', 'museum_api', 'demo-berlin-001', NULL, NULL),
(2, 'Демо-коллекция Бранденбург', 'Учебный музей B (демо)', 'museum_api', 'demo-brandenburg-002', NULL, NULL),
(3, 'Демо-коллекция Бавария', 'Учебный музей C (демо)', 'museum_api', 'demo-bavaria-003', NULL, NULL),
(4, 'Демо-коллекция Тюрингия', 'Учебный музей D (демо)', 'museum_api', 'demo-thuringia-004', NULL, NULL),
(5, 'Демо-коллекция Мекленбург', 'Учебный музей E (демо)', 'museum_api', 'demo-mecklenburg-005', NULL, NULL);

INSERT INTO monument (monument_id, name, site_type, epoch_id, district, latitude, longitude, description, protection_status) VALUES
(1, 'Учебное городище у Потсдама', 'Городище', 3, 'Бранденбург', 52.400000, 13.060000, 'Синтетическая запись для проверки каталога и карты; не обозначает реальный археологический объект.', 'Учебная запись'),
(2, 'Учебный могильник у Шверина', 'Могильник', 5, 'Мекленбург-Передняя Померания', 53.630000, 11.410000, 'Синтетическая запись; координаты приблизительные и учебные.', 'Учебная запись'),
(3, 'Учебное поселение у Майнца', 'Поселение', 4, 'Рейнланд-Пфальц', 49.990000, 8.240000, 'Синтетическая запись; координаты приблизительные и учебные.', 'Учебная запись'),
(4, 'Учебный памятник у Мюнхена', 'Археологический памятник', 5, 'Бавария', 48.140000, 11.580000, 'Синтетическая запись; координаты приблизительные и учебные.', 'Учебная запись'),
(5, 'Учебная стоянка у Эрфурта', 'Поселение', 1, 'Тюрингия', 50.980000, 11.030000, 'Синтетическая запись; координаты приблизительные и учебные.', 'Учебная запись');

INSERT INTO excavation (excavation_id, monument_id, supervisor_id, year_start, year_end, area_m2, register_no, description) VALUES
(1, 1, 1, 2022, 2022, 125.00, 'DEMO-EX-001', 'Учебный пример раскопа; результаты не являются фактическими.'),
(2, 2, 3, 2023, 2024, 80.50, 'DEMO-EX-002', 'Учебный пример раскопа; результаты не являются фактическими.'),
(3, 3, 2, 2021, 2021, 210.00, 'DEMO-EX-003', 'Учебный пример раскопа; результаты не являются фактическими.'),
(4, 4, 4, 2025, NULL, 65.00, 'DEMO-EX-004', 'Учебный пример продолжающегося раскопа.'),
(5, 5, 5, 2020, 2020, 44.00, 'DEMO-EX-005', 'Учебный пример раскопа; результаты не являются фактическими.');

INSERT INTO excavation_member (excavation_id, researcher_id, role) VALUES
(1, 4, 'археометр'),
(1, 5, 'участник'),
(2, 1, 'специалист по находкам'),
(3, 4, 'участник'),
(4, 2, 'консультант');

INSERT INTO artifact (artifact_id, inventory_no, name, artifact_type, material, size_cm, excavation_id, epoch_id, collection_id, storage_place, source_api, external_item_id, found_date, description) VALUES
(1, 'DEMO-ART-001', 'Учебный фрагмент керамики', 'Керамика', 'глина', '6 × 4 × 1', 1, 3, 2, 'Демо-хранилище B', NULL, NULL, '2022-06-10', 'Синтетическая запись, созданная для проверки связей.'),
(2, 'DEMO-ART-002', 'Учебная бронзовая застёжка', 'Украшение', 'бронза', '4 × 2', 2, 5, 5, 'Демо-хранилище E', 'museum_api', 'demo-item-002', '2023-08-14', 'Синтетическая запись; не реальный артефакт.'),
(3, 'DEMO-ART-003', 'Учебная стеклянная бусина', 'Украшение', 'стекло', '1.2', 3, 4, 1, 'Демо-хранилище A', NULL, NULL, '2021-05-20', 'Синтетическая запись; не реальный артефакт.'),
(4, 'DEMO-ART-004', 'Учебная железная скоба', 'Инструмент/деталь', 'железо', '8 × 2', 4, 5, 3, 'Демо-хранилище C', NULL, NULL, '2025-04-03', 'Синтетическая запись; не реальный артефакт.'),
(5, 'DEMO-ART-005', 'Учебный каменный скребок', 'Орудие', 'кремень', '5 × 3 × 1', 5, 1, 4, 'Демо-хранилище D', NULL, NULL, '2020-09-11', 'Синтетическая запись; не реальный артефакт.');
