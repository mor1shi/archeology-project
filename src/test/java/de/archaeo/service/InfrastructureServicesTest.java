package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.integration.IntegrationService;
import de.archaeo.integration.WikidataClient;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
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
        LoginOutcome outcome = context.authService().login("manager", "manager".toCharArray(), false);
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
    void notificationsAreScopedToUser() {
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
                "operator", "test-pass");
        assertThat(admin.list()).anyMatch(user -> user.login().equals("test-editor"));
        admin.resetPassword(id, "test-pass-2");
        admin.setBlocked(id, true);
        assertThat(admin.list()).filteredOn(user -> user.id() == id)
                .allMatch(UserAdminService.UserRow::blocked);
        admin.revokeSessions(id);
    }

    @Test
    void filtersHandleCyrillicAndApiEpochIsApplied() {
        CrudService crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        assertThat(crud.list(EntityType.MONUMENT, new CrudQuery("", Map.of(
                "site_type", "Мегалитическая гробница"), false, 0, 20, "name", true)).total())
                .isEqualTo(4);
        assertThat(crud.list(EntityType.MONUMENT, new CrudQuery("", Map.of(
                "district", "Нижняя Саксония"), false, 0, 20, "name", true)).total())
                .isEqualTo(2);

        IntegrationService integration = new IntegrationService(crud, context.wikidataClient(),
                context.osmClient(), context.demoMuseumProvider(), context.europeanaProvider());
        integration.applyWikidata(1L, new WikidataClient.ExternalEntity("Q240198",
                "Sieben Steinhäuser", "desc", 52.8, 9.79, null, false, Instant.now()), 3);
        assertThat(crud.get(EntityType.MONUMENT, 1L).get("epoch_id")).isEqualTo(3);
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
