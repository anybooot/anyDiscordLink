package com.discordlink.config;

import java.util.List;

public record SyncSettings(
        boolean enabled,
        int periodicIntervalSeconds,
        boolean restoreRolesOnRejoin,
        boolean mcToDiscordEnabled,
        List<McToDiscordMapping> mcToDiscordMappings,
        boolean discordToMcEnabled,
        List<DiscordToMcMapping> discordToMcMappings
) {
    public record McToDiscordMapping(String id, String permission, List<String> discordRoles) {
    }

    public record DiscordToMcMapping(String id, String discordRoleId, List<String> addCommands, List<String> removeCommands) {
    }
}
