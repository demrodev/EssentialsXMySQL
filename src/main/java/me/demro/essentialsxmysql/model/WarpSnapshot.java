package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

@Getter
@Builder
@ToString
public final class WarpSnapshot {

    @NotNull
    private final String name;

    @Nullable
    private final String displayName;

    @NotNull
    private final String worldId;

    @NotNull
    private final String worldName;

    private final double x;
    private final double y;
    private final double z;
    private final float yaw;
    private final float pitch;

    @Nullable
    private final UUID lastOwner;
}
