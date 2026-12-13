package me.demro.essentialsxmysql;

import lombok.Getter;
import me.demro.essentialsxmysql.bootstrap.Bootstrap;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Getter
public final class EssentialsXMySQL extends JavaPlugin {

    @Nullable
    private Bootstrap bootstrap;

    @Override
    public void onEnable() {
        bootstrap = new Bootstrap(this);
        if (!bootstrap.enable()) {
            getLogger().severe("Инициализация EssentialsXMySQL провалилась. "
                    + "Отключаю плагин.");
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (bootstrap != null) {
            bootstrap.disable();
            bootstrap = null;
        }
    }

    @NotNull
    public Bootstrap bootstrap() {
        if (bootstrap == null) {
            throw new IllegalStateException("EssentialsXMySQL ещё не инициализирован");
        }
        return bootstrap;
    }
}
