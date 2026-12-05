package de.archaeo.domain.dto;

import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Строка таблицы: значения + подписи внешних ключей для UI. */
public record CrudRow(Map<String, Object> values, Map<String, String> labels) {
    public CrudRow {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        labels = Map.copyOf(labels);
    }

    public Object get(String column) {
        return values.get(column);
    }

    public Object id(EntityType type) {
        return values.get(type.primaryKey());
    }

    public String display(FieldDef field) {
        Object value = values.get(field.column());
        if (field.kind() == de.archaeo.domain.meta.FieldKind.FK) {
            String label = labels.get(field.column());
            return label == null || label.isBlank() ? value == null ? "—" : String.valueOf(value) : label;
        }
        return value == null ? "" : String.valueOf(value);
    }

    public int rowVersion() {
        Object value = values.get("row_version");
        return value instanceof Number number ? number.intValue() : 0;
    }
}
