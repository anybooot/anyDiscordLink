package com.discordlink.database;

import com.discordlink.config.PluginSettings;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DatabaseManager {

    private final File dataFolder;
    private final PluginSettings settings;
    private final Logger logger;
    private final ExecutorService executor;

    private HikariDataSource dataSource;
    private boolean sqlite;

    public DatabaseManager(File dataFolder, PluginSettings settings, Logger logger) {
        this.dataFolder = dataFolder;
        this.settings = settings;
        this.logger = logger;
        this.executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "DiscordLink-DB");
            t.setDaemon(true);
            return t;
        });
    }

    public void initialize() throws SQLException {
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        String type = settings.dbType();
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("DiscordLink-Pool");
        hikari.setConnectionTimeout(settings.poolConnectionTimeoutMs());
        hikari.setIdleTimeout(settings.poolIdleTimeoutMs());
        hikari.setMaxLifetime(settings.poolMaxLifetimeMs());

        if ("mysql".equals(type)) {
            this.sqlite = false;
            hikari.setDriverClassName("com.mysql.cj.jdbc.Driver");
            hikari.setJdbcUrl("jdbc:mysql://" + settings.dbHost() + ":" + settings.dbPort()
                    + "/" + settings.dbName() + "?useSSL=" + settings.dbUseSsl()
                    + "&characterEncoding=utf8&useUnicode=true&allowPublicKeyRetrieval=true");
            hikari.setUsername(settings.dbUsername());
            hikari.setPassword(settings.dbPassword());
            hikari.setMaximumPoolSize(settings.poolMaxSize());
            hikari.setMinimumIdle(settings.poolMinIdle());
        } else if ("mariadb".equals(type)) {
            this.sqlite = false;
            hikari.setDriverClassName("org.mariadb.jdbc.Driver");
            hikari.setJdbcUrl("jdbc:mariadb://" + settings.dbHost() + ":" + settings.dbPort()
                    + "/" + settings.dbName() + "?useSsl=" + settings.dbUseSsl());
            hikari.setUsername(settings.dbUsername());
            hikari.setPassword(settings.dbPassword());
            hikari.setMaximumPoolSize(settings.poolMaxSize());
            hikari.setMinimumIdle(settings.poolMinIdle());
        } else {
            this.sqlite = true;
            File dbFile = new File(dataFolder, settings.sqliteFile());
            hikari.setDriverClassName("org.sqlite.JDBC");
            hikari.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
            hikari.setMaximumPoolSize(1);
            hikari.setMinimumIdle(1);
            hikari.setConnectionTestQuery("SELECT 1");
        }

        this.dataSource = new HikariDataSource(hikari);
        runMigrations();
        logger.info("Connected to " + (sqlite ? "SQLite" : type.toUpperCase()) + " database successfully.");
    }

    private void runMigrations() throws SQLException {
        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            if (sqlite) {
                stmt.execute("PRAGMA journal_mode=WAL;");
                stmt.execute("PRAGMA foreign_keys=ON;");
            }

            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS dl_schema_version (
                        version INT PRIMARY KEY,
                        applied_at BIGINT NOT NULL
                    )
                    """);

            // Linked accounts table
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS dl_accounts (
                        discord_id VARCHAR(32) NOT NULL UNIQUE,
                        minecraft_uuid VARCHAR(36) NOT NULL UNIQUE,
                        minecraft_username VARCHAR(32) NOT NULL,
                        linked_at BIGINT NOT NULL,
                        PRIMARY KEY (discord_id)
                    )
                    """);

            // Linking codes table
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS dl_codes (
                        code VARCHAR(32) NOT NULL,
                        discord_id VARCHAR(32) NOT NULL,
                        created_at BIGINT NOT NULL,
                        expires_at BIGINT NOT NULL,
                        used INT NOT NULL DEFAULT 0,
                        PRIMARY KEY (code)
                    )
                    """);

            // Cooldowns table
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS dl_cooldowns (
                        discord_id VARCHAR(32) NOT NULL,
                        next_allowed_at BIGINT NOT NULL,
                        PRIMARY KEY (discord_id)
                    )
                    """);

            // Persistent bot state table (stores persistent panel message ID, etc.)
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS dl_state (
                        state_key VARCHAR(64) NOT NULL,
                        state_value VARCHAR(255) NOT NULL,
                        PRIMARY KEY (state_key)
                    )
                    """);
        }
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    public boolean isSqlite() {
        return sqlite;
    }

    public <T> CompletableFuture<T> supplyAsync(Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return supplier.get();
            } catch (Exception e) {
                logger.log(Level.SEVERE, "Async database operation failed", e);
                throw e;
            }
        }, executor);
    }

    public CompletableFuture<Void> runAsync(Runnable runnable) {
        return CompletableFuture.runAsync(() -> {
            try {
                runnable.run();
            } catch (Exception e) {
                logger.log(Level.SEVERE, "Async database operation failed", e);
                throw e;
            }
        }, executor);
    }

    public void shutdown() {
        executor.shutdown();
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
