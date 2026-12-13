package me.demro.essentialsxmysql.database;

import lombok.RequiredArgsConstructor;
import org.jetbrains.annotations.NotNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

@RequiredArgsConstructor
public final class SchemaManager {

    private final TableNames tables;

    public void createTables(@NotNull Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS `%s` (
                        `uuid` CHAR(36) NOT NULL,
                        `name` VARCHAR(16) NULL,
                        `balance` DECIMAL(20, 4) NOT NULL DEFAULT 0,
                        `nickname` VARCHAR(128) NULL,
                        `muted` TINYINT(1) NOT NULL DEFAULT 0,
                        `jailed` TINYINT(1) NOT NULL DEFAULT 0,
                        `godmode` TINYINT(1) NOT NULL DEFAULT 0,
                        `flymode` TINYINT(1) NOT NULL DEFAULT 0,
                        `homes_count` INT NOT NULL DEFAULT 0,
                        `last_login` DATETIME(3) NULL,
                        `last_logout` DATETIME(3) NULL,
                        `sync_token` BIGINT NOT NULL,
                        `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`uuid`),
                        KEY `idx_%s_name` (`name`)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """.formatted(tables.getPlayers(), tables.getPlayers()));

            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS `%s` (
                        `player_uuid` CHAR(36) NOT NULL,
                        `home` VARCHAR(128) NOT NULL,
                        `world_id` VARCHAR(128) NOT NULL,
                        `world_name` VARCHAR(128) NOT NULL,
                        `x` DOUBLE NOT NULL,
                        `y` DOUBLE NOT NULL,
                        `z` DOUBLE NOT NULL,
                        `yaw` FLOAT NOT NULL,
                        `pitch` FLOAT NOT NULL,
                        `sync_token` BIGINT NOT NULL,
                        `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`player_uuid`, `home`),
                        KEY `idx_%s_world` (`world_name`)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """.formatted(tables.getHomes(), tables.getHomes()));

            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS `%s` (
                        `name` VARCHAR(128) NOT NULL,
                        `display_name` VARCHAR(255) NULL,
                        `world_id` VARCHAR(128) NOT NULL,
                        `world_name` VARCHAR(128) NOT NULL,
                        `x` DOUBLE NOT NULL,
                        `y` DOUBLE NOT NULL,
                        `z` DOUBLE NOT NULL,
                        `yaw` FLOAT NOT NULL,
                        `pitch` FLOAT NOT NULL,
                        `last_owner` CHAR(36) NULL,
                        `sync_token` BIGINT NOT NULL,
                        `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`name`),
                        KEY `idx_%s_world` (`world_name`)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """.formatted(tables.getWarps(), tables.getWarps()));

            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS `%s` (
                        `name` VARCHAR(128) NOT NULL,
                        `delay_seconds` BIGINT NOT NULL DEFAULT 0,
                        `source_file` VARCHAR(255) NULL,
                        `contents_json` LONGTEXT NULL,
                        `sync_token` BIGINT NOT NULL,
                        `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`name`)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """.formatted(tables.getKits()));

            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS `%s` (
                        `id` TINYINT NOT NULL,
                        `last_sync_at` DATETIME(3) NULL,
                        `duration_ms` BIGINT NOT NULL DEFAULT 0,
                        `status` VARCHAR(16) NOT NULL,
                        `message` VARCHAR(512) NULL,
                        `players` INT NOT NULL DEFAULT 0,
                        `homes` INT NOT NULL DEFAULT 0,
                        `warps` INT NOT NULL DEFAULT 0,
                        `kits` INT NOT NULL DEFAULT 0,
                        `failed_files` INT NOT NULL DEFAULT 0,
                        `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                            ON UPDATE CURRENT_TIMESTAMP(3),
                        PRIMARY KEY (`id`)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """.formatted(tables.getSyncState()));
        }
    }
}
