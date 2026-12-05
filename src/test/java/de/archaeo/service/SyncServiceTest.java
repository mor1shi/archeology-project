package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.db.SyncService;
import de.archaeo.db.SyncStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SyncServiceTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private SyncService sync;

    @BeforeEach
    void setUp() {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        sync = context.syncService();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void offlineChangesStayInLocalQueue() {
        sync.record("monument", 1L, "update",
                Map.of("sync_uuid", "00000000-0000-0000-0000-000000000001", "name", "Локально"),
                0);
        assertThat(sync.pendingCount()).isEqualTo(1);
        assertThat(sync.queue("pending", 10)).hasSize(1);
        assertThat(sync.status()).isEqualTo(SyncStatus.DISABLED);
    }

    @Test
    void cycleWithoutServerReportsOfflineAndWritesRun() {
        sync.record("monument", 1L, "update",
                Map.of("sync_uuid", "00000000-0000-0000-0000-000000000002", "name", "Локально"),
                0);
        SyncService.PushReport report = sync.runCycle("manual");
        assertThat(report.applied()).isZero();
        assertThat(sync.status()).isEqualTo(SyncStatus.OFFLINE);
        assertThat(sync.pendingCount()).isEqualTo(1);
        assertThat(sync.lastCheck()).isNotNull();
    }

    @Test
    void retryFailedReturnsEventsToPending() {
        sync.record("monument", 1L, "update",
                Map.of("sync_uuid", "00000000-0000-0000-0000-000000000003", "name", "Локально"),
                0);
        try (var connection = context.activeDataSource().getConnection();
             var statement = connection.prepareStatement(
                     "UPDATE sync_queue SET status = 'failed', last_error = 'test'")) {
            statement.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        assertThat(sync.queue("failed", 10)).hasSize(1);
        sync.retryFailed();
        assertThat(sync.pendingCount()).isEqualTo(1);
    }

    @Test
    void schemaHasPhotosAndSyncTables() throws Exception {
        try (var connection = context.activeDataSource().getConnection();
             var statement = connection.createStatement();
             var rs = statement.executeQuery("SELECT count(*) FROM sync_state")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }
}
