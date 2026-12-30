package com.discordlink.discord;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.DiscordSettings;
import com.discordlink.database.DatabaseManager;
import com.discordlink.database.LinkRepository;
import com.discordlink.util.TextUtil;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.buttons.ButtonStyle;

import java.awt.Color;
import java.util.Map;
import java.util.Optional;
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
            return;
        }
        String channelId = settings.panelChannelId();
        if (ConfigManager.isPlaceholderId(channelId)) {
            logger.warning("Cannot post persistent linking panel: panel.channel-id is not configured.");
            return;
        }

        TextChannel channel = jda.getTextChannelById(channelId);
        if (channel == null) {
            logger.warning("Cannot post persistent linking panel: channel ID " + channelId + " not found.");
            return;
        }

        Button button = buildButton(settings);
        String serverName = configManager.getPluginSettings().serverName();

        db.supplyAsync(() -> {
            Optional<String> savedChannel = repository.getState(STATE_CHANNEL_ID);
            Optional<String> savedMessage = repository.getState(STATE_MESSAGE_ID);
            if (savedChannel.isPresent() && savedChannel.get().equals(channelId) && savedMessage.isPresent()) {
                return savedMessage.get();
            }
            return null;
        }).thenAccept(existingMessageId -> {
            if (existingMessageId != null) {
                channel.retrieveMessageById(existingMessageId).queue(
                        msg -> {
                            if (settings.panelUseEmbed()) {
                                msg.editMessageEmbeds(buildEmbed(settings, serverName))
                                        .setContent("")
                                        .setActionRow(button)
                                        .queue(
                                                ok -> logger.info("Updated existing persistent linking panel message (" + existingMessageId + ")."),
                                                err -> logger.warning("Failed to update persistent panel message: " + err.getMessage())
                                        );
                            } else {
                                msg.editMessage(TextUtil.replace(settings.panelContent(), Map.of("server_name", serverName)))
                                        .setEmbeds()
                                        .setActionRow(button)
                                        .queue(
                                                ok -> logger.info("Updated existing persistent linking panel message (" + existingMessageId + ")."),
                                                err -> logger.warning("Failed to update persistent panel message: " + err.getMessage())
                                        );
                            }
                        },
                        err -> sendNewPanel(channel, settings, serverName, button)
                );
            } else {
                sendNewPanel(channel, settings, serverName, button);
            }
        });
    }

    private void sendNewPanel(TextChannel channel, DiscordSettings settings, String serverName, Button button) {
        if (settings.panelUseEmbed()) {
            channel.sendMessageEmbeds(buildEmbed(settings, serverName))
                    .setActionRow(button)
                    .queue(
                            msg -> savePanelState(channel.getId(), msg.getId()),
                            err -> logger.warning("Failed to send persistent linking panel (check bot permissions): " + err.getMessage())
                    );
        } else {
            String content = TextUtil.replace(settings.panelContent(), Map.of("server_name", serverName));
            channel.sendMessage(content)
                    .setActionRow(button)
                    .queue(
                            msg -> savePanelState(channel.getId(), msg.getId()),
                            err -> logger.warning("Failed to send persistent linking panel (check bot permissions): " + err.getMessage())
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
        eb.setTitle(TextUtil.replace(settings.embedTitle(), placeholders));
        eb.setDescription(TextUtil.replace(settings.embedDescription(), placeholders));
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
