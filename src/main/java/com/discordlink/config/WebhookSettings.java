package com.discordlink.config;

import java.util.Map;

public record WebhookSettings(
        boolean enabled,
        String url,
        boolean includeTimestamp,
        String footer,
        Map<String, EventConfig> events
) {
    public record EventConfig(boolean enabled, String color, String title, String description) {
    }

    public boolean isActive() {
        return enabled && url != null && !url.isBlank();
    }

    public EventConfig getEvent(String key) {
        return events.getOrDefault(key, new EventConfig(false, "#5865F2", key, "{reason}"));
    }
}
