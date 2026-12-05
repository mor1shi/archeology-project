package de.archaeo.integration;

import java.util.List;
import java.util.Locale;

/** Демонстрационные музейные данные, работающие полностью офлайн. */
public final class DemoMuseumProvider implements MuseumProvider {
    private static final List<MuseumItem> ITEMS = List.of(
            new MuseumItem("demo-berlin-001", "Демо-коллекция Берлин", "Учебный музей A (демо)",
                    "https://example.org/museum/demo-berlin-001",
                    "Учебная коллекция керамики; реальные музейные объекты не использованы.",
                    "demo-item-002", "Учебная бронзовая застёжка", true),
            new MuseumItem("demo-brandenburg-002", "Демо-коллекция Бранденбург", "Учебный музей B (демо)",
                    "https://example.org/museum/demo-brandenburg-002",
                    "Учебная коллекция находок железного века.",
                    "demo-item-010", "Учебный фрагмент лепной керамики", true),
            new MuseumItem("demo-bavaria-003", "Демо-коллекция Бавария", "Учебный музей C (демо)",
                    "https://example.org/museum/demo-bavaria-003",
                    "Учебная коллекция римского периода.",
                    "demo-item-021", "Учебная стеклянная бусина", true),
            new MuseumItem("demo-thuringia-004", "Демо-коллекция Тюрингия", "Учебный музей D (демо)",
                    "https://example.org/museum/demo-thuringia-004",
                    "Учебная коллекция каменных орудий.",
                    "demo-item-033", "Учебный каменный скребок", true),
            new MuseumItem("demo-mecklenburg-005", "Демо-коллекция Мекленбург", "Учебный музей E (демо)",
                    "https://example.org/museum/demo-mecklenburg-005",
                    "Учебная коллекция средневековых находок.",
                    "demo-item-044", "Учебная железная скоба", true)
    );

    @Override
    public String source() {
        return "museum_api";
    }

    @Override
    public List<MuseumItem> search(String query, int limit) {
        String needle = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        return ITEMS.stream()
                .filter(item -> needle.isEmpty() || item.title().toLowerCase(Locale.ROOT).contains(needle)
                        || item.museum().toLowerCase(Locale.ROOT).contains(needle))
                .limit(Math.max(1, Math.min(limit, 50)))
                .toList();
    }
}
