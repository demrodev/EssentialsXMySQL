package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;

import java.util.List;

@Getter
@Builder
@ToString
public final class EssentialsSnapshot {

    @Builder.Default
    @NotNull
    private final List<PlayerSnapshot> players = List.of();

    @Builder.Default
    @NotNull
    private final List<HomeSnapshot> homes = List.of();

    @Builder.Default
    @NotNull
    private final List<WarpSnapshot> warps = List.of();

    @Builder.Default
    @NotNull
    private final List<KitSnapshot> kits = List.of();

    private final boolean playersAvailable;

    private final boolean warpsAvailable;

    private final boolean kitsAvailable;

    private final int failedFiles;

    public boolean isAnyDataAvailable() {
        return playersAvailable || warpsAvailable || kitsAvailable;
    }
}
