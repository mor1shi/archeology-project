package de.archaeo.integration;

import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Обогащение памятников внешними данными и импорт демо-коллекций. */
public final class IntegrationService {
    private final CrudService crud;
    private final WikidataClient wikidata;
    private final OsmClient osm;
    private final MuseumProvider museum;
    private final MuseumProvider europeana;

    public IntegrationService(CrudService crud, WikidataClient wikidata, OsmClient osm,
                              MuseumProvider museum, MuseumProvider europeana) {
        this.crud = crud;
        this.wikidata = wikidata;
        this.osm = osm;
        this.museum = museum;
        this.europeana = europeana;
    }

    public List<WikidataClient.ExternalEntity> searchWikidata(String text) {
        return wikidata.search(text, 12);
    }

    public WikidataClient.ExternalEntity wikidataEntity(String qid) {
        return wikidata.entity(qid);
    }

    public List<OsmClient.ExternalSite> searchOsm(String text) {
        return osm.search(text, 8);
    }

    public List<OsmClient.ExternalSite> overpass(double south, double west, double north, double east) {
        return osm.archaeologicalSites(south, west, north, east, 100);
    }

    public List<MuseumProvider.MuseumItem> searchMuseum(String text) {
        return museum.search(text, 20);
    }

    public List<MuseumProvider.MuseumItem> searchEuropeana(String text) {
        return europeana.search(text, 20);
    }

    public List<WikidataClient.ExternalEntity> searchGermanMonuments(String text, boolean withImage) {
        return wikidata.germanMonuments(text, withImage, 100);
    }

    public List<WikidataClient.ExternalEntity> searchGermanArtifacts(String text, boolean withImage) {
        return wikidata.germanArtifacts(text, withImage, 100);
    }

    public long importMonument(WikidataClient.ExternalEntity entity, Object epochId) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", blank(entity.label(), entity.id()));
        values.put("site_type", "Археологический памятник");
        values.put("epoch_id", epochId);
        values.put("district", null);
        values.put("latitude", entity.latitude());
        values.put("longitude", entity.longitude());
        values.put("description", blank(entity.description(), null));
        values.put("protection_status", null);
        values.put("wikidata_id", entity.id());
        values.put("image_url", entity.imageUrl());
        return ((Number) crud.create(EntityType.MONUMENT, values)).longValue();
    }

    public long importArtifact(WikidataClient.ExternalEntity entity, Object excavationId, Object epochId) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("inventory_no", "API-" + entity.id());
        values.put("name", blank(entity.label(), entity.id()));
        values.put("artifact_type", "Артефакт");
        values.put("material", null);
        values.put("size_cm", null);
        values.put("excavation_id", excavationId);
        values.put("epoch_id", epochId);
        values.put("collection_id", null);
        values.put("storage_place", null);
        values.put("source_api", WikidataClient.SOURCE);
        values.put("external_item_id", entity.id());
        values.put("image_url", entity.imageUrl());
        values.put("found_date", null);
        values.put("description", blank(entity.description(), null));
        return ((Number) crud.create(EntityType.ARTIFACT, values)).longValue();
    }

    public long applyArtifactWikidata(long artifactId, WikidataClient.ExternalEntity entity) {
        return applyArtifactWikidata(artifactId, entity, null);
    }

    public long applyArtifactWikidata(long artifactId, WikidataClient.ExternalEntity entity, Object epochId) {
        CrudRow current = crud.get(EntityType.ARTIFACT, artifactId);
        if (current == null) {
            throw new IllegalArgumentException("Артефакт не найден");
        }
        Map<String, Object> values = currentValues(EntityType.ARTIFACT, current);
        values.put("source_api", WikidataClient.SOURCE);
        values.put("external_item_id", entity.id());
        if (epochId != null) {
            values.put("epoch_id", epochId);
        }
        if (entity.imageUrl() != null) {
            values.put("image_url", entity.imageUrl());
        }
        if ((current.get("description") == null || String.valueOf(current.get("description")).isBlank())
                && entity.description() != null) {
            values.put("description", entity.description());
        }
        crud.update(EntityType.ARTIFACT, artifactId, values);
        return artifactId;
    }

    private static String blank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public long applyWikidata(long monumentId, WikidataClient.ExternalEntity entity) {
        return applyWikidata(monumentId, entity, null);
    }

    public long applyWikidata(long monumentId, WikidataClient.ExternalEntity entity, Object epochId) {
        CrudRow current = crud.get(EntityType.MONUMENT, monumentId);
        if (current == null) {
            throw new IllegalArgumentException("Памятник не найден");
        }
        Map<String, Object> values = currentValues(EntityType.MONUMENT, current);
        values.put("wikidata_id", entity.id());
        if (epochId != null) {
            values.put("epoch_id", epochId);
        }
        if (entity.latitude() != null) {
            values.put("latitude", entity.latitude());
        }
        if (entity.longitude() != null) {
            values.put("longitude", entity.longitude());
        }
        if (entity.imageUrl() != null) {
            values.put("image_url", entity.imageUrl());
        }
        if ((current.get("description") == null || String.valueOf(current.get("description")).isBlank())
                && entity.description() != null) {
            values.put("description", entity.description());
        }
        crud.update(EntityType.MONUMENT, monumentId, values);
        return monumentId;
    }

    public long applyOsm(long monumentId, OsmClient.ExternalSite site) {
        CrudRow current = crud.get(EntityType.MONUMENT, monumentId);
        if (current == null) {
            throw new IllegalArgumentException("Памятник не найден");
        }
        Map<String, Object> values = currentValues(EntityType.MONUMENT, current);
        values.put("osm_id", site.id());
        if (site.latitude() != null) {
            values.put("latitude", site.latitude());
        }
        if (site.longitude() != null) {
            values.put("longitude", site.longitude());
        }
        crud.update(EntityType.MONUMENT, monumentId, values);
        return monumentId;
    }

    public long importMuseumCollection(MuseumProvider.MuseumItem item) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", item.title());
        values.put("museum", item.museum());
        values.put("source_api", item.demo() ? "museum_api" : "europeana");
        values.put("external_collection_id", item.externalCollectionId());
        values.put("url", item.url());
        return ((Number) crud.create(EntityType.COLLECTION, values)).longValue();
    }

    private static Map<String, Object> currentValues(EntityType type, CrudRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (FieldDef field : type.formFields()) {
            if (field.kind() == de.archaeo.domain.meta.FieldKind.TIMESTAMP || field.readOnly()) {
                continue;
            }
            values.put(field.column(), row.get(field.column()));
        }
        return values;
    }
}
