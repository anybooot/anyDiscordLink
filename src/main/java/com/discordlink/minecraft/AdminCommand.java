package com.discordlink.minecraft;

import com.discordlink.DiscordLinkPlugin;
import com.discordlink.config.ConfigManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

public final class AdminCommand implements CommandExecutor {

    private final DiscordLinkPlugin plugin;
    private final ConfigManager configManager;

    public AdminCommand(DiscordLinkPlugin plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender,
                             @NotNull Command command,
                             @NotNull String label,
                             @NotNull String[] args) {
        if (!sender.hasPermission("discordlink.admin")) {
            sender.sendMessage(configManager.getMessages().mc("no-permission"));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.reloadPluginConfig();
            sender.sendMessage(configManager.getMessages().mc("reload-success"));
            return true;
        }

        sender.sendMessage("§eUsage: §f/discordlink reload");
        return true;
    }
}
