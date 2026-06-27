package com.bedtwlserver.disguiselib.api;

/**
 * Thrown when a PlayerDisguiseEvent or PlayerUndisguiseEvent is cancelled
 * by another plugin.
 */
public class EventCancelledException extends RuntimeException {

    public EventCancelledException() {
        super();
    }

    public EventCancelledException(String message) {
        super(message);
    }
}
