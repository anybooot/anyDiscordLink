package com.discordlink.model;

import java.util.UUID;

public record LinkedAccount(
        String discordId,
        UUID minecraftUuid,
        String minecraftUsername,
        long linkedAtMillis
) {
}
