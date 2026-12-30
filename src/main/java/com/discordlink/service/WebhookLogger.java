package com.discordlink.service;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.WebhookSettings;
import com.discordlink.util.TextUtil;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

public final class WebhookLogger {

    private final ConfigManager configManager;
    private final Logger logger;
    private final HttpClient httpClient;
    private final ExecutorService executor;

    public WebhookLogger(ConfigManager configManager, Logger logger) {
        this.configManager = configManager;
        this.logger = logger;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "DiscordLink-Webhook");
            t.setDaemon(true);
            return t;
        });
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .executor(this.executor)
                .build();
    }

    public void log(String eventKey, Map<String, String> placeholders) {
        WebhookSettings settings = configManager.getWebhookSettings();
        if (settings == null || !settings.isActive()) {
            return;
        }
        WebhookSettings.EventConfig event = settings.getEvent(eventKey);
        if (!event.enabled()) {
            return;
        }

        String serverName = configManager.getPluginSettings().serverName();
        Map<String, String> values = new HashMap<>();
        values.put("server_name", serverName);
        values.put("player", "N/A");
        values.put("uuid", "N/A");
        values.put("discord_tag", "N/A");
        values.put("discord_id", "N/A");
        values.put("admin_tag", "N/A");
        values.put("admin_id", "N/A");
        values.put("role_id", "N/A");
        values.put("action", "N/A");
        values.put("status", "N/A");
        values.put("reason", "N/A");
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                values.put(entry.getKey(), scrubSecrets(entry.getValue()));
            }
        }

        String title = TextUtil.replace(event.title(), values);
        String description = TextUtil.replace(event.description(), values);
        String footer = TextUtil.replace(settings.footer(), values);
        int color = parseColorInt(event.color());

        StringBuilder json = new StringBuilder();
        json.append("{\"embeds\":[{");
        json.append("\"title\":\"").append(escapeJson(title)).append("\",");
        json.append("\"description\":\"").append(escapeJson(description)).append("\",");
        json.append("\"color\":").append(color).append(",");
        json.append("\"footer\":{\"text\":\"").append(escapeJson(footer)).append("\"}");
        if (settings.includeTimestamp()) {
            json.append(",\"timestamp\":\"").append(Instant.now().toString()).append("\"");
        }
        json.append("}]}");

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(settings.url()))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(json.toString()))
                    .build();

            httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .thenAccept(resp -> {
                        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                            logger.warning("Webhook returned HTTP " + resp.statusCode() + " for event '" + eventKey + "'.");
                        }
                    })
                    .exceptionally(ex -> {
                        logger.warning("Failed to send webhook log for event '" + eventKey + "': " + ex.getMessage());
                        return null;
                    });
        } catch (Exception e) {
            logger.warning("Invalid webhook URL or request for event '" + eventKey + "': " + e.getMessage());
        }
    }

    private String scrubSecrets(String input) {
        if (input == null) {
            return "N/A";
        }
        String result = input;
        String botToken = configManager.getDiscordSettings().botToken();
        if (botToken != null && !botToken.isBlank() && !botToken.equalsIgnoreCase("PUT_YOUR_BOT_TOKEN_HERE")) {
            result = result.replace(botToken, "[REDACTED]");
        }
        String dbPass = configManager.getPluginSettings().dbPassword();
        if (dbPass != null && !dbPass.isBlank()) {
            result = result.replace(dbPass, "[REDACTED]");
        }
        return result;
    }

    private int parseColorInt(String hex) {
        if (hex == null || hex.isBlank()) {
            return 0x5865F2;
        }
        try {
            String cleaned = hex.startsWith("#") ? hex.substring(1) : hex;
            return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0x5865F2;
        }
    }

    private String escapeJson(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n")
                .replace("\t", "\\t");
    }

    public void shutdown() {
        executor.shutdown();
    }
}
