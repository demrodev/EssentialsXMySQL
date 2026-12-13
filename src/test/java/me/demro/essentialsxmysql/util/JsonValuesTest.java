package me.demro.essentialsxmysql.util;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonValuesTest {

    @Test
    void keepsNestedSectionsAsObjects() {
        final YamlConfiguration configuration = new YamlConfiguration();
        try {
            configuration.loadFromString("""
                    kits:
                      starter:
                        delay: 60
                        items:
                          - 'STONE:16'
                        meta:
                          permission: kit.starter
                          flags:
                            - vip
                    """);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        final ConfigurationSection kit = configuration
                .getConfigurationSection("kits.starter");
        final String json = new Gson().toJson(
                JsonValues.toPlain(kit.getValues(false)));
        final JsonObject root = JsonParser.parseString(json).getAsJsonObject();

        assertEquals(60, root.get("delay").getAsInt());
        assertTrue(root.get("items").isJsonArray());
        assertEquals("kit.starter",
                root.getAsJsonObject("meta").get("permission").getAsString());
        assertTrue(root.getAsJsonObject("meta").get("flags").isJsonArray());
        assertFalse(json.contains("MemorySection"));
    }

    @Test
    void convertsMapsAndArrays() {
        final Object converted = JsonValues.toPlain(new Object[]{
                "value", 42, new int[]{1, 2}
        });

        assertEquals("[value, 42, [1, 2]]", converted.toString());
    }

    @Test
    void keepsNull() {
        assertNull(JsonValues.toPlain(null));
    }
}
