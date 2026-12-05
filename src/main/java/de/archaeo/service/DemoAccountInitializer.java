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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Идемпотентно создаёт демонстрационные учётные записи.
 *
 * <p>Пароли не хранятся в SQL-миграциях: хэш Argon2id вычисляется при первом
 * запуске той же реализацией, которая затем проверяет вход.</p>
 */
public final class DemoAccountInitializer {
    private static final Logger log = LoggerFactory.getLogger(DemoAccountInitializer.class);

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
                if (users.existsByLogin(entityManager, account.login())) {
                    continue;
                }
                Role role = users.findRoleByCode(entityManager, account.roleCode())
                        .orElseThrow(() -> new IllegalStateException(
                                "В БД нет роли " + account.roleCode() + "; миграции не применены?"));
                AppUser user = new AppUser();
                user.setLogin(account.login());
                user.setPasswordHash(passwordHasher.hash(account.password().toCharArray()));
                user.setEmail(account.email());
                user.setRole(role);
                user.setActive(true);
                user.setBlocked(false);
                user.setFailedAttempts(0);
                user.setMustChangePassword(account.mustChangePassword());
                user.setResearcherId(account.researcherId());
                user.setFullName(account.fullName());
                user.setAbout("Демонстрационная учётная запись. Данные синтетические.");
                user.setCreatedAt(Instant.now());
                users.create(entityManager, user);
                created.incrementAndGet();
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
            new DemoAccount("admin", "Admin#2026", "admin",
                    "Администратор системы", "admin@example.org", null, true),
            new DemoAccount("manager", "Manager#2026", "manager",
                    "Маркус Вебер", "manager@example.org", 2, false),
            new DemoAccount("operator", "Operator#2026", "operator",
                    "Анна Мюллер", "operator@example.org", 1, false),
            new DemoAccount("guest", "Guest#2026", "guest",
                    "Гость", "guest@example.org", null, false)
    );
}
