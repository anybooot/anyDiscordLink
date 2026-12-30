package com.discordlink.service;

import com.discordlink.config.ConfigManager;
import com.discordlink.config.PluginSettings;
import com.discordlink.database.DatabaseManager;
import com.discordlink.database.LinkRepository;
import com.discordlink.model.CooldownEntry;
import com.discordlink.model.LinkCode;
import com.discordlink.model.LinkedAccount;
import com.discordlink.util.CodeGenerator;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class LinkService {

    private final ConfigManager configManager;
    private final DatabaseManager db;
    private final LinkRepository repository;

    public LinkService(ConfigManager configManager, DatabaseManager db, LinkRepository repository) {
        this.configManager = configManager;
        this.db = db;
        this.repository = repository;
    }

    public sealed interface CodeGenerationResult {
        record Generated(LinkCode code) implements CodeGenerationResult {}
        record StillValid(LinkCode code) implements CodeGenerationResult {}
        record OnCooldown(long remainingMillis) implements CodeGenerationResult {}
        record AlreadyLinked(LinkedAccount account) implements CodeGenerationResult {}
    }

    public sealed interface LinkAttemptResult {
        record Success(LinkedAccount account) implements LinkAttemptResult {}
        record InvalidOrUsed() implements LinkAttemptResult {}
        record Expired(long remainingCooldownMillis) implements LinkAttemptResult {}
        record MinecraftAlreadyLinked(LinkedAccount existing) implements LinkAttemptResult {}
        record DiscordAlreadyLinked(LinkedAccount existing) implements LinkAttemptResult {}
    }

    public CompletableFuture<CodeGenerationResult> generateOrGetCode(String discordId) {
        return db.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            PluginSettings settings = configManager.getPluginSettings();

            Optional<LinkedAccount> existingAccount = repository.findByDiscordId(discordId);
            if (existingAccount.isPresent()) {
                return new CodeGenerationResult.AlreadyLinked(existingAccount.get());
            }

            Optional<LinkCode> activeCode = repository.findLatestActiveCodeForDiscord(discordId, now);
            if (activeCode.isPresent()) {
                return new CodeGenerationResult.StillValid(activeCode.get());
            }

            Optional<CooldownEntry> cooldown = repository.findCooldown(discordId);
            if (cooldown.isPresent() && cooldown.get().isOnCooldown(now)) {
                return new CodeGenerationResult.OnCooldown(cooldown.get().nextAllowedAtMillis() - now);
            }

            // Generate a unique code
            String codeValue;
            do {
                codeValue = CodeGenerator.generate(settings.codeLength(), settings.codeAlphabet());
            } while (repository.findCode(codeValue).isPresent());

            long expiresAt = now + settings.codeExpiryMillis();
            long nextAllowedAt = now + settings.codeCooldownMillis();

            LinkCode newCode = new LinkCode(codeValue, discordId, now, expiresAt, false);
            repository.insertCode(newCode);
            repository.upsertCooldown(discordId, nextAllowedAt);

            return new CodeGenerationResult.Generated(newCode);
        });
    }

    public CompletableFuture<LinkAttemptResult> redeemCode(String rawCode, UUID minecraftUuid, String minecraftUsername) {
        return db.supplyAsync(() -> {
            long now = System.currentTimeMillis();
            String codeValue = rawCode.trim().toUpperCase();

            Optional<LinkedAccount> mcExisting = repository.findByMinecraftUuid(minecraftUuid);
            if (mcExisting.isPresent()) {
                return new LinkAttemptResult.MinecraftAlreadyLinked(mcExisting.get());
            }

            Optional<LinkCode> codeOpt = repository.findCode(codeValue);
            if (codeOpt.isEmpty() || codeOpt.get().used()) {
                return new LinkAttemptResult.InvalidOrUsed();
            }

            LinkCode code = codeOpt.get();
            if (code.isExpired(now)) {
                long remainingCooldown = repository.findCooldown(code.discordId())
                        .map(c -> Math.max(0L, c.nextAllowedAtMillis() - now))
                        .orElse(0L);
                return new LinkAttemptResult.Expired(remainingCooldown);
            }

            Optional<LinkedAccount> discordExisting = repository.findByDiscordId(code.discordId());
            if (discordExisting.isPresent()) {
                return new LinkAttemptResult.DiscordAlreadyLinked(discordExisting.get());
            }

            if (!repository.markCodeUsed(codeValue)) {
                return new LinkAttemptResult.InvalidOrUsed();
            }

            LinkedAccount account = new LinkedAccount(code.discordId(), minecraftUuid, minecraftUsername, now);
            if (!repository.insertAccount(account)) {
                return new LinkAttemptResult.MinecraftAlreadyLinked(
                        repository.findByMinecraftUuid(minecraftUuid).orElse(account)
                );
            }

            repository.invalidateCodesForDiscord(code.discordId());
            return new LinkAttemptResult.Success(account);
        });
    }

    public CompletableFuture<Boolean> unlinkByMinecraftUuid(UUID minecraftUuid) {
        return db.supplyAsync(() -> repository.deleteByMinecraftUuid(minecraftUuid));
    }

    public CompletableFuture<Boolean> forceLink(String discordId, UUID minecraftUuid, String minecraftUsername) {
        return db.supplyAsync(() -> {
            if (repository.findByDiscordId(discordId).isPresent()
                    || repository.findByMinecraftUuid(minecraftUuid).isPresent()) {
                return false;
            }
            boolean inserted = repository.insertAccount(
                    new LinkedAccount(discordId, minecraftUuid, minecraftUsername, System.currentTimeMillis())
            );
            if (inserted) {
                repository.invalidateCodesForDiscord(discordId);
            }
            return inserted;
        });
    }

    public CompletableFuture<Boolean> forceUnlink(String discordId, UUID minecraftUuid) {
        return db.supplyAsync(() -> repository.deleteByDiscordAndUuid(discordId, minecraftUuid));
    }

    public CompletableFuture<Optional<LinkedAccount>> findByDiscordId(String discordId) {
        return db.supplyAsync(() -> repository.findByDiscordId(discordId));
    }

    public CompletableFuture<Optional<LinkedAccount>> findByMinecraftUuid(UUID uuid) {
        return db.supplyAsync(() -> repository.findByMinecraftUuid(uuid));
    }

    public CompletableFuture<Void> updateUsernameIfLinked(UUID uuid, String username) {
        return db.runAsync(() -> repository.updateUsername(uuid, username));
    }
}
