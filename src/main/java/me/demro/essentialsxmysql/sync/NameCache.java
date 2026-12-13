package me.demro.essentialsxmysql.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class NameCache {

    private NameCache() {
        throw new UnsupportedOperationException("Utility class");
    }

    @NotNull
    public static Map<UUID, String> load(@NotNull Plugin plugin, @NotNull Logger logger) {
        final Path usercache = findUsercache(plugin);
        if (usercache == null) {
            logger.fine("usercache.json не найден — имена старых игроков останутся пустыми.");
            return Map.of();
        }

        try (BufferedReader reader = Files.newBufferedReader(usercache, StandardCharsets.UTF_8)) {
            final JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonArray()) {
                logger.warning("usercache.json имеет неожиданный формат (ожидался массив).");
                return Map.of();
            }

            final JsonArray array = root.getAsJsonArray();
            final Map<UUID, String> names = new HashMap<>(array.size());
            for (JsonElement element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                final JsonObject entry = element.getAsJsonObject();
                final String uuidRaw = readString(entry, "uuid");
                final String name = readString(entry, "name");
                if (uuidRaw == null || name == null || name.isBlank()) {
                    continue;
                }
                final UUID uuid = parseUuid(uuidRaw);
                if (uuid != null) {
                    names.put(uuid, name);
                }
            }

            logger.fine("usercache.json загружен: " + names.size() + " имён.");
            return names;
        } catch (IOException | RuntimeException e) {
            logger.warning("Не удалось прочитать usercache.json: " + e.getMessage());
            logger.log(Level.FINE, "Детали чтения usercache.json", e);
            return Map.of();
        }
    }

    @Nullable
    private static Path findUsercache(@NotNull Plugin plugin) {
        final var dataFolder = plugin.getDataFolder();
        final var pluginsFolder = dataFolder.getParentFile();
        if (pluginsFolder == null) {
            return null;
        }
        final var serverFolder = pluginsFolder.getParentFile();
        if (serverFolder == null) {
            return null;
        }

        final Path candidate = serverFolder.toPath()
                .resolve("usercache.json")
                .toAbsolutePath()
                .normalize();
        return Files.isRegularFile(candidate) ? candidate : null;
    }

    @Nullable
    private static UUID parseUuid(@NotNull String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private static String readString(@NotNull JsonObject object, @NotNull String key) {        final JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        try {
            return value.getAsString();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
