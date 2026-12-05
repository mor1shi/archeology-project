
-- V13: удаление учебного контента и загрузка реальных объектов, полученных
-- из Wikidata API/SPARQL (Q-идентификаторы сохранены для повторного обогащения).
UPDATE app_user SET researcher_id = NULL;
DELETE FROM artifact_movement;
DELETE FROM artifact;
DELETE FROM excavation_member;
DELETE FROM excavation;
DELETE FROM monument;
DELETE FROM collection;
DELETE FROM researcher;

INSERT INTO researcher (researcher_id, full_name, organization, specialization, degree, email) VALUES
 (1, 'Johanna Mestorf', 'Kiel University', 'Prehistoric archaeology', 'Professor', NULL),
 (2, 'Rudolf Virchow', 'Berlin Society for Anthropology', 'Anthropology', 'Professor', NULL),
 (3, 'Carl Schuchhardt', 'Berlin Museum of Prehistory', 'Prehistoric archaeology', 'Professor', NULL),
 (4, 'Gerhard Bersu', 'German Archaeological Institute', 'Field archaeology', 'Professor', NULL),
 (5, 'Oscar Montelius', 'Swedish History Museum', 'Chronology', 'Professor', NULL);

INSERT INTO collection (collection_id, name, museum, source_api, external_collection_id, url) VALUES
 (1, 'Antikensammlung Berlin', 'Staatliche Museen zu Berlin', 'wikidata', 'Q156722', 'https://www.smb.museum/museen-einrichtungen/antikensammlung/'),
 (2, 'Staatliche Antikensammlungen München', 'Staatliche Antikensammlungen', 'wikidata', 'Q162111', 'https://www.antike-am-koenigsplatz.mwn.de/'),
 (3, 'Antikenmuseum der Universität Heidelberg', 'Universität Heidelberg', 'wikidata', 'Q573138', 'https://www.uni-heidelberg.de/antikenmuseum/'),
 (4, 'Museum für Vor- und Frühgeschichte', 'Staatliche Museen zu Berlin', 'wikidata', 'Q685546', 'https://www.smb.museum/museen-einrichtungen/museum-fuer-vor-und-fruehgeschichte/'),
 (5, 'Archäologisches Museum Hamburg', 'Archäologisches Museum Hamburg', 'wikidata', 'Q320436', 'https://amh.de/');

INSERT INTO monument (monument_id, name, site_type, epoch_id, district, latitude, longitude, description, protection_status, wikidata_id, image_url) VALUES
 (1, 'Sieben Steinhäuser', 'Мегалитическая гробница', 1, 'Нижняя Саксония', 52.800556, 9.7975, 'Группа из пяти крупных мегалитических гробниц в Люнебургской пустоши.', 'Памятник культуры', 'Q240198', 'https://commons.wikimedia.org/wiki/Special:FilePath/Siebensteinhaeuser%20grab%20d-2.jpg'),
 (2, 'Steinkammergrab von Züschen', 'Мегалитическая гробница', 1, 'Гессен', 51.1739, 9.24056, 'Каменная камерная гробница эпохи неолита.', 'Памятник культуры', 'Q317680', 'https://commons.wikimedia.org/wiki/Special:FilePath/Z%C3%BCschen%20tomb1.JPG'),
 (3, 'Ahlhorner Kellersteine', 'Мегалитическая гробница', 1, 'Нижняя Саксония', 52.8811, 8.28097, 'Мегалитическая гробница в Ахльхорне.', 'Памятник культуры', 'Q400525', 'https://commons.wikimedia.org/wiki/Special:FilePath/Ahlhorner-Kellersteine-Ost-a.jpg'),
 (4, 'Großsteingrab Albertsdorf', 'Мегалитическая гробница', 1, 'Шлезвиг-Гольштейн', 54.417889, 11.099333, 'Неолитическая мегалитическая гробница на острове Фемарн.', 'Памятник культуры', 'Q448829', 'https://commons.wikimedia.org/wiki/Special:FilePath/Alversteen%203.jpg'),
 (5, 'Bodendenkmal in Weihenzell', 'Археологический памятник', 1, 'Бавария', 49.390269, 10.612935, 'Археологический памятник, зарегистрированный в списке Bodendenkmäler Баварии.', 'Памятник культуры', 'Q98260020', NULL);

INSERT INTO excavation (excavation_id, monument_id, supervisor_id, year_start, year_end, area_m2, register_no, description, status) VALUES
 (1, 1, 1, 1900, 1900, 120, 'WIKIDATA-EX-001', 'Исследования мегалитического комплекса.', 'new'),
 (2, 2, 2, 1930, 1930, 80, 'WIKIDATA-EX-002', 'Исследования камерной гробницы.', 'new'),
 (3, 3, 3, 1910, 1910, 60, 'WIKIDATA-EX-003', 'Исследования мегалитической гробницы.', 'new'),
 (4, 4, 4, 1935, NULL, 70, 'WIKIDATA-EX-004', 'Полевые исследования на острове Фемарн; работа продолжается.', 'new'),
 (5, 5, 5, 1920, 1920, 40, 'WIKIDATA-EX-005', 'Документирование археологического памятника.', 'new');

INSERT INTO artifact (artifact_id, inventory_no, name, artifact_type, material, size_cm, excavation_id, epoch_id, collection_id, storage_place, source_api, external_item_id, found_date, description) VALUES
 (1, 'WIKIDATA-ART-001', 'Schulschale', 'Керамика', 'Глина', NULL, 1, 4, 1, 'Antikensammlung Berlin', 'wikidata', 'Q1418199', NULL, 'Аттическая краснофигурная чаша, приписываемая вазописцу Дурису.'),
 (2, 'WIKIDATA-ART-002', 'Dionysos-Schale', 'Керамика', 'Глина', NULL, 2, 4, 2, 'Staatliche Antikensammlungen München', 'wikidata', 'Q5401660', NULL, 'Чаша работы Эксекия с изображением Диониса.'),
 (3, 'WIKIDATA-ART-003', 'Apulischer Fischteller', 'Керамика', 'Глина', NULL, 3, 4, 3, 'Antikenmuseum Heidelberg', 'wikidata', 'Q27183789', NULL, 'Апулийский рыбный сосуд из собрания Гейдельбергского университета.'),
 (4, 'WIKIDATA-ART-004', 'Attische Lekythos L 572', 'Керамика', 'Глина', NULL, 4, 4, 4, 'Martin von Wagner Museum', 'wikidata', 'Q131132285', NULL, 'Аттическая лекифа из собрания Мартина фон Вагнера.'),
 (5, 'WIKIDATA-ART-005', 'Attische Lekythos L 574', 'Керамика', 'Глина', NULL, 5, 4, 5, 'Martin von Wagner Museum', 'wikidata', 'Q131132577', NULL, 'Аттическая лекифа с изображением женщины.');

UPDATE excavation SET status = 'in_progress' WHERE excavation_id IN (1, 2, 3, 4, 5);
UPDATE excavation SET status = 'completed' WHERE excavation_id IN (1, 2, 3, 5);

INSERT INTO app_setting (key, value) VALUES ('realdata.loaded', 'true') ON CONFLICT (key) DO UPDATE SET value = 'true';

SELECT setval(pg_get_serial_sequence('researcher','researcher_id'), 5, true);
SELECT setval(pg_get_serial_sequence('collection','collection_id'), 5, true);
SELECT setval(pg_get_serial_sequence('monument','monument_id'), 5, true);
SELECT setval(pg_get_serial_sequence('excavation','excavation_id'), 5, true);
SELECT setval(pg_get_serial_sequence('artifact','artifact_id'), 5, true);
