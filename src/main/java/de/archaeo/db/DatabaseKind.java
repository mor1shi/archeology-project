package de.archaeo.db;

/** СУБД, для которой применяется набор миграций. */
public enum DatabaseKind {
    POSTGRES("postgresql", "PostgreSQL"),
    SQLITE("sqlite", "SQLite");

    private final String migrationFolder;
    private final String displayName;

    DatabaseKind(String migrationFolder, String displayName) {
        this.migrationFolder = migrationFolder;
        this.displayName = displayName;
    }

    public String migrationFolder() {
        return migrationFolder;
    }

    public String displayName() {
        return displayName;
    }
}
