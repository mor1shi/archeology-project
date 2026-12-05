package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CrudServiceTest {
    @TempDir
    Path tempDir;

    private AppContext context;
    private CrudService crud;
    private AuthSession session;

    @BeforeEach
    void setUp() {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        LoginOutcome outcome = context.authService().login("manager", "Manager#2026".toCharArray(), false);
        assertThat(outcome).isInstanceOf(LoginOutcome.Success.class);
        session = ((LoginOutcome.Success) outcome).session();
        crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void createsUpdatesSearchesTrashesAndRestores() {
        Map<String, Object> epoch = new LinkedHashMap<>();
        epoch.put("name", "Тестовая эпоха");
        epoch.put("year_start", 1000);
        epoch.put("year_end", 1100);
        int epochId = ((Number) crud.create(EntityType.EPOCH, epoch)).intValue();

        Map<String, Object> monument = new LinkedHashMap<>();
        monument.put("name", "Тестовый памятник");
        monument.put("site_type", "Городище");
        monument.put("epoch_id", epochId);
        monument.put("district", "Тестовый регион");
        monument.put("latitude", 51.25);
        monument.put("longitude", 10.5);
        long id = ((Number) crud.create(EntityType.MONUMENT, monument)).longValue();

        CrudRow row = crud.get(EntityType.MONUMENT, id);
        assertThat(row).isNotNull();
        assertThat(row.labels().get("epoch_id")).isEqualTo("Тестовая эпоха");
        assertThat(row.get("sync_uuid")).isNotNull();

        CrudQuery search = new CrudQuery("тестовый", Map.of(), false, 0, 20, "name", true);
        assertThat(crud.list(EntityType.MONUMENT, search).total()).isEqualTo(1);

        Map<String, Object> changed = new LinkedHashMap<>(monument);
        changed.put("name", "Тестовый памятник 2");
        crud.update(EntityType.MONUMENT, id, changed);
        assertThat(crud.get(EntityType.MONUMENT, id).get("name")).isEqualTo("Тестовый памятник 2");

        crud.softDelete(EntityType.MONUMENT, id);
        assertThat(crud.list(EntityType.MONUMENT, search).total()).isZero();
        assertThat(crud.list(EntityType.MONUMENT,
                new CrudQuery("", Map.of(), true, 0, 20, "name", true)).total()).isEqualTo(1);

        crud.restore(EntityType.MONUMENT, id);
        assertThat(crud.get(EntityType.MONUMENT, id)).isNotNull();
        assertThat(context.auditService().forEntity("monument", String.valueOf(id), 50))
                .extracting(AuditService.AuditEntry::action)
                .contains("create", "update", "delete", "restore");
        assertThat(context.syncService(session).queue(null, 100))
                .isNotEmpty()
                .allMatch(item -> item.entity().equals("monument") || item.entity().equals("epoch"));
    }

    @Test
    void guestCanReadButCannotWrite() {
        AppContext guestContext = AppContext.create(AppConfig.load(tempDir.resolve("guest.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.resolve("guest").toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("guest-logs").toString()),
                System.getProperties()));
        try {
            guestContext.initializeDatabase();
            LoginOutcome outcome = guestContext.authService().login("guest", "Guest#2026".toCharArray(), false);
            AuthSession guest = ((LoginOutcome.Success) outcome).session();
            CrudService guestCrud = new CrudService(guestContext.activeDataSource(),
                    guestContext.activeKind(), guestContext.auditService(), guest);
            assertThat(guestCrud.list(EntityType.MONUMENT, CrudQuery.firstPage()).total()).isEqualTo(5);
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("name", "Запрещено");
            values.put("site_type", "Поселение");
            values.put("epoch_id", 1);
            assertThatThrownBy(() -> guestCrud.create(EntityType.MONUMENT, values))
                    .isInstanceOf(CrudService.CrudException.class)
                    .hasMessageContaining("Недостаточно прав");
        } finally {
            guestContext.close();
        }
    }
}
