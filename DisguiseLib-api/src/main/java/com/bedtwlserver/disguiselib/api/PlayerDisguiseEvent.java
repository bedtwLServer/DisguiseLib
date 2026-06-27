package com.bedtwlserver.disguiselib.api;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Called when a player is about to be disguised as an entity.
 * Cancellable — if cancelled, the disguise is aborted and
 * EventCancelledException is thrown.
 */
public class PlayerDisguiseEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private boolean cancelled;
    private final EntityType disguise;

    public PlayerDisguiseEvent(Player player, EntityType disguise) {
        super(player);
        this.disguise = disguise;
    }

    /**
     * @return the entity type this player is being disguised as
     */
    public EntityType getDisguise() {
        return disguise;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
