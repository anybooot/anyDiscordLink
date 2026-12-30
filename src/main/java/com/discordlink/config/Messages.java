package com.discordlink.config;

import com.discordlink.util.TextUtil;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Map;

public final class Messages {

    private final FileConfiguration config;
    private final String prefix;

    public Messages(FileConfiguration config) {
        this.config = config;
        this.prefix = TextUtil.colorize(config.getString("minecraft.prefix", "&8[&bDiscordLink&8] &r"));
    }

    public String mc(String key) {
        return mc(key, Map.of());
    }

    public String mc(String key, Map<String, String> placeholders) {
        String raw = config.getString("minecraft." + key, "&cMissing message: minecraft." + key);
        return prefix + TextUtil.colorize(TextUtil.replace(raw, placeholders));
    }

    public String discord(String key) {
        return discord(key, Map.of());
    }

    public String discord(String key, Map<String, String> placeholders) {
        String raw = config.getString("discord." + key, "Missing message: discord." + key);
        return TextUtil.replace(raw, placeholders);
    }
}
