package com.discordlink.model;

public record LinkCode(
        String code,
        String discordId,
        long createdAtMillis,
        long expiresAtMillis,
        boolean used
) {
    public boolean isExpired(long nowMillis) {
        return nowMillis >= expiresAtMillis;
    }
}
