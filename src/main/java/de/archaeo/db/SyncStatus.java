package de.archaeo.db;

public enum SyncStatus {
    DISABLED,
    OFFLINE,
    ONLINE_IDLE,
    SYNCING,
    PENDING,
    CONFLICT,
    ERROR
}
