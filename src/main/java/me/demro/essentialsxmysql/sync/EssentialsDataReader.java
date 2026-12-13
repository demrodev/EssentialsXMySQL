package me.demro.essentialsxmysql.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.config.PluginSettings;
import me.demro.essentialsxmysql.model.EssentialsSnapshot;
import me.demro.essentialsxmysql.model.HomeSnapshot;
import me.demro.essentialsxmysql.model.KitSnapshot;
import me.demro.essentialsxmysql.model.PlayerSnapshot;
import me.demro.essentialsxmysql.model.WarpSnapshot;
import me.demro.essentialsxmysql.util.JsonValues;
import me.demro.essentialsxmysql.util.Strings;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Stream;

public final class EssentialsDataReader {

    private static final int MAX_NAME = 16;
    private static final int MAX_NICKNAME = 128;
    private static final int MAX_HOME_NAME = 128;
    private static final int MAX_WORLD = 128;
    private static final int MAX_WARP_NAME = 128;
    private static final int MAX_WARP_DISPLAY = 255;
    private static final int MAX_KIT_NAME = 128;
    private static final int MAX_SOURCE_FILE = 255;

    private final EssentialsXMySQL plugin;
    private final PluginSettings settings;
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();
    private final Set<String> warnedLegacyFiles = new HashSet<>();
    private final Set<String> warnedEmptyFiles = new HashSet<>();
    private final long minFileAgeMillis;

    private volatile boolean missingRootWarned;

    public EssentialsDataReader(@NotNull EssentialsXMySQL plugin,
                                @NotNull PluginSettings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.minFileAgeMillis = settings.getSource().getMinFileAgeSeconds() * 1_000L;
    }

    @NotNull
    public EssentialsSnapshot read() {
        final Path root;
        try {
            root = resolveRoot();
        } catch (InvalidPathException | IllegalStateException e) {
            plugin.getLogger().severe("Некорректный путь к EssentialsX: " + e.getMessage());
            return emptySnapshot();
        }

        final ParseContext context = new ParseContext();
        if (!Files.isDirectory(root)) {
            if (!missingRootWarned) {
                plugin.getLogger().warning("Папка EssentialsX не найдена: " + root
                        + ". Синхронизация ждёт появления файлов.");
                missingRootWarned = true;
            }
            return emptySnapshot();
        }
        missingRootWarned = false;

        final boolean playersEnabled = settings.getSync().isPlayersEnabled();
        final boolean warpsEnabled = settings.getSync().isWarpsEnabled();
        final boolean kitsEnabled = settings.getSync().isKitsEnabled();

        final Map<UUID, String> names = playersEnabled
                && settings.getSource().isResolveNames()
                ? NameCache.load(plugin, plugin.getLogger())
                : Map.of();

        boolean playersAvailable = false;
        if (playersEnabled) {
            try {
                playersAvailable = readPlayers(root, names, context);
            } catch (RuntimeException e) {
                context.failedFiles++;
                plugin.getLogger().warning("Ошибка чтения userdata: " + e.getMessage());
                plugin.getLogger().log(Level.FINE, "Детали ошибки userdata", e);
            }
        }

        boolean warpsAvailable = false;
        if (warpsEnabled) {
            try {
                warpsAvailable = readWarps(root, context);
            } catch (RuntimeException e) {
                context.failedFiles++;
                plugin.getLogger().warning("Ошибка чтения warps: " + e.getMessage());
                plugin.getLogger().log(Level.FINE, "Детали ошибки warps", e);
            }
        }

        boolean kitsAvailable = false;
        if (kitsEnabled) {
            try {
                kitsAvailable = readKits(root, context);
            } catch (RuntimeException e) {
                context.failedFiles++;
                plugin.getLogger().warning("Ошибка чтения китов: " + e.getMessage());
                plugin.getLogger().log(Level.FINE, "Детали ошибки kits", e);
            }
        }

        plugin.getLogger().fine("Прочитано: игроков " + context.players.size()
                + ", домов " + context.homes.size()
                + ", варпов " + context.warps.size()
                + ", китов " + context.kits.size()
                + ", ошибок " + context.failedFiles + ".");

        return EssentialsSnapshot.builder()
                .players(List.copyOf(context.players))
                .homes(List.copyOf(context.homes))
                .warps(List.copyOf(context.warps))
                .kits(List.copyOf(context.kits))
                .playersAvailable(playersAvailable)
                .warpsAvailable(warpsAvailable)
                .kitsAvailable(kitsAvailable)
                .failedFiles(context.failedFiles)
                .build();
    }

    @NotNull
    public Path resolveRoot() {
        Path root = Path.of(settings.getSource().getEssentialsFolder());
        if (!root.isAbsolute()) {
            final Path dataFolder = plugin.getDataFolder().toPath().toAbsolutePath();
            final Path pluginsFolder = dataFolder.getParent();
            if (pluginsFolder == null) {
                throw new IllegalStateException("Не удалось определить каталог plugins/");
            }
            root = pluginsFolder.resolve(root);
        }
        return root.normalize().toAbsolutePath();
    }

    private boolean readPlayers(@NotNull Path root,
                                @NotNull Map<UUID, String> names,
                                @NotNull ParseContext context) {
        final Path userdata = root.resolve("userdata");
        if (!Files.isDirectory(userdata)) {
            plugin.getLogger().fine("Папка userdata не найдена: " + userdata);
            return false;
        }

        final List<Path> files = listYamlFiles(userdata);
        if (files == null) {
            context.failedFiles++;
            return false;
        }

        for (Path file : files) {
            final String base = stripExtension(file.getFileName().toString());
            final UUID uuid = parseUuid(base);
            if (uuid == null) {
                context.failedFiles++;
                if (warnedLegacyFiles.add(file.getFileName().toString())) {
                    plugin.getLogger().warning("Файл userdata без UUID в имени пропущен: "
                            + file.getFileName() + ". EssentialsX переименует его при входе "
                            + "игрока; удаление устаревших записей пока отключено.");
                }
                continue;
            }

            try {
                final PlayerSnapshot player = readPlayer(file, uuid, names, context);
                if (player != null) {
                    context.players.add(player);
                } else {
                    context.failedFiles++;
                    if (warnedEmptyFiles.add(file.getFileName().toString())) {
                        plugin.getLogger().warning("Файл userdata пуст и пропущен: "
                                + file.getFileName() + ". Удаление устаревших "
                                + "записей в этом цикле отключено.");
                    }
                }
            } catch (RuntimeException e) {
                context.failedFiles++;
                plugin.getLogger().warning("Не удалось прочитать userdata/"
                        + file.getFileName() + ": " + e.getMessage());
                plugin.getLogger().log(Level.FINE, "Детали ошибки userdata", e);
            }
        }

        return true;
    }

    @Nullable
    private PlayerSnapshot readPlayer(@NotNull Path file,
                                      @NotNull UUID uuid,
                                      @NotNull Map<UUID, String> names,
                                      @NotNull ParseContext context) {
        final YamlConfiguration config = readYaml(file);
        if (config.getKeys(false).isEmpty()) {
            return null;
        }

        String name = Strings.playerName(config.getString("last-account-name"));
        if (name == null) {
            name = Strings.playerName(config.getString("lastAccountName"));
        }
        if (name == null) {
            name = Strings.playerName(config.getString("lastaccountname"));
        }
        if (name == null) {
            name = Strings.playerName(names.get(uuid));
        }

        final String nickname = Strings.truncate(Strings.emptyToNull(
                config.getString("nickname")), MAX_NICKNAME);

        final List<HomeSnapshot> homes = new ArrayList<>();
        final int homesCount = readHomes(config.getConfigurationSection("homes"),
                uuid, homes, context);
        context.homes.addAll(homes);

        return PlayerSnapshot.builder()
                .uuid(uuid)
                .name(Strings.truncate(name, MAX_NAME))
                .balance(readBalance(config.get("money"),
                        readBalance(config.get("balance"), BigDecimal.ZERO)))
                .nickname(nickname)
                .muted(config.getBoolean("muted", false))
                .jailed(config.getBoolean("jailed", false))
                .godMode(config.getBoolean("godmode", false))
                .flyMode(config.getBoolean("flymode", false))
                .homesCount(homesCount)
                .lastLogin(readInstant(config,
                        "timestamps.login", "timestamps.lastlogin", "lastlogin"))
                .lastLogout(readInstant(config,
                        "timestamps.logout", "timestamps.lastlogout", "lastlogout", "lastseen"))
                .build();
    }

    private int readHomes(@Nullable ConfigurationSection homesSection,
                          @NotNull UUID playerId,
                          @NotNull List<HomeSnapshot> homes,
                          @NotNull ParseContext context) {
        if (homesSection == null) {
            return 0;
        }

        int count = 0;
        for (String key : homesSection.getKeys(false)) {
            final ConfigurationSection home = homesSection.getConfigurationSection(key);
            if (home == null) {
                context.failedFiles++;
                plugin.getLogger().fine("Пропущен некорректный дом '" + key
                        + "' игрока " + playerId);
                continue;
            }

            final HomeSnapshot snapshot = readHomeSection(playerId, key, home);
            if (snapshot != null) {
                homes.add(snapshot);
                count++;
            } else {
                context.failedFiles++;
                plugin.getLogger().fine("Пропущен некорректный дом '" + key
                        + "' игрока " + playerId);
            }
        }
        return count;
    }

    @Nullable
    private HomeSnapshot readHomeSection(@NotNull UUID playerId,
                                         @NotNull String key,
                                         @NotNull ConfigurationSection home) {
        String worldId = Strings.emptyToNull(home.getString("world"));
        String worldName = Strings.emptyToNull(home.getString("world-name"));
        if (worldName == null) {
            worldName = worldId;
        }
        if (worldId == null) {
            worldId = worldName;
        }
        if (worldId == null || worldName == null) {
            return null;
        }

        return HomeSnapshot.builder()
                .playerId(playerId)
                .name(Strings.truncate(key, MAX_HOME_NAME))
                .worldId(Strings.truncate(worldId, MAX_WORLD))
                .worldName(Strings.truncate(worldName, MAX_WORLD))
                .x(readDouble(home.get("x"), 0.0D))
                .y(readDouble(home.get("y"), 0.0D))
                .z(readDouble(home.get("z"), 0.0D))
                .yaw(readFloat(home.get("yaw"), 0.0F))
                .pitch(readFloat(home.get("pitch"), 0.0F))
                .build();
    }

    private boolean readWarps(@NotNull Path root, @NotNull ParseContext context) {
        final Path warpsFolder = root.resolve("warps");
        if (!Files.isDirectory(warpsFolder)) {
            plugin.getLogger().fine("Папка warps не найдена: " + warpsFolder);
            return false;
        }

        final List<Path> files = listYamlFiles(warpsFolder);
        if (files == null) {
            context.failedFiles++;
            return false;
        }

        final Map<String, WarpSnapshot> byName = new LinkedHashMap<>();
        for (Path file : files) {
            final String base = stripExtension(file.getFileName().toString());
            try {
                final YamlConfiguration config = readYaml(file);
                if (config.getKeys(false).isEmpty()) {
                    throw new DataReadException("файл пуст или не содержит данных");
                }
                final WarpSnapshot warp = readWarp(config, base);
                if (warp == null) {
                    context.failedFiles++;
                    plugin.getLogger().fine("Варп пропущен (нет мира): " + file.getFileName());
                    continue;
                }
                byName.put(warp.getName().toLowerCase(Locale.ROOT), warp);
            } catch (RuntimeException e) {
                context.failedFiles++;
                plugin.getLogger().warning("Не удалось прочитать warps/"
                        + file.getFileName() + ": " + e.getMessage());
                plugin.getLogger().log(Level.FINE, "Детали ошибки warps", e);
            }
        }

        context.warps.addAll(byName.values());
        return true;
    }

    @Nullable
    private WarpSnapshot readWarp(@NotNull ConfigurationSection config,
                                  @NotNull String baseName) {
        String name = Strings.emptyToNull(config.getString("name"));
        if (name == null) {
            name = baseName;
        }
        name = Strings.truncate(name.trim(), MAX_WARP_NAME);
        if (Strings.emptyToNull(name) == null) {
            return null;
        }

        String worldId = Strings.emptyToNull(config.getString("world"));
        String worldName = Strings.emptyToNull(config.getString("world-name"));
        if (worldName == null) {
            worldName = worldId;
        }
        if (worldId == null) {
            worldId = worldName;
        }
        if (worldId == null || worldName == null) {
            return null;
        }

        String displayName = Strings.emptyToNull(config.getString("display-name"));
        if (displayName == null) {
            displayName = Strings.emptyToNull(config.getString("displayname"));
        }

        return WarpSnapshot.builder()
                .name(name)
                .displayName(Strings.truncate(displayName, MAX_WARP_DISPLAY))
                .worldId(Strings.truncate(worldId, MAX_WORLD))
                .worldName(Strings.truncate(worldName, MAX_WORLD))
                .x(readDouble(config.get("x"), 0.0D))
                .y(readDouble(config.get("y"), 0.0D))
                .z(readDouble(config.get("z"), 0.0D))
                .yaw(readFloat(config.get("yaw"), 0.0F))
                .pitch(readFloat(config.get("pitch"), 0.0F))
                .lastOwner(parseUuidOrNull(config.getString("lastowner")))
                .build();
    }

    private boolean readKits(@NotNull Path root, @NotNull ParseContext context) {
        final Path kitsFile = root.resolve("kits.yml");
        final Path kitsFolder = root.resolve("kits");

        final boolean hasFile = Files.isRegularFile(kitsFile);
        final boolean hasFolder = Files.isDirectory(kitsFolder);
        if (!hasFile && !hasFolder) {
            plugin.getLogger().fine("Файлы китов не найдены: " + kitsFile);
            return false;
        }

        final Map<String, KitSnapshot> byName = new LinkedHashMap<>();
        if (hasFile) {
            readKitFile(kitsFile, root, byName, context);
        }

        if (hasFolder) {
            final List<Path> files = listYamlFiles(kitsFolder);
            if (files == null) {
                context.failedFiles++;
            } else {
                for (Path file : files) {
                    readKitFile(file, root, byName, context);
                }
            }
        }

        context.kits.addAll(byName.values());
        return true;
    }

    private void readKitFile(@NotNull Path file,
                             @NotNull Path root,
                             @NotNull Map<String, KitSnapshot> byName,
                             @NotNull ParseContext context) {
        try {
            final YamlConfiguration config = readYaml(file);
            final ConfigurationSection kits = config.getConfigurationSection("kits");
            if (kits == null) {
                return;
            }

            final String sourceFile = root.relativize(file.toAbsolutePath())
                    .toString().replace('\\', '/');

            for (String rawName : kits.getKeys(false)) {
                final ConfigurationSection kit = kits.getConfigurationSection(rawName);
                if (kit == null) {
                    continue;
                }

                final String name = Strings.truncate(
                        rawName.toLowerCase(Locale.ENGLISH), MAX_KIT_NAME);
                if (Strings.emptyToNull(name) == null) {
                    continue;
                }

                final String json = gson.toJson(
                        JsonValues.toPlain(kit.getValues(false)));

                final KitSnapshot snapshot = KitSnapshot.builder()
                        .name(name)
                        .delaySeconds(readLong(kit.get("delay"), 0L))
                        .sourceFile(Strings.truncate(sourceFile, MAX_SOURCE_FILE))
                        .contentsJson(json)
                        .build();

                byName.put(name, snapshot);
            }
        } catch (RuntimeException e) {
            context.failedFiles++;
            plugin.getLogger().warning("Не удалось прочитать киты из "
                    + file.getFileName() + ": " + e.getMessage());
            plugin.getLogger().log(Level.FINE, "Детали ошибки kits", e);
        }
    }

    @NotNull
    private YamlConfiguration readYaml(@NotNull Path file) {
        final BasicFileAttributes before = readAttributes(file);
        final long ageMillis = System.currentTimeMillis()
                - before.lastModifiedTime().toMillis();
        if (ageMillis >= 0L && ageMillis < minFileAgeMillis) {
            throw new DataReadException("файл изменён слишком недавно ("
                    + Math.max(ageMillis, 0L) + " мс назад)");
        }

        final String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataReadException("не удалось прочитать файл: "
                    + e.getMessage(), e);
        }

        final BasicFileAttributes after = readAttributes(file);
        if (before.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            throw new DataReadException("файл изменён во время чтения");
        }

        try {
            final YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(content);
            return config;
        } catch (InvalidConfigurationException e) {
            throw new DataReadException("не удалось разобрать YAML: "
                    + e.getMessage(), e);
        }
    }

    @NotNull
    private static BasicFileAttributes readAttributes(@NotNull Path file) {
        try {
            return Files.readAttributes(file, BasicFileAttributes.class);
        } catch (IOException e) {
            throw new DataReadException("не удалось получить атрибуты файла: "
                    + e.getMessage(), e);
        }
    }

    @Nullable
    private List<Path> listYamlFiles(@NotNull Path folder) {
        try (Stream<Path> stream = Files.list(folder)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .toLowerCase(Locale.ROOT).endsWith(".yml"))
                    .sorted(Comparator.comparing(
                            path -> path.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось прочитать каталог " + folder
                    + ": " + e.getMessage());
            return null;
        }
    }

    @NotNull
    private EssentialsSnapshot emptySnapshot() {
        return EssentialsSnapshot.builder()
                .playersAvailable(false)
                .warpsAvailable(false)
                .kitsAvailable(false)
                .failedFiles(0)
                .build();
    }

    @Nullable
    private static Instant readInstant(@NotNull ConfigurationSection config,
                                       @NotNull String @NotNull ... paths) {
        for (String path : paths) {
            final Object value = config.get(path);
            final long raw;
            if (value instanceof Number number) {
                raw = number.longValue();
            } else if (value instanceof String string) {
                try {
                    raw = Long.parseLong(string.trim());
                } catch (NumberFormatException e) {
                    continue;
                }
            } else {
                continue;
            }

            if (raw <= 0L) {
                continue;
            }

            final long millis = raw < 100_000_000_000L ? raw * 1000L : raw;
            try {
                return Instant.ofEpochMilli(millis);
            } catch (DateTimeException e) {
                return null;
            }
        }
        return null;
    }

    @NotNull
    private static BigDecimal readBalance(@Nullable Object value,
                                          @NotNull BigDecimal fallback) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number || value instanceof String) {
            try {
                return new BigDecimal(value.toString());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    private static long readLong(@Nullable Object value, long fallback) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String string) {
            try {
                return Long.parseLong(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static double readDouble(@Nullable Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String string) {
            try {
                return Double.parseDouble(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static float readFloat(@Nullable Object value, float fallback) {
        if (value instanceof Number number) {
            return number.floatValue();
        }
        if (value instanceof String string) {
            try {
                return Float.parseFloat(string.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    @Nullable
    private static UUID parseUuidOrNull(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return parseUuid(value.trim());
    }

    @Nullable
    private static UUID parseUuid(@NotNull String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            if (value.length() != 32) {
                return null;
            }
            final String dashed = value.substring(0, 8) + '-'
                    + value.substring(8, 12) + '-'
                    + value.substring(12, 16) + '-'
                    + value.substring(16, 20) + '-'
                    + value.substring(20);
            try {
                return UUID.fromString(dashed);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    @NotNull
    private static String stripExtension(@NotNull String fileName) {
        return fileName.endsWith(".yml")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    private static final class ParseContext {
        private final List<PlayerSnapshot> players = new ArrayList<>();
        private final List<HomeSnapshot> homes = new ArrayList<>();
        private final List<WarpSnapshot> warps = new ArrayList<>();
        private final List<KitSnapshot> kits = new ArrayList<>();
        private int failedFiles;
    }

    private static final class DataReadException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private DataReadException(@NotNull String message) {
            super(message);
        }

        private DataReadException(@NotNull String message, @NotNull Throwable cause) {
            super(message, cause);
        }
    }
}
