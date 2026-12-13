package me.demro.essentialsxmysql.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsLoaderTest {

    private static final Logger LOGGER = Logger.getLogger("EssentialsXMySQLTest");

    @Test
    void loadsDefaults() {
        final PluginSettings settings = SettingsLoader.load(config(""), LOGGER);

        assertEquals("localhost", settings.getDatabase().getHost());
        assertEquals(3306, settings.getDatabase().getPort());
        assertEquals("essentials", settings.getDatabase().getDatabase());
        assertEquals("essx_", settings.getDatabase().getTablePrefix());
        assertEquals(6, settings.getDatabase().getPoolSize());
        assertFalse(settings.getDatabase().isUseSsl());

        assertTrue(settings.getSync().isEnabled());
        assertEquals(300L, settings.getSync().getIntervalSeconds());
        assertEquals(10L, settings.getSync().getInitialDelaySeconds());
        assertEquals(500, settings.getSync().getBatchSize());
        assertFalse(settings.getSync().isDeleteMissing());
        assertTrue(settings.getSync().isPlayersEnabled());
        assertTrue(settings.getSync().isWarpsEnabled());
        assertTrue(settings.getSync().isKitsEnabled());

        assertEquals("Essentials", settings.getSource().getEssentialsFolder());
        assertTrue(settings.getSource().isResolveNames());
        assertEquals(2L, settings.getSource().getMinFileAgeSeconds());
        assertFalse(settings.isDebug());
    }

    @Test
    void clampsUnsafeValues() {
        final PluginSettings settings = SettingsLoader.load(config("""
                database:
                  pool-size: 1000
                  connection-timeout-ms: 1
                sync:
                  interval-seconds: 1
                  initial-delay-seconds: 0
                  batch-size: 0
                source:
                  min-file-age-seconds: 999999
                """), LOGGER);

        assertEquals(32, settings.getDatabase().getPoolSize());
        assertEquals(1_000L, settings.getDatabase().getConnectionTimeoutMs());
        assertEquals(10L, settings.getSync().getIntervalSeconds());
        assertEquals(1L, settings.getSync().getInitialDelaySeconds());
        assertEquals(1, settings.getSync().getBatchSize());
        assertEquals(3_600L, settings.getSource().getMinFileAgeSeconds());
    }

    @Test
    void rejectsInvalidPort() {
        assertThrows(IllegalArgumentException.class,
                () -> SettingsLoader.load(config("""
                        database:
                          port: 70000
                        """), LOGGER));
    }

    @Test
    void rejectsInvalidTablePrefix() {
        assertThrows(IllegalArgumentException.class,
                () -> SettingsLoader.load(config("""
                        database:
                          table-prefix: 'bad-prefix'
                        """), LOGGER));
    }

    @Test
    void readsCustomConfiguration() {
        final PluginSettings settings = SettingsLoader.load(config("""
                database:
                  host: db.internal
                  port: 3307
                  database: analytics
                  username: sync
                  password: secret
                  table-prefix: 'analytics_'
                  use-ssl: true
                sync:
                  enabled: false
                  interval-seconds: 60
                  sections:
                    players: false
                    warps: true
                    kits: false
                source:
                  essentials-folder: '/srv/essentials'
                  resolve-names: false
                  min-file-age-seconds: 5
                debug: true
                """), LOGGER);

        assertEquals("db.internal", settings.getDatabase().getHost());
        assertEquals(3307, settings.getDatabase().getPort());
        assertEquals("analytics", settings.getDatabase().getDatabase());
        assertEquals("analytics_", settings.getDatabase().getTablePrefix());
        assertTrue(settings.getDatabase().isUseSsl());
        assertFalse(settings.getSync().isEnabled());
        assertEquals(60L, settings.getSync().getIntervalSeconds());
        assertFalse(settings.getSync().isPlayersEnabled());
        assertTrue(settings.getSync().isWarpsEnabled());
        assertFalse(settings.getSync().isKitsEnabled());
        assertEquals("/srv/essentials", settings.getSource().getEssentialsFolder());
        assertFalse(settings.getSource().isResolveNames());
        assertEquals(5L, settings.getSource().getMinFileAgeSeconds());
        assertTrue(settings.isDebug());
    }

    private static FileConfiguration config(String yaml) {
        final YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.loadFromString(yaml);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return configuration;
    }
}
