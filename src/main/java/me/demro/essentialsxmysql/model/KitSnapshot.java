package me.demro.essentialsxmysql.model;

import lombok.Builder;
import lombok.Getter;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Getter
@Builder
@ToString
public final class KitSnapshot {

    @NotNull
    private final String name;

    private final long delaySeconds;

    @Nullable
    private final String sourceFile;

    @NotNull
    private final String contentsJson;
}
