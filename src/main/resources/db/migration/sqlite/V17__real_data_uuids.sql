-- V17: синхронизационные UUID для реальных данных V13/V15.
-- Без них UPDATE по sync_uuid не находил строку и события терялись.
UPDATE monument SET sync_uuid = 'c310255d-43a1-5413-9801-734034152aa4' WHERE wikidata_id = 'Q240198';
UPDATE monument SET sync_uuid = '20da67f7-60db-50df-b84a-f02493ee5638' WHERE wikidata_id = 'Q317680';
UPDATE monument SET sync_uuid = '15414541-b3f9-5801-b5f9-fd2e1a57ed9c' WHERE wikidata_id = 'Q400525';
UPDATE monument SET sync_uuid = '3a52ef1f-73e0-5e10-b8e2-4057fbb91087' WHERE wikidata_id = 'Q448829';
UPDATE monument SET sync_uuid = '0d814ae8-5756-5957-b00e-c69d1d2ff9e8' WHERE wikidata_id = 'Q98260020';
UPDATE artifact SET sync_uuid = '2d667127-fc86-5f00-86a1-ffec668e6e75' WHERE external_item_id = 'Q1418199';
UPDATE artifact SET sync_uuid = '7288b97e-cf4a-515f-bd1e-b8dfee326cf9' WHERE external_item_id = 'Q5401660';
UPDATE artifact SET sync_uuid = '94633cac-8eb7-550f-a4b2-ccfbebbb8f9d' WHERE external_item_id = 'Q27183789';
UPDATE artifact SET sync_uuid = 'a49c5764-f3e6-5fb9-aacc-e59c22275880' WHERE external_item_id = 'Q131132285';
UPDATE artifact SET sync_uuid = '3623a132-cbcf-5b2d-b33b-82e9f7e4ae26' WHERE external_item_id = 'Q131132577';
UPDATE collection SET sync_uuid = '8f7703cf-9390-5a84-a474-4d625b087c89' WHERE source_api = 'wikidata' AND external_collection_id = 'Q156722';
UPDATE collection SET sync_uuid = 'efca4e42-3b13-5f59-bb6f-473b921da22d' WHERE source_api = 'wikidata' AND external_collection_id = 'Q162111';
UPDATE collection SET sync_uuid = '6785dc07-1c18-5519-9ada-7a7bab28f0ca' WHERE source_api = 'wikidata' AND external_collection_id = 'Q573138';
UPDATE collection SET sync_uuid = '86d1036b-c47b-52b1-8c1a-e3febe726539' WHERE source_api = 'wikidata' AND external_collection_id = 'Q685546';
UPDATE collection SET sync_uuid = '42b15af3-c90b-5495-a22a-5cc62c8f7d52' WHERE source_api = 'wikidata' AND external_collection_id = 'Q320436';
UPDATE researcher SET sync_uuid = '0734b121-ec5c-5b3d-a668-f1eec7e4581f' WHERE full_name = 'Johanna Mestorf';
UPDATE researcher SET sync_uuid = '90768ed1-ac56-55bf-be46-52328cd720a5' WHERE full_name = 'Rudolf Virchow';
UPDATE researcher SET sync_uuid = 'eda86213-eea4-5e7e-823d-e3c42a7733bc' WHERE full_name = 'Carl Schuchhardt';
UPDATE researcher SET sync_uuid = '471a9bef-5887-526e-817b-fa98fceaf55f' WHERE full_name = 'Gerhard Bersu';
UPDATE researcher SET sync_uuid = '41e71e2b-e4a0-59ed-997a-70e2e302142f' WHERE full_name = 'Oscar Montelius';
UPDATE excavation SET sync_uuid = '11da3249-aa42-50a7-b588-5390f3636282' WHERE register_no = 'WIKIDATA-EX-001';
UPDATE excavation SET sync_uuid = 'b49bf24a-579e-5a3a-9f1f-89c46226037f' WHERE register_no = 'WIKIDATA-EX-002';
UPDATE excavation SET sync_uuid = '51c9d4ee-dcb5-5c60-8ab2-8923352cb104' WHERE register_no = 'WIKIDATA-EX-003';
UPDATE excavation SET sync_uuid = 'a3553085-10c1-5e8e-bc56-a5173bbb3215' WHERE register_no = 'WIKIDATA-EX-004';
UPDATE excavation SET sync_uuid = 'a4f76db2-3bed-5ba7-854d-a569e0af2229' WHERE register_no = 'WIKIDATA-EX-005';

-- Страховка для записей, изменённых пользователем до V17.
UPDATE epoch SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
UPDATE researcher SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
UPDATE collection SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
UPDATE monument SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
UPDATE excavation SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
UPDATE artifact SET sync_uuid = lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6))) WHERE sync_uuid IS NULL;
