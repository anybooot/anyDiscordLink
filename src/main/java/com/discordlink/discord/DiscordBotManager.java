package com.discordlink.discord;

import com.discordlink.config.CommandSettings;
import com.discordlink.config.ConfigManager;
import com.discordlink.config.DiscordSettings;
import com.discordlink.service.WebhookLogger;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.session.SessionDisconnectEvent;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.requests.GatewayIntent;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DiscordBotManager {

    public record BotTestResult(boolean success, Integer discordErrorCode, String message) {
    }

    private final ConfigManager configManager;
    private final WebhookLogger webhookLogger;
    private final Logger logger;

    private JDA jda;
    private PersistentPanelManager panelManager;
    private DiscordButtonListener buttonListener;
    private DiscordCommandListener commandListener;
    private DiscordMemberListener memberListener;

    public DiscordBotManager(ConfigManager configManager, WebhookLogger webhookLogger, Logger logger) {
        this.configManager = configManager;
        this.webhookLogger = webhookLogger;
        this.logger = logger;
    }

    public void setPanelManager(PersistentPanelManager panelManager) {
        this.panelManager = panelManager;
    }

    public void setListeners(DiscordButtonListener buttonListener,
                             DiscordCommandListener commandListener,
                             DiscordMemberListener memberListener) {
        this.buttonListener = buttonListener;
        this.commandListener = commandListener;
        this.memberListener = memberListener;
    }

    public void start() {
        DiscordSettings settings = configManager.getDiscordSettings();
        String token = settings.botToken();
        if (token == null || token.isBlank() || token.equalsIgnoreCase("PUT_YOUR_BOT_TOKEN_HERE")) {
            logger.warning("Skipping Discord bot startup because bot-token is not configured.");
            return;
        }

        try {
            JDABuilder builder = JDABuilder.createDefault(token)
                    .enableIntents(GatewayIntent.GUILD_MEMBERS)
                    .setAutoReconnect(true)
                    .setActivity(buildActivity(settings));

            if (buttonListener != null) builder.addEventListeners(buttonListener);
            if (commandListener != null) builder.addEventListeners(commandListener);
            if (memberListener != null) builder.addEventListeners(memberListener);

            builder.addEventListeners(new ListenerAdapter() {
                @Override
                public void onReady(@NotNull ReadyEvent event) {
                    String tag = event.getJDA().getSelfUser().getAsTag();
                    logger.info("Discord bot logged in as " + tag);
                    webhookLogger.log("bot-status", Map.of("status", "Connected as " + tag));
                    registerSlashCommands(event.getJDA());
                    if (panelManager != null) {
                        panelManager.ensurePanelMessage(event.getJDA());
                    }
                }

                @Override
                public void onSessionDisconnect(@NotNull SessionDisconnectEvent event) {
                    webhookLogger.log("bot-status", Map.of("status", "Disconnected (code: " + event.getCloseCode() + ")"));
                }
            });

            this.jda = builder.build();
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to start Discord bot. Check your bot token and intents.", e);
            webhookLogger.log("error", Map.of("reason", "Discord bot failed to start: " + e.getMessage()));
        }
    }

    public void registerSlashCommands(JDA activeJda) {
        Guild guild = getGuild(activeJda);
        if (guild == null) {
            logger.warning("Cannot register slash commands: configured guild-id was not found or bot is not in that server.");
            return;
        }

        CommandSettings cmd = configManager.getCommandSettings();
        List<CommandData> commands = new ArrayList<>();

        if (cmd.areYouLinkedEnabled()) {
            commands.add(Commands.slash(cmd.areYouLinkedName(), cmd.areYouLinkedDescription())
                    .addOption(OptionType.USER, "user", cmd.areYouLinkedUserOption(), true));
        }
        if (cmd.alinkEnabled()) {
            commands.add(Commands.slash(cmd.alinkName(), cmd.alinkDescription())
                    .addOption(OptionType.USER, "user", cmd.alinkUserOption(), true)
                    .addOption(OptionType.STRING, "player", cmd.alinkPlayerOption(), true));
        }
        if (cmd.aunlinkEnabled()) {
            commands.add(Commands.slash(cmd.aunlinkName(), cmd.aunlinkDescription())
                    .addOption(OptionType.USER, "user", cmd.aunlinkUserOption(), true)
                    .addOption(OptionType.STRING, "player", cmd.aunlinkPlayerOption(), true));
        }

        guild.updateCommands().addCommands(commands).queue(
                ok -> logger.info("Registered " + commands.size() + " Discord slash command(s) in guild " + guild.getName() + "."),
                err -> logger.warning("Failed to register Discord slash commands: " + err.getMessage())
        );
    }

    public void refreshPanelAndCommands() {
        if (jda == null) {
            start();
            return;
        }
        if (jda.getStatus() == JDA.Status.CONNECTED) {
            jda.getPresence().setActivity(buildActivity(configManager.getDiscordSettings()));
            registerSlashCommands(jda);
            if (panelManager != null) {
                panelManager.ensurePanelMessage(jda);
            }
        }
    }

    public CompletableFuture<BotTestResult> sendTestMessage(String message) {
        if (jda == null) {
            return CompletableFuture.completedFuture(new BotTestResult(false, null, "Discord bot is not initialized (check bot-token in discord.yml)."));
        }
        if (jda.getStatus() != JDA.Status.CONNECTED) {
            return CompletableFuture.completedFuture(new BotTestResult(false, null, "Discord bot is not connected (current status: " + jda.getStatus() + ")."));
        }

        DiscordSettings settings = configManager.getDiscordSettings();
        String channelId = settings.panelChannelId();
        if (ConfigManager.isPlaceholderId(channelId)) {
            return CompletableFuture.completedFuture(new BotTestResult(false, null, "panel.channel-id is not configured in discord.yml."));
        }

        String guildId = settings.guildId();
        TextChannel channel;
        if (!ConfigManager.isPlaceholderId(guildId)) {
            Guild guild = jda.getGuildById(guildId);
            if (guild == null) {
                return CompletableFuture.completedFuture(new BotTestResult(false, null, "Configured guild-id " + guildId + " was not found or bot is not in that server."));
            }
            channel = guild.getTextChannelById(channelId);
            if (channel == null) {
                return CompletableFuture.completedFuture(new BotTestResult(false, null, "Channel ID " + channelId + " was not found in guild '" + guild.getName() + "'."));
            }
        } else {
            channel = jda.getTextChannelById(channelId);
            if (channel == null) {
                return CompletableFuture.completedFuture(new BotTestResult(false, null, "Channel ID " + channelId + " was not found."));
            }
        }

        Member selfMember = channel.getGuild().getSelfMember();
        if (!selfMember.hasPermission(channel, Permission.VIEW_CHANNEL)) {
            return CompletableFuture.completedFuture(new BotTestResult(false, 50001, "Missing VIEW_CHANNEL permission in #" + channel.getName() + "."));
        }
        if (!selfMember.hasPermission(channel, Permission.MESSAGE_SEND)) {
            return CompletableFuture.completedFuture(new BotTestResult(false, 50013, "Missing MESSAGE_SEND permission in #" + channel.getName() + "."));
        }

        CompletableFuture<BotTestResult> future = new CompletableFuture<>();
        channel.sendMessage(message).queue(
                msg -> future.complete(new BotTestResult(true, null, "Sent message ID " + msg.getId() + " to #" + channel.getName() + ".")),
                err -> {
                    if (err instanceof ErrorResponseException ere) {
                        future.complete(new BotTestResult(false, ere.getErrorCode(), ere.getMeaning()));
                    } else {
                        future.complete(new BotTestResult(false, null, err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName()));
                    }
                }
        );
        return future;
    }

    public Guild getConfiguredGuild() {
        return jda == null ? null : getGuild(jda);
    }

    private Guild getGuild(JDA activeJda) {
        String guildId = configManager.getDiscordSettings().guildId();
        if (ConfigManager.isPlaceholderId(guildId)) {
            return null;
        }
        return activeJda.getGuildById(guildId);
    }

    private Activity buildActivity(DiscordSettings settings) {
        String text = settings.activityText();
        if (text == null || text.isBlank()) {
            return Activity.playing("Minecraft");
        }
        return switch (settings.activityType()) {
            case "WATCHING" -> Activity.watching(text);
            case "LISTENING" -> Activity.listening(text);
            case "COMPETING" -> Activity.competing(text);
            case "CUSTOM" -> Activity.customStatus(text);
            default -> Activity.playing(text);
        };
    }

    public JDA getJda() {
        return jda;
    }

    public void shutdown() {
        if (jda != null) {
            jda.shutdownNow();
            jda = null;
        }
    }
}
