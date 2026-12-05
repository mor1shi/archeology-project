package de.archaeo.domain.meta;

import java.util.ArrayList;
import java.util.List;

/**
 * Метаданные универсального CRUD. Одна страница обслуживает все сущности,
 * поэтому колонки, формы, поиск и права описаны declaratively.
 */
public enum EntityType {
    EPOCH("epoch", "epoch_id", "Эпоха", "Epoch", "epoch", "name",
            true, false, List.of("name", "periodization", "description"),
            List.of("periodization"), "name",
            List.of(
                    FieldDef.id("epoch_id"),
                    FieldDef.text("name", "Название", "Name", true, true),
                    FieldDef.integer("year_start", "Начало", "From", false, true),
                    FieldDef.integer("year_end", "Конец", "To", false, true),
                    FieldDef.text("periodization", "Периодизация", "Periodization", false, true),
                    FieldDef.longText("description", "Описание", "Description", false)
            )),

    RESEARCHER("researcher", "researcher_id", "Исследователь", "Researcher", "researcher", "full_name",
            true, false, List.of("full_name", "organization", "specialization", "email"),
            List.of("organization", "specialization", "degree"), "full_name",
            List.of(
                    FieldDef.id("researcher_id"),
                    FieldDef.text("full_name", "ФИО", "Full name", true, true),
                    FieldDef.text("organization", "Организация", "Organization", false, true),
                    FieldDef.text("specialization", "Специализация", "Specialization", false, true),
                    FieldDef.text("degree", "Степень", "Degree", false, false),
                    FieldDef.text("email", "Email", "Email", false, true),
                    FieldDef.text("wikidata_id", "Wikidata ID", "Wikidata ID", false, false)
            )),

    COLLECTION("collection", "collection_id", "Коллекция", "Collection", "collection", "name",
            true, false, List.of("name", "museum", "external_collection_id"),
            List.of("museum", "source_api"), "name",
            List.of(
                    FieldDef.id("collection_id"),
                    FieldDef.text("name", "Название", "Name", true, true),
                    FieldDef.text("museum", "Музей", "Museum", false, true),
                    FieldDef.text("source_api", "Источник API", "API source", false, true),
                    FieldDef.text("external_collection_id", "Внешний ID", "External ID", false, false),
                    FieldDef.text("url", "URL", "URL", false, false),
                    FieldDef.timestamp("last_synced_at", "Синхронизировано", "Synced", false)
            )),

    MONUMENT("monument", "monument_id", "Памятник", "Monument", "monument", "name",
            true, false, List.of("name", "district", "site_type", "description"),
            List.of("name", "site_type", "district", "protection_status"), "name",
            List.of(
                    FieldDef.id("monument_id"),
                    FieldDef.text("name", "Название", "Name", true, true),
                    FieldDef.text("site_type", "Тип памятника", "Site type", true, true),
                    FieldDef.fk("epoch_id", "Эпоха", "Epoch", EPOCH, true, false),
                    FieldDef.text("district", "Регион", "District", false, true),
                    FieldDef.decimal("latitude", "Широта", "Latitude", false),
                    FieldDef.decimal("longitude", "Долгота", "Longitude", false),
                    FieldDef.choice("protection_status", "Охрана", "Protection", false, true,
                            List.of("Учебная запись", "Памятник архитектуры", "Охраняемый объект", "Не охраняется")),
                    FieldDef.text("wikidata_id", "Wikidata ID", "Wikidata ID", false, false),
                    FieldDef.text("osm_id", "OSM ID", "OSM ID", false, false),
                    FieldDef.text("image_url", "Изображение (URL)", "Image (URL)", false, false),
                    FieldDef.booleanField("published", "Опубликован", "Published", false),
                    FieldDef.longText("description", "Описание", "Description", false),
                    FieldDef.timestamp("updated_at", "Изменён", "Updated", false)
            )),

    EXCAVATION("excavation", "excavation_id", "Раскоп", "Excavation", "excavation", "register_no",
            true, false, List.of("register_no", "description"),
            List.of("register_no", "year_start", "status"), "year_start",
            List.of(
                    FieldDef.id("excavation_id"),
                    FieldDef.fk("monument_id", "Памятник", "Monument", MONUMENT, true, true),
                    FieldDef.fk("supervisor_id", "Руководитель", "Supervisor", RESEARCHER, true, true),
                    FieldDef.integer("year_start", "Год начала", "Start year", true, true),
                    FieldDef.integer("year_end", "Год окончания", "End year", false, true),
                    FieldDef.decimal("area_m2", "Площадь, м²", "Area, m²", true),
                    FieldDef.text("register_no", "Шифр", "Register no.", false, true),
                    FieldDef.choice("status", "Статус", "Status", true, true,
                            List.of("new", "in_progress", "completed")),
                    FieldDef.longText("description", "Описание", "Description", false),
                    FieldDef.timestamp("updated_at", "Изменён", "Updated", false)
            )),

    ARTIFACT("artifact", "artifact_id", "Артефакт", "Artifact", "artifact", "inventory_no",
            true, false, List.of("inventory_no", "name", "description", "material", "artifact_type"),
            List.of("material", "artifact_type", "inventory_no"), "name",
            List.of(
                    FieldDef.id("artifact_id"),
                    FieldDef.text("inventory_no", "Инвентарный номер", "Inventory no.", true, true),
                    FieldDef.text("name", "Название", "Name", true, true),
                    FieldDef.text("artifact_type", "Тип", "Type", false, true),
                    FieldDef.text("material", "Материал", "Material", false, true),
                    FieldDef.text("size_cm", "Размер, см", "Size, cm", false, false),
                    FieldDef.fk("excavation_id", "Раскоп", "Excavation", EXCAVATION, true, true),
                    FieldDef.fk("epoch_id", "Эпоха", "Epoch", EPOCH, false, false),
                    FieldDef.fk("collection_id", "Коллекция", "Collection", COLLECTION, false, false),
                    FieldDef.text("storage_place", "Хранилище", "Storage", false, true),
                    FieldDef.text("source_api", "Источник API", "API source", false, false),
                    FieldDef.text("external_item_id", "Внешний ID", "External ID", false, false),
                    FieldDef.text("image_url", "Изображение (URL)", "Image (URL)", false, false),
                    FieldDef.date("found_date", "Дата находки", "Found date", false),
                    FieldDef.longText("description", "Описание", "Description", false),
                    FieldDef.timestamp("updated_at", "Изменён", "Updated", false)
            )),

    EXCAVATION_MEMBER("excavation_member", null, "Состав раскопа", "Excavation team", "excavation_member",
            "role", false, true, List.of("role"),
            List.of("role"), "role",
            List.of(
                    FieldDef.fk("excavation_id", "Раскоп", "Excavation", EXCAVATION, true, true),
                    FieldDef.fk("researcher_id", "Исследователь", "Researcher", RESEARCHER, true, true),
                    FieldDef.text("role", "Роль", "Role", true, true)
            ));

    private final String table;
    private final String primaryKey;
    private final String titleRu;
    private final String titleEn;
    private final String permissionCode;
    private final String labelColumn;
    private final boolean softDelete;
    private final boolean compositeKey;
    private final List<String> searchColumns;
    private final List<String> filterColumns;
    private final String defaultSort;
    private final List<FieldDef> fields;

    EntityType(String table, String primaryKey, String titleRu, String titleEn,
               String permissionCode, String labelColumn, boolean softDelete,
               boolean compositeKey, List<String> searchColumns, List<String> filterColumns,
               String defaultSort, List<FieldDef> fields) {
        this.table = table;
        this.primaryKey = primaryKey;
        this.titleRu = titleRu;
        this.titleEn = titleEn;
        this.permissionCode = permissionCode;
        this.labelColumn = labelColumn;
        this.softDelete = softDelete;
        this.compositeKey = compositeKey;
        this.searchColumns = List.copyOf(searchColumns);
        this.filterColumns = List.copyOf(filterColumns);
        this.defaultSort = defaultSort;
        this.fields = List.copyOf(fields);
    }

    public String table() {
        return table;
    }

    public String primaryKey() {
        return primaryKey;
    }

    public boolean compositeKey() {
        return compositeKey;
    }

    public boolean softDelete() {
        return softDelete;
    }

    public String permissionCode() {
        return permissionCode;
    }

    public String labelColumn() {
        return labelColumn;
    }

    public List<String> searchColumns() {
        return searchColumns;
    }

    public List<String> filterColumns() {
        return filterColumns;
    }

    public String defaultSort() {
        return defaultSort;
    }

    public List<FieldDef> fields() {
        return fields;
    }

    public List<FieldDef> tableFields() {
        return fields.stream().filter(FieldDef::inTable).toList();
    }

    public List<FieldDef> formFields() {
        return fields.stream().filter(f -> f.kind() != FieldKind.ID).toList();
    }

    public FieldDef field(String column) {
        return fields.stream().filter(f -> f.column().equals(column)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Нет поля " + column + " у " + name()));
    }

    public FieldDef pkField() {
        return fields.stream().filter(f -> f.kind() == FieldKind.ID).findFirst()
                .orElseThrow(() -> new IllegalStateException("Нет PK у " + name()));
    }

    public boolean hasColumn(String column) {
        return fields.stream().anyMatch(f -> f.column().equals(column));
    }

    public List<String> columns() {
        List<String> result = new ArrayList<>();
        fields.forEach(f -> result.add(f.column()));
        return result;
    }

    public String title(boolean russian) {
        return russian ? titleRu : titleEn;
    }

    public String optionLabelSql() {
        return switch (this) {
            case EXCAVATION -> "COALESCE(register_no, description, 'Раскоп ' || excavation_id)";
            case ARTIFACT -> "inventory_no || ' · ' || name";
            case EXCAVATION_MEMBER -> "role";
            default -> labelColumn;
        };
    }

    public static List<EntityType> crudEntities() {
        return List.of(MONUMENT, EXCAVATION, ARTIFACT, RESEARCHER, EPOCH, COLLECTION);
    }
}
