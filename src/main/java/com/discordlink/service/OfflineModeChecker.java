package com.discordlink.service;

import com.discordlink.config.PluginSettings;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginManager;

import java.util.logging.Logger;

public final class OfflineModeChecker {

    private OfflineModeChecker() {
    }

    public static void check(PluginSettings settings, Logger logger) {
        if (!settings.warnIfNoAuthPlugin()) {
            return;
        }
        if (Bukkit.getOnlineMode()) {
            return;
        }

        PluginManager pm = Bukkit.getPluginManager();
        for (String pluginName : settings.knownAuthPlugins()) {
            if (pm.isPluginEnabled(pluginName)) {
                return;
            }
        }

        logger.warning("========================================================================");
        logger.warning("SECURITY WARNING: Server is running with online-mode=false and no");
        logger.warning("authentication plugin (e.g. AuthMe, nLogin, LoginSecurity) was detected.");
        logger.warning("Players on offline-mode servers without an authentication plugin can");
        logger.warning("impersonate other usernames and potentially link/access their accounts.");
        logger.warning("Install an authentication plugin to protect your players.");
        logger.warning("Note: DiscordLink remains enabled and linking is NOT disabled.");
        logger.warning("========================================================================");
    }
}
