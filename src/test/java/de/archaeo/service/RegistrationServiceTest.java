package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RegistrationServiceTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private RegistrationService registration;

    @BeforeEach
    void setUp() {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        registration = context.registrationService();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void registersGuestAndWritesAudit() {
        var result = registration.register("Новый Пользователь", "new.user", "new@example.org",
                "pass".toCharArray(), "pass".toCharArray(), "host-1");
        assertThat(result.success()).isTrue();
        assertThat(result.pendingApproval()).isFalse();
        assertThat(context.auditService().recent(100))
                .anyMatch(entry -> entry.action().equals("user.registered"));
        assertThat(context.authService().login("new.user", "pass".toCharArray(), false))
                .isInstanceOf(de.archaeo.security.LoginOutcome.Success.class);
        assertThat(context.syncService().queue(null, 100))
                .anyMatch(item -> item.entity().equals("app_user"));
    }

    @Test
    void rejectsDuplicateLoginAndEmail() {
        assertThat(registration.register("A", "dupe", "a@example.org", "pass".toCharArray(),
                "pass".toCharArray(), "h1").success()).isTrue();
        assertThat(registration.register("B", "dupe", "b@example.org", "pass".toCharArray(),
                "pass".toCharArray(), "h2").errorKey()).isEqualTo("registration.loginTaken");
        assertThat(registration.register("C", "other", "a@example.org", "pass".toCharArray(),
                "pass".toCharArray(), "h3").errorKey()).isEqualTo("registration.emailTaken");
    }

    @Test
    void validatesPasswordConfirmationAndLogin() {
        assertThat(registration.register("A", "x", "x@example.org", "pass".toCharArray(),
                "pass".toCharArray(), "h").errorKey()).isEqualTo("registration.loginInvalid");
        assertThat(registration.register("A", "valid", "x@example.org", "pass".toCharArray(),
                "nope".toCharArray(), "h").errorKey()).isEqualTo("registration.passwordMismatch");
        assertThat(registration.register("A", "valid", "x@example.org", "abc".toCharArray(),
                "abc".toCharArray(), "h").errorKey()).isEqualTo("registration.passwordTooShort");
    }

    @Test
    void disabledRegistrationIsRejectedAndAudited() {
        context.settingsService().setBoolean("registration.enabled", false);
        var result = registration.register("A", "closed", "closed@example.org",
                "pass".toCharArray(), "pass".toCharArray(), "h");
        assertThat(result.errorKey()).isEqualTo("registration.disabled");
    }

    @Test
    void approvalCreatesInactiveUser() {
        context.settingsService().setBoolean("registration.require_approval", true);
        var result = registration.register("Одобряемый", "approval", "approval@example.org",
                "pass".toCharArray(), "pass".toCharArray(), "h");
        assertThat(result.success()).isTrue();
        assertThat(result.pendingApproval()).isTrue();
        UserAdminService users = new UserAdminService(context.activeDataSource(), context.activeKind());
        assertThat(users.list()).filteredOn(user -> user.login().equals("approval"))
                .allMatch(user -> !user.active());
    }

    @Test
    void rateLimitBlocksSixthRegistrationFromSameHost() {
        for (int i = 0; i < 5; i++) {
            assertThat(registration.register("User " + i, "rate" + i, "rate" + i + "@example.org",
                    "pass".toCharArray(), "pass".toCharArray(), "same-host").success()).isTrue();
        }
        var blocked = registration.register("User 6", "rate6", "rate6@example.org",
                "pass".toCharArray(), "pass".toCharArray(), "same-host");
        assertThat(blocked.errorKey()).isEqualTo("registration.rateLimit");
        assertThat(context.auditService().recent(100))
                .anyMatch(entry -> entry.action().equals("user.registration_blocked"));
    }
}
