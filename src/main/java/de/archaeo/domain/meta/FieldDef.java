package de.archaeo.domain.meta;

import java.util.List;
import java.util.Objects;

/**
 * Описание колонки предметной сущности.
 *
 * <p>SQL-имена берутся только из этого описания, поэтому пользовательский
 * ввод не может попасть в текст запроса: все значения передаются через
 * параметры PreparedStatement.</p>
 */
public record FieldDef(
        String column,
        String labelRu,
        String labelEn,
        FieldKind kind,
        boolean required,
        boolean inTable,
        boolean readOnly,
        EntityType relation,
        List<String> choices,
        double width,
        String hintRu,
        String hintEn
) {
    public FieldDef {
        Objects.requireNonNull(column, "column");
        choices = choices == null ? List.of() : List.copyOf(choices);
        if (width <= 0) {
            width = 130;
        }
    }

    public static FieldDef id(String column) {
        return new FieldDef(column, "ID", "ID", FieldKind.ID,
                false, false, true, null, List.of(), 60, null, null);
    }

    public static FieldDef text(String column, String ru, String en, boolean required, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.TEXT, required, table,
                false, null, List.of(), 160, null, null);
    }

    public static FieldDef longText(String column, String ru, String en, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.LONG_TEXT, false, table,
                false, null, List.of(), 260, null, null);
    }

    public static FieldDef integer(String column, String ru, String en, boolean required, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.INTEGER, required, table,
                false, null, List.of(), 100, null, null);
    }

    public static FieldDef decimal(String column, String ru, String en, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.DECIMAL, false, table,
                false, null, List.of(), 110, null, null);
    }

    public static FieldDef date(String column, String ru, String en, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.DATE, false, table,
                false, null, List.of(), 120, null, null);
    }

    public static FieldDef timestamp(String column, String ru, String en, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.TIMESTAMP, false, table,
                true, null, List.of(), 155, null, null);
    }

    public static FieldDef fk(String column, String ru, String en, EntityType relation, boolean required, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.FK, required, table,
                false, relation, List.of(), 170, null, null);
    }

    public static FieldDef choice(String column, String ru, String en, boolean required,
                                  boolean table, List<String> choices) {
        return new FieldDef(column, ru, en, FieldKind.CHOICE, required, table,
                false, null, choices, 160, null, null);
    }

    public static FieldDef booleanField(String column, String ru, String en, boolean table) {
        return new FieldDef(column, ru, en, FieldKind.BOOLEAN, false, table,
                false, null, List.of(), 90, null, null);
    }

    public static FieldDef readOnly(String column, String ru, String en, FieldKind kind, boolean table) {
        return new FieldDef(column, ru, en, kind, false, table,
                true, null, List.of(), 140, null, null);
    }

    public String label(boolean russian) {
        return russian ? labelRu : labelEn;
    }

    public String hint(boolean russian) {
        return russian ? hintRu : hintEn;
    }
}
