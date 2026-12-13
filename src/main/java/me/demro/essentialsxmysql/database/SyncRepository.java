package me.demro.essentialsxmysql.database;

import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.config.SyncSettings;
import me.demro.essentialsxmysql.model.EssentialsSnapshot;
import me.demro.essentialsxmysql.model.HomeSnapshot;
import me.demro.essentialsxmysql.model.KitSnapshot;
import me.demro.essentialsxmysql.model.PlayerSnapshot;
import me.demro.essentialsxmysql.model.SyncReport;
import me.demro.essentialsxmysql.model.WarpSnapshot;
import me.demro.essentialsxmysql.util.Strings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class SyncRepository {

    private static final List<String> PLAYER_COLUMNS = List.of(
            "uuid", "name", "balance", "nickname", "muted", "jailed",
            "godmode", "flymode", "homes_count", "last_login", "last_logout",
            "sync_token");

    private static final String PLAYER_UPDATE = """
            `name` = COALESCE(?, `name`),
            `balance` = ?,
            `nickname` = ?,
            `muted` = ?,
            `jailed` = ?,
            `godmode` = ?,
            `flymode` = ?,
            `homes_count` = ?,
            `last_login` = COALESCE(?, `last_login`),
            `last_logout` = COALESCE(?, `last_logout`)
            """;

    private static final List<String> HOME_COLUMNS = List.of(
            "player_uuid", "home", "world_id", "world_name",
            "x", "y", "z", "yaw", "pitch", "sync_token");

    private static final String HOME_UPDATE = """
            `world_id` = ?,
            `world_name` = ?,
            `x` = ?,
            `y` = ?,
            `z` = ?,
            `yaw` = ?,
            `pitch` = ?
            """;

    private static final List<String> WARP_COLUMNS = List.of(
            "name", "display_name", "world_id", "world_name",
            "x", "y", "z", "yaw", "pitch", "last_owner", "sync_token");

    private static final String WARP_UPDATE = """
            `display_name` = ?,
            `world_id` = ?,
            `world_name` = ?,
            `x` = ?,
            `y` = ?,
            `z` = ?,
            `yaw` = ?,
            `pitch` = ?,
            `last_owner` = COALESCE(?, `last_owner`)
            """;

    private static final List<String> KIT_COLUMNS = List.of(
            "name", "delay_seconds", "source_file", "contents_json", "sync_token");

    private static final String KIT_UPDATE = """
            `delay_seconds` = ?,
            `source_file` = ?,
            `contents_json` = ?
            """;

    private static final List<String> STATE_COLUMNS = List.of(
            "id", "last_sync_at", "duration_ms", "status", "message",
            "players", "homes", "warps", "kits", "failed_files");

    private static final String STATE_UPDATE = """
            `last_sync_at` = ?,
            `duration_ms` = ?,
            `status` = ?,
            `message` = ?,
            `players` = ?,
            `homes` = ?,
            `warps` = ?,
            `kits` = ?,
            `failed_files` = ?
            """;

    private final EssentialsXMySQL plugin;
    private final DatabaseManager database;
    private final TableNames tables;

    private final String playersUpsertMirror;
    private final String playersUpsertKeep;
    private final String homesUpsertMirror;
    private final String homesUpsertKeep;
    private final String warpsUpsertMirror;
    private final String warpsUpsertKeep;
    private final String kitsUpsertMirror;
    private final String kitsUpsertKeep;
    private final String stateUpsert;

    private final String playersDelete;
    private final String homesDelete;
    private final String warpsDelete;
    private final String kitsDelete;

    public SyncRepository(@NotNull EssentialsXMySQL plugin,
                          @NotNull DatabaseManager database) {
        this.plugin = plugin;
        this.database = database;
        this.tables = database.getTableNames();

        this.playersUpsertMirror = upsertSql(
                tables.getPlayers(), PLAYER_COLUMNS, PLAYER_UPDATE, true);
        this.playersUpsertKeep = upsertSql(
                tables.getPlayers(), PLAYER_COLUMNS, PLAYER_UPDATE, false);
        this.homesUpsertMirror = upsertSql(
                tables.getHomes(), HOME_COLUMNS, HOME_UPDATE, true);
        this.homesUpsertKeep = upsertSql(
                tables.getHomes(), HOME_COLUMNS, HOME_UPDATE, false);
        this.warpsUpsertMirror = upsertSql(
                tables.getWarps(), WARP_COLUMNS, WARP_UPDATE, true);
        this.warpsUpsertKeep = upsertSql(
                tables.getWarps(), WARP_COLUMNS, WARP_UPDATE, false);
        this.kitsUpsertMirror = upsertSql(
                tables.getKits(), KIT_COLUMNS, KIT_UPDATE, true);
        this.kitsUpsertKeep = upsertSql(
                tables.getKits(), KIT_COLUMNS, KIT_UPDATE, false);
        this.stateUpsert = upsertSql(
                tables.getSyncState(), STATE_COLUMNS, STATE_UPDATE, false);

        this.playersDelete = "DELETE FROM `" + tables.getPlayers()
                + "` WHERE `sync_token` <> ?";
        this.homesDelete = "DELETE FROM `" + tables.getHomes()
                + "` WHERE `sync_token` <> ?";
        this.warpsDelete = "DELETE FROM `" + tables.getWarps()
                + "` WHERE `sync_token` <> ?";
        this.kitsDelete = "DELETE FROM `" + tables.getKits()
                + "` WHERE `sync_token` <> ?";
    }

    public void apply(@NotNull EssentialsSnapshot snapshot, long token,
                      @NotNull SyncSettings sync) throws SQLException {
        final boolean touchToken = sync.isDeleteMissing();

        try (Connection connection = database.getConnection()) {
            final boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);

            try {
                if (sync.isPlayersEnabled()) {
                    upsertPlayers(connection, snapshot.getPlayers(),
                            sync.getBatchSize(), token, touchToken);
                    upsertHomes(connection, snapshot.getHomes(),
                            sync.getBatchSize(), token, touchToken);
                }
                if (sync.isWarpsEnabled()) {
                    upsertWarps(connection, snapshot.getWarps(),
                            sync.getBatchSize(), token, touchToken);
                }
                if (sync.isKitsEnabled()) {
                    upsertKits(connection, snapshot.getKits(),
                            sync.getBatchSize(), token, touchToken);
                }
                if (sync.isDeleteMissing()) {
                    deleteStale(connection, snapshot, sync, token);
                }

                connection.commit();
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            } finally {
                try {
                    connection.setAutoCommit(previousAutoCommit);
                } catch (SQLException e) {
                    plugin.getLogger().log(Level.FINE,
                            "Не удалось восстановить autoCommit соединения", e);
                }
            }
        }
    }

    private void upsertPlayers(@NotNull Connection connection,
                               @NotNull List<PlayerSnapshot> players,
                               int batchSize,
                               long token,
                               boolean touchToken) throws SQLException {
        if (players.isEmpty()) {
            return;
        }

        final String sql = touchToken ? playersUpsertMirror : playersUpsertKeep;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int pending = 0;
            for (PlayerSnapshot player : players) {
                final BigDecimal balance = player.getBalance() == null
                        ? BigDecimal.ZERO
                        : player.getBalance();

                statement.setString(1, player.getUuid().toString());
                statement.setString(2, player.getName());
                statement.setBigDecimal(3, balance);
                statement.setString(4, player.getNickname());
                statement.setBoolean(5, player.isMuted());
                statement.setBoolean(6, player.isJailed());
                statement.setBoolean(7, player.isGodMode());
                statement.setBoolean(8, player.isFlyMode());
                statement.setInt(9, player.getHomesCount());
                setInstant(statement, 10, player.getLastLogin());
                setInstant(statement, 11, player.getLastLogout());
                statement.setLong(12, token);

                statement.setString(13, player.getName());
                statement.setBigDecimal(14, balance);
                statement.setString(15, player.getNickname());
                statement.setBoolean(16, player.isMuted());
                statement.setBoolean(17, player.isJailed());
                statement.setBoolean(18, player.isGodMode());
                statement.setBoolean(19, player.isFlyMode());
                statement.setInt(20, player.getHomesCount());
                setInstant(statement, 21, player.getLastLogin());
                setInstant(statement, 22, player.getLastLogout());
                if (touchToken) {
                    statement.setLong(23, token);
                }

                statement.addBatch();
                pending++;
                if (pending >= batchSize) {
                    executeBatch(statement, pending);
                    pending = 0;
                }
            }
            executeBatch(statement, pending);
        }
    }

    private void upsertHomes(@NotNull Connection connection,
                             @NotNull List<HomeSnapshot> homes,
                             int batchSize,
                             long token,
                             boolean touchToken) throws SQLException {
        if (homes.isEmpty()) {
            return;
        }

        final String sql = touchToken ? homesUpsertMirror : homesUpsertKeep;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int pending = 0;
            for (HomeSnapshot home : homes) {
                statement.setString(1, home.getPlayerId().toString());
                statement.setString(2, home.getName());
                statement.setString(3, home.getWorldId());
                statement.setString(4, home.getWorldName());
                statement.setDouble(5, home.getX());
                statement.setDouble(6, home.getY());
                statement.setDouble(7, home.getZ());
                statement.setFloat(8, home.getYaw());
                statement.setFloat(9, home.getPitch());
                statement.setLong(10, token);

                statement.setString(11, home.getWorldId());
                statement.setString(12, home.getWorldName());
                statement.setDouble(13, home.getX());
                statement.setDouble(14, home.getY());
                statement.setDouble(15, home.getZ());
                statement.setFloat(16, home.getYaw());
                statement.setFloat(17, home.getPitch());
                if (touchToken) {
                    statement.setLong(18, token);
                }

                statement.addBatch();
                pending++;
                if (pending >= batchSize) {
                    executeBatch(statement, pending);
                    pending = 0;
                }
            }
            executeBatch(statement, pending);
        }
    }

    private void upsertWarps(@NotNull Connection connection,
                             @NotNull List<WarpSnapshot> warps,
                             int batchSize,
                             long token,
                             boolean touchToken) throws SQLException {
        if (warps.isEmpty()) {
            return;
        }

        final String sql = touchToken ? warpsUpsertMirror : warpsUpsertKeep;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int pending = 0;
            for (WarpSnapshot warp : warps) {
                statement.setString(1, warp.getName());
                statement.setString(2, warp.getDisplayName());
                statement.setString(3, warp.getWorldId());
                statement.setString(4, warp.getWorldName());
                statement.setDouble(5, warp.getX());
                statement.setDouble(6, warp.getY());
                statement.setDouble(7, warp.getZ());
                statement.setFloat(8, warp.getYaw());
                statement.setFloat(9, warp.getPitch());
                setUuid(statement, 10, warp.getLastOwner());
                statement.setLong(11, token);

                statement.setString(12, warp.getDisplayName());
                statement.setString(13, warp.getWorldId());
                statement.setString(14, warp.getWorldName());
                statement.setDouble(15, warp.getX());
                statement.setDouble(16, warp.getY());
                statement.setDouble(17, warp.getZ());
                statement.setFloat(18, warp.getYaw());
                statement.setFloat(19, warp.getPitch());
                setUuid(statement, 20, warp.getLastOwner());
                if (touchToken) {
                    statement.setLong(21, token);
                }

                statement.addBatch();
                pending++;
                if (pending >= batchSize) {
                    executeBatch(statement, pending);
                    pending = 0;
                }
            }
            executeBatch(statement, pending);
        }
    }

    private void upsertKits(@NotNull Connection connection,
                            @NotNull List<KitSnapshot> kits,
                            int batchSize,
                            long token,
                            boolean touchToken) throws SQLException {
        if (kits.isEmpty()) {
            return;
        }

        final String sql = touchToken ? kitsUpsertMirror : kitsUpsertKeep;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int pending = 0;
            for (KitSnapshot kit : kits) {
                statement.setString(1, kit.getName());
                statement.setLong(2, kit.getDelaySeconds());
                statement.setString(3, kit.getSourceFile());
                statement.setString(4, kit.getContentsJson());
                statement.setLong(5, token);

                statement.setLong(6, kit.getDelaySeconds());
                statement.setString(7, kit.getSourceFile());
                statement.setString(8, kit.getContentsJson());
                if (touchToken) {
                    statement.setLong(9, token);
                }

                statement.addBatch();
                pending++;
                if (pending >= batchSize) {
                    executeBatch(statement, pending);
                    pending = 0;
                }
            }
            executeBatch(statement, pending);
        }
    }

    private void deleteStale(@NotNull Connection connection,
                             @NotNull EssentialsSnapshot snapshot,
                             @NotNull SyncSettings sync,
                             long token) throws SQLException {
        if (snapshot.getFailedFiles() > 0) {
            plugin.getLogger().warning("Удаление устаревших записей пропущено: "
                    + snapshot.getFailedFiles()
                    + " файл(ов) не удалось прочитать. Данные сохранены без потерь.");
            return;
        }

        if (sync.isPlayersEnabled() && snapshot.isPlayersAvailable()
                && !snapshot.getPlayers().isEmpty()) {
            deleteStale(connection, playersDelete, token, "игроков");
            deleteStale(connection, homesDelete, token, "домов");
        }

        if (sync.isWarpsEnabled() && snapshot.isWarpsAvailable()
                && !snapshot.getWarps().isEmpty()) {
            deleteStale(connection, warpsDelete, token, "варпов");
        }

        if (sync.isKitsEnabled() && snapshot.isKitsAvailable()
                && !snapshot.getKits().isEmpty()) {
            deleteStale(connection, kitsDelete, token, "китов");
        }
    }

    private void deleteStale(@NotNull Connection connection,
                             @NotNull String sql,
                             long token,
                             @NotNull String label) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, token);
            final int deleted = statement.executeUpdate();
            if (deleted > 0) {
                plugin.getLogger().info("Удалено устаревших записей (" + label + "): " + deleted);
            }
        }
    }

    public void saveState(@NotNull SyncReport report) {
        if (!database.isSchemaReady()) {
            return;
        }

        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(stateUpsert)) {
            final Timestamp finishedAt = Timestamp.from(report.getFinishedAt());
            final String status = report.isSuccess() ? "SUCCESS" : "ERROR";
            final String message = Strings.truncate(report.getError(), 512);

            statement.setInt(1, 1);
            statement.setTimestamp(2, finishedAt);
            statement.setLong(3, report.getDurationMs());
            statement.setString(4, status);
            statement.setString(5, message);
            statement.setInt(6, report.getPlayers());
            statement.setInt(7, report.getHomes());
            statement.setInt(8, report.getWarps());
            statement.setInt(9, report.getKits());
            statement.setInt(10, report.getFailedFiles());

            statement.setTimestamp(11, finishedAt);
            statement.setLong(12, report.getDurationMs());
            statement.setString(13, status);
            statement.setString(14, message);
            statement.setInt(15, report.getPlayers());
            statement.setInt(16, report.getHomes());
            statement.setInt(17, report.getWarps());
            statement.setInt(18, report.getKits());
            statement.setInt(19, report.getFailedFiles());

            statement.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("Не удалось сохранить состояние синхронизации: "
                    + e.getMessage());
            plugin.getLogger().log(Level.FINE, "Детали сохранения состояния", e);
        }
    }

    private static String upsertSql(@NotNull String table,
                                    @NotNull List<String> columns,
                                    @NotNull String updateClause,
                                    boolean touchToken) {
        final String columnList = String.join(", ",
                columns.stream().map(column -> "`" + column + "`").toList());
        final String placeholders = String.join(", ",
                Collections.nCopies(columns.size(), "?"));
        final String baseUpdate = updateClause.strip();
        final String update = touchToken
                ? baseUpdate + ",\n    `sync_token` = ?"
                : baseUpdate;
        return "INSERT INTO `" + table + "` (" + columnList + ")\n"
                + "VALUES (" + placeholders + ")\n"
                + "ON DUPLICATE KEY UPDATE\n    " + update;
    }

    private void executeBatch(@NotNull PreparedStatement statement, int pending)
            throws SQLException {
        if (pending <= 0) {
            return;
        }
        statement.executeBatch();
        statement.clearBatch();
    }

    private void setInstant(@NotNull PreparedStatement statement, int index,
                            @Nullable Instant value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.TIMESTAMP);
        } else {
            statement.setTimestamp(index, Timestamp.from(value));
        }
    }

    private void setUuid(@NotNull PreparedStatement statement, int index,
                         @Nullable UUID value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.CHAR);
        } else {
            statement.setString(index, value.toString());
        }
    }
}
