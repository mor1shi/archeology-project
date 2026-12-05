package de.archaeo.security;

/** Проверка прав текущей сессии; используется сервисами и UI. */
public final class PermissionGuard {
    private final AuthSession session;

    public PermissionGuard(AuthSession session) {
        this.session = session;
    }

    public boolean can(String permission) {
        return session != null && session.can(permission);
    }

    public void require(String permission) {
        if (!can(permission)) {
            throw new AccessDeniedException(permission);
        }
    }

    public AuthSession session() {
        return session;
    }
}
