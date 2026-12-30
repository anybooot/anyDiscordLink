package com.discordlink.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class ConfigManager {

    private final JavaPlugin plugin;
    private final Logger logger;

    private PluginSettings pluginSettings;
    private DiscordSettings discordSettings;
    private Messages messages;
    private SyncSettings syncSettings;
    private CommandSettings commandSettings;
    private WebhookSettings webhookSettings;

    public ConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
    }

    public void loadAll() {
        FileConfiguration config = loadYaml("config.yml");
        FileConfiguration discord = loadYaml("discord.yml");
        FileConfiguration messagesYaml = loadYaml("messages.yml");
        FileConfiguration sync = loadYaml("sync.yml");
        FileConfiguration commands = loadYaml("commands.yml");

        this.pluginSettings = parsePluginSettings(config);
        this.discordSettings = parseDiscordSettings(discord);
        this.messages = new Messages(messagesYaml);
        this.syncSettings = parseSyncSettings(sync);
        this.commandSettings = parseCommandSettings(commands);
        this.webhookSettings = parseWebhookSettings(config);

        validate();
    }

    private FileConfiguration loadYaml(String fileName) {
        File file = new File(plugin.getDataFolder(), fileName);
        if (!file.exists()) {
            plugin.saveResource(fileName, false);
        }
        return YamlConfiguration.loadConfiguration(file);
    }

    private PluginSettings parsePluginSettings(FileConfiguration c) {
        long expiryMin = Math.max(1, c.getLong("linking.code-expiry-minutes", 15));
        long cooldownMin = Math.max(expiryMin, c.getLong("linking.code-cooldown-minutes", 20));
        return new PluginSettings(
                c.getString("server-name", "My Minecraft Server"),
                c.getBoolean("debug", false),
                Math.max(4, c.getInt("linking.code-length", 6)),
                c.getString("linking.code-alphabet", "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"),
                expiryMin * 60_000L,
                cooldownMin * 60_000L,
                c.getBoolean("offline-mode.warn-if-no-auth-plugin", true),
                c.getStringList("offline-mode.known-auth-plugins"),
                c.getString("database.type", "sqlite").trim().toLowerCase(),
                c.getString("database.sqlite-file", "discordlink.db"),
                c.getString("database.host", "127.0.0.1"),
                c.getInt("database.port", 3306),
                c.getString("database.database", "discordlink"),
                c.getString("database.username", "root"),
                c.getString("database.password", ""),
                c.getBoolean("database.use-ssl", false),
                Math.max(1, c.getInt("database.pool.maximum-pool-size", 10)),
                Math.max(1, c.getInt("database.pool.minimum-idle", 2)),
                Math.max(1000, c.getLong("database.pool.connection-timeout-ms", 10000)),
                Math.max(10000, c.getLong("database.pool.idle-timeout-ms", 600000)),
                Math.max(30000, c.getLong("database.pool.max-lifetime-ms", 1800000))
        );
    }

    private DiscordSettings parseDiscordSettings(FileConfiguration d) {
        String envToken = System.getenv("DISCORDLINK_BOT_TOKEN");
        String fileToken = d.getString("bot-token", "").trim();
        String effectiveToken = (envToken != null && !envToken.isBlank()) ? envToken.trim() : fileToken;

        return new DiscordSettings(
                effectiveToken,
                d.getString("guild-id", "").trim(),
                d.getString("admin-role-id", "").trim(),
                d.getString("activity.type", "PLAYING").trim().toUpperCase(),
                d.getString("activity.text", "Minecraft | /link"),
                d.getBoolean("panel.enabled", true),
                d.getString("panel.channel-id", "").trim(),
                d.getBoolean("panel.use-embed", true),
                d.getString("panel.content", "Click the button below to link your account.\n\n— {server_name}"),
                d.getString("panel.embed.title", "Account Linking"),
                d.getString("panel.embed.description", "Click the button below to generate a linking code."),
                d.getString("panel.embed.color", "#5865F2"),
                d.getString("panel.embed.footer", "{server_name}"),
                d.getString("panel.embed.image-url", "").trim(),
                d.getString("panel.embed.thumbnail-url", "").trim(),
                d.getString("panel.button.text", "Link Account"),
                d.getString("panel.button.style", "PRIMARY").trim().toUpperCase(),
                d.getString("panel.button.emoji", "").trim()
        );
    }

    private SyncSettings parseSyncSettings(FileConfiguration s) {
        List<SyncSettings.McToDiscordMapping> mcToDiscord = new ArrayList<>();
        ConfigurationSection m2dSec = s.getConfigurationSection("minecraft-to-discord.mappings");
        if (m2dSec != null) {
            for (String key : m2dSec.getKeys(false)) {
                ConfigurationSection entry = m2dSec.getConfigurationSection(key);
                if (entry == null) continue;
                String perm = entry.getString("permission", "").trim();
                List<String> roles = entry.getStringList("discord-roles").stream()
                        .map(String::trim)
                        .filter(r -> !r.isEmpty() && !isPlaceholderId(r))
                        .toList();
                if (!perm.isEmpty() && !roles.isEmpty()) {
                    mcToDiscord.add(new SyncSettings.McToDiscordMapping(key, perm, roles));
                }
            }
        }

        List<SyncSettings.DiscordToMcMapping> discordToMc = new ArrayList<>();
        ConfigurationSection d2mSec = s.getConfigurationSection("discord-to-minecraft.mappings");
        if (d2mSec != null) {
            for (String key : d2mSec.getKeys(false)) {
                ConfigurationSection entry = d2mSec.getConfigurationSection(key);
                if (entry == null) continue;
                String roleId = entry.getString("discord-role-id", "").trim();
                List<String> addCmds = entry.getStringList("add-commands");
                List<String> removeCmds = entry.getStringList("remove-commands");
                if (!roleId.isEmpty() && !isPlaceholderId(roleId)) {
                    discordToMc.add(new SyncSettings.DiscordToMcMapping(key, roleId, addCmds, removeCmds));
                }
            }
        }

        return new SyncSettings(
                s.getBoolean("enabled", true),
                Math.max(0, s.getInt("periodic-interval-seconds", 300)),
                s.getBoolean("restore-roles-on-rejoin", true),
                s.getBoolean("minecraft-to-discord.enabled", true),
                mcToDiscord,
                s.getBoolean("discord-to-minecraft.enabled", true),
                discordToMc
        );
    }

    private CommandSettings parseCommandSettings(FileConfiguration c) {
        return new CommandSettings(
                c.getBoolean("are-you-linked.enabled", true),
                c.getString("are-you-linked.name", "are-you-linked").trim().toLowerCase(),
                c.getString("are-you-linked.description", "Check whether a Discord user is linked to a Minecraft account."),
                c.getString("are-you-linked.user-option-description", "The Discord user to check."),
                c.getBoolean("alink.enabled", true),
                c.getString("alink.name", "alink").trim().toLowerCase(),
                c.getString("alink.description", "Force-link a Discord user to a Minecraft player."),
                c.getString("alink.user-option-description", "The Discord user to link."),
                c.getString("alink.player-option-description", "The Minecraft username to link."),
                c.getBoolean("aunlink.enabled", true),
                c.getString("aunlink.name", "aunlink").trim().toLowerCase(),
                c.getString("aunlink.description", "Force-unlink a Discord user and a Minecraft player."),
                c.getString("aunlink.user-option-description", "The Discord user to unlink."),
                c.getString("aunlink.player-option-description", "The Minecraft username to unlink.")
        );
    }

    private void validate() {
        String dbType = pluginSettings.dbType();
        if (!dbType.equals("sqlite") && !dbType.equals("mysql") && !dbType.equals("mariadb")) {
            logger.warning("Invalid database.type '" + dbType + "' in config.yml. Falling back to sqlite.");
        }
        String token = discordSettings.botToken();
        if (token.isBlank() || token.equalsIgnoreCase("PUT_YOUR_BOT_TOKEN_HERE")) {
            logger.warning("Discord bot token is not configured in discord.yml (or DISCORDLINK_BOT_TOKEN env var). The Discord bot will not start until configured.");
        }
        if (isPlaceholderId(discordSettings.guildId())) {
            logger.warning("discord.yml 'guild-id' is not configured. Slash commands and role sync require a valid guild ID.");
        }
        if (isPlaceholderId(discordSettings.adminRoleId())) {
            logger.warning("discord.yml 'admin-role-id' is not configured. Admin Discord commands will deny everyone until configured.");
        }
        if (discordSettings.panelEnabled() && isPlaceholderId(discordSettings.panelChannelId())) {
            logger.warning("discord.yml 'panel.channel-id' is not configured. Persistent linking panel will not be posted.");
        }
    }

    public static boolean isPlaceholderId(String id) {
        return id == null || id.isBlank() || id.equals("000000000000000000");
    }

    public PluginSettings getPluginSettings() {
        return pluginSettings;
    }

    public DiscordSettings getDiscordSettings() {
        return discordSettings;
    }

    public Messages getMessages() {
        return messages;
    }

    public SyncSettings getSyncSettings() {
        return syncSettings;
    }

    private WebhookSettings parseWebhookSettings(FileConfiguration c) {
        String envUrl = System.getenv("DISCORDLINK_WEBHOOK_URL");
        String fileUrl = c.getString("logs.url", "").trim();
        String effectiveUrl = (envUrl != null && !envUrl.isBlank()) ? envUrl.trim() : fileUrl;

        Map<String, WebhookSettings.EventConfig> events = new HashMap<>();
        ConfigurationSection evSec = c.getConfigurationSection("logs.events");
        if (evSec != null) {
            for (String key : evSec.getKeys(false)) {
                ConfigurationSection entry = evSec.getConfigurationSection(key);
                if (entry == null) continue;
                events.put(key, new WebhookSettings.EventConfig(
                        entry.getBoolean("enabled", true),
                        entry.getString("color", "#5865F2"),
                        entry.getString("title", key),
                        entry.getString("description", "{reason}")
                ));
            }
        }

        return new WebhookSettings(
                c.getBoolean("logs.enabled", false),
                effectiveUrl,
                c.getBoolean("logs.include-timestamp", true),
                c.getString("logs.footer", "{server_name} • DiscordLink Logs"),
                events
        );
    }

    public CommandSettings getCommandSettings() {
        return commandSettings;
    }

    public WebhookSettings getWebhookSettings() {
        return webhookSettings;
    }
}
