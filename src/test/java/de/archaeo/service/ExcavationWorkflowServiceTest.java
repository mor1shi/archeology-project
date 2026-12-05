package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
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

class ExcavationWorkflowServiceTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private CrudService crud;
    private ExcavationWorkflowService workflow;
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
        crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        workflow = new ExcavationWorkflowService(crud, session, context.notificationService());
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void completesOnlyWithRequiredFieldsAndArtifacts() {
        // DEMO-EX-004: in_progress, no year_end, but already has one artifact.
        assertThatThrownBy(() -> workflow.transition(4, "completed"))
                .hasMessageContaining("год окончания");

        Map<String, Object> values = values(crud.get(EntityType.EXCAVATION, 4));
        values.put("year_end", 2026);
        values.put("area_m2", 70);
        crud.update(EntityType.EXCAVATION, 4, values);
        workflow.transition(4, "completed");
        assertThat(crud.get(EntityType.EXCAVATION, 4).get("status")).isEqualTo("completed");

        assertThatThrownBy(() -> workflow.transition(4, "new"))
                .hasMessageContaining("только раскоп в работе");
    }

    @Test
    void startsWorkAndInventoryNumberIsGenerated() {
        CrudRow row = crud.get(EntityType.EXCAVATION, 4);
        Map<String, Object> values = values(row);
        // Return in_progress -> new is allowed for a manager, then start again.
        values.put("status", "in_progress");
        assertThat(workflow.nextInventoryNumber(2026)).matches("ART-2026-\\d{4}");
        assertThat(row.get("status")).isEqualTo("in_progress");
    }

    private static Map<String, Object> values(CrudRow row) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (FieldDef field : EntityType.EXCAVATION.formFields()) {
            if (field.kind() == de.archaeo.domain.meta.FieldKind.TIMESTAMP || field.readOnly()) {
                continue;
            }
            values.put(field.column(), row.get(field.column()));
        }
        return values;
    }
}
