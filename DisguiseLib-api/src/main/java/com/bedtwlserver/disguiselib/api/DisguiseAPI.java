package com.bedtwlserver.disguiselib.api;

import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

/**
 * The main API interface for DisguiseLib.
 * Obtain an instance via {@code new DisguiseLib(plugin)}.
 */
public interface DisguiseAPI {

    /**
     * Get a player's current disguise type.
     *
     * @param player the player
     * @return the disguise type, or {@code null} if not disguised
     */
    EntityType getDisguise(Player player);

    /**
     * Check if a player is currently disguised.
     *
     * @param player the player
     * @return true if disguised
     */
    boolean isDisguised(Player player);

    /**
     * Disguise a player as an entity (fires PlayerDisguiseEvent).
     *
     * @param player the player
     * @param type   the entity type to disguise as
     * @return the fake entity (may be modified for custom appearance)
     * @throws EventCancelledException if the event was cancelled
     */
    default Entity disguise(Player player, EntityType type) {
        return disguise(player, type, true);
    }

    /**
     * Disguise a player as an entity.
     *
     * @param player    the player
     * @param type      the entity type to disguise as
     * @param fireEvent whether to fire a PlayerDisguiseEvent
     * @return the fake entity
     * @throws EventCancelledException if the event was cancelled
     */
    Entity disguise(Player player, EntityType type, boolean fireEvent);

    /**
     * Disguise a player as another player (skin change).
     *
     * @param player     the player
     * @param targetSkin the Minecraft account name to copy the skin from
     * @param callback   called on completion; true = success, false = error
     */
    default void disguiseAsPlayer(Player player, String targetSkin, @Nullable Consumer<Boolean> callback) {
        disguiseAsPlayer(player, targetSkin, true, callback);
    }

    /**
     * Disguise a player as another player (skin change).
     *
     * @param player     the player
     * @param targetSkin the Minecraft account name
     * @param fireEvent  whether to fire a PlayerDisguiseAsPlayerEvent
     * @param callback   called on completion
     */
    void disguiseAsPlayer(Player player, String targetSkin, boolean fireEvent, @Nullable Consumer<Boolean> callback);

    /**
     * Remove a player's disguise (fires PlayerUndisguiseEvent).
     *
     * @param player the player
     * @return the previous disguise type, or null if not disguised
     * @throws EventCancelledException if the event was cancelled
     */
    default EntityType undisguise(Player player) {
        return undisguise(player, true);
    }

    /**
     * Remove a player's disguise.
     *
     * @param player    the player
     * @param fireEvent whether to fire a PlayerUndisguiseEvent
     * @return the previous disguise type, or null if not disguised
     * @throws EventCancelledException if the event was cancelled
     */
    EntityType undisguise(Player player, boolean fireEvent);

    /**
     * Shutdown the library — removes all active disguises and cleans up.
     * Called automatically by the plugin on disable.
     */
    void shutdown();
}
