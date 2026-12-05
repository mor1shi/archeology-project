package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.AppUser;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.SecretVault;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Профиль и сессии текущего пользователя. */
public final class UserProfileService {
    private final JpaFactory jpa;
    private final UserRepository users;
    private final SecretVault vault;
    private final DataSource dataSource;

    public UserProfileService(JpaFactory jpa, UserRepository users, SecretVault vault,
                              DataSource dataSource) {
        this.jpa = jpa;
        this.users = users;
        this.vault = vault;
        this.dataSource = dataSource;
    }

    public UserProfile profile(int userId) {
        return jpa.read(entityManager -> users.findById(entityManager, userId)
                .map(user -> new UserProfile(
                        user.getId(), user.getLogin(), display(user), user.getEmail(), user.getAbout(),
                        user.getAvatarPath(), user.getRole().getCode(), user.getRole().getNameRu(),
                        user.getRole().getNameEn(), user.getCreatedAt(), user.getLastLoginAt(),
                        user.getResearcherId()))
                .orElseThrow(() -> new IllegalStateException("Пользователь не найден")));
    }

    public void updateProfile(int userId, String fullName, String email, String about, String avatarPath) {
        if (email != null && !email.isBlank() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("Некорректный email");
        }
        jpa.write(entityManager -> {
            AppUser user = users.findById(entityManager, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            if (email != null && !email.isBlank()) {
                Long same = entityManager.createQuery(
                                "select count(u) from AppUser u where lower(u.email) = lower(:email) and u.id <> :id",
                                Long.class)
                        .setParameter("email", email.trim())
                        .setParameter("id", userId)
                        .getSingleResult();
                if (same != null && same > 0) {
                    throw new IllegalArgumentException("Email уже используется другим пользователем");
                }
            }
            user.setFullName(blankToNull(fullName));
            user.setEmail(blankToNull(email));
            user.setAbout(blankToNull(about));
            user.setAvatarPath(blankToNull(avatarPath));
            users.save(entityManager, user);
            return null;
        });
    }

    public List<SessionInfo> sessions(int userId, String currentSessionId) {
        String sql = "SELECT session_id, created_at, last_seen_at, expires_at, ip, user_agent, revoked_at "
                + "FROM user_session WHERE user_id = ? ORDER BY created_at DESC LIMIT 100";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                List<SessionInfo> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new SessionInfo(rs.getString(1), instant(rs.getObject(2)),
                            instant(rs.getObject(3)), instant(rs.getObject(4)), rs.getString(5),
                            rs.getString(6), instant(rs.getObject(7)),
                            Objects.equals(currentSessionId, rs.getString(1))));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать сессии: " + e.getMessage(), e);
        }
    }

    public void revokeSession(String sessionId, int userId) {
        String sql = "UPDATE user_session SET revoked_at = ? WHERE session_id = ? AND user_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, Timestamp.from(Instant.now()));
            statement.setString(2, sessionId);
            statement.setInt(3, userId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось завершить сессию", e);
        }
    }

    public void revokeOtherSessions(int userId, String keepSessionId) {
        String sql = "UPDATE user_session SET revoked_at = ? WHERE user_id = ? AND session_id <> ? "
                + "AND revoked_at IS NULL";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, Timestamp.from(Instant.now()));
            statement.setInt(2, userId);
            statement.setString(3, keepSessionId == null ? "" : keepSessionId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось завершить другие сессии", e);
        }
    }

    public Map<String, Long> actionStats(int userId) {
        String sql = "SELECT action, COUNT(*) FROM audit_log WHERE user_id = ? GROUP BY action ORDER BY 2 DESC";
        Map<String, Long> result = new java.util.LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, userId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    result.put(rs.getString(1), rs.getLong(2));
                }
            }
        } catch (SQLException e) {
            return result;
        }
        return result;
    }

    private static String display(AppUser user) {
        return user.getFullName() == null || user.getFullName().isBlank()
                ? user.getLogin() : user.getFullName();
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof java.time.OffsetDateTime dateTime) {
            return dateTime.toInstant();
        }
        String text = value.toString();
        try {
            return Instant.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record UserProfile(int id, String login, String fullName, String email, String about,
                              String avatarPath, String roleCode, String roleNameRu, String roleNameEn,
                              Instant createdAt, Instant lastLoginAt, Integer researcherId) {
    }

    public record SessionInfo(String sessionId, Instant createdAt, Instant lastSeenAt, Instant expiresAt,
                              String ip, String userAgent, Instant revokedAt, boolean current) {
        public boolean active() {
            return revokedAt == null && expiresAt != null && expiresAt.isAfter(Instant.now());
        }
    }
}
