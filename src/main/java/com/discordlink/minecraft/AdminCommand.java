package com.discordlink.minecraft;

import com.discordlink.DiscordLinkPlugin;
import com.discordlink.config.ConfigManager;
import com.discordlink.discord.DiscordBotManager;
import com.discordlink.service.WebhookLogger;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

public final class AdminCommand implements CommandExecutor {

    private static final String TEST_MESSAGE = "[anyDiscordLink Test] This is a diagnostic test message from the Minecraft server.";

    private final DiscordLinkPlugin plugin;
    private final ConfigManager configManager;
    private final DiscordBotManager discordBotManager;
    private final WebhookLogger webhookLogger;

    public AdminCommand(DiscordLinkPlugin plugin,
                        ConfigManager configManager,
                        DiscordBotManager discordBotManager,
                        WebhookLogger webhookLogger) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.discordBotManager = discordBotManager;
        this.webhookLogger = webhookLogger;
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

        if (args.length == 1 && args[0].equalsIgnoreCase("test")) {
            runDiagnosticTest(sender);
            return true;
        }

        sender.sendMessage("§eUsage: §f/discordlink <reload|test>");
        return true;
    }

    private void runDiagnosticTest(CommandSender sender) {
        sender.sendMessage("§eRunning anyDiscordLink diagnostic tests (Bot & Webhook)...");
        Logger logger = plugin.getLogger();
        logger.info("Running /discordlink test triggered by " + sender.getName() + "...");

        CompletableFuture<DiscordBotManager.BotTestResult> botFuture = discordBotManager
                .sendTestMessage(TEST_MESSAGE)
                .exceptionally(ex -> new DiscordBotManager.BotTestResult(false, null,
                        ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));

        CompletableFuture<WebhookLogger.WebhookTestResult> webhookFuture = webhookLogger
                .sendTestMessage(TEST_MESSAGE)
                .exceptionally(ex -> new WebhookLogger.WebhookTestResult(WebhookLogger.TestStatus.FAILED, 0, null,
                        ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));

        CompletableFuture.allOf(botFuture, webhookFuture).whenComplete((ignored, err) -> {
            DiscordBotManager.BotTestResult botResult = botFuture.join();
            WebhookLogger.WebhookTestResult webhookResult = webhookFuture.join();

            String botStatus = botResult.success() ? "SUCCESS" : "FAILED";
            String botDetail = botResult.message()
                    + (botResult.discordErrorCode() != null ? " (Discord API code: " + botResult.discordErrorCode() + ")" : "");

            String webhookStatus = switch (webhookResult.status()) {
                case SUCCESS -> "SUCCESS";
                case FAILED -> "FAILED";
                case NOT_CONFIGURED -> "NOT CONFIGURED";
            };
            String webhookDetail = webhookResult.message()
                    + (webhookResult.discordErrorCode() != null ? " (Discord API code: " + webhookResult.discordErrorCode() + ")" : "");

            logger.info("Test Results:");
            logger.info("  Bot: " + botStatus + " - " + botDetail);
            logger.info("  Webhook: " + webhookStatus + " - " + webhookDetail);

            Bukkit.getScheduler().runTask(plugin, () -> {
                sender.sendMessage("§6=== anyDiscordLink Test Results ===");
                String botColor = botResult.success() ? "§a" : "§c";
                sender.sendMessage("§7Bot: " + botColor + botStatus + " §f- " + botDetail);

                String webhookColor = switch (webhookResult.status()) {
                    case SUCCESS -> "§a";
                    case FAILED -> "§c";
                    case NOT_CONFIGURED -> "§e";
                };
                sender.sendMessage("§7Webhook: " + webhookColor + webhookStatus + " §f- " + webhookDetail);
            });
        });
    }
}
