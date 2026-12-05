package de.archaeo.service;

import de.archaeo.db.JpaFactory;
import de.archaeo.domain.entity.AppUser;
import de.archaeo.domain.entity.Role;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.PasswordHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Идемпотентно создаёт демонстрационные учётные записи и переводит старые
 * демо-пароли на новые. Если пользователь уже сменил пароль самостоятельно,
 * хэш не трогается.
 */
public final class DemoAccountInitializer {
    private static final Logger log = LoggerFactory.getLogger(DemoAccountInitializer.class);

    private static final Map<String, String> OLD_PASSWORDS = Map.of(
            "admin", "Admin#2026",
            "manager", "Manager#2026",
            "operator", "Operator#2026",
            "guest", "Guest#2026"
    );

    private static final Map<String, String> SEED_UUIDS = Map.of(
            "admin", "e085a119-f89e-51c5-85d4-b60d208d1e1b",
            "manager", "b1ce7b7f-28a2-5c3e-8a1b-078b1dd2cc76",
            "operator", "d639b0a5-1312-53c0-b06d-2c23b91360fa",
            "guest", "65bed218-418c-50d6-9d4c-43e47e88cb79"
    );

    private final JpaFactory jpa;
    private final UserRepository users;
    private final PasswordHasher passwordHasher;

    public DemoAccountInitializer(JpaFactory jpa, UserRepository users, PasswordHasher passwordHasher) {
        this.jpa = jpa;
        this.users = users;
        this.passwordHasher = passwordHasher;
    }

    public int initializeIfNeeded() {
        AtomicInteger created = new AtomicInteger();
        jpa.write(entityManager -> {
            for (DemoAccount account : DEMO_ACCOUNTS) {
                AppUser user = users.findByLogin(entityManager, account.login()).orElse(null);
                if (user == null) {
                    Role role = users.findRoleByCode(entityManager, account.roleCode())
                            .orElseThrow(() -> new IllegalStateException(
                                    "В БД нет роли " + account.roleCode() + "; миграции не применены?"));
                    user = new AppUser();
                    user.setLogin(account.login());
                    user.setPasswordHash(passwordHasher.hash(account.password().toCharArray()));
                    user.setEmail(account.email());
                    user.setRole(role);
                    user.setActive(true);
                    user.setBlocked(false);
                    user.setFailedAttempts(0);
                    user.setMustChangePassword(false);
                    user.setResearcherId(account.researcherId());
                    user.setFullName(account.fullName());
                    user.setAbout("Демонстрационная учётная запись. Данные синтетические.");
                    user.setCreatedAt(Instant.now());
                    user.setSyncUuid(SEED_UUIDS.get(account.login()));
                    user.setRowVersion(1);
                    users.create(entityManager, user);
                    created.incrementAndGet();
                    continue;
                }

                boolean changed = false;
                String oldPassword = OLD_PASSWORDS.get(account.login());
                if (oldPassword != null && passwordHasher.verify(user.getPasswordHash(),
                        oldPassword.toCharArray())) {
                    user.setPasswordHash(passwordHasher.hash(account.password().toCharArray()));
                    changed = true;
                }
                if (user.isMustChangePassword()) {
                    user.setMustChangePassword(false);
                    changed = true;
                }
                if (user.getSyncUuid() == null) {
                    user.setSyncUuid(SEED_UUIDS.get(account.login()));
                    changed = true;
                }
                if (changed) {
                    users.save(entityManager, user);
                }
            }
            return null;
        });
        if (created.get() > 0) {
            log.info("Создано демонстрационных учётных записей: {}", created.get());
        }
        return created.get();
    }

    public record DemoAccount(
            String login,
            String password,
            String roleCode,
            String fullName,
            String email,
            Integer researcherId,
            boolean mustChangePassword
    ) {
    }

    public static final List<DemoAccount> DEMO_ACCOUNTS = List.of(
            new DemoAccount("admin", "admin", "admin",
                    "Администратор системы", "admin@example.org", null, false),
            new DemoAccount("manager", "manager", "manager",
                    "Маркус Вебер", "manager@example.org", null, false),
            new DemoAccount("operator", "operator", "operator",
                    "Анна Мюллер", "operator@example.org", null, false),
            new DemoAccount("guest", "guest", "guest",
                    "Гость", "guest@example.org", null, false)
    );
}
