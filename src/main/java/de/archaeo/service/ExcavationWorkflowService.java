package de.archaeo.service;

import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.security.AuthSession;

import java.util.LinkedHashMap;
import java.util.Map;

/** Машина состояний раскопа; БД дополнительно страхует триггерами. */
public final class ExcavationWorkflowService {
    private final CrudService crud;
    private final AuthSession session;
    private final NotificationService notifications;

    public ExcavationWorkflowService(CrudService crud, AuthSession session,
                                     NotificationService notifications) {
        this.crud = crud;
        this.session = session;
        this.notifications = notifications;
    }

    public void transition(long excavationId, String target) {
        if (!session.can("entity.excavation.update")) {
            throw new IllegalStateException("Недостаточно прав для изменения раскопа");
        }
        CrudRow row = crud.get(EntityType.EXCAVATION, excavationId);
        if (row == null) {
            throw new IllegalStateException("Раскоп не найден");
        }
        String current = String.valueOf(row.get("status"));
        switch (target) {
            case "in_progress" -> {
                if (!"new".equals(current)) {
                    throw new IllegalStateException("В работу можно перевести только новый раскоп");
                }
            }
            case "new" -> {
                if (!"in_progress".equals(current)) {
                    throw new IllegalStateException("В новый можно вернуть только раскоп в работе");
                }
                if (!("manager".equals(session.roleCode()) || "admin".equals(session.roleCode()))) {
                    throw new IllegalStateException("Возврат в новый доступен менеджеру и администратору");
                }
            }
            case "completed" -> {
                if (!"in_progress".equals(current)) {
                    throw new IllegalStateException("Завершить можно только раскоп в работе");
                }
                if (row.get("year_end") == null || row.get("area_m2") == null) {
                    throw new IllegalStateException("Для завершения укажите год окончания и площадь");
                }
                long artifacts = crud.exportRows(EntityType.ARTIFACT,
                                new de.archaeo.domain.dto.CrudQuery("", Map.of(), false, 0,
                                        5000, "name", true), 5000)
                        .stream()
                        .filter(item -> String.valueOf(excavationId).equals(
                                String.valueOf(item.get("excavation_id"))))
                        .count();
                if (artifacts == 0) {
                    throw new IllegalStateException("Для завершения нужен хотя бы один артефакт");
                }
            }
            default -> throw new IllegalArgumentException("Неизвестный статус " + target);
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (FieldDef field : EntityType.EXCAVATION.formFields()) {
            if (field.kind() == de.archaeo.domain.meta.FieldKind.TIMESTAMP || field.readOnly()) {
                continue;
            }
            values.put(field.column(), row.get(field.column()));
        }
        values.put("status", target);
        crud.update(EntityType.EXCAVATION, excavationId, values);
        try {
            notifications.create(session.userId(), "info", "Раскоп #" + excavationId,
                    "Статус изменён: " + current + " → " + target, "excavation",
                    String.valueOf(excavationId));
        } catch (RuntimeException ignored) {
            // Уведомление не должно мешать смене статуса.
        }
    }

    public String nextInventoryNumber(int year) {
        String prefix = "ART-" + year + "-";
        // Поиск максимального существующего номера без regexp в SQLite.
        long max = 0;
        for (CrudRow row : crud.exportRows(EntityType.ARTIFACT,
                new de.archaeo.domain.dto.CrudQuery("", Map.of(), false, 0, 1000, "inventory_no", false), 1000)) {
            String value = String.valueOf(row.get("inventory_no"));
            if (value.startsWith(prefix)) {
                try {
                    max = Math.max(max, Long.parseLong(value.substring(prefix.length())));
                } catch (NumberFormatException ignored) {
                    // Нестандартный номер пропускаем.
                }
            }
        }
        return prefix + String.format(java.util.Locale.ROOT, "%04d", max + 1);
    }
}
