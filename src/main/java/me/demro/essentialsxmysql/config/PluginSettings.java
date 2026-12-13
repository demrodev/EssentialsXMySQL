package me.demro.essentialsxmysql.config;

import lombok.Builder;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
@Builder
public final class PluginSettings {

    @NotNull
    private final DatabaseSettings database;

    @NotNull
    private final SyncSettings sync;

    @NotNull
    private final SourceSettings source;

    private final boolean debug;

    @Override
    public String toString() {
        return "PluginSettings(database=" + database
                + ", sync=" + sync
                + ", source=" + source
                + ", debug=" + debug + ")";
    }
}
