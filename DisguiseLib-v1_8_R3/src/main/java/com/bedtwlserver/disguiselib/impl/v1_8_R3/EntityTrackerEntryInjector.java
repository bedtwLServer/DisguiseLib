package com.bedtwlserver.disguiselib.impl.v1_8_R3;

import java.lang.reflect.Field;
import net.minecraft.server.v1_8_R3.EntityPlayer;
import net.minecraft.server.v1_8_R3.EntityTrackerEntry;

/**
 * Extended EntityTrackerEntry that intercepts player tracking updates.
 * When intercept mode is on, it skips sending entity spawn/update packets
 * to the disguised player (so they don't see their own fake entity).
 */
public class EntityTrackerEntryInjector extends EntityTrackerEntry {

    private static final Field TRACKED_PLAYERS_FIELD;

    static {
        Field f = null;
        try {
            f = EntityTrackerEntry.class.getDeclaredField("trackedPlayers");
            f.setAccessible(true);
        } catch (Exception ignored) {}
        TRACKED_PLAYERS_FIELD = f;
    }

    private int targetId;
    private boolean intercept;

    /**
     * Create an injector by copying settings from the original entry.
     */
    public EntityTrackerEntryInjector(EntityTrackerEntry original, int targetId) throws Exception {
        super(
            original.tracker,
            original.b,
            original.c,
            getFieldBoolean(original, "u") // u = isMobile on 1.8
        );
        this.targetId = targetId;
        this.intercept = false;
    }

    private static boolean getFieldBoolean(EntityTrackerEntry entry, String name) throws Exception {
        Field f = EntityTrackerEntry.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.getBoolean(entry);
    }

    /**
     * Toggle intercept mode.
     * @param intercept if true, packets to the target player are suppressed
     * @param targetId the entity ID of the player to intercept
     */
    public void setIntercept(boolean intercept, int targetId) {
        this.intercept = intercept;
        if (targetId >= 0) {
            this.targetId = targetId;
        }
    }

    @Override
    public void updatePlayer(EntityPlayer entityPlayer) {
        if (intercept && entityPlayer.getId() == targetId) {
            return; // Skip sending packets to the disguised player
        }
        super.updatePlayer(entityPlayer);
    }
}
