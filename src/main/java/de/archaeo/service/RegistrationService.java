package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.AppUser;
import de.archaeo.domain.entity.Role;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.PasswordHasher;
import de.archaeo.db.SyncService;
import jakarta.persistence.EntityManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Самостоятельная регистрация с настройками, аудитом и ограничением частоты. */
public final class RegistrationService {
    private static final int MAX_PER_HOST = 5;
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final java.util.regex.Pattern LOGIN =
            java.util.regex.Pattern.compile("[A-Za-z0-9_.]{3,32}");
    private static final java.util.regex.Pattern EMAIL =
            java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final JpaFactory jpa;
    private final UserRepository users;
    private final PasswordHasher hasher;
    private final SettingsService settings;
    private final AuditService audit;
    private final NotificationService notifications;
    private final Clock clock;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private volatile SyncService sync;

    public RegistrationService(JpaFactory jpa, UserRepository users, PasswordHasher hasher,
                               SettingsService settings, AuditService audit,
                               NotificationService notifications) {
        this(jpa, users, hasher, settings, audit, notifications, Clock.systemUTC());
    }

    public RegistrationService(JpaFactory jpa, UserRepository users, PasswordHasher hasher,
                               SettingsService settings, AuditService audit,
                               NotificationService notifications, Clock clock) {
        this.jpa = jpa;
        this.users = users;
        this.hasher = hasher;
        this.settings = settings;
        this.audit = audit;
        this.notifications = notifications;
        this.clock = clock;
    }

    public void setSyncService(SyncService sync) {
        this.sync = sync;
    }

    public RegistrationResult register(String fullName, String login, String email,
                                       char[] password, char[] confirmation, String host) {
        if (!settings.getBoolean("registration.enabled", true)) {
            return RegistrationResult.error("registration.disabled");
        }
        String normalizedHost = host == null || host.isBlank() ? "local" : host;
        if (!allow(normalizedHost)) {
            audit.record(null, "user.registration_blocked", "app_user", null,
                    null, "{\"reason\":\"rate_limit\",\"host\":\"" + normalizedHost + "\"}");
            return RegistrationResult.error("registration.rateLimit");
        }
        String cleanLogin = login == null ? "" : login.trim().toLowerCase(Locale.ROOT);
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (fullName == null || fullName.isBlank()) {
            return RegistrationResult.error("registration.fullNameRequired");
        }
        if (!LOGIN.matcher(cleanLogin).matches()) {
            return RegistrationResult.error("registration.loginInvalid");
        }
        if (!EMAIL.matcher(cleanEmail).matches()) {
            return RegistrationResult.error("registration.emailInvalid");
        }
        char[] normalizedPassword = de.archaeo.security.PasswordPolicy.normalize(password);
        if (!de.archaeo.security.PasswordPolicy.isValid(normalizedPassword)) {
            return RegistrationResult.error("registration.passwordTooShort");
        }
        char[] normalizedConfirmation = de.archaeo.security.PasswordPolicy.normalize(confirmation);
        if (!java.util.Arrays.equals(normalizedPassword, normalizedConfirmation)) {
            return RegistrationResult.error("registration.passwordMismatch");
        }
        RegistrationResult result = jpa.write(entityManager -> {
            if (users.existsByLogin(entityManager, cleanLogin)) {
                return RegistrationResult.error("registration.loginTaken");
            }
            Long emailCount = entityManager.createQuery(
                            "select count(u) from AppUser u where lower(u.email) = :email", Long.class)
                    .setParameter("email", cleanEmail).getSingleResult();
            if (emailCount != null && emailCount > 0) {
                return RegistrationResult.error("registration.emailTaken");
            }
            String roleCode = settings.get("registration.default_role", "guest");
            boolean approval = settings.getBoolean("registration.require_approval", false);
            Role role = users.findRoleByCode(entityManager, roleCode)
                    .orElseGet(() -> users.findRoleByCode(entityManager, "guest")
                            .orElseThrow(() -> new IllegalStateException("Роль guest отсутствует")));
            AppUser user = new AppUser();
            user.setLogin(cleanLogin);
            user.setFullName(fullName.trim());
            user.setEmail(cleanEmail);
            user.setPasswordHash(hasher.hash(de.archaeo.security.PasswordPolicy.normalize(password)));
            user.setRole(role);
            user.setActive(!approval);
            user.setBlocked(false);
            user.setFailedAttempts(0);
            user.setMustChangePassword(false);
            user.setCreatedAt(clock.instant());
            user.setSyncUuid(UUID.randomUUID().toString());
            user.setRowVersion(1);
            users.create(entityManager, user);
            entityManager.flush();
            return RegistrationResult.success(user.getId(), approval);
        });
        if (result.success()) {
            audit.record(result.userId(), "user.registered", "app_user",
                    String.valueOf(result.userId()), null,
                    "{\"login\":\"" + cleanLogin + "\",\"approval\":" + result.pendingApproval() + "}");
            notifyAdmins(cleanLogin, fullName.trim());
            if (sync != null) {
                AppUser user = jpa.read(em -> em.createQuery(
                                "select u from AppUser u join fetch u.role where u.login = :login", AppUser.class)
                        .setParameter("login", cleanLogin).getResultStream().findFirst().orElse(null));
                if (user != null) {
                    java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
                    payload.put("login", user.getLogin());
                    payload.put("password_hash", user.getPasswordHash());
                    payload.put("email", user.getEmail());
                    payload.put("full_name", user.getFullName());
                    payload.put("role_code", user.getRole().getCode());
                    payload.put("is_active", user.isActive());
                    payload.put("is_blocked", user.isBlocked());
                    payload.put("sync_uuid", user.getSyncUuid());
                    sync.record("app_user", user.getId(), "create", payload, 0);
                }
            }
        }
        return result;
    }

    private boolean allow(String host) {
        Deque<Instant> times = attempts.computeIfAbsent(host, ignored -> new ArrayDeque<>());
        synchronized (times) {
            Instant cutoff = clock.instant().minus(WINDOW);
            while (!times.isEmpty() && times.peekFirst().isBefore(cutoff)) {
                times.pollFirst();
            }
            if (times.size() >= MAX_PER_HOST) {
                return false;
            }
            times.addLast(clock.instant());
            return true;
        }
    }

    private void notifyAdmins(String login, String name) {
        try {
            // user_id = NULL — уведомление видят все администраторы в общем журнале.
            notifications.create(null, "info", "Новая регистрация",
                    "Пользователь " + name + " (" + login + ") зарегистрирован.",
                    "app_user", login);
        } catch (RuntimeException ignored) {
            // Уведомление не должно отменять регистрацию.
        }
    }

    public record RegistrationResult(boolean success, int userId, boolean pendingApproval, String errorKey) {
        static RegistrationResult success(int id, boolean pending) {
            return new RegistrationResult(true, id, pending, null);
        }

        static RegistrationResult error(String key) {
            return new RegistrationResult(false, 0, false, key);
        }
    }
}
