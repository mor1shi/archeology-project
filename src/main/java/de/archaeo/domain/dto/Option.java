package de.archaeo.domain.dto;

/** Элемент выпадающего списка внешнего ключа. */
public record Option(Object id, String label) {
    @Override
    public String toString() {
        return label;
    }
}
