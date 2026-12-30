package com.discordlink.config;

import java.util.List;

public record PluginSettings(
        String serverName,
        boolean debug,
        int codeLength,
        String codeAlphabet,
        long codeExpiryMillis,
        long codeCooldownMillis,
        boolean warnIfNoAuthPlugin,
        List<String> knownAuthPlugins,
        String dbType,
        String sqliteFile,
        String dbHost,
        int dbPort,
        String dbName,
        String dbUsername,
        String dbPassword,
        boolean dbUseSsl,
        int poolMaxSize,
        int poolMinIdle,
        long poolConnectionTimeoutMs,
        long poolIdleTimeoutMs,
        long poolMaxLifetimeMs
) {
}
