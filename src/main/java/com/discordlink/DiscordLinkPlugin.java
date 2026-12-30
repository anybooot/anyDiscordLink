package com.discordlink;

import com.discordlink.config.ConfigManager;
import com.discordlink.database.DatabaseManager;
import com.discordlink.database.LinkRepository;
import com.discordlink.discord.DiscordBotManager;
import com.discordlink.discord.DiscordButtonListener;
import com.discordlink.discord.DiscordCommandListener;
import com.discordlink.discord.DiscordMemberListener;
import com.discordlink.discord.PersistentPanelManager;
import com.discordlink.minecraft.AdminCommand;
import com.discordlink.minecraft.LinkCommand;
import com.discordlink.minecraft.PlayerListener;
import com.discordlink.minecraft.UnlinkCommand;
import com.discordlink.service.LinkService;
import com.discordlink.service.OfflineModeChecker;
import com.discordlink.service.SyncService;
import com.discordlink.service.WebhookLogger;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;

public final class DiscordLinkPlugin extends JavaPlugin {

    private ConfigManager configManager;
    private WebhookLogger webhookLogger;
    private DatabaseManager databaseManager;
    private LinkRepository linkRepository;
    private LinkService linkService;
    private DiscordBotManager discordBotManager;
    private PersistentPanelManager persistentPanelManager;
    private SyncService syncService;

    @Override
    public void onEnable() {
        this.configManager = new ConfigManager(this);
        this.configManager.loadAll();
        this.webhookLogger = new WebhookLogger(configManager, getLogger());

        // Check offline-mode security (never warns when online-mode=true, never disables linking)
        OfflineModeChecker.check(configManager.getPluginSettings(), getLogger());

        // Initialize database
        this.databaseManager = new DatabaseManager(getDataFolder(), configManager.getPluginSettings(), getLogger());
        try {
            this.databaseManager.initialize();
        } catch (SQLException e) {
            getLogger().log(Level.SEVERE, "Failed to initialize database! Disabling DiscordLink.", e);
            webhookLogger.log("error", Map.of("reason", "Database initialization failed: " + e.getMessage()));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.linkRepository = new LinkRepository(databaseManager);
        this.linkService = new LinkService(configManager, databaseManager, linkRepository);
        this.discordBotManager = new DiscordBotManager(configManager, webhookLogger, getLogger());
        this.persistentPanelManager = new PersistentPanelManager(configManager, databaseManager, linkRepository, getLogger());
        this.syncService = new SyncService(this, configManager, databaseManager, linkRepository, discordBotManager, webhookLogger);

        this.discordBotManager.setPanelManager(persistentPanelManager);
        this.discordBotManager.setListeners(
                new DiscordButtonListener(configManager, linkService, webhookLogger),
                new DiscordCommandListener(this, configManager, linkService, syncService, webhookLogger),
                new DiscordMemberListener(configManager, syncService)
        );

        // Register Minecraft commands
        Objects.requireNonNull(getCommand("link")).setExecutor(new LinkCommand(this, configManager, linkService, syncService, webhookLogger));
        Objects.requireNonNull(getCommand("unlink")).setExecutor(new UnlinkCommand(this, configManager, linkService, webhookLogger));
        Objects.requireNonNull(getCommand("discordlink")).setExecutor(new AdminCommand(this, configManager, discordBotManager, webhookLogger));

        // Register Minecraft events
        getServer().getPluginManager().registerEvents(new PlayerListener(linkService, syncService), this);

        // Start Discord bot and periodic sync
        this.discordBotManager.start();
        this.syncService.startPeriodicSync();

        getLogger().info("DiscordLink v" + getDescription().getVersion() + " enabled.");
    }

    public void reloadPluginConfig() {
        configManager.loadAll();
        syncService.startPeriodicSync();
        discordBotManager.refreshPanelAndCommands();
    }

    @Override
    public void onDisable() {
        if (syncService != null) {
            syncService.stopPeriodicSync();
        }
        if (discordBotManager != null) {
            discordBotManager.shutdown();
        }
        if (databaseManager != null) {
            databaseManager.shutdown();
        }
        if (webhookLogger != null) {
            webhookLogger.shutdown();
        }
        getLogger().info("DiscordLink disabled cleanly.");
    }
}
