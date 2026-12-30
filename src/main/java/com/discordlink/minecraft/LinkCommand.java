package com.discordlink.minecraft;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.Messages;
import com.discordlink.service.LinkService;
import com.discordlink.service.SyncService;
import com.discordlink.service.WebhookLogger;
import com.discordlink.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

public final class LinkCommand implements CommandExecutor {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final LinkService linkService;
    private final SyncService syncService;
    private final WebhookLogger webhookLogger;

    public LinkCommand(JavaPlugin plugin,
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
    public boolean onCommand(@NotNull CommandSender sender,
                             @NotNull Command command,
                             @NotNull String label,
                             @NotNull String[] args) {
        Messages messages = configManager.getMessages();

        if (!(sender instanceof Player player)) {
            sender.sendMessage(messages.mc("players-only"));
            return true;
        }

        if (!player.hasPermission("discordlink.link")) {
            player.sendMessage(messages.mc("no-permission"));
            return true;
        }

        if (args.length != 1) {
            player.sendMessage(messages.mc("link-usage"));
            return true;
        }

        String code = args[0].trim();
        linkService.redeemCode(code, player.getUniqueId(), player.getName()).whenComplete((result, err) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (err != null) {
                        player.sendMessage(messages.mc("link-error"));
                        webhookLogger.log("error", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "reason", "Link error: " + err.getMessage()
                        ));
                        return;
                    }
                    if (result instanceof LinkService.LinkAttemptResult.Success success) {
                        player.sendMessage(messages.mc("link-success", Map.of(
                                "discord_id", success.account().discordId()
                        )));
                        webhookLogger.log("link-success", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "discord_id", success.account().discordId()
                        ));
                        syncService.syncPlayerToDiscord(player);
                    } else if (result instanceof LinkService.LinkAttemptResult.InvalidOrUsed) {
                        player.sendMessage(messages.mc("link-invalid-code"));
                        webhookLogger.log("code-invalid-or-expired", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "reason", "Invalid or already-used linking code."
                        ));
                    } else if (result instanceof LinkService.LinkAttemptResult.Expired expired) {
                        player.sendMessage(messages.mc("link-expired-code", Map.of(
                                "cooldown", TimeUtil.formatDuration(expired.remainingCooldownMillis())
                        )));
                        webhookLogger.log("code-invalid-or-expired", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "reason", "Expired linking code."
                        ));
                    } else if (result instanceof LinkService.LinkAttemptResult.MinecraftAlreadyLinked mcLinked) {
                        player.sendMessage(messages.mc("link-already-linked-mc"));
                        webhookLogger.log("already-linked", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "discord_id", mcLinked.existing().discordId(),
                                "reason", "Minecraft account is already linked."
                        ));
                    } else if (result instanceof LinkService.LinkAttemptResult.DiscordAlreadyLinked dcLinked) {
                        player.sendMessage(messages.mc("link-already-linked-discord"));
                        webhookLogger.log("already-linked", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "discord_id", dcLinked.existing().discordId(),
                                "reason", "Discord account is already linked to another Minecraft account."
                        ));
                    }
                })
        );

        return true;
    }
}
