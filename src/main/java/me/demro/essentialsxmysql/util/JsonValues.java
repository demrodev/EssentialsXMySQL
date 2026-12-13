package me.demro.essentialsxmysql.util;

import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class JsonValues {

    private JsonValues() {
        throw new UnsupportedOperationException("Utility class");
    }

    @Nullable
    public static Object toPlain(@Nullable Object value) {
        if (value == null
                || value instanceof String
                || value instanceof Number
                || value instanceof Boolean) {
            return value;
        }
        if (value instanceof ConfigurationSection section) {
            return sectionToMap(section);
        }
        if (value instanceof Map<?, ?> map) {
            return mapToMap(map);
        }
        if (value instanceof Iterable<?> iterable) {
            return iterableToList(iterable);
        }
        if (value.getClass().isArray()) {
            return arrayToList(value);
        }
        return String.valueOf(value);
    }

    @NotNull
    private static Map<String, Object> sectionToMap(@NotNull ConfigurationSection section) {
        final Map<String, Object> result = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            result.put(key, toPlain(section.get(key)));
        }
        return result;
    }

    @NotNull
    private static Map<String, Object> mapToMap(@NotNull Map<?, ?> map) {
        final Map<String, Object> result = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            result.put(String.valueOf(entry.getKey()), toPlain(entry.getValue()));
        }
        return result;
    }

    @NotNull
    private static List<Object> iterableToList(@NotNull Iterable<?> iterable) {
        final List<Object> result = new ArrayList<>();
        for (Object element : iterable) {
            result.add(toPlain(element));
        }
        return result;
    }

    @NotNull
    private static List<Object> arrayToList(@NotNull Object array) {
        final int length = Array.getLength(array);
        final List<Object> result = new ArrayList<>(length);
        for (int index = 0; index < length; index++) {
            result.add(toPlain(Array.get(array, index)));
        }
        return result;
    }
}
