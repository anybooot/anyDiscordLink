package com.discordlink.discord;

import com.discordlink.config.ConfigManager;
import com.discordlink.service.SyncService;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleAddEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRoleRemoveEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public final class DiscordMemberListener extends ListenerAdapter {

    private final ConfigManager configManager;
    private final SyncService syncService;

    public DiscordMemberListener(ConfigManager configManager, SyncService syncService) {
        this.configManager = configManager;
        this.syncService = syncService;
    }

    @Override
    public void onGuildMemberJoin(@NotNull GuildMemberJoinEvent event) {
        if (!isConfiguredGuild(event.getGuild().getId())) {
            return;
        }
        syncService.restoreRolesOnRejoin(event.getMember());
    }

    @Override
    public void onGuildMemberRoleAdd(@NotNull GuildMemberRoleAddEvent event) {
        if (!isConfiguredGuild(event.getGuild().getId())) {
            return;
        }
        syncService.handleDiscordRoleChange(event.getUser().getId(), event.getRoles(), List.of());
    }

    @Override
    public void onGuildMemberRoleRemove(@NotNull GuildMemberRoleRemoveEvent event) {
        if (!isConfiguredGuild(event.getGuild().getId())) {
            return;
        }
        syncService.handleDiscordRoleChange(event.getUser().getId(), List.of(), event.getRoles());
    }

    private boolean isConfiguredGuild(String guildId) {
        String configured = configManager.getDiscordSettings().guildId();
        return !ConfigManager.isPlaceholderId(configured) && configured.equals(guildId);
    }
}
