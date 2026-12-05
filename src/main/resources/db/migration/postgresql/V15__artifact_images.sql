-- V15: изображения реальных артефактов в карточках и галерее.
ALTER TABLE artifact ADD COLUMN image_url TEXT;
UPDATE artifact SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/1/15/School_cup_by_Douris_Antikensammlung_Berlin.jpg' WHERE external_item_id = 'Q1418199';
UPDATE artifact SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/9/90/Exekias_-_ABV_146_21_-_Dionysos_reclining_in_a_ship_-_fight_-_M%C3%BCnchen_AS_8729_-_02.jpg' WHERE external_item_id = 'Q5401660';
UPDATE artifact SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/9/9f/Apulischer_Fischteller_%28Heidelberg_U_23%29_Oberseite_%28Martin_Rulsch%29_2016-10-05.jpg' WHERE external_item_id = 'Q27183789';
UPDATE artifact SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/6/68/High_classical_Attic_squat_lekythos_-_ARV_extra_-_Eros_and_woman_-_W%C3%BCrzburg_MvWM_L_572_-_02.jpg' WHERE external_item_id = 'Q131132285';
UPDATE artifact SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/d/de/Akin_to_the_L_M_Painter_-_ARV_1365_3_-_woman_bending_-_W%C3%BCrzburg_MvWM_L_574_-_01.jpg' WHERE external_item_id = 'Q131132577';
