package me.demro.essentialsxmysql.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.logging.Logger;

public final class SettingsLoader {

    private SettingsLoader() {
        throw new UnsupportedOperationException("Utility class");
    }

    @NotNull
    public static PluginSettings load(@NotNull FileConfiguration config,
                                      @NotNull Logger logger) {
        final DatabaseSettings database = loadDatabase(config, logger);
        final SyncSettings sync = loadSync(config, logger);
        final SourceSettings source = loadSource(config, logger);

        final boolean debug = config.getBoolean("debug", false);

        if (sync.isEnabled() && !sync.hasAnySection()) {
            logger.warning("Синхронизация включена, но все секции sync.sections отключены. "
                    + "Синхронизировать нечего.");
        }

        return PluginSettings.builder()
                .database(database)
                .sync(sync)
                .source(source)
                .debug(debug)
                .build();
    }

    @NotNull
    private static DatabaseSettings loadDatabase(@NotNull FileConfiguration config,
                                                 @NotNull Logger logger) {
        final String host = trimToDefault(config.getString("database.host"), "localhost");
        if (host.isEmpty()) {
            throw new IllegalArgumentException("database.host не может быть пустым");
        }

        final int port = config.getInt("database.port", 3306);
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("database.port должен быть в диапазоне 1..65535");
        }

        final String database = trimToDefault(config.getString("database.database"), "essentials");
        if (!database.matches("[A-Za-z0-9_$-]{1,64}")) {
            throw new IllegalArgumentException("database.database содержит недопустимые символы. "
                    + "Разрешены только латинские буквы, цифры, '_', '-' и '$'.");
        }

        final String username = trimToDefault(config.getString("database.username"), "root");
        if (username.isEmpty()) {
            throw new IllegalArgumentException("database.username не может быть пустым");
        }

        final String password = config.getString("database.password", "");

        final String prefix = trimToDefault(config.getString("database.table-prefix"), "essx_");
        if (!prefix.matches("[A-Za-z0-9_]{1,32}")) {
            throw new IllegalArgumentException("database.table-prefix должен содержать 1..32 "
                    + "латинских букв, цифр или '_'");
        }

        final int poolSize = clamp(config.getInt("database.pool-size", 6), 1, 32,
                "database.pool-size", logger);
        final long connectionTimeout = clamp(config.getLong(
                        "database.connection-timeout-ms", 10_000L),
                1_000L, 60_000L, "database.connection-timeout-ms", logger);

        return DatabaseSettings.builder()
                .host(host)
                .port(port)
                .database(database)
                .username(username)
                .password(password == null ? "" : password)
                .tablePrefix(prefix)
                .poolSize(poolSize)
                .connectionTimeoutMs(connectionTimeout)
                .useSsl(config.getBoolean("database.use-ssl", false))
                .build();
    }

    @NotNull
    private static SyncSettings loadSync(@NotNull FileConfiguration config,
                                         @NotNull Logger logger) {
        final long interval = clamp(config.getLong("sync.interval-seconds", 300L),
                10L, 604_800L, "sync.interval-seconds", logger);
        final long initialDelay = clamp(config.getLong("sync.initial-delay-seconds", 10L),
                1L, 3_600L, "sync.initial-delay-seconds", logger);
        final int batchSize = clamp(config.getInt("sync.batch-size", 500), 1, 5_000,
                "sync.batch-size", logger);

        final boolean players = config.getBoolean("sync.sections.players", true);
        final boolean warps = config.getBoolean("sync.sections.warps", true);
        final boolean kits = config.getBoolean("sync.sections.kits", true);

        final SyncSettings settings = SyncSettings.builder()
                .enabled(config.getBoolean("sync.enabled", true))
                .intervalSeconds(interval)
                .initialDelaySeconds(initialDelay)
                .batchSize(batchSize)
                .deleteMissing(config.getBoolean("sync.delete-missing", false))
                .logSuccessfulSyncs(config.getBoolean("sync.log-successful-syncs", true))
                .players(players)
                .warps(warps)
                .kits(kits)
                .build();

        if (settings.isDeleteMissing()) {
            logger.warning("sync.delete-missing=true: записи, исчезнувшие из файлов, "
                    + "будут удалены из MySQL. Удаление пропускается, если были ошибки чтения.");
        }

        return settings;
    }

    @NotNull
    private static SourceSettings loadSource(@NotNull FileConfiguration config,
                                             @NotNull Logger logger) {
        final String folder = trimToDefault(
                config.getString("source.essentials-folder"), "Essentials");
        if (folder.isEmpty()) {
            throw new IllegalArgumentException("source.essentials-folder не может быть пустым");
        }

        final long minFileAge = clamp(config.getLong(
                        "source.min-file-age-seconds", 2L),
                0L, 3_600L, "source.min-file-age-seconds", logger);

        return SourceSettings.builder()
                .essentialsFolder(folder)
                .resolveNames(config.getBoolean("source.resolve-names", true))
                .minFileAgeSeconds(minFileAge)
                .build();
    }

    @NotNull
    private static String trimToDefault(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    private static int clamp(int value, int min, int max,
                             @NotNull String path, @NotNull Logger logger) {
        if (value < min || value > max) {
            final int clamped = Math.max(min, Math.min(max, value));
            logger.warning("Значение " + path + "=" + value + " вне диапазона "
                    + min + ".." + max + ", используется " + clamped);
            return clamped;
        }
        return value;
    }

    private static long clamp(long value, long min, long max,
                              @NotNull String path, @NotNull Logger logger) {
        if (value < min || value > max) {
            final long clamped = Math.max(min, Math.min(max, value));
            logger.warning("Значение " + path + "=" + value + " вне диапазона "
                    + min + ".." + max + ", используется " + clamped);
            return clamped;
        }
        return value;
    }
}
