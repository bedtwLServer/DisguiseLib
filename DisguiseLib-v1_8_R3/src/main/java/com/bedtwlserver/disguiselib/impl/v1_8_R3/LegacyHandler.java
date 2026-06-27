package com.bedtwlserver.disguiselib.impl.v1_8_R3;

import com.bedtwlserver.disguiselib.internal.DisguiseLibImpl;
import com.bedtwlserver.disguiselib.internal.VersionHandler;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.logging.Level;

import net.minecraft.server.v1_8_R3.*;

import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v1_8_R3.CraftServer;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftEntity;
import org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Version handler for Minecraft 1.8 (v1_8_R3).
 * <p>
 * Uses NMS EntityTrackerEntry injection to intercept entity tracking packets,
 * and PacketPlayOutPlayerInfo for player disguise self-view.
 */
public class LegacyHandler implements VersionHandler {

    private DisguiseLibImpl lib;

    // CraftPlayer -> EntityPlayer
    private Method craftPlayer_getHandle;
    private Method craftPlayer_getProfile;

    // EntityPlayer fields
    private Field entityPlayer_playerConnection;

    // PlayerConnection.sendPacket
    private Method playerConnection_sendPacket;

    // PacketPlayOutPlayerInfo
    private Constructor<?> packetPlayerInfo_new;
    private Object enum_ADD_PLAYER;
    private Object enum_REMOVE_PLAYER;
    private Class<?> entityPlayerArrayClass;

    // GameProfile
    private Constructor<?> gameProfile_new;
    private Method gameProfile_getProperties;
    private Field propertyMap_properties;

    // MinecraftSessionService
    private Object minecraftSessionService;
    private Method fillProfileProperties;

    // Entity.copyMetadataFrom (1.8 method name: "n")
    private Method entity_copyMetadataFrom;

    // EntityInsentient.setNoAI (for disabling AI)
    private boolean useLegacyAi;
    private Method entityInsentient_setNoAI;

    // Unsafe for immutable PropertyMap
    private sun.misc.Unsafe unsafe;
    private Field unsafeField;
    private Field propertyMap_propertiesOffsetField;

    @Override
    public void init(DisguiseLibImpl lib) {
        this.lib = lib;
        try {
            initReflection();
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialise LegacyHandler reflection", e);
        }
    }

    @SuppressWarnings("unchecked")
    private void initReflection() throws Exception {
        // ── CraftPlayer → EntityPlayer ──
        Class<?> craftPlayer = CraftPlayer.class;
        craftPlayer_getHandle = craftPlayer.getMethod("getHandle");
        craftPlayer_getProfile = craftPlayer.getMethod("getProfile");

        Class<?> entityPlayer = EntityPlayer.class;
        entityPlayer_playerConnection = EntityPlayer.class.getField("playerConnection");
        Class<?> playerConnection = PlayerConnection.class;
        playerConnection_sendPacket = PlayerConnection.class.getMethod("sendPacket", Packet.class);

        // ── PacketPlayOutPlayerInfo ──
        Class<?> packetClass = PacketPlayOutPlayerInfo.class;
        // Find the enum for player info actions
        Class<?> enumClass = null;
        for (Class<?> inner : packetClass.getDeclaredClasses()) {
            if (inner.isEnum()) {
                enumClass = inner;
                break;
            }
        }
        if (enumClass == null) {
            // Try alternative name
            enumClass = Class.forName("net.minecraft.server.v1_8_R3.EnumPlayerInfoAction");
        }
        packetPlayerInfo_new = packetClass.getConstructor(enumClass, EntityPlayer[].class);
        enum_ADD_PLAYER = enumClass.getEnumConstants()[0];
        enum_REMOVE_PLAYER = enumClass.getEnumConstants()[enumClass.getEnumConstants().length - 1];
        entityPlayerArrayClass = EntityPlayer[].class;

        // ── GameProfile ──
        Class<?> gameProfile = craftPlayer_getProfile.getReturnType(); // com.mojang.authlib.GameProfile
        gameProfile_new = gameProfile.getConstructor(UUID.class, String.class);
        gameProfile_getProperties = gameProfile.getMethod("getProperties");
        Class<?> propertyMap = gameProfile_getProperties.getReturnType();
        propertyMap_properties = propertyMap.getDeclaredField("properties");
        propertyMap_properties.setAccessible(true);

        // ── MinecraftSessionService ──
        CraftServer craftServer = (CraftServer) Bukkit.getServer();
        Method getServer = CraftServer.class.getMethod("getServer");
        Object nmsServer = getServer.invoke(craftServer);
        Class<?> minecraftServer = nmsServer.getClass();
        // Find getMinecraftSessionService
        for (Method m : minecraftServer.getMethods()) {
            if (m.getReturnType().getSimpleName().equals("MinecraftSessionService")) {
                fillProfileProperties = m;
                minecraftSessionService = fillProfileProperties.invoke(nmsServer);
                break;
            }
        }
        if (minecraftSessionService == null) {
            throw new NoSuchMethodException("Cannot find MinecraftSessionService");
        }
        // Find fillProfileProperties on the service
        for (Method m : minecraftSessionService.getClass().getMethods()) {
            if (m.getName().equals("fillProfileProperties")) {
                fillProfileProperties = m;
                break;
            }
        }

        // ── Entity.copyMetadataFrom ──
        // On 1.8 it's Entity.n(Entity)
        Class<?> nmsEntity = net.minecraft.server.v1_8_R3.Entity.class;
        try {
            entity_copyMetadataFrom = nmsEntity.getDeclaredMethod("n", nmsEntity);
        } catch (NoSuchMethodException e) {
            entity_copyMetadataFrom = nmsEntity.getDeclaredMethod("a", nmsEntity);
        }
        entity_copyMetadataFrom.setAccessible(true);

        // ── AI disabling ──
        try {
            // Check if LivingEntity.setAI exists on Bukkit API
            LivingEntity.class.getDeclaredMethod("setAI", boolean.class);
            useLegacyAi = false;
        } catch (NoSuchMethodException e) {
            useLegacyAi = true;
            Class<?> entityInsentient = EntityInsentient.class;
            entityInsentient_setNoAI = entityInsentient.getDeclaredMethod("k", boolean.class);
            entityInsentient_setNoAI.setAccessible(true);
        }

        // ── Unsafe for immutable PropertyMap ──
        try {
            unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        } catch (Exception e) {
            unsafe = null;
        }
    }

    // ── Entity disguise ──────────────────────────────────────

    @Override
    public void setupFakeEntity(Player player, Entity entity) throws Exception {
        // Disable AI
        if (!useLegacyAi && entity instanceof LivingEntity) {
            ((LivingEntity) entity).setAI(false);
        } else if (useLegacyAi) {
            Object nmsEntity = ((CraftEntity) entity).getHandle();
            if (nmsEntity instanceof EntityInsentient) {
                entityInsentient_setNoAI.invoke(nmsEntity, true);
            }
        }

        // Inject EntityTrackerEntry into the world's tracker
        injectEntityTracker(entity, player);
    }

    @Override
    public void applyInvisibility(Player player) throws Exception {
        player.addPotionEffect(
            new org.bukkit.potion.PotionEffect(
                org.bukkit.potion.PotionEffectType.INVISIBILITY,
                Integer.MAX_VALUE, 1, true
            )
        );
    }

    @Override
    public void removeInvisibility(Player player) throws Exception {
        player.removePotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY);
    }

    @SuppressWarnings("unchecked")
    private void injectEntityTracker(Entity entity, Player player) throws Exception {
        EntityTracker tracker = ((WorldServer) ((CraftEntity) entity).getHandle().world).tracker;
        EntityTrackerEntry original = tracker.trackedEntities.get(entity.getEntityId());
        if (original instanceof EntityTrackerEntryInjector) {
            return; // Already injected
        }

        // Remove original
        tracker.trackedEntities.d(entity.getEntityId());
        Set<EntityTrackerEntry> entrySet = (Set<EntityTrackerEntry>)
            EntityTracker.class.getDeclaredField("c").get(tracker);
        entrySet.remove(original);

        // Create injector
        EntityTrackerEntryInjector injector = new EntityTrackerEntryInjector(original, player.getEntityId());

        // Add injector
        tracker.trackedEntities.a(entity.getEntityId(), injector);
        entrySet.add(injector);

        // Re-send to all existing trackers
        for (EntityPlayer observer : new ArrayList<>(original.trackedPlayers)) {
            original.clear(observer);
            injector.updatePlayer(observer);
        }
    }

    public void toggleIntercept(Entity entity, Player player, boolean intercept) throws Exception {
        EntityTracker tracker = ((WorldServer) ((CraftEntity) entity).getHandle().world).tracker;
        EntityTrackerEntry entry = tracker.trackedEntities.get(entity.getEntityId());
        if (!(entry instanceof EntityTrackerEntryInjector)) {
            throw new IllegalStateException("Entity not injected with EntityTrackerEntryInjector");
        }
        EntityTrackerEntryInjector injector = (EntityTrackerEntryInjector) entry;
        injector.setIntercept(intercept, player.getEntityId());
    }

    @Override
    public void hideRealPlayer(Player player) throws Exception {
        for (Player observer : Bukkit.getOnlinePlayers()) {
            if (!observer.equals(player)) {
                observer.hidePlayer(player);
            }
        }
    }

    @Override
    public void showRealPlayer(Player player) throws Exception {
        for (Player observer : Bukkit.getOnlinePlayers()) {
            if (!observer.equals(player)) {
                observer.showPlayer(player);
            }
        }
    }

    @Override
    public void hidePlayerFrom(Player observer, Player target) throws Exception {
        observer.hidePlayer(target);
    }

    @Override
    public void showPlayerTo(Player observer, Player target) throws Exception {
        observer.showPlayer(target);
    }

    @Override
    public void hideFakeFromSelf(Player player, Entity entity) throws Exception {
        toggleIntercept(entity, player, true);
    }

    @Override
    public void showFakeToSelf(Player player, Entity entity) throws Exception {
        toggleIntercept(entity, player, false);
    }

    @Override
    public void copyEntityMetadata(Entity from, Entity to) throws Exception {
        Object nmsFrom = ((CraftEntity) from).getHandle();
        Object nmsTo = ((CraftEntity) to).getHandle();
        entity_copyMetadataFrom.invoke(nmsFrom, nmsTo);
    }

    // ── Player disguise ──────────────────────────────────────

    @Override
    public void applyPlayerSkin(Player player, Object sourceProfile) throws Exception {
        Object targetProfile = craftPlayer_getProfile.invoke(player);
        Object sourceProps = gameProfile_getProperties.invoke(sourceProfile);
        Object targetProps = gameProfile_getProperties.invoke(targetProfile);

        // Handle immutable PropertyMap
        Object currentProps = propertyMap_properties.get(targetProps);
        if (currentProps.getClass().getSimpleName().contains("Immutable")) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object mutable = com.google.common.collect.LinkedHashMultimap.create(
                (com.google.common.collect.Multimap) currentProps
            );
            propertyMap_properties.set(targetProps, mutable);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        com.google.common.collect.Multimap sourceMap =
            (com.google.common.collect.Multimap) sourceProps;
        @SuppressWarnings({"unchecked", "rawtypes"})
        com.google.common.collect.Multimap targetMap =
            (com.google.common.collect.Multimap) targetProps;

        if (sourceMap.containsKey("textures")) {
            targetMap.removeAll("textures");
            targetMap.putAll("textures", (java.util.Collection) sourceMap.get("textures"));
        }
    }

    @Override
    public void refreshSelfView(Player player) throws Exception {
        Object entityPlayer = craftPlayer_getHandle.invoke(player);
        Object connection = entityPlayer_playerConnection.get(entityPlayer);

        // Create packet with REMOVE_PLAYER action
        Object[] playerArray = (Object[]) Array.newInstance(
            entityPlayer.getClass(), 1);
        Array.set(playerArray, 0, entityPlayer);

        Object removePacket = packetPlayerInfo_new.newInstance(enum_REMOVE_PLAYER, playerArray);
        Object addPacket = packetPlayerInfo_new.newInstance(enum_ADD_PLAYER, playerArray);

        playerConnection_sendPacket.invoke(connection, removePacket);
        playerConnection_sendPacket.invoke(connection, addPacket);
    }

    // ── Profile helpers ──────────────────────────────────────

    @Override
    public Object createProfile(UUID uuid, String name) throws Exception {
        return gameProfile_new.newInstance(uuid, name);
    }

    @Override
    public Object fillProfileProperties(Object profile) throws Exception {
        return fillProfileProperties.invoke(minecraftSessionService, profile, true);
    }
}
