package com.discordlink.discord;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.DiscordSettings;
import com.discordlink.database.DatabaseManager;
import com.discordlink.database.LinkRepository;
import com.discordlink.util.TextUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.requests.ErrorResponse;

import java.awt.Color;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class PersistentPanelManager {

    public static final String LINK_BUTTON_ID = "discordlink:generate_code";
    private static final String STATE_MESSAGE_ID = "panel_message_id";
    private static final String STATE_CHANNEL_ID = "panel_channel_id";

    private final ConfigManager configManager;
    private final DatabaseManager db;
    private final LinkRepository repository;
    private final Logger logger;

    public PersistentPanelManager(ConfigManager configManager,
                                  DatabaseManager db,
                                  LinkRepository repository,
                                  Logger logger) {
        this.configManager = configManager;
        this.db = db;
        this.repository = repository;
        this.logger = logger;
    }

    public void ensurePanelMessage(JDA jda) {
        DiscordSettings settings = configManager.getDiscordSettings();
        if (!settings.panelEnabled()) {
            logger.info("Persistent linking panel is disabled in discord.yml (panel.enabled: false).");
            return;
        }
        String channelId = settings.panelChannelId();
        if (ConfigManager.isPlaceholderId(channelId)) {
            logger.warning("Cannot post persistent linking panel: panel.channel-id is not configured.");
            return;
        }

        String guildId = settings.guildId();
        TextChannel channel = null;
        if (!ConfigManager.isPlaceholderId(guildId)) {
            Guild guild = jda.getGuildById(guildId);
            if (guild == null) {
                logger.warning("Cannot post persistent linking panel: configured guild-id " + guildId + " was not found or bot is not in that server.");
                return;
            }
            channel = guild.getTextChannelById(channelId);
            if (channel == null) {
                logger.warning("Cannot post persistent linking panel: channel ID " + channelId + " was not found in guild '" + guild.getName() + "' (" + guildId + ").");
                return;
            }
        } else {
            channel = jda.getTextChannelById(channelId);
            if (channel == null) {
                logger.warning("Cannot post persistent linking panel: channel ID " + channelId + " not found.");
                return;
            }
        }

        Member selfMember = channel.getGuild().getSelfMember();
        if (!selfMember.hasPermission(channel, Permission.VIEW_CHANNEL)) {
            logger.warning("Cannot post persistent linking panel: bot is missing VIEW_CHANNEL permission in #" + channel.getName() + " (" + channelId + ").");
            return;
        }
        if (!selfMember.hasPermission(channel, Permission.MESSAGE_SEND)) {
            logger.warning("Cannot post persistent linking panel: bot is missing MESSAGE_SEND permission in #" + channel.getName() + " (" + channelId + ").");
            return;
        }
        if (settings.panelUseEmbed() && !selfMember.hasPermission(channel, Permission.MESSAGE_EMBED_LINKS)) {
            logger.warning("Cannot post persistent linking panel: bot is missing MESSAGE_EMBED_LINKS permission in #" + channel.getName() + " (" + channelId + ").");
            return;
        }

        final TextChannel targetChannel = channel;
        Button button = buildButton(settings);
        String serverName = configManager.getPluginSettings().serverName();

        db.supplyAsync(() -> {
            Optional<String> savedChannel = repository.getState(STATE_CHANNEL_ID);
            Optional<String> savedMessage = repository.getState(STATE_MESSAGE_ID);
            if (savedChannel.isPresent() && savedChannel.get().equals(channelId) && savedMessage.isPresent()) {
                return savedMessage.get();
            }
            return null;
        }).whenComplete((existingMessageId, dbErr) -> {
            if (dbErr != null) {
                logger.log(Level.WARNING, "Failed to read saved panel message ID from database; attempting to send new panel.", dbErr);
                sendNewPanel(targetChannel, settings, serverName, button);
                return;
            }

            if (existingMessageId != null) {
                if (!selfMember.hasPermission(targetChannel, Permission.MESSAGE_HISTORY)) {
                    logger.warning("Bot is missing MESSAGE_HISTORY permission in #" + targetChannel.getName() + " (" + channelId + "); cannot verify existing panel message " + existingMessageId + ".");
                    return;
                }
                targetChannel.retrieveMessageById(existingMessageId).queue(
                        msg -> {
                            if (settings.panelUseEmbed()) {
                                msg.editMessageEmbeds(buildEmbed(settings, serverName))
                                        .setContent("")
                                        .setActionRow(button)
                                        .queue(
                                                ok -> logger.info("Updated existing persistent linking panel message (" + existingMessageId + ")."),
                                                err -> handleEditError(targetChannel, settings, serverName, button, err)
                                        );
                            } else {
                                msg.editMessage(TextUtil.replace(settings.panelContent(), Map.of("server_name", serverName)))
                                        .setEmbeds()
                                        .setActionRow(button)
                                        .queue(
                                                ok -> logger.info("Updated existing persistent linking panel message (" + existingMessageId + ")."),
                                                err -> handleEditError(targetChannel, settings, serverName, button, err)
                                        );
                            }
                        },
                        err -> {
                            if (isUnknownMessage(err)) {
                                logger.info("Previous persistent linking panel message (" + existingMessageId + ") was deleted; recreating.");
                                sendNewPanel(targetChannel, settings, serverName, button);
                            } else {
                                logger.warning("Failed to retrieve existing persistent linking panel message (" + existingMessageId + "): " + formatDiscordError(err));
                            }
                        }
                );
            } else {
                sendNewPanel(targetChannel, settings, serverName, button);
            }
        });
    }

    private void handleEditError(TextChannel channel, DiscordSettings settings, String serverName, Button button, Throwable err) {
        if (isUnknownMessage(err)) {
            logger.info("Persistent linking panel message was deleted before edit; recreating.");
            sendNewPanel(channel, settings, serverName, button);
        } else {
            logger.warning("Failed to update persistent panel message: " + formatDiscordError(err));
        }
    }

    private boolean isUnknownMessage(Throwable err) {
        return err instanceof ErrorResponseException ere && ere.getErrorResponse() == ErrorResponse.UNKNOWN_MESSAGE;
    }

    private String formatDiscordError(Throwable err) {
        if (err instanceof ErrorResponseException ere) {
            return "Discord API error " + ere.getErrorCode() + ": " + ere.getMeaning();
        }
        return err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
    }

    private void sendNewPanel(TextChannel channel, DiscordSettings settings, String serverName, Button button) {
        if (settings.panelUseEmbed()) {
            channel.sendMessageEmbeds(buildEmbed(settings, serverName))
                    .setActionRow(button)
                    .queue(
                            msg -> savePanelState(channel.getId(), msg.getId()),
                            err -> logger.warning("Failed to send persistent linking panel (check bot permissions): " + formatDiscordError(err))
                    );
        } else {
            String content = TextUtil.replace(settings.panelContent(), Map.of("server_name", serverName));
            channel.sendMessage(content)
                    .setActionRow(button)
                    .queue(
                            msg -> savePanelState(channel.getId(), msg.getId()),
                            err -> logger.warning("Failed to send persistent linking panel (check bot permissions): " + formatDiscordError(err))
                    );
        }
    }

    private void savePanelState(String channelId, String messageId) {
        db.runAsync(() -> {
            repository.setState(STATE_CHANNEL_ID, channelId);
            repository.setState(STATE_MESSAGE_ID, messageId);
        });
        logger.info("Sent persistent linking panel message (" + messageId + ") in channel " + channelId + ".");
    }

    private MessageEmbed buildEmbed(DiscordSettings settings, String serverName) {
        Map<String, String> placeholders = Map.of("server_name", serverName);
        EmbedBuilder eb = new EmbedBuilder();
        String title = TextUtil.replace(settings.embedTitle(), placeholders);
        String description = TextUtil.replace(settings.embedDescription(), placeholders);
        if (title != null && !title.isBlank()) {
            if (description != null && !description.isBlank()) {
                eb.setDescription(title + "\n" + description);
            } else {
                eb.setDescription(title);
            }
        } else {
            eb.setDescription(description);
        }
        eb.setColor(parseColor(settings.embedColor()));

        String footer = TextUtil.replace(settings.embedFooter(), placeholders);
        if (!footer.isBlank()) {
            eb.setFooter(footer);
        }
        if (!settings.embedImageUrl().isBlank()) {
            eb.setImage(settings.embedImageUrl());
        }
        if (!settings.embedThumbnailUrl().isBlank()) {
            eb.setThumbnail(settings.embedThumbnailUrl());
        }
        return eb.build();
    }

    private Button buildButton(DiscordSettings settings) {
        ButtonStyle style = switch (settings.buttonStyle()) {
            case "SECONDARY" -> ButtonStyle.SECONDARY;
            case "SUCCESS" -> ButtonStyle.SUCCESS;
            case "DANGER" -> ButtonStyle.DANGER;
            default -> ButtonStyle.PRIMARY;
        };
        Button button = Button.of(style, LINK_BUTTON_ID, settings.buttonText());
        String emojiStr = settings.buttonEmoji();
        if (emojiStr != null && !emojiStr.isBlank()) {
            try {
                button = button.withEmoji(Emoji.fromFormatted(emojiStr));
            } catch (IllegalArgumentException ignored) {
                logger.warning("Invalid button emoji in discord.yml: " + emojiStr);
            }
        }
        return button;
    }

    private Color parseColor(String hex) {
        try {
            return Color.decode(hex.startsWith("#") ? hex : "#" + hex);
        } catch (NumberFormatException e) {
            return new Color(0x5865F2);
        }
    }
}
