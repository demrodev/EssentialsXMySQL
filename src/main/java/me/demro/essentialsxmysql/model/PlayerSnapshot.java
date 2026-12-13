package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
@ToString
public final class PlayerSnapshot {

    @NotNull
    private final UUID uuid;

    @Nullable
    private final String name;

    @NotNull
    private final BigDecimal balance;

    @Nullable
    private final String nickname;

    private final boolean muted;

    private final boolean jailed;

    private final boolean godMode;

    private final boolean flyMode;

    private final int homesCount;

    @Nullable
    private final Instant lastLogin;

    @Nullable
    private final Instant lastLogout;
}
