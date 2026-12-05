package de.archaeo.security;

/** Нарушение прав доступа. */
public class AccessDeniedException extends RuntimeException {
    private final String permission;

    public AccessDeniedException(String permission) {
        super("Недостаточно прав: " + permission);
        this.permission = permission;
    }

    public String permission() {
        return permission;
    }
}
