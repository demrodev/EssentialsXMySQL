package me.demro.essentialsxmysql.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.Getter;
import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.config.DatabaseSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Level;

public final class DatabaseManager {

    private static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";

    private final EssentialsXMySQL plugin;
    private final DatabaseSettings settings;
    private final SchemaManager schemaManager;

    @Getter
    private final TableNames tableNames;

    @Nullable
    private HikariDataSource dataSource;

    private final Object schemaLock = new Object();
    private volatile boolean schemaReady;

    public DatabaseManager(@NotNull EssentialsXMySQL plugin,
                           @NotNull DatabaseSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.tableNames = new TableNames(settings.getTablePrefix());
        this.schemaManager = new SchemaManager(tableNames);
    }

    public boolean initialize() {
        try {
            Class.forName(MYSQL_DRIVER, true, getClass().getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            plugin.getLogger().severe("JDBC-драйвер MySQL не найден. "
                    + "Убедитесь, что сервер — Paper, и библиотеки из plugin.yml "
                    + "были скачаны при запуске. Причина: " + e.getMessage());
            return false;
        }

        try {
            final HikariConfig config = new HikariConfig();
            config.setPoolName("EssentialsXMySQL");
            config.setJdbcUrl(settings.jdbcUrl());
            config.setUsername(settings.getUsername());
            config.setPassword(settings.getPassword());
            config.setDriverClassName(MYSQL_DRIVER);
            config.setMaximumPoolSize(settings.getPoolSize());
            config.setMinimumIdle(Math.min(2, settings.getPoolSize()));
            config.setConnectionTimeout(settings.getConnectionTimeoutMs());
            config.setValidationTimeout(Math.min(5_000L,
                    Math.max(250L, settings.getConnectionTimeoutMs() / 2L)));
            config.setIdleTimeout(600_000L);
            config.setMaxLifetime(1_800_000L);
            config.setInitializationFailTimeout(-1L);
            config.setAutoCommit(true);
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");

            this.dataSource = new HikariDataSource(config);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().severe("Не удалось создать пул MySQL ("
                    + settings.endpoint() + "): " + e.getMessage());
            plugin.getLogger().log(Level.FINE, "Детали ошибки HikariCP", e);
            return false;
        }

        plugin.getLogger().info("Пул MySQL создан: " + settings.endpoint()
                + " (pool=" + settings.getPoolSize()
                + ", prefix=" + settings.getTablePrefix() + ")");
        return true;
    }

    public boolean ensureSchema() {
        if (schemaReady) {
            return true;
        }

        synchronized (schemaLock) {
            if (schemaReady) {
                return true;
            }

            try (Connection connection = getConnection()) {
                schemaManager.createTables(connection);
                schemaReady = true;
                plugin.getLogger().info("Схема MySQL готова (prefix "
                        + settings.getTablePrefix() + ").");
                return true;
            } catch (SQLException e) {
                plugin.getLogger().warning("Не удалось подготовить схему MySQL: "
                        + e.getMessage()
                        + ". Проверьте подключение и права пользователя "
                        + "(нужно право CREATE).");
                plugin.getLogger().log(Level.FINE, "Детали ошибки схемы MySQL", e);
                return false;
            }
        }
    }

    @NotNull
    public Connection getConnection() throws SQLException {
        final HikariDataSource source = dataSource;
        if (source == null || source.isClosed()) {
            throw new SQLException("Пул соединений MySQL не инициализирован");
        }
        return source.getConnection();
    }

    public boolean isInitialized() {
        final HikariDataSource source = dataSource;
        return source != null && !source.isClosed();
    }

    public boolean isSchemaReady() {
        return schemaReady;
    }

    public void invalidateSchema() {
        schemaReady = false;
    }

    public void close() {
        schemaReady = false;
        final HikariDataSource source = dataSource;
        this.dataSource = null;
        if (source != null && !source.isClosed()) {
            source.close();
            plugin.getLogger().info("Пул MySQL закрыт.");
        }
    }

    @NotNull
    public DatabaseSettings getSettings() {
        return settings;
    }
}
