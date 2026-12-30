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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WebhookLogger {

    private static final Pattern DISCORD_ERROR_CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*(\\d+)");
    private static final Pattern DISCORD_ERROR_MSG_PATTERN = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern WEBHOOK_TOKEN_PATTERN = Pattern.compile("(https?://(?:ptb\\.|canary\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/\\d+/)([^/?#\\s]+)");

    public enum TestStatus {
        SUCCESS,
        FAILED,
        NOT_CONFIGURED
    }

    public record WebhookTestResult(TestStatus status, int httpStatus, Integer discordErrorCode, String message) {
    }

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
                        int code = resp.statusCode();
                        if (code < 200 || code >= 300) {
                            logger.warning("Webhook returned HTTP " + code + " for event '" + eventKey + "': " + describeHttpStatus(code));
                        }
                    })
                    .exceptionally(ex -> {
                        logger.warning("Failed to send webhook log for event '" + eventKey + "': " + scrubSecrets(ex.getMessage()));
                        return null;
                    });
        } catch (Exception e) {
            logger.warning("Invalid webhook URL or request for event '" + eventKey + "': " + scrubSecrets(e.getMessage()));
        }
    }

    public CompletableFuture<WebhookTestResult> sendTestMessage(String message) {
        WebhookSettings settings = configManager.getWebhookSettings();
        if (settings == null || !settings.enabled()) {
            return CompletableFuture.completedFuture(
                    new WebhookTestResult(TestStatus.NOT_CONFIGURED, 0, null, "Webhook logging is disabled in config.yml (logs.enabled: false).")
            );
        }
        String url = settings.url();
        if (url == null || url.isBlank()) {
            return CompletableFuture.completedFuture(
                    new WebhookTestResult(TestStatus.NOT_CONFIGURED, 0, null, "Webhook URL is not configured in config.yml (logs.url).")
            );
        }

        URI uri;
        try {
            uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http")) || uri.getHost() == null || uri.getHost().isBlank()) {
                return CompletableFuture.completedFuture(
                        new WebhookTestResult(TestStatus.FAILED, 0, null, "Invalid webhook URL format (must be a valid http/https URL).")
                );
            }
        } catch (IllegalArgumentException e) {
            return CompletableFuture.completedFuture(
                    new WebhookTestResult(TestStatus.FAILED, 0, null, "Invalid webhook URL: " + scrubSecrets(e.getMessage()))
            );
        }

        String payload = "{\"content\":\"" + escapeJson(message) + "\"}";
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(uri)
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
        } catch (Exception e) {
            return CompletableFuture.completedFuture(
                    new WebhookTestResult(TestStatus.FAILED, 0, null, "Failed to build webhook request: " + scrubSecrets(e.getMessage()))
            );
        }

        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .handle((resp, ex) -> {
                    if (ex != null) {
                        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                        return new WebhookTestResult(TestStatus.FAILED, 0, null, "Network error: " + scrubSecrets(cause.getMessage()));
                    }
                    int status = resp.statusCode();
                    String body = resp.body() == null ? "" : resp.body();
                    if (status >= 200 && status < 300) {
                        return new WebhookTestResult(TestStatus.SUCCESS, status, null, "Delivered successfully (HTTP " + status + ").");
                    }
                    Integer errorCode = extractDiscordErrorCode(body);
                    String errorMsg = extractDiscordErrorMessage(body);
                    String detail = describeHttpStatus(status);
                    if (errorMsg != null && !errorMsg.isBlank()) {
                        detail += " - " + scrubSecrets(errorMsg);
                    }
                    return new WebhookTestResult(TestStatus.FAILED, status, errorCode, detail);
                });
    }

    private String describeHttpStatus(int status) {
        return switch (status) {
            case 400 -> "Bad request (HTTP 400)";
            case 401 -> "Invalid webhook token / unauthorized (HTTP 401)";
            case 403 -> "Permission denied (HTTP 403)";
            case 404 -> "Webhook not found or deleted (HTTP 404)";
            case 429 -> "Rate limited by Discord (HTTP 429)";
            default -> "Unexpected response (HTTP " + status + ")";
        };
    }

    private Integer extractDiscordErrorCode(String body) {
        Matcher m = DISCORD_ERROR_CODE_PATTERN.matcher(body);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String extractDiscordErrorMessage(String body) {
        Matcher m = DISCORD_ERROR_MSG_PATTERN.matcher(body);
        return m.find() ? m.group(1) : null;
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
        WebhookSettings ws = configManager.getWebhookSettings();
        if (ws != null && ws.url() != null && !ws.url().isBlank()) {
            result = result.replace(ws.url(), "[REDACTED_WEBHOOK_URL]");
        }
        result = WEBHOOK_TOKEN_PATTERN.matcher(result).replaceAll("$1[REDACTED]");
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
