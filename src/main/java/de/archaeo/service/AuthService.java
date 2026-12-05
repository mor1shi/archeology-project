package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.Permission;
import de.archaeo.domain.entity.UserSession;
import de.archaeo.repository.AuditRepository;
import de.archaeo.repository.SessionRepository;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.AuthSession;
import de.archaeo.security.ClientInfo;
import de.archaeo.security.LoginOutcome;
import de.archaeo.security.PasswordChangeResult;
import de.archaeo.security.PasswordHasher;
import de.archaeo.security.PasswordPolicy;
import de.archaeo.security.SecretVault;
import de.archaeo.security.TotpService;
import de.archaeo.domain.entity.AppUser;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Аутентификация, блокировка после неудачных попыток, 2FA, смена пароля и
 * журналирование входов. Пароли никогда не попадают в аудит или логи.
 */
public final class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(5);
    public static final Duration SESSION_DURATION = Duration.ofHours(12);
    public static final Duration REMEMBER_DURATION = Duration.ofDays(30);

    private final JpaFactory jpa;
    private final UserRepository users;
    private final SessionRepository sessions;
    private final AuditRepository audit;
    private final PasswordHasher passwordHasher;
    private final TotpService totpService;
    private final SecretVault secretVault;
    private final Clock clock;
    private final AtomicReference<AuthSession> currentSession = new AtomicReference<>();

    public AuthService(JpaFactory jpa, UserRepository users, SessionRepository sessions,
                       AuditRepository audit, PasswordHasher passwordHasher,
                       TotpService totpService, SecretVault secretVault) {
        this(jpa, users, sessions, audit, passwordHasher, totpService, secretVault, Clock.systemUTC());
    }

    public AuthService(JpaFactory jpa, UserRepository users, SessionRepository sessions,
                       AuditRepository audit, PasswordHasher passwordHasher,
                       TotpService totpService, SecretVault secretVault, Clock clock) {
        this.jpa = jpa;
        this.users = users;
        this.sessions = sessions;
        this.audit = audit;
        this.passwordHasher = passwordHasher;
        this.totpService = totpService;
        this.secretVault = secretVault;
        this.clock = clock;
    }

    public LoginOutcome login(String login, char[] password, boolean rememberMe) {
        char[] secret = password == null ? new char[0] : password;
        try {
            return jpa.write(entityManager -> loginInTransaction(
                    entityManager,
                    login == null ? "" : login.trim().toLowerCase(Locale.ROOT),
                    secret,
                    rememberMe
            ));
        } catch (RuntimeException e) {
            log.error("Ошибка входа в систему", e);
            return LoginOutcome.Failure.internal();
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    private LoginOutcome loginInTransaction(EntityManager entityManager, String login,
                                            char[] password, boolean rememberMe) {
        Instant now = clock.instant();
        var found = users.findByLogin(entityManager, login);
        if (found.isEmpty()) {
            audit.record(entityManager, null, "login.failed", "app_user", null,
                    null, jsonLogin(login, 0), ClientInfo.ip(), ClientInfo.host());
            return LoginOutcome.Failure.invalid(MAX_FAILED_ATTEMPTS);
        }
        AppUser user = found.get();

        if (!user.isActive() || user.isBlocked()) {
            audit.record(entityManager, user.getId(), "login.disabled", "app_user",
                    String.valueOf(user.getId()), null, jsonLogin(login, user.getFailedAttempts()),
                    ClientInfo.ip(), ClientInfo.host());
            return LoginOutcome.Failure.disabled();
        }

        if (user.getLockedUntil() != null) {
            if (user.getLockedUntil().isAfter(now)) {
                long seconds = Math.max(1, Duration.between(now, user.getLockedUntil()).toSeconds());
                audit.record(entityManager, user.getId(), "login.blocked", "app_user",
                        String.valueOf(user.getId()), null, jsonLogin(login, user.getFailedAttempts()),
                        ClientInfo.ip(), ClientInfo.host());
                return LoginOutcome.Failure.locked(seconds);
            }
            user.setLockedUntil(null);
            user.setFailedAttempts(0);
        }

        if (!passwordHasher.verify(user.getPasswordHash(), de.archaeo.security.PasswordPolicy.normalize(password))) {
            int attempts = user.getFailedAttempts() + 1;
            user.setFailedAttempts(attempts);
            boolean locked = attempts >= MAX_FAILED_ATTEMPTS;
            if (locked) {
                user.setLockedUntil(now.plus(LOCK_DURATION));
            }
            users.save(entityManager, user);
            audit.record(entityManager, user.getId(), locked ? "login.blocked" : "login.failed",
                    "app_user", String.valueOf(user.getId()), null, jsonLogin(login, attempts),
                    ClientInfo.ip(), ClientInfo.host());
            if (locked) {
                return LoginOutcome.Failure.locked(LOCK_DURATION.toSeconds());
            }
            return LoginOutcome.Failure.invalid(MAX_FAILED_ATTEMPTS - attempts);
        }

        if (user.isTotpEnabled()) {
            audit.record(entityManager, user.getId(), "login.totp_required", "app_user",
                    String.valueOf(user.getId()), null, jsonLogin(login, user.getFailedAttempts()),
                    ClientInfo.ip(), ClientInfo.host());
            return new LoginOutcome.TotpRequired(user.getId(), user.getLogin(), displayName(user));
        }

        return completeLogin(entityManager, user, rememberMe, now);
    }

    public LoginOutcome completeTotp(int userId, String code, boolean rememberMe) {
        try {
            return jpa.write(entityManager -> {
                AppUser user = users.findById(entityManager, userId).orElse(null);
                if (user == null || !user.isActive() || user.isBlocked()) {
                    return LoginOutcome.Failure.disabled();
                }
                Instant now = clock.instant();
                if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
                    return LoginOutcome.Failure.locked(
                            Math.max(1, Duration.between(now, user.getLockedUntil()).toSeconds()));
                }
                String secret;
                try {
                    secret = secretVault.decrypt(user.getTotpSecretEnc());
                } catch (RuntimeException e) {
                    audit.record(entityManager, user.getId(), "login.totp_error", "app_user",
                            String.valueOf(user.getId()), null, jsonLogin(user.getLogin(), 0),
                            ClientInfo.ip(), ClientInfo.host());
                    return LoginOutcome.Failure.totpInvalid(0);
                }
                if (!totpService.verify(secret, code)) {
                    int attempts = user.getFailedAttempts() + 1;
                    user.setFailedAttempts(attempts);
                    boolean locked = attempts >= MAX_FAILED_ATTEMPTS;
                    if (locked) {
                        user.setLockedUntil(now.plus(LOCK_DURATION));
                    }
                    users.save(entityManager, user);
                    audit.record(entityManager, user.getId(), "login.totp_failed", "app_user",
                            String.valueOf(user.getId()), null, jsonLogin(user.getLogin(), attempts),
                            ClientInfo.ip(), ClientInfo.host());
                    if (locked) {
                        return LoginOutcome.Failure.locked(LOCK_DURATION.toSeconds());
                    }
                    return LoginOutcome.Failure.totpInvalid(MAX_FAILED_ATTEMPTS - attempts);
                }
                return completeLogin(entityManager, user, rememberMe, now);
            });
        } catch (RuntimeException e) {
            log.error("Ошибка проверки TOTP", e);
            return LoginOutcome.Failure.internal();
        }
    }

    private LoginOutcome completeLogin(EntityManager entityManager, AppUser user,
                                       boolean rememberMe, Instant now) {
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        users.save(entityManager, user);

        Instant expiresAt = now.plus(rememberMe ? REMEMBER_DURATION : SESSION_DURATION);
        String sessionId = UUID.randomUUID().toString();
        UserSession session = new UserSession();
        session.setSessionId(sessionId);
        session.setUserId(user.getId());
        session.setCreatedAt(now);
        session.setLastSeenAt(now);
        session.setExpiresAt(expiresAt);
        session.setIp(ClientInfo.ip());
        session.setUserAgent("Archaeo Desktop");
        sessions.create(entityManager, session);

        AuthSession authSession = toSession(user, sessionId, now, expiresAt);
        currentSession.set(authSession);
        audit.record(entityManager, user.getId(), "login.success", "app_user",
                String.valueOf(user.getId()), null,
                "{\"login\":\"" + user.getLogin() + "\",\"session\":\"" + sessionId + "\"}",
                ClientInfo.ip(), ClientInfo.host());
        log.info("Вход выполнен: {} (роль {}, сессия {})",
                user.getLogin(), user.getRole().getCode(), sessionId);
        return new LoginOutcome.Success(authSession);
    }

    public PasswordChangeResult changePassword(int userId, char[] currentPassword, char[] newPassword) {
        char[] current = currentPassword == null ? new char[0] : currentPassword;
        char[] replacement = newPassword == null ? new char[0] : newPassword;
        try {
            return jpa.write(entityManager -> {
                AppUser user = users.findById(entityManager, userId).orElse(null);
                if (user == null) {
                    return PasswordChangeResult.USER_NOT_FOUND;
                }
                if (!passwordHasher.verify(user.getPasswordHash(), de.archaeo.security.PasswordPolicy.normalize(current))) {
                    audit.record(entityManager, userId, "password.change_failed", "app_user",
                            String.valueOf(userId), null, "{\"reason\":\"current_password\"}",
                            ClientInfo.ip(), ClientInfo.host());
                    return PasswordChangeResult.CURRENT_PASSWORD_WRONG;
                }
                if (!PasswordPolicy.isValid(replacement)) {
                    audit.record(entityManager, userId, "password.change_failed", "app_user",
                            String.valueOf(userId), null, "{\"reason\":\"weak_password\"}",
                            ClientInfo.ip(), ClientInfo.host());
                    return PasswordChangeResult.WEAK_PASSWORD;
                }
                user.setPasswordHash(passwordHasher.hash(de.archaeo.security.PasswordPolicy.normalize(replacement)));
                user.setMustChangePassword(false);
                users.save(entityManager, user);
                currentSession.updateAndGet(existing -> existing == null || existing.userId() != userId
                        ? existing
                        : new AuthSession(existing.userId(), existing.login(), existing.fullName(),
                        existing.email(), existing.roleCode(), existing.roleNameRu(), existing.roleNameEn(),
                        existing.researcherId(), existing.avatarPath(), existing.registeredAt(),
                        existing.lastLoginAt(), existing.sessionId(),
                        existing.startedAt(), existing.expiresAt(), false, existing.permissions()));
                audit.record(entityManager, userId, "password.changed", "app_user",
                        String.valueOf(userId), null, null, ClientInfo.ip(), ClientInfo.host());
                log.info("Пароль изменён пользователем {}", user.getLogin());
                return PasswordChangeResult.SUCCESS;
            });
        } finally {
            Arrays.fill(current, '\0');
            Arrays.fill(replacement, '\0');
        }
    }

    public void logout(String sessionId, int userId) {
        if (sessionId == null) {
            return;
        }
        try {
            jpa.write(entityManager -> {
                sessions.revoke(entityManager, sessionId, clock.instant());
                audit.record(entityManager, userId, "logout", "app_user",
                        String.valueOf(userId), null, "{\"session\":\"" + sessionId + "\"}",
                        ClientInfo.ip(), ClientInfo.host());
                return null;
            });
        } catch (RuntimeException e) {
            log.warn("Не удалось записать выход в аудит: {}", e.getMessage());
        } finally {
            currentSession.set(null);
        }
    }

    public long activeSessionCount(int userId) {
        return jpa.read(entityManager -> sessions.countActive(entityManager, userId, clock.instant()));
    }

    public long auditCount() {
        return jpa.read(audit::count);
    }

    public long auditCount(String action) {
        return jpa.read(entityManager -> audit.countByAction(entityManager, action));
    }

    public AuthSession currentSession() {
        return currentSession.get();
    }

    /**
     * Перечитывает профиль текущего пользователя после изменения имени,
     * аватара или 2FA. Пароль и список прав при этом не кешируются надолго.
     */
    public AuthSession refreshCurrentSession() {
        AuthSession existing = currentSession.get();
        if (existing == null) {
            return null;
        }
        AuthSession refreshed = jpa.read(entityManager -> users.findById(entityManager, existing.userId())
                .map(user -> toSession(user, existing.sessionId(), existing.startedAt(), existing.expiresAt()))
                .orElse(null));
        if (refreshed != null) {
            currentSession.set(refreshed);
        }
        return refreshed;
    }

    public void clearCurrentSession() {
        currentSession.set(null);
    }

    private static AuthSession toSession(AppUser user, String sessionId, Instant startedAt, Instant expiresAt) {
        return new AuthSession(
                user.getId(),
                user.getLogin(),
                displayName(user),
                user.getEmail(),
                user.getRole().getCode(),
                user.getRole().getNameRu(),
                user.getRole().getNameEn(),
                user.getResearcherId(),
                user.getAvatarPath(),
                user.getCreatedAt(),
                user.getLastLoginAt(),
                sessionId,
                startedAt,
                expiresAt,
                false, // must_change_password оставлен в схеме только для отката V10
                user.getRole().getPermissions().stream()
                        .map(Permission::getCode)
                        .collect(Collectors.toUnmodifiableSet())
        );
    }

    private static String displayName(AppUser user) {
        return user.getFullName() == null || user.getFullName().isBlank()
                ? user.getLogin()
                : user.getFullName();
    }

    private static String jsonLogin(String login, int attempts) {
        return "{\"login\":\"" + login.replace("\"", "\\\"") + "\",\"attempts\":" + attempts + "}";
    }
}
