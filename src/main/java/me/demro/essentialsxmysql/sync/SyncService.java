package me.demro.essentialsxmysql.sync;

import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.config.SyncSettings;
import me.demro.essentialsxmysql.database.DatabaseManager;
import me.demro.essentialsxmysql.database.SyncRepository;
import me.demro.essentialsxmysql.model.EssentialsSnapshot;
import me.demro.essentialsxmysql.model.SyncReport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;

public final class SyncService implements AutoCloseable {

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 15L;
    private static final AtomicBoolean GLOBAL_SYNC_IN_PROGRESS = new AtomicBoolean();
    private static final AtomicLong LAST_SYNC_TOKEN = new AtomicLong();

    private final EssentialsXMySQL plugin;
    private final SyncSettings settings;
    private final DatabaseManager database;
    private final EssentialsDataReader reader;
    private final SyncRepository repository;

    private final ScheduledExecutorService executor;
    private final AtomicBoolean syncInProgress = new AtomicBoolean();
    private final AtomicReference<SyncReport> lastReport = new AtomicReference<>();
    private final AtomicReference<CompletableFuture<SyncReport>> pendingRequest =
            new AtomicReference<>();
    private final AtomicReference<CompletableFuture<Void>> closeFuture =
            new AtomicReference<>();
    private final AtomicBoolean started = new AtomicBoolean();

    private volatile boolean closed;
    private volatile String lastLoggedError;

    public SyncService(@NotNull EssentialsXMySQL plugin,
                       @NotNull SyncSettings settings,
                       @NotNull DatabaseManager database,
                       @NotNull EssentialsDataReader reader,
                       @NotNull SyncRepository repository) {
        this.plugin = plugin;
        this.settings = settings;
        this.database = database;
        this.reader = reader;
        this.repository = repository;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "EssentialsXMySQL-Sync");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        if (closed) {
            throw new IllegalStateException("Сервис синхронизации уже остановлен");
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }

        if (!settings.isEnabled()) {
            plugin.getLogger().info("Автоматическая синхронизация выключена "
                    + "(sync.enabled=false). Команда /essentialsxmysql sync работает.");
            return;
        }

        executor.scheduleWithFixedDelay(this::scheduledTick,
                settings.getInitialDelaySeconds(),
                settings.getIntervalSeconds(),
                TimeUnit.SECONDS);

        plugin.getLogger().info("Автосинхронизация включена: первый запуск через "
                + settings.getInitialDelaySeconds() + " сек., далее каждые "
                + settings.intervalDescription() + ".");
    }

    @NotNull
    public CompletableFuture<SyncReport> requestSync() {
        if (closed) {
            return CompletableFuture.completedFuture(
                    busyReport("Сервис синхронизации уже остановлен"));
        }

        while (true) {
            final CompletableFuture<SyncReport> existing = pendingRequest.get();
            if (existing != null && !existing.isDone()) {
                return existing;
            }

            final CompletableFuture<SyncReport> created = new CompletableFuture<>();
            if (pendingRequest.compareAndSet(existing, created)) {
                submit(created);
                return created;
            }
        }
    }

    public boolean isSyncInProgress() {
        return syncInProgress.get() || GLOBAL_SYNC_IN_PROGRESS.get();
    }

    @Nullable
    public SyncReport getLastReport() {
        return lastReport.get();
    }

    @NotNull
    public CompletableFuture<Void> closeAsync() {
        final CompletableFuture<Void> existing = closeFuture.get();
        if (existing != null) {
            return existing;
        }

        final CompletableFuture<Void> created = new CompletableFuture<>();
        if (!closeFuture.compareAndSet(null, created)) {
            return closeFuture.get();
        }

        closed = true;
        executor.shutdown();

        final Thread watcher = new Thread(() -> {
            try {
                if (!executor.awaitTermination(
                        SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    plugin.getLogger().warning("Синхронизация не завершилась за "
                            + SHUTDOWN_TIMEOUT_SECONDS
                            + " сек., прерываю поток.");
                    executor.shutdownNow();
                    executor.awaitTermination(2L, TimeUnit.SECONDS);
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            } finally {
                final CompletableFuture<SyncReport> pending = pendingRequest.getAndSet(null);
                if (pending != null && !pending.isDone()) {
                    pending.complete(busyReport("Сервис синхронизации остановлен"));
                }
                plugin.getLogger().info("Сервис синхронизации остановлен.");
                created.complete(null);
            }
        }, "EssentialsXMySQL-Shutdown");
        watcher.setDaemon(true);
        watcher.start();

        return created;
    }

    @Override
    public void close() {
        closeAsync().join();
    }

    private void submit(@NotNull CompletableFuture<SyncReport> future) {
        try {
            executor.execute(() -> {
                try {
                    if (closed) {
                        future.complete(busyReport(
                                "Сервис синхронизации уже остановлен"));
                        return;
                    }
                    future.complete(performSync());
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.SEVERE,
                            "Непредвиденная ошибка при синхронизации", throwable);
                    future.complete(busyReport("Непредвиденная ошибка: "
                            + throwable.getMessage()));
                } finally {
                    pendingRequest.compareAndSet(future, null);
                }
            });
        } catch (RejectedExecutionException e) {
            pendingRequest.compareAndSet(future, null);
            future.complete(busyReport("Сервис синхронизации уже остановлен"));
        }
    }

    private void scheduledTick() {
        if (closed) {
            return;
        }
        try {
            requestSync();
        } catch (Throwable throwable) {
            plugin.getLogger().log(Level.SEVERE,
                    "Критическая ошибка в планировщике синхронизации", throwable);
        }
    }

    @NotNull
    private SyncReport performSync() {
        if (!syncInProgress.compareAndSet(false, true)) {
            return busyReport("Синхронизация уже выполняется");
        }
        if (!GLOBAL_SYNC_IN_PROGRESS.compareAndSet(false, true)) {
            syncInProgress.set(false);
            return busyReport("Синхронизация уже выполняется");
        }

        final Instant startedAt = Instant.now();
        final long startNanos = System.nanoTime();
        EssentialsSnapshot snapshot = null;

        try {
            if (!database.ensureSchema()) {
                return finish(failureReport(startedAt, startNanos, snapshot,
                        "Не удалось подключиться к MySQL или создать таблицы"));
            }

            snapshot = reader.read();
            if (!snapshot.isAnyDataAvailable()) {
                return finish(failureReport(startedAt, startNanos, snapshot,
                        "Файлы EssentialsX не найдены. Проверьте source.essentials-folder"));
            }

            repository.apply(snapshot, nextToken(), settings);
            return finish(successReport(startedAt, startNanos, snapshot));
        } catch (SQLException e) {
            database.invalidateSchema();
            plugin.getLogger().log(Level.FINE, "Детали SQL-ошибки синхронизации", e);
            return finish(failureReport(startedAt, startNanos, snapshot,
                    "Ошибка MySQL: " + e.getMessage()));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.FINE, "Детали ошибки синхронизации", e);
            return finish(failureReport(startedAt, startNanos, snapshot,
                    "Непредвиденная ошибка: " + e.getMessage()));
        } finally {
            GLOBAL_SYNC_IN_PROGRESS.set(false);
            syncInProgress.set(false);
        }
    }

    @NotNull
    private SyncReport finish(@NotNull SyncReport report) {
        lastReport.set(report);
        try {
            repository.saveState(report);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Не удалось сохранить состояние синхронизации: "
                    + e.getMessage());
            plugin.getLogger().log(Level.FINE, "Детали сохранения состояния", e);
        }
        logReport(report);
        return report;
    }

    private void logReport(@NotNull SyncReport report) {
        if (report.isSuccess()) {
            lastLoggedError = null;
            final String message = "Синхронизация завершена за "
                    + report.getDurationMs() + " мс: " + report.summary() + ".";
            if (report.getFailedFiles() > 0) {
                plugin.getLogger().warning(message
                        + " Файлы с ошибками пропущены, удаление устаревших записей отключено.");
            } else if (settings.isLogSuccessfulSyncs()) {
                plugin.getLogger().info(message);
            } else {
                plugin.getLogger().fine(message);
            }
            return;
        }

        final String error = report.getError();
        if (!Objects.equals(lastLoggedError, error)) {
            plugin.getLogger().warning("Синхронизация не удалась: " + error);
            lastLoggedError = error;
        } else {
            plugin.getLogger().fine("Синхронизация снова не удалась: " + error);
        }
    }

    private static long nextToken() {
        final long now = System.currentTimeMillis();
        return LAST_SYNC_TOKEN.updateAndGet(previous -> Math.max(now, previous + 1L));
    }

    @NotNull
    private SyncReport successReport(@NotNull Instant startedAt,
                                     long startNanos,
                                     @NotNull EssentialsSnapshot snapshot) {
        return SyncReport.builder()
                .startedAt(startedAt)
                .finishedAt(Instant.now())
                .durationMs(durationMs(startNanos))
                .players(snapshot.getPlayers().size())
                .homes(snapshot.getHomes().size())
                .warps(snapshot.getWarps().size())
                .kits(snapshot.getKits().size())
                .failedFiles(snapshot.getFailedFiles())
                .success(true)
                .build();
    }

    @NotNull
    private SyncReport failureReport(@NotNull Instant startedAt,
                                     long startNanos,
                                     @Nullable EssentialsSnapshot snapshot,
                                     @NotNull String error) {
        return SyncReport.builder()
                .startedAt(startedAt)
                .finishedAt(Instant.now())
                .durationMs(durationMs(startNanos))
                .players(snapshot == null ? 0 : snapshot.getPlayers().size())
                .homes(snapshot == null ? 0 : snapshot.getHomes().size())
                .warps(snapshot == null ? 0 : snapshot.getWarps().size())
                .kits(snapshot == null ? 0 : snapshot.getKits().size())
                .failedFiles(snapshot == null ? 0 : snapshot.getFailedFiles())
                .success(false)
                .error(error)
                .build();
    }

    @NotNull
    private SyncReport busyReport(@NotNull String error) {
        final Instant now = Instant.now();
        return SyncReport.builder()
                .startedAt(now)
                .finishedAt(now)
                .durationMs(0L)
                .success(false)
                .error(error)
                .build();
    }

    private static long durationMs(long startNanos) {
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(
                System.nanoTime() - startNanos));
    }
}
