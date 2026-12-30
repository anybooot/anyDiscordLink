package com.discordlink.model;

public record CooldownEntry(
        String discordId,
        long nextAllowedAtMillis
) {
    public boolean isOnCooldown(long nowMillis) {
        return nowMillis < nextAllowedAtMillis;
    }
}
