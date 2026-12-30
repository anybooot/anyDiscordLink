package com.discordlink.minecraft;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.Messages;
import com.discordlink.service.LinkService;
import com.discordlink.service.WebhookLogger;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

public final class UnlinkCommand implements CommandExecutor {

    private final JavaPlugin plugin;
    private final ConfigManager configManager;
    private final LinkService linkService;
    private final WebhookLogger webhookLogger;

    public UnlinkCommand(JavaPlugin plugin, ConfigManager configManager, LinkService linkService, WebhookLogger webhookLogger) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.linkService = linkService;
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

        if (!player.hasPermission("discordlink.unlink")) {
            player.sendMessage(messages.mc("no-permission"));
            return true;
        }

        linkService.unlinkByMinecraftUuid(player.getUniqueId()).whenComplete((removed, err) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (err != null) {
                        player.sendMessage(messages.mc("unlink-error"));
                        webhookLogger.log("error", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString(),
                                "reason", "Unlink error: " + err.getMessage()
                        ));
                        return;
                    }
                    if (Boolean.TRUE.equals(removed)) {
                        player.sendMessage(messages.mc("unlink-success"));
                        webhookLogger.log("unlink-success", Map.of(
                                "player", player.getName(),
                                "uuid", player.getUniqueId().toString()
                        ));
                    } else {
                        player.sendMessage(messages.mc("unlink-not-linked"));
                    }
                })
        );

        return true;
    }
}
