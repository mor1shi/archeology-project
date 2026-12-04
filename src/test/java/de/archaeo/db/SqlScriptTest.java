package de.archaeo.db;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SqlScriptTest {
    @Test
    void splitsBySemicolonOutsideQuotesAndComments() {
        String script = """
                -- комментарий; с точкой с запятой
                CREATE TABLE t (x TEXT DEFAULT 'a;b');
                INSERT INTO t VALUES ('it''s;ok');
                /* блок; комментарий */
                DO $$ BEGIN PERFORM 1; PERFORM 2; END $$;
                """;

        assertThat(SqlScript.split(script))
                .hasSize(3)
                .anyMatch(sql -> sql.contains("CREATE TABLE"))
                .anyMatch(sql -> sql.contains("it''s;ok"))
                .anyMatch(sql -> sql.contains("PERFORM 2"));
    }

    @Test
    void ignoresBlankScript() {
        assertThat(SqlScript.split("  \n -- only comment\n")).isEmpty();
        assertThat(SqlScript.split(null)).isEmpty();
    }
}
