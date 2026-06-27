package com.bedtwlserver.disguiselib.internal;

import java.util.UUID;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Version-specific strategy for disguise operations.
 */
public interface VersionHandler {

    /** Called once during initialization. */
    void init(DisguiseLibImpl lib);

    // ── Entity disguise ──────────────────────────────────────

    /** Additional setup after spawning the fake entity. */
    void setupFakeEntity(Player player, Entity entity) throws Exception;

    /** Apply invisibility to the disguised player. */
    void applyInvisibility(Player player) throws Exception;

    /** Remove invisibility from the disguised player. */
    void removeInvisibility(Player player) throws Exception;

    /** Hide the real player from all other online players. */
    void hideRealPlayer(Player player) throws Exception;

    /** Show the real player to all other online players. */
    void showRealPlayer(Player player) throws Exception;

    /** Hide a specific target player from an observer. */
    void hidePlayerFrom(Player observer, Player target) throws Exception;

    /** Show a specific target player to an observer. */
    void showPlayerTo(Player observer, Player target) throws Exception;

    /** Hide the fake entity from the disguised player. */
    void hideFakeFromSelf(Player player, Entity entity) throws Exception;

    /** Show the fake entity to the disguised player. */
    void showFakeToSelf(Player player, Entity entity) throws Exception;

    /** Copy metadata from old fake entity to new one (cross-world). */
    void copyEntityMetadata(Entity from, Entity to) throws Exception;

    // ── Player disguise ──────────────────────────────────────

    /** Apply the texture properties from a GameProfile to the player. */
    void applyPlayerSkin(Player player, Object gameProfile) throws Exception;

    /** Send player-info packets to refresh the player's own skin view. */
    void refreshSelfView(Player player) throws Exception;

    // ── Profile helpers ──────────────────────────────────────

    /** Build a profile object from UUID + name. */
    Object createProfile(UUID uuid, String name) throws Exception;

    /** Fetch texture properties from the Mojang session server. */
    Object fillProfileProperties(Object profile) throws Exception;
}
