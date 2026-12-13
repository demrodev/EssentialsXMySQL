package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;

@Getter
@Builder
@ToString
public final class SyncReport {

    @NotNull
    private final Instant startedAt;

    @NotNull
    private final Instant finishedAt;

    private final long durationMs;

    private final int players;
    private final int homes;
    private final int warps;
    private final int kits;

    private final int failedFiles;

    private final boolean success;

    @Nullable
    private final String error;

    @NotNull
    public String summary() {
        return "игроков " + players
                + ", домов " + homes
                + ", варпов " + warps
                + ", китов " + kits
                + ", ошибок чтения " + failedFiles;
    }
}
