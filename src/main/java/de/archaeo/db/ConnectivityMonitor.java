package de.archaeo.db;

import de.archaeo.service.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Фоновая проверка связи и запуск синхронизации по расписанию. */
public final class ConnectivityMonitor implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(ConnectivityMonitor.class);

    private final SyncService sync;
    private final SettingsService settings;
    private final ScheduledExecutorService scheduler;
    private volatile ScheduledFuture<?> future;
    private volatile boolean closed;

    public ConnectivityMonitor(SyncService sync, SettingsService settings,
                               ScheduledExecutorService scheduler) {
        this.sync = sync;
        this.settings = settings;
        this.scheduler = scheduler;
    }

    public synchronized void start() {
        if (closed) {
            return;
        }
        schedule(5);
    }

    private synchronized void schedule(long delaySeconds) {
        if (future != null) {
            future.cancel(false);
        }
        future = scheduler.schedule(this::tick, Math.max(1, delaySeconds), TimeUnit.SECONDS);
    }

    private void tick() {
        if (closed) {
            return;
        }
        long interval = intervalMinutes();
        try {
            if (!settings.getBoolean("sync.enabled", false)) {
                sync.markDisabled();
            } else if (sync.dataSourceAvailable()) {
                sync.runCycle("auto");
            } else {
                sync.checkConnection();
            }
        } catch (RuntimeException e) {
            log.debug("Автопроверка синхронизации: {}", e.getMessage());
        } finally {
            long next = interval <= 0 ? 1 : interval * 60L;
            schedule(next);
        }
    }

    private long intervalMinutes() {
        try {
            return Math.max(0, Math.min(120,
                    Integer.parseInt(settings.get("sync.interval_minutes", "10"))));
        } catch (NumberFormatException e) {
            return 10;
        }
    }

    public Instant nextCheckAt() {
        return sync.nextCheck();
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (future != null) {
            future.cancel(false);
        }
    }
}
