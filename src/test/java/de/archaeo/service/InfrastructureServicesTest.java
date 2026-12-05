package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InfrastructureServicesTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private AuthSession session;

    @BeforeEach
    void setUp() {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        LoginOutcome outcome = context.authService().login("manager", "Manager#2026".toCharArray(), false);
        session = ((LoginOutcome.Success) outcome).session();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void cacheServesFreshAndStaleEntriesAndInvalidates() throws Exception {
        ApiCacheService cache = context.apiCacheService();
        cache.put("wikidata", "q1", "{\"value\":1}", 200, 60, "etag");
        ApiCacheService.CacheLookup fresh = cache.lookup("wikidata", "q1");
        assertThat(fresh).isNotNull();
        assertThat(fresh.expired()).isFalse();
        assertThat(fresh.payload()).contains("value");
        assertThat(cache.stats().total()).isEqualTo(1);
        assertThat(cache.invalidate("wikidata", null)).isEqualTo(1);
        assertThat(cache.lookup("wikidata", "q1")).isNull();
    }

    @Test
    void savedFiltersAndNotificationsAreScopedToUser() {
        SavedFilterService filters = context.savedFilterService();
        long id = filters.save(session.userId(), "monument", "Мои памятники",
                Map.of("district", "Тюрингия", "__search", "учебный"), true);
        List<SavedFilterService.SavedFilter> saved = filters.list(session.userId(), "monument");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).values()).containsEntry("district", "Тюрингия");
        filters.delete(session.userId(), id);
        assertThat(filters.list(session.userId(), "monument")).isEmpty();

        NotificationService notifications = context.notificationService();
        notifications.create(session.userId(), "success", "Импорт", "Готово", "import_job", "1");
        assertThat(notifications.unreadCount(session.userId())).isEqualTo(1);
        assertThat(notifications.list(session.userId(), true, 10)).hasSize(1);
        notifications.markAllRead(session.userId());
        assertThat(notifications.unreadCount(session.userId())).isZero();
    }

    @Test
    void reportAggregatesSeedData() {
        ReportService reports = new ReportService(context.activeDataSource());
        assertThat(reports.dashboardCounts()).containsEntry("monument", 5L)
                .containsEntry("artifact", 5L);
        assertThat(reports.report(ReportService.ReportKind.MONUMENTS_EPOCH).points())
                .isNotEmpty();
        assertThat(reports.recentActivity(20)).isNotEmpty();
    }

    @Test
    void backupIsCreatedAndVerified() {
        BackupService backup = new BackupService(context.config(), context.dataSources(),
                context.activeKind());
        Path file = backup.create();
        assertThat(file).exists();
        BackupService.Verification verification = backup.verify(file);
        assertThat(verification.valid()).isTrue();
        assertThat(backup.list()).isNotEmpty();
        backup.delete(file);
    }

    @Test
    void adminCanCreateResetAndBlockUser() {
        UserAdminService admin = new UserAdminService(context.activeDataSource(), context.activeKind());
        int id = admin.create("test-editor", "Тестовый редактор", "test-editor@example.org",
                "operator", admin.generatePassword());
        assertThat(admin.list()).anyMatch(user -> user.login().equals("test-editor"));
        assertThat(admin.resetPassword(id)).isNotBlank();
        admin.setBlocked(id, true);
        assertThat(admin.list()).filteredOn(user -> user.id() == id)
                .allMatch(UserAdminService.UserRow::blocked);
        admin.revokeSessions(id);
    }

    @Test
    void queueIsWrittenForOfflineChanges() {
        de.archaeo.db.SyncService sync = context.syncService(session);
        sync.record("monument", 1L, "update", Map.of("name", "test", "sync_uuid",
                "11111111-1111-4111-8111-111111111111"), 1);
        assertThat(sync.pendingCount()).isEqualTo(1);
        assertThat(sync.queue("pending", 10)).hasSize(1);
        assertThat(sync.push().error()).isEqualTo("PostgreSQL недоступен");
        sync.retryFailed();
    }
}
