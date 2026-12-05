package de.archaeo.domain.dto;

import java.util.List;

/** Страница результатов и общее число строк. */
public record PageResult<T>(List<T> items, long total, int page, int pageSize) {
    public PageResult {
        items = List.copyOf(items);
    }

    public int pages() {
        return pageSize <= 0 ? 1 : (int) Math.max(1, (total + pageSize - 1) / pageSize);
    }
}
