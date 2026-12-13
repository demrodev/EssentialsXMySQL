package me.demro.essentialsxmysql.config;

import lombok.Builder;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
@Builder
public final class SyncSettings {

    private final boolean enabled;

    private final long intervalSeconds;

    private final long initialDelaySeconds;

    private final int batchSize;

    private final boolean deleteMissing;

    private final boolean logSuccessfulSyncs;

    private final boolean players;

    private final boolean warps;

    private final boolean kits;

    public boolean hasAnySection() {
        return players || warps || kits;
    }

    public boolean isPlayersEnabled() {
        return players;
    }

    public boolean isWarpsEnabled() {
        return warps;
    }

    public boolean isKitsEnabled() {
        return kits;
    }

    @NotNull
    public String intervalDescription() {
        return intervalSeconds + " сек";
    }
}
