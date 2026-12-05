-- V11: детерминированные UUID seed-данных (UUIDv5 от естественного ключа).
-- Значения уже вычислены, чтобы одинаковые seed-записи в SQLite и PostgreSQL
-- имели один sync_uuid и не задваивались при первичной синхронизации.

UPDATE epoch SET sync_uuid = '14b1ef98-03b2-5f67-b94c-86d9bf28bd59' WHERE name = 'Неолит';
UPDATE epoch SET sync_uuid = '061e0a45-b8f7-58fd-8554-382796ee113f' WHERE name = 'Бронзовый век';
UPDATE epoch SET sync_uuid = '745c0ad8-c46e-5a2e-8e2e-b1c1d0cf82da' WHERE name = 'Железный век';
UPDATE epoch SET sync_uuid = '072432b3-3ed0-5f05-8661-7dc99e8ba69c' WHERE name = 'Римский период и поздняя античность';
UPDATE epoch SET sync_uuid = 'd203e936-b6aa-5c79-bc96-292dcf51c5ab' WHERE name = 'Раннее Средневековье';

UPDATE researcher SET sync_uuid = '74dea318-5c07-55ae-959a-f9bf5188366f' WHERE email = 'anna.mueller@example.org';
UPDATE researcher SET sync_uuid = '654a2576-6fdd-50b2-a6f0-ab4da8ba7b30' WHERE email = 'markus.weber@example.org';
UPDATE researcher SET sync_uuid = '924105d2-3681-57e9-9da4-55d335aadf74' WHERE email = 'lena.fischer@example.org';
UPDATE researcher SET sync_uuid = '4e32a3d5-a0e9-5dfc-9c58-68a0b3366375' WHERE email = 'jonas.becker@example.org';
UPDATE researcher SET sync_uuid = 'b6aca0dd-67df-533d-9ca2-aa09ad37e914' WHERE email = 'sofia.klein@example.org';

UPDATE collection SET sync_uuid = '99903bc1-ddeb-59d1-8cb0-86a7d5df036f'
 WHERE source_api = 'museum_api' AND external_collection_id = 'demo-berlin-001';
UPDATE collection SET sync_uuid = '579a25d4-6a23-5be3-8bfb-1fcd653d5e19'
 WHERE source_api = 'museum_api' AND external_collection_id = 'demo-brandenburg-002';
UPDATE collection SET sync_uuid = '986f0cce-df21-59cf-b88a-b336fab34aea'
 WHERE source_api = 'museum_api' AND external_collection_id = 'demo-bavaria-003';
UPDATE collection SET sync_uuid = '72677bc7-4806-50fe-a1f3-af1f41f5075a'
 WHERE source_api = 'museum_api' AND external_collection_id = 'demo-thuringia-004';
UPDATE collection SET sync_uuid = 'd22574d4-89b7-510d-9baa-08a5cf19fb04'
 WHERE source_api = 'museum_api' AND external_collection_id = 'demo-mecklenburg-005';

UPDATE monument SET sync_uuid = '4bd7c06b-c0d1-55a4-86bc-13a440e3035d' WHERE name = 'Учебное городище у Потсдама';
UPDATE monument SET sync_uuid = '4c2b6100-c581-5ca5-9d23-0d7307338a03' WHERE name = 'Учебный могильник у Шверина';
UPDATE monument SET sync_uuid = '2b5bef9f-1888-50dd-93af-795562969796' WHERE name = 'Учебное поселение у Майнца';
UPDATE monument SET sync_uuid = 'b8c94a1b-0ed5-542b-8936-4e5594787978' WHERE name = 'Учебный памятник у Мюнхена';
UPDATE monument SET sync_uuid = '4d5dc12c-9aed-5157-90cf-89c4b6d5f6b8' WHERE name = 'Учебная стоянка у Эрфурта';

UPDATE excavation SET sync_uuid = 'd7c25b77-0dd2-5980-bfa7-b1ac4952a2ec' WHERE register_no = 'DEMO-EX-001';
UPDATE excavation SET sync_uuid = '4e9dcc78-38ab-5a7c-b03b-931c28d349ed' WHERE register_no = 'DEMO-EX-002';
UPDATE excavation SET sync_uuid = 'b97ad4f8-df4f-5281-9dc0-0a0d44d42427' WHERE register_no = 'DEMO-EX-003';
UPDATE excavation SET sync_uuid = '5def725f-5db4-591d-9972-2970244af21c' WHERE register_no = 'DEMO-EX-004';
UPDATE excavation SET sync_uuid = '098df86e-bab9-500b-9a7e-8c41a9de2d53' WHERE register_no = 'DEMO-EX-005';

UPDATE artifact SET sync_uuid = '9f178a12-c9e5-562c-a325-df07f2c2bad1' WHERE inventory_no = 'DEMO-ART-001';
UPDATE artifact SET sync_uuid = 'b51eaf70-7a8c-5d2d-ad08-a267a93bf83a' WHERE inventory_no = 'DEMO-ART-002';
UPDATE artifact SET sync_uuid = '2327776a-ffad-5422-a887-5c2d70367b51' WHERE inventory_no = 'DEMO-ART-003';
UPDATE artifact SET sync_uuid = 'd45019d4-43d3-5de2-9762-cd8a45a82239' WHERE inventory_no = 'DEMO-ART-004';
UPDATE artifact SET sync_uuid = '079703a6-8cd3-5542-8475-2b92d86b3b86' WHERE inventory_no = 'DEMO-ART-005';

UPDATE app_user SET sync_uuid = 'e085a119-f89e-51c5-85d4-b60d208d1e1b' WHERE login = 'admin';
UPDATE app_user SET sync_uuid = 'b1ce7b7f-28a2-5c3e-8a1b-078b1dd2cc76' WHERE login = 'manager';
UPDATE app_user SET sync_uuid = 'd639b0a5-1312-53c0-b06d-2c23b91360fa' WHERE login = 'operator';
UPDATE app_user SET sync_uuid = '65bed218-418c-50d6-9d4c-43e47e88cb79' WHERE login = 'guest';

CREATE UNIQUE INDEX ux_app_user_sync_uuid ON app_user (sync_uuid);
