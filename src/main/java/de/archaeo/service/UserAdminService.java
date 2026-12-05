package de.archaeo.service;

import de.archaeo.db.DatabaseKind;
import de.archaeo.security.PasswordHasher;
import de.archaeo.security.PasswordPolicy;

import javax.sql.DataSource;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Управление пользователями из админ-панели. */
public final class UserAdminService {
    private static final String PASSWORD_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%";
    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final PasswordHasher hasher = new PasswordHasher();
    private final SecureRandom random = new SecureRandom();

    public UserAdminService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
    }

    public List<UserRow> list() {
        String sql = "SELECT u.user_id, u.login, u.full_name, u.email, r.code, r.name_ru, "
                + "u.is_active, u.is_blocked, u.must_change_password, u.totp_enabled, "
                + "u.created_at, u.last_login_at FROM app_user u JOIN role r ON r.role_id = u.role_id "
                + "ORDER BY u.login";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            List<UserRow> result = new ArrayList<>();
            while (rs.next()) {
                result.add(new UserRow(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7) == 1,
                        rs.getInt(8) == 1, rs.getInt(9) == 1, rs.getInt(10) == 1,
                        instant(rs.getObject(11)), instant(rs.getObject(12))));
            }
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать пользователей", e);
        }
    }

    public int create(String login, String fullName, String email, String roleCode, String password) {
        if (login == null || login.isBlank()) {
            throw new IllegalArgumentException("Логин обязателен");
        }
        if (password == null) {
            password = generatePassword();
        }
        if (!PasswordPolicy.isValid(password.toCharArray())) {
            throw new IllegalArgumentException("Пароль не соответствует политике");
        }
        String sql = "INSERT INTO app_user (login, password_hash, email, role_id, is_active, is_blocked, "
                + "failed_attempts, must_change_password, full_name, created_at) VALUES (?, ?, ?, "
                + "(SELECT role_id FROM role WHERE code = ?), 1, 0, 0, 1, ?, "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + ")";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql,
                     java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, login.trim().toLowerCase());
            statement.setString(2, hasher.hash(password.toCharArray()));
            statement.setString(3, email == null || email.isBlank() ? null : email.trim());
            statement.setString(4, roleCode);
            statement.setString(5, fullName == null || fullName.isBlank() ? login : fullName.trim());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось создать пользователя: " + e.getMessage(), e);
        }
    }

    public void updateRole(int userId, String roleCode) {
        run("UPDATE app_user SET role_id = (SELECT role_id FROM role WHERE code = ?) WHERE user_id = ?",
                statement -> {
                    statement.setString(1, roleCode);
                    statement.setInt(2, userId);
                });
    }

    public void setBlocked(int userId, boolean blocked) {
        run("UPDATE app_user SET is_blocked = ? WHERE user_id = ?", statement -> {
            statement.setBoolean(1, blocked);
            statement.setInt(2, userId);
        });
    }

    public void setActive(int userId, boolean active) {
        run("UPDATE app_user SET is_active = ? WHERE user_id = ?", statement -> {
            statement.setBoolean(1, active);
            statement.setInt(2, userId);
        });
    }

    public String resetPassword(int userId) {
        String password = generatePassword();
        run("UPDATE app_user SET password_hash = ?, must_change_password = 1, failed_attempts = 0, "
                + "locked_until = NULL WHERE user_id = ?", statement -> {
            statement.setString(1, hasher.hash(password.toCharArray()));
            statement.setInt(2, userId);
        });
        revokeSessions(userId);
        return password;
    }

    public void revokeSessions(int userId) {
        String sql = "UPDATE user_session SET revoked_at = " + now() + " WHERE user_id = ? AND revoked_at IS NULL";
        run(sql, statement -> statement.setInt(1, userId));
    }

    public String generatePassword() {
        StringBuilder value = new StringBuilder();
        value.append("Tmp#");
        for (int i = 0; i < 12; i++) {
            value.append(PASSWORD_ALPHABET.charAt(random.nextInt(PASSWORD_ALPHABET.length())));
        }
        value.append("2026");
        return value.toString();
    }

    private void run(String sql, Binder binder) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось обновить пользователя: " + e.getMessage(), e);
        }
    }

    private String now() {
        return kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP"
                : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')";
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        try {
            return Instant.parse(value.toString());
        } catch (RuntimeException e) {
            return null;
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    public record UserRow(int id, String login, String fullName, String email, String roleCode,
                          String roleNameRu, boolean active, boolean blocked, boolean mustChangePassword,
                          boolean totpEnabled, Instant createdAt, Instant lastLoginAt) {
    }
}
