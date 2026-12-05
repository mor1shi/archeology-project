package de.archaeo.domain.dto;

import java.util.Map;

/** Параметры поиска универсальной таблицы. */
public record CrudQuery(
        String search,
        Map<String, String> filters,
        boolean deleted,
        int page,
        int pageSize,
        String sortColumn,
        boolean ascending
) {
    public CrudQuery {
        filters = filters == null ? Map.of() : Map.copyOf(filters);
        page = Math.max(0, page);
        pageSize = pageSize <= 0 ? 50 : Math.min(500, pageSize);
    }

    public static CrudQuery firstPage() {
        return new CrudQuery("", Map.of(), false, 0, 50, null, true);
    }

    public CrudQuery withPage(int nextPage) {
        return new CrudQuery(search, filters, deleted, nextPage, pageSize, sortColumn, ascending);
    }

    public CrudQuery withDeleted(boolean value) {
        return new CrudQuery(search, filters, value, 0, pageSize, sortColumn, ascending);
    }
}
