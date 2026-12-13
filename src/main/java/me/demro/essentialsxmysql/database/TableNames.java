package me.demro.essentialsxmysql.database;

import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
public final class TableNames {

    private final String players;
    private final String homes;
    private final String warps;
    private final String kits;
    private final String syncState;

    public TableNames(@NotNull String prefix) {
        this.players = prefix + "players";
        this.homes = prefix + "homes";
        this.warps = prefix + "warps";
        this.kits = prefix + "kits";
        this.syncState = prefix + "sync_state";
    }
}
