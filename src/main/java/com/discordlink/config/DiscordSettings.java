package com.discordlink.config;

public record DiscordSettings(
        String botToken,
        String guildId,
        String adminRoleId,
        String activityType,
        String activityText,
        boolean panelEnabled,
        String panelChannelId,
        boolean panelUseEmbed,
        String panelContent,
        String embedTitle,
        String embedDescription,
        String embedColor,
        String embedFooter,
        String embedImageUrl,
        String embedThumbnailUrl,
        String buttonText,
        String buttonStyle,
        String buttonEmoji
) {
}
