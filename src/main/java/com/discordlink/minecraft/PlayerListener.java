package com.discordlink.minecraft;

import com.discordlink.service.LinkService;
import com.discordlink.service.SyncService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public final class PlayerListener implements Listener {

    private final LinkService linkService;
    private final SyncService syncService;

    public PlayerListener(LinkService linkService, SyncService syncService) {
        this.linkService = linkService;
        this.syncService = syncService;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        linkService.updateUsernameIfLinked(player.getUniqueId(), player.getName());
        syncService.syncPlayerToDiscord(player);
    }
}
