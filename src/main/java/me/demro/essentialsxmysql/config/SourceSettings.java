package me.demro.essentialsxmysql.config;

import lombok.Builder;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
@Builder
public final class SourceSettings {

    @NotNull
    private final String essentialsFolder;

    private final boolean resolveNames;

    private final long minFileAgeSeconds;

    @Override
    public String toString() {
        return "SourceSettings(essentialsFolder=" + essentialsFolder
                + ", resolveNames=" + resolveNames
                + ", minFileAgeSeconds=" + minFileAgeSeconds + ")";
    }
}
