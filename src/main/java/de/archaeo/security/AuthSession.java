package de.archaeo.security;

import java.time.Instant;
import java.util.Set;

/** Авторизованная сессия пользователя, неизменяемый снимок для UI и сервисов. */
public record AuthSession(
        int userId,
        String login,
        String fullName,
        String email,
        String roleCode,
        String roleNameRu,
        String roleNameEn,
        Integer researcherId,
        String avatarPath,
        Instant registeredAt,
        Instant lastLoginAt,
        String sessionId,
        Instant startedAt,
        Instant expiresAt,
        boolean mustChangePassword,
        Set<String> permissions
) {
    public AuthSession {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public boolean can(String permission) {
        return permission != null && permissions.contains(permission);
    }

    public String displayName() {
        return fullName == null || fullName.isBlank() ? login : fullName;
    }

    public String roleName(boolean russian) {
        return russian ? roleNameRu : roleNameEn;
    }

    public String initials() {
        String name = displayName().trim();
        if (name.isEmpty()) {
            return "?";
        }
        String[] parts = name.split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, 1).toUpperCase();
        }
        return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)).toUpperCase();
    }
}
