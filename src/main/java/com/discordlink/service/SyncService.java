package com.discordlink.service;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.SyncSettings;
import com.discordlink.database.DatabaseManager;
import com.discordlink.database.LinkRepository;
import com.discordlink.discord.DiscordBotManager;
import com.discordlink.model.LinkedAccount;
import com.discordlink.util.TextUtil;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public final class SyncService {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final DatabaseManager db;
    private final LinkRepository repository;
    private final DiscordBotManager botManager;
    private final WebhookLogger webhookLogger;
    private final Logger logger;

    // Loop prevention guard: tracks Discord user IDs currently being modified by MC->Discord sync.
    private final Set<String> syncingDiscordUsers = ConcurrentHashMap.newKeySet();

    private BukkitTask periodicTask;

    public SyncService(JavaPlugin plugin,
                       ConfigManager configManager,
                       DatabaseManager db,
                       LinkRepository repository,
                       DiscordBotManager botManager,
                       WebhookLogger webhookLogger) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.db = db;
        this.repository = repository;
        this.botManager = botManager;
        this.webhookLogger = webhookLogger;
        this.logger = plugin.getLogger();
    }

    public void startPeriodicSync() {
        stopPeriodicSync();
        SyncSettings sync = configManager.getSyncSettings();
        if (!sync.enabled() || sync.periodicIntervalSeconds() <= 0) {
            return;
        }
        long ticks = sync.periodicIntervalSeconds() * 20L;
        this.periodicTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                syncPlayerToDiscord(player);
            }
        }, ticks, ticks);
    }

    public void stopPeriodicSync() {
        if (periodicTask != null) {
            periodicTask.cancel();
            periodicTask = null;
        }
    }

    public void syncPlayerToDiscord(Player player) {
        SyncSettings sync = configManager.getSyncSettings();
        if (!sync.enabled() || !sync.mcToDiscordEnabled()) {
            return;
        }

        // Snapshot permission states on the main thread
        List<SyncSettings.McToDiscordMapping> mappings = sync.mcToDiscordMappings();
        if (mappings.isEmpty()) {
            return;
        }
        Map<String, Boolean> hasPermissionMap = new java.util.HashMap<>();
        for (SyncSettings.McToDiscordMapping mapping : mappings) {
            hasPermissionMap.put(mapping.id(), player.hasPermission(mapping.permission()));
        }

        db.supplyAsync(() -> repository.findByMinecraftUuid(player.getUniqueId()))
                .thenAccept(opt -> opt.ifPresent(account -> applyRolesToDiscord(account.discordId(), mappings, hasPermissionMap)));
    }

    private void applyRolesToDiscord(String discordId,
                                     List<SyncSettings.McToDiscordMapping> mappings,
                                     Map<String, Boolean> hasPermissionMap) {
        Guild guild = botManager.getConfiguredGuild();
        if (guild == null) {
            return;
        }

        guild.retrieveMemberById(discordId).queue(member -> {
            if (member == null) {
                return;
            }
            if (!syncingDiscordUsers.add(discordId)) {
                return;
            }
            try {
                for (SyncSettings.McToDiscordMapping mapping : mappings) {
                    boolean shouldHave = Boolean.TRUE.equals(hasPermissionMap.get(mapping.id()));
                    for (String roleId : mapping.discordRoles()) {
                        Role role = guild.getRoleById(roleId);
                        if (role == null) {
                            continue;
                        }
                        boolean hasRole = member.getRoles().contains(role);
                        if (shouldHave && !hasRole) {
                            guild.addRoleToMember(member, role).queue(
                                    ok -> {
                                        debug("Added Discord role " + roleId + " to " + discordId);
                                        webhookLogger.log("role-sync", Map.of(
                                                "discord_tag", member.getUser().getName(),
                                                "discord_id", discordId,
                                                "role_id", roleId,
                                                "action", "ADDED"
                                        ));
                                    },
                                    err -> logger.warning("Failed to add Discord role " + roleId + " to " + discordId + ": " + err.getMessage())
                            );
                        } else if (!shouldHave && hasRole) {
                            guild.removeRoleFromMember(member, role).queue(
                                    ok -> {
                                        debug("Removed Discord role " + roleId + " from " + discordId);
                                        webhookLogger.log("role-sync", Map.of(
                                                "discord_tag", member.getUser().getName(),
                                                "discord_id", discordId,
                                                "role_id", roleId,
                                                "action", "REMOVED"
                                        ));
                                    },
                                    err -> logger.warning("Failed to remove Discord role " + roleId + " from " + discordId + ": " + err.getMessage())
                            );
                        }
                    }
                }
            } finally {
                // Release guard after a short delay to absorb incoming role update events
                Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, () -> syncingDiscordUsers.remove(discordId), 40L);
            }
        }, err -> debug("Member " + discordId + " not found in guild during role sync."));
    }

    public void handleDiscordRoleChange(String discordId, List<Role> addedRoles, List<Role> removedRoles) {
        SyncSettings sync = configManager.getSyncSettings();
        if (!sync.enabled() || !sync.discordToMcEnabled()) {
            return;
        }
        if (syncingDiscordUsers.contains(discordId)) {
            debug("Ignoring Discord role event for " + discordId + " (loop prevention guard active).");
            return;
        }

        db.supplyAsync(() -> repository.findByDiscordId(discordId)).thenAccept(opt -> {
            if (opt.isEmpty()) {
                return;
            }
            LinkedAccount account = opt.get();
            for (SyncSettings.DiscordToMcMapping mapping : sync.discordToMcMappings()) {
                boolean added = addedRoles.stream().anyMatch(r -> r.getId().equals(mapping.discordRoleId()));
                boolean removed = removedRoles.stream().anyMatch(r -> r.getId().equals(mapping.discordRoleId()));
                if (added) {
                    dispatchCommands(mapping.addCommands(), account, mapping.discordRoleId());
                }
                if (removed) {
                    dispatchCommands(mapping.removeCommands(), account, mapping.discordRoleId());
                }
            }
        });
    }

    public void restoreRolesOnRejoin(Member member) {
        SyncSettings sync = configManager.getSyncSettings();
        if (!sync.enabled() || !sync.restoreRolesOnRejoin() || !sync.mcToDiscordEnabled()) {
            return;
        }
        db.supplyAsync(() -> repository.findByDiscordId(member.getId())).thenAccept(opt -> {
            if (opt.isEmpty()) {
                return;
            }
            LinkedAccount account = opt.get();
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player online = Bukkit.getPlayer(account.minecraftUuid());
                if (online != null && online.isOnline()) {
                    syncPlayerToDiscord(online);
                }
            });
        });
    }

    private void dispatchCommands(List<String> commands, LinkedAccount account, String roleId) {
        if (commands == null || commands.isEmpty()) {
            return;
        }
        Map<String, String> placeholders = Map.of(
                "player", account.minecraftUsername(),
                "uuid", account.minecraftUuid().toString(),
                "discord_id", account.discordId(),
                "role_id", roleId
        );
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (String raw : commands) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String cmd = TextUtil.replace(raw, placeholders);
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                debug("Executed sync command: " + cmd);
            }
        });
    }

    private void debug(String msg) {
        if (configManager.getPluginSettings().debug()) {
            logger.info("[DEBUG] " + msg);
        }
    }
}
