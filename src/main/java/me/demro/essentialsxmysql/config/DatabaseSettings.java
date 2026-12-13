package me.demro.essentialsxmysql.config;

import lombok.Builder;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;

@Getter
@Builder
public final class DatabaseSettings {

    @NotNull
    private final String host;

    private final int port;

    @NotNull
    private final String database;

    @NotNull
    private final String username;

    @NotNull
    private final String password;

    @NotNull
    private final String tablePrefix;

    private final int poolSize;

    private final long connectionTimeoutMs;

    private final boolean useSsl;

    @NotNull
    public String jdbcUrl() {
        final String hostPart = host.contains(":") && !host.startsWith("[")
                ? "[" + host + "]"
                : host;
        final boolean allowPublicKeyRetrieval = !useSsl;

        return "jdbc:mysql://" + hostPart + ":" + port + "/" + database
                + "?useSSL=" + useSsl
                + "&allowPublicKeyRetrieval=" + allowPublicKeyRetrieval
                + "&useUnicode=true"
                + "&characterEncoding=utf8"
                + "&serverTimezone=UTC"
                + "&rewriteBatchedStatements=true";
    }

    @NotNull
    public String endpoint() {
        return host + ":" + port + "/" + database;
    }

    @Override
    public String toString() {
        return "DatabaseSettings(host=" + host
                + ", port=" + port
                + ", database=" + database
                + ", username=" + username
                + ", tablePrefix=" + tablePrefix
                + ", poolSize=" + poolSize
                + ", connectionTimeoutMs=" + connectionTimeoutMs
                + ", useSsl=" + useSsl
                + ")";
    }
}
