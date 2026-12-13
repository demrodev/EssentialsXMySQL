package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

@Getter
@Builder
@ToString
public final class HomeSnapshot {

    @NotNull
    private final UUID playerId;

    @NotNull
    private final String name;

    @NotNull
    private final String worldId;

    @NotNull
    private final String worldName;

    private final double x;
    private final double y;
    private final double z;
    private final float yaw;
    private final float pitch;
}
