package de.archaeo.config;

import java.util.Locale;

/**
 * Режим работы приложения.
 *
 * <p>ONLINE — источник истины PostgreSQL, локальный SQLite используется как
 * реплика, кеш и очередь изменений. STANDALONE — единственная база SQLite.</p>
 */
public enum DbMode {
    ONLINE,
    STANDALONE;

    public static DbMode from(String raw) {
        if (raw == null || raw.isBlank()) {
            return STANDALONE;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "online", "postgres", "postgresql", "pg", "сеть", "онлайн" -> ONLINE;
            case "standalone", "offline", "sqlite", "local", "локально", "автономно" -> STANDALONE;
            default -> throw new ConfigException(
                    "Неизвестный режим БД: '" + raw + "'. Ожидается online или standalone.");
        };
    }

    public boolean usesPostgres() {
        return this == ONLINE;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
