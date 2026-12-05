package de.archaeo;

import de.archaeo.config.AppConfig;

/**
 * Консольная проверка конфигурации и миграций без запуска JavaFX.
 *
 * <p>Запуск: {@code java -cp ... de.archaeo.DbCheck}. Возвращает 0, если
 * SQLite инициализирован, и 1 при ошибке.</p>
 */
public final class DbCheck {
    private DbCheck() {
    }

    public static void main(String[] args) {
        System.exit(run());
    }

    public static int run() {
        try {
            AppConfig config = AppConfig.load();
            System.out.println("Конфигурация: " + config.summary());
            try (AppContext context = AppContext.create(config)) {
                AppContext.StartupReport report = context.initializeDatabase();
                System.out.println("Режим: " + report.mode().id()
                        + ", активная БД: " + report.activeDatabase().displayName()
                        + (report.offlineFallback() ? " (офлайн-фолбэк)" : ""));
                System.out.println("SQLite: " + report.sqlitePath());
                System.out.println("SQLite миграций применено: " + report.sqliteMigrationsApplied()
                        + ", версия: " + AppContext.StartupReport.lastApplied(report.sqliteMigrations()));
                report.sqliteMigrations().forEach(status -> System.out.println("  SQLite " + status.display()));
                if (report.mode().usesPostgres()) {
                    System.out.println("PostgreSQL: " + (report.postgresReady() ? "доступен" : "недоступен"));
                    System.out.println("PostgreSQL миграций применено: " + report.postgresMigrationsApplied()
                            + ", версия: " + AppContext.StartupReport.lastApplied(report.postgresMigrations()));
                    report.postgresMigrations().forEach(status -> System.out.println("  PostgreSQL " + status.display()));
                    if (report.postgresError() != null) {
                        System.out.println("Ошибка PostgreSQL: " + report.postgresError());
                    }
                }
                return report.sqliteReady() ? 0 : 1;
            }
        } catch (RuntimeException e) {
            System.err.println("Ошибка инициализации БД: " + e.getMessage());
            e.printStackTrace(System.err);
            return 1;
        }
    }
}
