package com.bedtwlserver.disguiselib.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Called when a player interacts with a disguised player
 * (either via the fake entity or directly when disguised as a player).
 */
public class PlayerInteractDisguisedPlayerEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();
    private final Player disguised;

    public PlayerInteractDisguisedPlayerEvent(Player who, Player disguised) {
        super(who);
        this.disguised = disguised;
    }

    /**
     * @return the disguised player who was interacted with
     */
    public Player getDisguised() {
        return disguised;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
