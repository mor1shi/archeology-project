package de.archaeo.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.AppUser;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.SecretVault;
import de.archaeo.security.TotpService;

import javax.imageio.ImageIO;
import javax.sql.DataSource;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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

/** Профиль, 2FA и сессии текущего пользователя. */
public final class UserProfileService {
    private final JpaFactory jpa;
    private final UserRepository users;
    private final SecretVault vault;
    private final TotpService totp;
    private final DataSource dataSource;

    public UserProfileService(JpaFactory jpa, UserRepository users, SecretVault vault,
                              TotpService totp, DataSource dataSource) {
        this.jpa = jpa;
        this.users = users;
        this.vault = vault;
        this.totp = totp;
        this.dataSource = dataSource;
    }

    public UserProfile profile(int userId) {
        return jpa.read(entityManager -> users.findById(entityManager, userId)
                .map(user -> new UserProfile(
                        user.getId(), user.getLogin(), display(user), user.getEmail(), user.getAbout(),
                        user.getAvatarPath(), user.getRole().getCode(), user.getRole().getNameRu(),
                        user.getRole().getNameEn(), user.getCreatedAt(), user.getLastLoginAt(),
                        user.getResearcherId(), user.isTotpEnabled()))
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

    public TotpSetup beginTotpSetup(int userId) {
        return jpa.write(entityManager -> {
            AppUser user = users.findById(entityManager, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            if (user.isTotpEnabled()) {
                throw new IllegalStateException("2FA уже включена");
            }
            String secret = totp.generateSecret();
            user.setTotpSecretEnc(vault.encrypt(secret));
            user.setTotpEnabled(false);
            users.save(entityManager, user);
            String uri = "otpauth://totp/Archaeo:" + user.getLogin()
                    + "?secret=" + secret + "&issuer=Archaeo&algorithm=SHA1&digits=6&period=30";
            return new TotpSetup(secret, uri, qrPng(uri));
        });
    }

    public void finishTotpSetup(int userId, String code) {
        jpa.write(entityManager -> {
            AppUser user = users.findById(entityManager, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            String secret = vault.decrypt(user.getTotpSecretEnc());
            if (secret == null || !totp.verify(secret, code)) {
                throw new IllegalArgumentException("Неверный код. Проверьте время на устройстве.");
            }
            user.setTotpEnabled(true);
            users.save(entityManager, user);
            return null;
        });
    }

    public void disableTotp(int userId, String code) {
        jpa.write(entityManager -> {
            AppUser user = users.findById(entityManager, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            if (!user.isTotpEnabled()) {
                return null;
            }
            String secret = vault.decrypt(user.getTotpSecretEnc());
            if (!totp.verify(secret, code)) {
                throw new IllegalArgumentException("Неверный код подтверждения");
            }
            user.setTotpEnabled(false);
            user.setTotpSecretEnc(null);
            users.save(entityManager, user);
            return null;
        });
    }

    /** Дополнительная проверка TOTP для входа в админ-панель. */
    public void verifyTotp(int userId, String code) {
        jpa.read(entityManager -> {
            AppUser user = users.findById(entityManager, userId)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            if (!user.isTotpEnabled()) {
                return null;
            }
            String secret = vault.decrypt(user.getTotpSecretEnc());
            if (!totp.verify(secret, code)) {
                throw new IllegalArgumentException("Неверный код администратора");
            }
            return null;
        });
    }

    public boolean totpEnabled(int userId) {
        return jpa.read(entityManager -> users.findById(entityManager, userId)
                .map(AppUser::isTotpEnabled).orElse(false));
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

    private static byte[] qrPng(String text) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(text, BarcodeFormat.QR_CODE, 260, 260,
                    Map.of(EncodeHintType.MARGIN, 1));
            BufferedImage image = MatrixToImageWriter.toBufferedImage(matrix);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "PNG", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось создать QR-код", e);
        }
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
                              Instant createdAt, Instant lastLoginAt, Integer researcherId,
                              boolean totpEnabled) {
    }

    public record TotpSetup(String secret, String otpauthUri, byte[] qrPng) {
    }

    public record SessionInfo(String sessionId, Instant createdAt, Instant lastSeenAt, Instant expiresAt,
                              String ip, String userAgent, Instant revokedAt, boolean current) {
        public boolean active() {
            return revokedAt == null && expiresAt != null && expiresAt.isAfter(Instant.now());
        }
    }
}
