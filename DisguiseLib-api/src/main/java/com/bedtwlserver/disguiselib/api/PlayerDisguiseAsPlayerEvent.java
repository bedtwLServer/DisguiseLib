package com.bedtwlserver.disguiselib.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/**
 * Called when a player is about to be disguised as another player.
 * Extends PlayerDisguiseEvent with a targetSkin field.
 * Cancellable via the inherited setCancelled().
 */
public class PlayerDisguiseAsPlayerEvent extends PlayerDisguiseEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String targetSkin;

    public PlayerDisguiseAsPlayerEvent(Player player, String targetSkin) {
        super(player, org.bukkit.entity.EntityType.PLAYER);
        this.targetSkin = targetSkin;
    }

    /**
     * @return the Minecraft account name whose skin will be used
     */
    public String getTargetSkin() {
        return targetSkin;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
