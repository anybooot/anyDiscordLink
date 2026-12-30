package com.discordlink.discord;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.Messages;
import com.discordlink.service.LinkService;
import com.discordlink.service.WebhookLogger;
import com.discordlink.util.TimeUtil;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

public final class DiscordButtonListener extends ListenerAdapter {

    private final ConfigManager configManager;
    private final LinkService linkService;
    private final WebhookLogger webhookLogger;

    public DiscordButtonListener(ConfigManager configManager, LinkService linkService, WebhookLogger webhookLogger) {
        this.configManager = configManager;
        this.linkService = linkService;
        this.webhookLogger = webhookLogger;
    }

    @Override
    public void onButtonInteraction(@NotNull ButtonInteractionEvent event) {
        if (!PersistentPanelManager.LINK_BUTTON_ID.equals(event.getComponentId())) {
            return;
        }

        event.deferReply(true).queue();
        String discordId = event.getUser().getId();
        Messages messages = configManager.getMessages();

        linkService.generateOrGetCode(discordId).whenComplete((result, error) -> {
            if (error != null) {
                event.getHook().editOriginal(messages.discord("generic-error")).queue();
                return;
            }

            long now = System.currentTimeMillis();
            if (result instanceof LinkService.CodeGenerationResult.Generated generated) {
                String expires = TimeUtil.formatDuration(generated.code().expiresAtMillis() - now);
                event.getHook().editOriginal(messages.discord("code-generated", Map.of(
                        "code", generated.code().code(),
                        "expires_in", expires
                ))).queue();
                webhookLogger.log("code-generated", Map.of(
                        "discord_tag", event.getUser().getName(),
                        "discord_id", discordId
                ));
            } else if (result instanceof LinkService.CodeGenerationResult.StillValid valid) {
                String expires = TimeUtil.formatDuration(valid.code().expiresAtMillis() - now);
                event.getHook().editOriginal(messages.discord("code-still-valid", Map.of(
                        "code", valid.code().code(),
                        "expires_in", expires
                ))).queue();
            } else if (result instanceof LinkService.CodeGenerationResult.OnCooldown cooldown) {
                String wait = TimeUtil.formatDuration(cooldown.remainingMillis());
                event.getHook().editOriginal(messages.discord("code-cooldown", Map.of(
                        "cooldown", wait
                ))).queue();
            } else if (result instanceof LinkService.CodeGenerationResult.AlreadyLinked linked) {
                event.getHook().editOriginal(messages.discord("already-linked", Map.of(
                        "player", linked.account().minecraftUsername(),
                        "uuid", linked.account().minecraftUuid().toString()
                ))).queue();
                webhookLogger.log("already-linked", Map.of(
                        "player", linked.account().minecraftUsername(),
                        "uuid", linked.account().minecraftUuid().toString(),
                        "discord_tag", event.getUser().getName(),
                        "discord_id", discordId,
                        "reason", "Discord account is already linked."
                ));
            }
        });
    }
}
