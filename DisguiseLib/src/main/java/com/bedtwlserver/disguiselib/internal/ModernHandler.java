package com.bedtwlserver.disguiselib.internal;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Version handler for Minecraft 1.19.3+.
 * <p>
 * Entity disguises use the standard Bukkit API ({@link Player#hidePlayer},
 * {@link Player#showPlayer}, {@link Player#hideEntity}, {@link Player#showEntity}).
 * Player disguises use reflection to manipulate GameProfile properties and
 * send the new 1.19.3+ player-info packets.
 */
public class ModernHandler implements VersionHandler {

    private DisguiseLibImpl lib;

    // CraftPlayer -> EntityPlayer
    private Method craftPlayer_getHandle;
    private Method craftPlayer_getProfile;

    // EntityPlayer -> PlayerConnection
    private Field entityPlayer_playerConnection;
    private Method playerConnection_sendPacket;

    // ClientboundPlayerInfoRemovePacket(UUID list)
    private Constructor<?> packetRemovePlayerInfo;

    // ClientboundPlayerInfoUpdatePacket(enum, EntityPlayer)
    private Constructor<?> packetUpdatePlayerInfo;
    private Object updateAction_ADD_PLAYER;

    // GameProfile
    private Constructor<?> gameProfile_new;
    private Method gameProfile_getProperties;
    private Field propertyMap_properties;

    // MinecraftSessionService
    private Object minecraftSessionService;
    private Method fillProfileProperties;

    // Unsafe for immutable PropertyMap (1.21.2+)
    private sun.misc.Unsafe unsafe;
    private long propertyMap_propertiesOffset;

    @Override
    public void init(DisguiseLibImpl lib) {
        this.lib = lib;
        try {
            initReflection();
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialise ModernHandler reflection", e);
        }
    }

    private void initReflection() throws Exception {
        // ── CraftPlayer → EntityPlayer ──
        Class<?> craftPlayer = Class.forName(ReflectionUtil.obcClass("entity.CraftPlayer"));
        craftPlayer_getHandle = craftPlayer.getMethod("getHandle");
        craftPlayer_getProfile = craftPlayer.getMethod("getProfile");

        Class<?> entityPlayer = craftPlayer_getHandle.getReturnType();
        entityPlayer_playerConnection = ReflectionUtil.findFieldByNames(
            entityPlayer, "playerConnection", "connection", "b");
        if (entityPlayer_playerConnection == null) {
            // Scan by type name
            for (Field f : entityPlayer.getFields()) {
                if (f.getType().getSimpleName().equals("PlayerConnection")) {
                    entityPlayer_playerConnection = f;
                    break;
                }
            }
        }
        if (entityPlayer_playerConnection == null) {
            throw new NoSuchFieldException("Cannot find PlayerConnection in " + entityPlayer.getName());
        }
        entityPlayer_playerConnection.setAccessible(true);

        Class<?> playerConnection = entityPlayer_playerConnection.getType();
        playerConnection_sendPacket = ReflectionUtil.findMethodByNames(
            playerConnection, "sendPacket", "send", "a");
        if (playerConnection_sendPacket == null) {
            throw new NoSuchMethodException("Cannot find sendPacket in " + playerConnection.getName());
        }

        // ── Player info packets (1.19.3+) ──
        // ClientboundPlayerInfoRemovePacket(List<UUID>)
        Class<?> clRemove = Class.forName(
            "net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket");
        packetRemovePlayerInfo = clRemove.getConstructor(List.class);

        // ClientboundPlayerInfoUpdatePacket(enum Action, EntityPlayer)
        Class<?> clUpdate = Class.forName(
            "net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket");
        Class<?> actionEnum = null;
        for (Class<?> inner : clUpdate.getDeclaredClasses()) {
            if (inner.isEnum()) {
                actionEnum = inner;
                break;
            }
        }
        if (actionEnum == null) {
            throw new ClassNotFoundException("No enum in ClientboundPlayerInfoUpdatePacket");
        }
        packetUpdatePlayerInfo = clUpdate.getConstructor(actionEnum, entityPlayer);
        updateAction_ADD_PLAYER = actionEnum.getEnumConstants()[0];

        // ── GameProfile ──
        Class<?> gameProfile = craftPlayer_getProfile.getReturnType();
        gameProfile_new = gameProfile.getConstructor(UUID.class, String.class);
        gameProfile_getProperties = gameProfile.getMethod("getProperties");
        Class<?> propertyMap = gameProfile_getProperties.getReturnType();
        propertyMap_properties = ReflectionUtil.getField(propertyMap, "properties");

        // ── MinecraftSessionService ──
        // CraftServer -> getServer() -> MinecraftServer -> getMinecraftSessionService()
        Class<?> craftServerClass = Bukkit.getServer().getClass();
        Method getServer = craftServerClass.getMethod("getServer");
        Object nmsServer = getServer.invoke(Bukkit.getServer());

        // Find the method that returns MinecraftSessionService
        for (Method m : nmsServer.getClass().getMethods()) {
            if (m.getReturnType().getSimpleName().equals("MinecraftSessionService")) {
                minecraftSessionService = m.invoke(nmsServer);
                // Find fillProfileProperties on the service
                for (Method m2 : minecraftSessionService.getClass().getMethods()) {
                    if (m2.getName().equals("fillProfileProperties")) {
                        fillProfileProperties = m2;
                        break;
                    }
                }
                break;
            }
        }
        if (minecraftSessionService == null || fillProfileProperties == null) {
            throw new NoSuchMethodException(
                "Cannot find MinecraftSessionService.fillProfileProperties()");
        }

        // ── Unsafe (for immutable PropertyMap on 1.21.2+) ──
        try {
            Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            unsafe = (sun.misc.Unsafe) theUnsafe.get(null);
            propertyMap_propertiesOffset = unsafe.objectFieldOffset(propertyMap_properties);
        } catch (Exception e) {
            unsafe = null;
        }
    }

    // ── Entity disguise ──────────────────────────────────────

    @Override
    public void setupFakeEntity(Player player, Entity entity) throws Exception {
        if (entity instanceof LivingEntity) {
            ((LivingEntity) entity).setAI(false);
        }
    }

    @Override
    public void applyInvisibility(Player player) throws Exception {
        player.addPotionEffect(
            new org.bukkit.potion.PotionEffect(
                org.bukkit.potion.PotionEffectType.INVISIBILITY,
                Integer.MAX_VALUE, 1, true, false
            )
        );
    }

    @Override
    public void removeInvisibility(Player player) throws Exception {
        player.removePotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY);
    }

    @Override
    public void hideRealPlayer(Player player) throws Exception {
        for (Player observer : Bukkit.getOnlinePlayers()) {
            if (!observer.equals(player)) {
                observer.hidePlayer(lib.getPlugin(), player);
            }
        }
    }

    @Override
    public void showRealPlayer(Player player) throws Exception {
        for (Player observer : Bukkit.getOnlinePlayers()) {
            if (!observer.equals(player)) {
                observer.showPlayer(lib.getPlugin(), player);
            }
        }
    }

    @Override
    public void hidePlayerFrom(Player observer, Player target) throws Exception {
        observer.hidePlayer(lib.getPlugin(), target);
    }

    @Override
    public void showPlayerTo(Player observer, Player target) throws Exception {
        observer.showPlayer(lib.getPlugin(), target);
    }

    @Override
    public void hideFakeFromSelf(Player player, Entity entity) throws Exception {
        player.hideEntity(lib.getPlugin(), entity);
    }

    @Override
    public void showFakeToSelf(Player player, Entity entity) throws Exception {
        player.showEntity(lib.getPlugin(), entity);
    }

    @Override
    public void copyEntityMetadata(Entity from, Entity to) throws Exception {
        // Not needed on 1.19.3+ — Bukkit API handles entity tracking
    }

    // ── Player disguise ──────────────────────────────────────

    @Override
    public void applyPlayerSkin(Player player, Object sourceProfile) throws Exception {
        Object targetProfile = craftPlayer_getProfile.invoke(player);
        Object sourceProps = gameProfile_getProperties.invoke(sourceProfile);
        Object targetProps = gameProfile_getProperties.invoke(targetProfile);

        // Handle immutable PropertyMap on 1.21.2+
        if (unsafe != null) {
            Object current = propertyMap_properties.get(targetProps);
            if (current.getClass().getSimpleName().contains("Immutable")) {
                Object mutable = com.google.common.collect.LinkedHashMultimap.create(
                    (com.google.common.collect.Multimap<?, ?>) current);
                unsafe.putObject(targetProps, propertyMap_propertiesOffset, mutable);
            }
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

        // 1.19.3+ uses separate remove/add packets
        Object removePacket = packetRemovePlayerInfo.newInstance(Arrays.asList(player.getUniqueId()));
        Object addPacket = packetUpdatePlayerInfo.newInstance(updateAction_ADD_PLAYER, entityPlayer);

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
