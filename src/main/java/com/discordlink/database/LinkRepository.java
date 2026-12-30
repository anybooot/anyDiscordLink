package com.discordlink.database;

import com.discordlink.model.CooldownEntry;
import com.discordlink.model.LinkCode;
import com.discordlink.model.LinkedAccount;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class LinkRepository {

    private final DatabaseManager db;

    public LinkRepository(DatabaseManager db) {
        this.db = db;
    }

    public Optional<LinkedAccount> findByDiscordId(String discordId) {
        String sql = "SELECT discord_id, minecraft_uuid, minecraft_username, linked_at FROM dl_accounts WHERE discord_id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to query account by discordId", e);
        }
        return Optional.empty();
    }

    public Optional<LinkedAccount> findByMinecraftUuid(UUID uuid) {
        String sql = "SELECT discord_id, minecraft_uuid, minecraft_username, linked_at FROM dl_accounts WHERE minecraft_uuid = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to query account by minecraftUuid", e);
        }
        return Optional.empty();
    }

    public List<LinkedAccount> findAllAccounts() {
        String sql = "SELECT discord_id, minecraft_uuid, minecraft_username, linked_at FROM dl_accounts";
        List<LinkedAccount> list = new ArrayList<>();
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapAccount(rs));
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to list linked accounts", e);
        }
        return list;
    }

    public boolean insertAccount(LinkedAccount account) {
        String sql = "INSERT INTO dl_accounts (discord_id, minecraft_uuid, minecraft_username, linked_at) VALUES (?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, account.discordId());
            ps.setString(2, account.minecraftUuid().toString());
            ps.setString(3, account.minecraftUsername());
            ps.setLong(4, account.linkedAtMillis());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            return false;
        }
    }

    public void updateUsername(UUID uuid, String username) {
        String sql = "UPDATE dl_accounts SET minecraft_username = ? WHERE minecraft_uuid = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, uuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to update minecraft username", e);
        }
    }

    public boolean deleteByMinecraftUuid(UUID uuid) {
        String sql = "DELETE FROM dl_accounts WHERE minecraft_uuid = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to delete account by minecraftUuid", e);
        }
    }

    public boolean deleteByDiscordAndUuid(String discordId, UUID uuid) {
        String sql = "DELETE FROM dl_accounts WHERE discord_id = ? AND minecraft_uuid = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            ps.setString(2, uuid.toString());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to delete account by discordId and uuid", e);
        }
    }

    public Optional<LinkCode> findCode(String code) {
        String sql = "SELECT code, discord_id, created_at, expires_at, used FROM dl_codes WHERE code = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code.toUpperCase());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapCode(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to query linking code", e);
        }
        return Optional.empty();
    }

    public Optional<LinkCode> findLatestActiveCodeForDiscord(String discordId, long nowMillis) {
        String sql = "SELECT code, discord_id, created_at, expires_at, used FROM dl_codes "
                + "WHERE discord_id = ? AND used = 0 AND expires_at > ? ORDER BY created_at DESC LIMIT 1";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            ps.setLong(2, nowMillis);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapCode(rs));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to query active code for discordId", e);
        }
        return Optional.empty();
    }

    public void insertCode(LinkCode code) {
        String sql = "INSERT INTO dl_codes (code, discord_id, created_at, expires_at, used) VALUES (?, ?, ?, ?, ?)";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code.code().toUpperCase());
            ps.setString(2, code.discordId());
            ps.setLong(3, code.createdAtMillis());
            ps.setLong(4, code.expiresAtMillis());
            ps.setInt(5, code.used() ? 1 : 0);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to insert linking code", e);
        }
    }

    public boolean markCodeUsed(String code) {
        String sql = "UPDATE dl_codes SET used = 1 WHERE code = ? AND used = 0";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code.toUpperCase());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to mark code used", e);
        }
    }

    public void invalidateCodesForDiscord(String discordId) {
        String sql = "UPDATE dl_codes SET used = 1 WHERE discord_id = ? AND used = 0";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to invalidate codes for discordId", e);
        }
    }

    public Optional<CooldownEntry> findCooldown(String discordId) {
        String sql = "SELECT discord_id, next_allowed_at FROM dl_cooldowns WHERE discord_id = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new CooldownEntry(rs.getString("discord_id"), rs.getLong("next_allowed_at")));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to query cooldown", e);
        }
        return Optional.empty();
    }

    public void upsertCooldown(String discordId, long nextAllowedAtMillis) {
        String sql;
        if (db.isSqlite()) {
            sql = "INSERT INTO dl_cooldowns (discord_id, next_allowed_at) VALUES (?, ?) "
                    + "ON CONFLICT(discord_id) DO UPDATE SET next_allowed_at = excluded.next_allowed_at";
        } else {
            sql = "INSERT INTO dl_cooldowns (discord_id, next_allowed_at) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE next_allowed_at = VALUES(next_allowed_at)";
        }
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, discordId);
            ps.setLong(2, nextAllowedAtMillis);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to upsert cooldown", e);
        }
    }

    public Optional<String> getState(String key) {
        String sql = "SELECT state_value FROM dl_state WHERE state_key = ?";
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(rs.getString("state_value"));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to read state " + key, e);
        }
        return Optional.empty();
    }

    public void setState(String key, String value) {
        String sql;
        if (db.isSqlite()) {
            sql = "INSERT INTO dl_state (state_key, state_value) VALUES (?, ?) "
                    + "ON CONFLICT(state_key) DO UPDATE SET state_value = excluded.state_value";
        } else {
            sql = "INSERT INTO dl_state (state_key, state_value) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE state_value = VALUES(state_value)";
        }
        try (Connection conn = db.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to save state " + key, e);
        }
    }

    private LinkedAccount mapAccount(ResultSet rs) throws SQLException {
        return new LinkedAccount(
                rs.getString("discord_id"),
                UUID.fromString(rs.getString("minecraft_uuid")),
                rs.getString("minecraft_username"),
                rs.getLong("linked_at")
        );
    }

    private LinkCode mapCode(ResultSet rs) throws SQLException {
        return new LinkCode(
                rs.getString("code"),
                rs.getString("discord_id"),
                rs.getLong("created_at"),
                rs.getLong("expires_at"),
                rs.getInt("used") != 0
        );
    }
}
