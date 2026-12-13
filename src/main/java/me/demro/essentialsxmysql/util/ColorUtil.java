package me.demro.essentialsxmysql.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class ColorUtil {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexCharacter('#')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private ColorUtil() {
        throw new UnsupportedOperationException("Utility class");
    }

    @NotNull
    public static Component color(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        return LEGACY.deserialize(text.replace('§', '&'));
    }

    public static void send(@NotNull CommandSender sender, @Nullable String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        sender.sendMessage(color(text));
    }
}
