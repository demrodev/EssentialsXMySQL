package me.demro.essentialsxmysql.util;

import org.jetbrains.annotations.Nullable;

public final class Strings {

    private Strings() {
        throw new UnsupportedOperationException("Utility class");
    }

    @Nullable
    public static String truncate(@Nullable String value, int max) {
        if (value == null) {
            return null;
        }
        if (max <= 0) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    @Nullable
    public static String emptyToNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        return value.isBlank() ? null : value;
    }

    @Nullable
    public static String playerName(@Nullable String value) {
        final String normalized = emptyToNull(value);
        return normalized == null ? null : truncate(normalized.trim(), 16);
    }
}
