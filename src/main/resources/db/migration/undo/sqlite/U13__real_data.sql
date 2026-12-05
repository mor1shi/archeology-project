DELETE FROM artifact WHERE source_api = 'wikidata';
DELETE FROM excavation WHERE register_no LIKE 'WIKIDATA-EX-%';
DELETE FROM monument WHERE wikidata_id IS NOT NULL;
DELETE FROM collection WHERE source_api = 'wikidata';
DELETE FROM researcher WHERE full_name IN ('Johanna Mestorf','Rudolf Virchow','Carl Schuchhardt','Gerhard Bersu','Oscar Montelius');
DELETE FROM app_setting WHERE key = 'realdata.loaded';
