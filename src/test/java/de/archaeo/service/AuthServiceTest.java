package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.entity.AppUser;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import de.archaeo.security.PasswordChangeResult;
import de.archaeo.security.PermissionGuard;
import de.archaeo.security.TotpService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthServiceTest {
    @TempDir
    Path tempDir;

    private AppContext context(String name) {
        AppConfig config = AppConfig.load(
                tempDir.resolve("missing.properties"),
                Map.of(
                        "ARCHAEO_DB_MODE", "standalone",
                        "ARCHAEO_SQLITE_FILE", tempDir.resolve(name + ".db").toString(),
                        "ARCHAEO_SQLITE_POOL_MAX", "4",
                        "ARCHAEO_DATA_DIR", tempDir.resolve("data-" + name).toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs-" + name).toString()
                ),
                System.getProperties()
        );
        AppContext context = AppContext.create(config);
        context.initializeDatabase();
        return context;
    }

    @Test
    void demoAccountsLoginWithExpectedPermissions() throws Exception {
        try (AppContext context = context("accounts")) {
            AuthService auth = context.authService();

            LoginOutcome adminOutcome = auth.login("admin", "admin".toCharArray(), false);
            assertThat(adminOutcome).isInstanceOf(LoginOutcome.Success.class);
            AuthSession admin = ((LoginOutcome.Success) adminOutcome).session();
            assertThat(admin.permissions()).hasSize(42);
            assertThat(admin.can("admin.panel")).isTrue();
            assertThat(admin.can("users.manage")).isTrue();
            assertThat(admin.mustChangePassword()).isFalse();
            assertThat(admin.roleCode()).isEqualTo("admin");
            assertThat(new PermissionGuard(admin).can("cache.manage")).isTrue();

            LoginOutcome managerOutcome = auth.login("manager", "manager".toCharArray(), false);
            AuthSession manager = ((LoginOutcome.Success) managerOutcome).session();
            assertThat(manager.permissions()).hasSize(38);
            assertThat(manager.can("import")).isTrue();
            assertThat(manager.can("export")).isTrue();
            assertThat(manager.can("api.sync")).isTrue();
            assertThat(manager.can("admin.panel")).isFalse();

            LoginOutcome operatorOutcome = auth.login("operator", "operator".toCharArray(), false);
            AuthSession operator = ((LoginOutcome.Success) operatorOutcome).session();
            assertThat(operator.permissions()).hasSize(22);
            assertThat(operator.can("entity.monument.create")).isTrue();
            assertThat(operator.can("entity.monument.update")).isTrue();
            assertThat(operator.can("entity.monument.delete")).isFalse();
            assertThat(operator.can("import")).isFalse();

            LoginOutcome guestOutcome = auth.login("guest", "guest".toCharArray(), false);
            AuthSession guest = ((LoginOutcome.Success) guestOutcome).session();
            assertThat(guest.permissions()).hasSize(7);
            assertThat(guest.can("entity.monument.read")).isTrue();
            assertThat(guest.can("entity.monument.create")).isFalse();
            assertThatThrownBy(() -> new PermissionGuard(guest).require("admin.panel"))
                    .isInstanceOf(de.archaeo.security.AccessDeniedException.class);

            assertThat(count(context, "user_session")).isEqualTo(4);
            assertThat(auth.auditCount("login.success")).isEqualTo(4);
        }
    }

    @Test
    void wrongPasswordLocksAccountForFiveMinutes() throws Exception {
        try (AppContext context = context("lock")) {
            AuthService auth = context.authService();
            for (int attempt = 1; attempt <= 4; attempt++) {
                LoginOutcome outcome = auth.login("manager", "wrong-password".toCharArray(), false);
                assertThat(outcome).isInstanceOf(LoginOutcome.Failure.class);
                LoginOutcome.Failure failure = (LoginOutcome.Failure) outcome;
                assertThat(failure.reason()).isEqualTo(LoginOutcome.Reason.INVALID_CREDENTIALS);
                assertThat(failure.remainingAttempts()).isEqualTo(5 - attempt);
            }
            LoginOutcome fifth = auth.login("manager", "wrong-password".toCharArray(), false);
            assertThat(((LoginOutcome.Failure) fifth).reason()).isEqualTo(LoginOutcome.Reason.LOCKED);

            LoginOutcome whileLocked = auth.login("manager", "manager".toCharArray(), false);
            assertThat(((LoginOutcome.Failure) whileLocked).reason()).isEqualTo(LoginOutcome.Reason.LOCKED);
            assertThat(((LoginOutcome.Failure) whileLocked).lockedSeconds()).isGreaterThan(0);

            assertThat(auth.auditCount("login.failed")).isEqualTo(4);
            assertThat(auth.auditCount("login.blocked")).isEqualTo(2);
            try (Connection connection = context.activeDataSource().getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT failed_attempts, locked_until FROM app_user WHERE login = 'manager'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(5);
                assertThat(rs.getTimestamp(2)).isNotNull();
            }
        }
    }

    @Test
    void loginTrimsPasswordWhitespace() {
        try (AppContext context = context("trim-password")) {
            AuthService auth = context.authService();
            assertThat(auth.login("admin", "  admin  ".toCharArray(), false))
                    .isInstanceOf(LoginOutcome.Success.class);
        }
    }

    @Test
    void passwordChangeEnforcesPolicyAndNewPasswordWorks() {
        try (AppContext context = context("password")) {
            AuthService auth = context.authService();
            LoginOutcome initial = auth.login("admin", "admin".toCharArray(), false);
            AuthSession session = ((LoginOutcome.Success) initial).session();

            PasswordChangeResult wrong = auth.changePassword(session.userId(),
                    "Wrong#2026".toCharArray(), "Changed#2026".toCharArray());
            assertThat(wrong).isEqualTo(PasswordChangeResult.CURRENT_PASSWORD_WRONG);

            PasswordChangeResult weak = auth.changePassword(session.userId(),
                    "admin".toCharArray(), "abc".toCharArray());
            assertThat(weak).isEqualTo(PasswordChangeResult.WEAK_PASSWORD);

            PasswordChangeResult success = auth.changePassword(session.userId(),
                    "admin".toCharArray(), "Changed#2026".toCharArray());
            assertThat(success).isEqualTo(PasswordChangeResult.SUCCESS);
            assertThat(auth.currentSession()).isNotNull();
            assertThat(auth.currentSession().mustChangePassword()).isFalse();

            assertThat(auth.login("admin", "admin".toCharArray(), false))
                    .isInstanceOf(LoginOutcome.Failure.class);
            LoginOutcome changed = auth.login("admin", "Changed#2026".toCharArray(), false);
            assertThat(changed).isInstanceOf(LoginOutcome.Success.class);
            assertThat(((LoginOutcome.Success) changed).session().mustChangePassword()).isFalse();
            assertThat(auth.auditCount("password.changed")).isEqualTo(1);
            assertThat(auth.auditCount("password.change_failed")).isEqualTo(2);
        }
    }

    @Test
    void totpIsRequiredAndVerified() {
        try (AppContext context = context("totp")) {
            String secret = new TotpService().generateSecret();
            UserRepository users = new UserRepository();
            context.jpa().write(entityManager -> {
                AppUser user = users.findByLogin(entityManager, "manager").orElseThrow();
                user.setTotpSecretEnc(context.secretVault().encrypt(secret));
                user.setTotpEnabled(true);
                users.save(entityManager, user);
                return null;
            });

            AuthService auth = context.authService();
            LoginOutcome first = auth.login("manager", "manager".toCharArray(), false);
            assertThat(first).isInstanceOf(LoginOutcome.TotpRequired.class);
            LoginOutcome.TotpRequired required = (LoginOutcome.TotpRequired) first;

            String valid = new TotpService().codeFor(secret, Instant.now());
            String invalid = valid.equals("000000") ? "000001" : "000000";
            LoginOutcome bad = auth.completeTotp(required.userId(), invalid, false);
            assertThat(bad).isInstanceOf(LoginOutcome.Failure.class);
            assertThat(((LoginOutcome.Failure) bad).reason()).isEqualTo(LoginOutcome.Reason.TOTP_INVALID);

            LoginOutcome good = auth.completeTotp(required.userId(), valid, false);
            assertThat(good).isInstanceOf(LoginOutcome.Success.class);
            assertThat(((LoginOutcome.Success) good).session().login()).isEqualTo("manager");
            assertThat(auth.auditCount("login.totp_failed")).isEqualTo(1);
        }
    }

    private static long count(AppContext context, String table) throws Exception {
        try (Connection connection = context.activeDataSource().getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
