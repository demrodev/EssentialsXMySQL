package me.demro.essentialsxmysql.bootstrap;

import lombok.Getter;
import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.command.EssentialsXMySQLCommand;
import me.demro.essentialsxmysql.config.PluginSettings;
import me.demro.essentialsxmysql.config.SettingsLoader;
import me.demro.essentialsxmysql.database.DatabaseManager;
import me.demro.essentialsxmysql.database.SyncRepository;
import me.demro.essentialsxmysql.sync.EssentialsDataReader;
import me.demro.essentialsxmysql.sync.SyncService;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

public final class Bootstrap {

    @Getter
    private final EssentialsXMySQL plugin;

    @Getter
    @Nullable
    private volatile PluginSettings settings;

    @Getter
    @Nullable
    private volatile DatabaseManager databaseManager;

    @Getter
    @Nullable
    private volatile EssentialsDataReader dataReader;

    @Getter
    @Nullable
    private volatile SyncService syncService;

    private final Object lifecycleLock = new Object();
    private final AtomicBoolean reloadInProgress = new AtomicBoolean();
    private volatile ExecutorService lifecycleExecutor;

    private volatile boolean enabled;

    public Bootstrap(@NotNull EssentialsXMySQL plugin) {
        this.plugin = plugin;
        this.lifecycleExecutor = createLifecycleExecutor();
    }

    public boolean enable() {
        synchronized (lifecycleLock) {
            if (enabled) {
                return true;
            }

            if (lifecycleExecutor == null || lifecycleExecutor.isShutdown()) {
                lifecycleExecutor = createLifecycleExecutor();
            }

            plugin.saveDefaultConfig();

            final PluginSettings loaded;
            try {
                loaded = SettingsLoader.load(plugin.getConfig(), plugin.getLogger());
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Ошибка в config.yml: " + e.getMessage());
                return false;
            }

            applyLogLevel(loaded);

            final DatabaseManager database = new DatabaseManager(plugin, loaded.getDatabase());
            if (!database.initialize()) {
                database.close();
                return false;
            }

            final EssentialsDataReader reader = new EssentialsDataReader(plugin, loaded);
            final SyncRepository repository = new SyncRepository(plugin, database);
            final SyncService service = new SyncService(plugin, loaded.getSync(),
                    database, reader, repository);

            this.settings = loaded;
            this.databaseManager = database;
            this.dataReader = reader;
            this.syncService = service;
            this.enabled = true;

            try {
                service.start();
                registerCommand();
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Не удалось запустить синхронизацию: "
                        + e.getMessage());
                service.close();
                database.close();
                resetComponents();
                return false;
            }

            logStartupSummary(loaded);
            warnIfSourcesMissing(reader, true);
            return true;
        }
    }

    public void disable() {
        final boolean wasEnabled = enabled;
        enabled = false;

        final SyncService service;
        final DatabaseManager database;
        synchronized (lifecycleLock) {
            service = syncService;
            database = databaseManager;
            resetComponents();
        }

        if (service != null) {
            service.close();
        }
        if (database != null) {
            database.close();
        }

        final ExecutorService executor = lifecycleExecutor;
        lifecycleExecutor = null;
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2L, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        if (wasEnabled) {
            plugin.getLogger().info("EssentialsXMySQL выключен.");
        }
    }

    @NotNull
    public CompletableFuture<Boolean> reloadAsync() {
        if (!enabled) {
            return CompletableFuture.completedFuture(false);
        }
        if (!reloadInProgress.compareAndSet(false, true)) {
            plugin.getLogger().warning("Перезагрузка уже выполняется.");
            return CompletableFuture.completedFuture(false);
        }

        final PluginSettings newSettings;
        try {
            plugin.reloadConfig();
            newSettings = SettingsLoader.load(plugin.getConfig(), plugin.getLogger());
        } catch (RuntimeException e) {
            reloadInProgress.set(false);
            plugin.getLogger().severe("Конфигурация не перезагружена: " + e.getMessage());
            return CompletableFuture.completedFuture(false);
        }

        try {
            final ExecutorService executor = lifecycleExecutor;
            if (executor == null || executor.isShutdown()) {
                reloadInProgress.set(false);
                plugin.getLogger().severe("Конфигурация не перезагружена: "
                        + "исполнитель жизненного цикла остановлен.");
                return CompletableFuture.completedFuture(false);
            }
            return CompletableFuture.supplyAsync(
                            () -> performReload(newSettings), executor)
                    .exceptionally(error -> {
                        plugin.getLogger().log(Level.SEVERE,
                                "Непредвиденная ошибка перезагрузки конфигурации", error);
                        return false;
                    })
                    .whenComplete((result, error) -> reloadInProgress.set(false));
        } catch (RejectedExecutionException e) {
            reloadInProgress.set(false);
            plugin.getLogger().severe("Конфигурация не перезагружена: "
                    + "исполнитель жизненного цикла остановлен.");
            return CompletableFuture.completedFuture(false);
        }
    }

    private boolean performReload(@NotNull PluginSettings newSettings) {
        synchronized (lifecycleLock) {
            if (!enabled) {
                return false;
            }

            applyLogLevel(newSettings);

            final DatabaseManager newDatabase = new DatabaseManager(
                    plugin, newSettings.getDatabase());
            if (!newDatabase.initialize()) {
                newDatabase.close();
                plugin.getLogger().severe("Конфигурация не перезагружена: "
                        + "не удалось создать пул MySQL.");
                return false;
            }

            final EssentialsDataReader newReader = new EssentialsDataReader(
                    plugin, newSettings);
            final SyncRepository newRepository = new SyncRepository(
                    plugin, newDatabase);
            final SyncService newService = new SyncService(plugin,
                    newSettings.getSync(), newDatabase, newReader, newRepository);

            final SyncService oldService = this.syncService;
            final DatabaseManager oldDatabase = this.databaseManager;

            if (oldService != null) {
                oldService.close();
            }
            if (oldDatabase != null) {
                oldDatabase.close();
            }

            if (!enabled) {
                newService.close();
                newDatabase.close();
                return false;
            }

            try {
                newService.start();
            } catch (RuntimeException e) {
                plugin.getLogger().severe("Конфигурация не перезагружена: "
                        + e.getMessage());
                newService.close();
                newDatabase.close();
                return false;
            }

            this.settings = newSettings;
            this.databaseManager = newDatabase;
            this.dataReader = newReader;
            this.syncService = newService;

            logStartupSummary(newSettings);
            warnIfSourcesMissing(newReader, false);
            return true;
        }
    }

    @Nullable
    public Path getEssentialsFolder() {
        final EssentialsDataReader reader = dataReader;
        if (reader == null) {
            return null;
        }
        try {
            return reader.resolveRoot();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void resetComponents() {
        syncService = null;
        databaseManager = null;
        dataReader = null;
        settings = null;
        enabled = false;
        reloadInProgress.set(false);
    }

    @NotNull
    private static ExecutorService createLifecycleExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "EssentialsXMySQL-Reload");
            thread.setDaemon(true);
            return thread;
        });
    }

    private void applyLogLevel(@NotNull PluginSettings loaded) {
        plugin.getLogger().setLevel(loaded.isDebug() ? Level.FINE : Level.INFO);
    }

    private void registerCommand() {
        final PluginCommand command = plugin.getCommand("essentialsxmysql");
        if (command == null) {
            plugin.getLogger().warning("Команда essentialsxmysql не найдена в plugin.yml.");
            return;
        }

        final EssentialsXMySQLCommand executor = new EssentialsXMySQLCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void logStartupSummary(@NotNull PluginSettings loaded) {
        plugin.getLogger().info("EssentialsXMySQL включён. MySQL: "
                + loaded.getDatabase().endpoint()
                + " (prefix=" + loaded.getDatabase().getTablePrefix() + ").");

        if (loaded.getSync().isEnabled()) {
            plugin.getLogger().info("Источник: " + describeSource()
                    + "; автосинхронизация каждые "
                    + loaded.getSync().intervalDescription() + ".");
        } else {
            plugin.getLogger().info("Автосинхронизация отключена в конфиге.");
        }

        if (loaded.getSync().isDeleteMissing()) {
            plugin.getLogger().warning("Включён режим зеркала (sync.delete-missing=true): "
                    + "удалённые из файлов записи будут удалены из MySQL.");
        }
    }

    private void warnIfSourcesMissing(@NotNull EssentialsDataReader reader,
                                      boolean checkPlugin) {
        if (checkPlugin && Bukkit.getPluginManager().getPlugin("Essentials") == null) {
            plugin.getLogger().warning("Плагин EssentialsX не найден на сервере. "
                    + "Синхронизация начнётся, когда появятся файлы Essentials.");
        }

        try {
            final Path root = reader.resolveRoot();
            if (!Files.isDirectory(root)) {
                plugin.getLogger().warning("Папка EssentialsX пока не найдена: " + root);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Не удалось проверить папку EssentialsX: "
                    + e.getMessage());
        }
    }

    @NotNull
    private String describeSource() {
        final Path folder = getEssentialsFolder();
        return folder == null ? "неизвестно" : folder.toString();
    }
}
