package com.discordlink.discord;

import com.discordlink.config.CommandSettings;
import com.discordlink.config.ConfigManager;
import com.discordlink.config.Messages;
import com.discordlink.service.LinkService;
import com.discordlink.service.SyncService;
import com.discordlink.service.WebhookLogger;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

public final class DiscordCommandListener extends ListenerAdapter {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final LinkService linkService;
    private final SyncService syncService;
    private final WebhookLogger webhookLogger;

    public DiscordCommandListener(JavaPlugin plugin,
                                  ConfigManager configManager,
                                  LinkService linkService,
                                  SyncService syncService,
                                  WebhookLogger webhookLogger) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.linkService = linkService;
        this.syncService = syncService;
        this.webhookLogger = webhookLogger;
    }

    @Override
    public void onSlashCommandInteraction(@NotNull SlashCommandInteractionEvent event) {
        Messages messages = configManager.getMessages();
        CommandSettings cmd = configManager.getCommandSettings();

        if (event.getMember() == null || event.getGuild() == null) {
            event.reply(messages.discord("guild-only")).setEphemeral(true).queue();
            return;
        }

        if (!hasAdminRole(event.getMember())) {
            event.reply(messages.discord("no-permission")).setEphemeral(true).queue();
            return;
        }

        String name = event.getName();
        if (name.equalsIgnoreCase(cmd.areYouLinkedName())) {
            handleAreYouLinked(event, messages);
        } else if (name.equalsIgnoreCase(cmd.alinkName())) {
            handleAdminLink(event, messages);
        } else if (name.equalsIgnoreCase(cmd.aunlinkName())) {
            handleAdminUnlink(event, messages);
        }
    }

    private void handleAreYouLinked(SlashCommandInteractionEvent event, Messages messages) {
        User target = event.getOption("user").getAsUser();
        event.deferReply(true).queue();

        linkService.findByDiscordId(target.getId()).whenComplete((opt, err) -> {
            if (err != null) {
                event.getHook().editOriginal(messages.discord("generic-error")).queue();
                return;
            }
            if (opt.isPresent()) {
                event.getHook().editOriginal(messages.discord("are-you-linked-yes", Map.of(
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", opt.get().minecraftUsername(),
                        "uuid", opt.get().minecraftUuid().toString()
                ))).queue();
            } else {
                event.getHook().editOriginal(messages.discord("are-you-linked-no", Map.of(
                        "discord_tag", target.getName(),
                        "discord_id", target.getId()
                ))).queue();
            }
        });
    }

    private void handleAdminLink(SlashCommandInteractionEvent event, Messages messages) {
        User target = event.getOption("user").getAsUser();
        String playerName = event.getOption("player").getAsString().trim();
        event.deferReply(true).queue();

        OfflinePlayer offlinePlayer = resolveOfflinePlayer(playerName);
        if (offlinePlayer == null) {
            event.getHook().editOriginal(messages.discord("alink-player-not-found", Map.of("player", playerName))).queue();
            return;
        }

        String resolvedName = offlinePlayer.getName() != null ? offlinePlayer.getName() : playerName;
        linkService.forceLink(target.getId(), offlinePlayer.getUniqueId(), resolvedName).whenComplete((success, err) -> {
            if (err != null) {
                event.getHook().editOriginal(messages.discord("generic-error")).queue();
                return;
            }
            if (Boolean.TRUE.equals(success)) {
                event.getHook().editOriginal(messages.discord("alink-success", Map.of(
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName,
                        "uuid", offlinePlayer.getUniqueId().toString()
                ))).queue();
                webhookLogger.log("admin-link-success", Map.of(
                        "admin_tag", event.getUser().getName(),
                        "admin_id", event.getUser().getId(),
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName,
                        "uuid", offlinePlayer.getUniqueId().toString()
                ));
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player online = Bukkit.getPlayer(offlinePlayer.getUniqueId());
                    if (online != null && online.isOnline()) {
                        syncService.syncPlayerToDiscord(online);
                    }
                });
            } else {
                event.getHook().editOriginal(messages.discord("alink-already-linked", Map.of(
                        "discord_tag", target.getName(),
                        "player", resolvedName
                ))).queue();
                webhookLogger.log("already-linked", Map.of(
                        "admin_tag", event.getUser().getName(),
                        "admin_id", event.getUser().getId(),
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName,
                        "uuid", offlinePlayer.getUniqueId().toString(),
                        "reason", "Admin link failed: account already linked."
                ));
            }
        });
    }

    private void handleAdminUnlink(SlashCommandInteractionEvent event, Messages messages) {
        User target = event.getOption("user").getAsUser();
        String playerName = event.getOption("player").getAsString().trim();
        event.deferReply(true).queue();

        OfflinePlayer offlinePlayer = resolveOfflinePlayer(playerName);
        if (offlinePlayer == null) {
            event.getHook().editOriginal(messages.discord("alink-player-not-found", Map.of("player", playerName))).queue();
            return;
        }

        String resolvedName = offlinePlayer.getName() != null ? offlinePlayer.getName() : playerName;
        linkService.forceUnlink(target.getId(), offlinePlayer.getUniqueId()).whenComplete((success, err) -> {
            if (err != null) {
                event.getHook().editOriginal(messages.discord("generic-error")).queue();
                return;
            }
            if (Boolean.TRUE.equals(success)) {
                event.getHook().editOriginal(messages.discord("aunlink-success", Map.of(
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName,
                        "uuid", offlinePlayer.getUniqueId().toString()
                ))).queue();
                webhookLogger.log("admin-unlink-success", Map.of(
                        "admin_tag", event.getUser().getName(),
                        "admin_id", event.getUser().getId(),
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName,
                        "uuid", offlinePlayer.getUniqueId().toString()
                ));
            } else {
                event.getHook().editOriginal(messages.discord("aunlink-not-linked", Map.of(
                        "discord_tag", target.getName(),
                        "discord_id", target.getId(),
                        "player", resolvedName
                ))).queue();
            }
        });
    }

    private boolean hasAdminRole(Member member) {
        String adminRoleId = configManager.getDiscordSettings().adminRoleId();
        if (ConfigManager.isPlaceholderId(adminRoleId)) {
            return false;
        }
        return member.getRoles().stream().anyMatch(r -> r.getId().equals(adminRoleId));
    }

    @SuppressWarnings("deprecation")
    private OfflinePlayer resolveOfflinePlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayer(name);
        return (cached.hasPlayedBefore() || cached.isOnline()) ? cached : null;
    }
}
