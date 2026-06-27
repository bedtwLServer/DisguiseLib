package com.bedtwlserver.disguiselib.internal;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLConnection;
import java.util.*;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;
import com.bedtwlserver.disguiselib.api.*;

/**
 * Internal implementation of the DisguiseAPI.
 * Not meant to be used directly — use DisguiseLib.
 */
public class DisguiseLibImpl implements DisguiseAPI, Listener {

    private static final Pattern ACCOUNT_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

    public static final String METADATA_KEY = "DisguiseLib";

    private final JavaPlugin plugin;
    private final VersionHandler handler;
    private final boolean debug;

    private final Map<UUID, Entity> disguiseMap = new HashMap<>();
    private final Map<UUID, String> playerDisguiseMap = new HashMap<>();
    private final Map<String, Object> profileCache = new HashMap<>();

    // For player self-view (teleport-to-dummy-world trick)
    private World dummyWorld;
    private Method worldSetGameRule;
    private Object gameRuleDoMobSpawning;
    private Object gameRuleDoMobSpawningValue;

    public DisguiseLibImpl(JavaPlugin plugin, VersionHandler handler, boolean debug) {
        this.plugin = plugin;
        this.handler = handler;
        this.debug = debug;

        handler.init(this);

        // Setup dummy world for player self-view
        setupDummyWorld();

        // Register events
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public JavaPlugin getPlugin() {
        return plugin;
    }

    public boolean isDebug() {
        return debug;
    }

    // ── Dummy world for player self-view ─────────────────────

    private void setupDummyWorld() {
        try {
            // Try modern GameRule API first
            Class<?> gameRuleClass = Class.forName("org.bukkit.GameRule");
            worldSetGameRule = World.class.getMethod("setGameRule", gameRuleClass, Object.class);
            try {
                gameRuleDoMobSpawning = gameRuleClass.getField("DO_MOB_SPAWNING").get(null);
            } catch (NoSuchFieldException e) {
                try {
                    gameRuleDoMobSpawning = gameRuleClass.getField("SPAWN_MOBS").get(null);
                } catch (NoSuchFieldException e2) {
                    gameRuleDoMobSpawning = null;
                }
            }
            gameRuleDoMobSpawningValue = false;
        } catch (Exception e) {
            // Fallback: old setGameRuleValue
            try {
                worldSetGameRule = World.class.getMethod("setGameRuleValue", String.class, String.class);
                gameRuleDoMobSpawning = "doMobSpawning";
                gameRuleDoMobSpawningValue = "false";
            } catch (NoSuchMethodException ex) {
                worldSetGameRule = null;
            }
        }

        dummyWorld = Bukkit.getWorld("DisguiseLibDummy");
        if (dummyWorld == null) {
            dummyWorld = Bukkit.createWorld(
                WorldCreator.name("DisguiseLibDummy")
                    .type(WorldType.FLAT)
                    .generateStructures(false)
            );
            if (dummyWorld != null && worldSetGameRule != null && gameRuleDoMobSpawning != null) {
                try {
                    worldSetGameRule.invoke(dummyWorld, gameRuleDoMobSpawning, gameRuleDoMobSpawningValue);
                } catch (Exception ignored) {}
                dummyWorld.getWorldBorder().setCenter(dummyWorld.getSpawnLocation());
                dummyWorld.getWorldBorder().setSize(16.0);
            }
        }
    }

    // ── DisguiseAPI implementation ────────────────────────────

    @Override
    public EntityType getDisguise(Player player) {
        if (disguiseMap.containsKey(player.getUniqueId())) {
            return disguiseMap.get(player.getUniqueId()).getType();
        }
        if (playerDisguiseMap.containsKey(player.getUniqueId())) {
            return EntityType.PLAYER;
        }
        return null;
    }

    @Override
    public boolean isDisguised(Player player) {
        return disguiseMap.containsKey(player.getUniqueId()) || playerDisguiseMap.containsKey(player.getUniqueId());
    }

    @Override
    public Entity disguise(Player player, EntityType type, boolean fireEvent) {
        if (type == EntityType.PLAYER) {
            throw new UnsupportedOperationException("Use disguiseAsPlayer for player disguises");
        }
        if (fireEvent) {
            PlayerDisguiseEvent event = new PlayerDisguiseEvent(player, type);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                throw new EventCancelledException();
            }
        }
        return disguise0(player, type);
    }

    private synchronized Entity disguise0(Player player, EntityType type) {
        if (isDisguised(player)) undisguise0(player);

        // Spawn the fake entity
        Entity entity = spawnFakeEntity(player, type);

        // Mark it
        entity.setMetadata(METADATA_KEY, new FixedMetadataValue(plugin, player.getUniqueId()));

        // Handler-specific setup
        try {
            handler.setupFakeEntity(player, entity);
        } catch (Exception e) {
            if (debug) plugin.getLogger().log(Level.SEVERE, "setupFakeEntity failed", e);
        }

        // Invisibility for the player
        try {
            handler.applyInvisibility(player);
        } catch (Exception e) {
            if (debug) plugin.getLogger().log(Level.SEVERE, "applyInvisibility failed", e);
        }

        // Teleport entity to player location
        teleportToPlayer(entity, player);

        // Hide the real player from others
        try {
            handler.hideRealPlayer(player);
        } catch (Exception e) {
            if (debug) plugin.getLogger().log(Level.SEVERE, "hideRealPlayer failed", e);
        }

        // Store
        disguiseMap.put(player.getUniqueId(), entity);

        // Hide the fake entity from the disguised player after a short delay
        final Entity finalEntity = entity;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                handler.hideFakeFromSelf(player, finalEntity);
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "hideFakeFromSelf failed", e);
            }
        }, 20L);

        return entity;
    }

    private Entity spawnFakeEntity(Player player, EntityType type) {
        if (type == EntityType.DROPPED_ITEM) {
            return player.getWorld().dropItem(player.getLocation(), new ItemStack(Material.STONE));
        }
        return player.getWorld().spawnEntity(player.getLocation(), type);
    }

    private void teleportToPlayer(Entity entity, Player player) {
        if (entity.getType().name().equals("SHULKER")) {
            Location loc = player.getLocation();
            entity.teleport(new Location(loc.getWorld(), loc.getBlockX() + 0.5, loc.getBlockY(), loc.getBlockZ() + 0.5));
        } else {
            entity.teleport(player.getLocation());
        }
    }

    // ── Player disguise ──────────────────────────────────────

    @Override
    public void disguiseAsPlayer(Player player, String targetSkin, boolean fireEvent,
                                  @Nullable Consumer<Boolean> callback) {
        if (!ACCOUNT_NAME.matcher(targetSkin).matches()) {
            throw new IllegalArgumentException("Invalid Minecraft username: " + targetSkin);
        }
        if (fireEvent) {
            PlayerDisguiseAsPlayerEvent event = new PlayerDisguiseAsPlayerEvent(player, targetSkin);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                throw new EventCancelledException();
            }
        }
        disguiseAsPlayer0(player, targetSkin, callback);
    }

    private void disguiseAsPlayer0(Player player, String targetSkin, @Nullable Consumer<Boolean> callback) {
        String key = targetSkin.toLowerCase(Locale.ENGLISH);
        if (!profileCache.containsKey(key)) {
            // Fetch profile asynchronously
            fetchProfile(targetSkin, success -> {
                if (success) {
                    disguiseAsPlayer0(player, targetSkin, callback);
                } else if (callback != null) {
                    callback.accept(false);
                }
            });
            return;
        }

        synchronized (this) {
            if (isDisguised(player)) undisguise0(player);

            try {
                Object sourceProfile = profileCache.get(key);
                handler.applyPlayerSkin(player, sourceProfile);

                playerDisguiseMap.put(player.getUniqueId(), targetSkin);

                // Hide & show to trigger skin update for others
                handler.hideRealPlayer(player);
                handler.showRealPlayer(player);

                // Self-view refresh
                if (dummyWorld != null) {
                    handler.refreshSelfView(player);
                    Location original = player.getLocation();
                    player.teleport(dummyWorld.getSpawnLocation());
                    player.teleport(original);
                }

                if (callback != null) {
                    Bukkit.getScheduler().runTask(plugin, () -> callback.accept(true));
                }
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "Player disguise failed", e);
                if (callback != null) {
                    Bukkit.getScheduler().runTask(plugin, () -> callback.accept(false));
                }
            }
        }
    }

    // ── Profile fetching ────────────────────────────────────

    private void fetchProfile(String targetSkin, Consumer<Boolean> callback) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                // 1. Get UUID from Mojang API
                UUID uuid = fetchUUID(targetSkin);
                if (uuid == null) {
                    if (callback != null) Bukkit.getScheduler().runTask(plugin, () -> callback.accept(false));
                    return;
                }

                // 2. Build GameProfile and fill properties
                Object profile = handler.createProfile(uuid, targetSkin);
                profile = handler.fillProfileProperties(profile);

                // 3. Cache it
                profileCache.put(targetSkin.toLowerCase(Locale.ENGLISH), profile);

                if (callback != null) Bukkit.getScheduler().runTask(plugin, () -> callback.accept(true));
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "Profile fetch failed", e);
                if (callback != null) Bukkit.getScheduler().runTask(plugin, () -> callback.accept(false));
            }
        });
    }

    private UUID fetchUUID(String name) throws Exception {
        URL url = new URL("https://api.mojang.com/users/profiles/minecraft/" + name.toLowerCase(Locale.ENGLISH));
        URLConnection conn = url.openConnection();
        conn.setRequestProperty("User-Agent", "DisguiseLib/1.0");
        conn.setDoOutput(true);

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            JSONObject json = (JSONObject) JSONValue.parse(response.toString());
            if (json == null) return null;
            String id = (String) json.get("id");
            if (id == null) return null;
            // Format as UUID
            if (!id.contains("-")) {
                id = id.substring(0, 8) + "-" + id.substring(8, 12) + "-"
                   + id.substring(12, 16) + "-" + id.substring(16, 20) + "-" + id.substring(20);
            }
            return UUID.fromString(id);
        }
    }

    // ── Undisguise ────────────────────────────────────────────

    @Override
    public EntityType undisguise(Player player, boolean fireEvent) {
        if (!isDisguised(player)) return null;

        if (fireEvent) {
            PlayerUndisguiseEvent event = new PlayerUndisguiseEvent(player);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                throw new EventCancelledException();
            }
        }
        return undisguise0(player);
    }

    private synchronized EntityType undisguise0(Player player) {
        EntityType previousType = getDisguise(player);
        if (previousType == null) return null;

        if (previousType == EntityType.PLAYER) {
            // Restore original player skin
            try {
                // Fetch the player's own profile from cache or create it
                String ownName = player.getName().toLowerCase(Locale.ENGLISH);
                if (!profileCache.containsKey(ownName)) {
                    UUID ownUuid = player.getUniqueId();
                    Object ownProfile = handler.createProfile(ownUuid, player.getName());
                    ownProfile = handler.fillProfileProperties(ownProfile);
                    profileCache.put(ownName, ownProfile);
                }
                handler.applyPlayerSkin(player, profileCache.get(ownName));

                playerDisguiseMap.remove(player.getUniqueId());

                // Refresh for others
                handler.hideRealPlayer(player);
                handler.showRealPlayer(player);

                // Refresh self
                if (dummyWorld != null) {
                    handler.refreshSelfView(player);
                    Location original = player.getLocation();
                    player.teleport(dummyWorld.getSpawnLocation());
                    player.teleport(original);
                }
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "Undisguise player failed", e);
            }
        } else {
            Entity entity = disguiseMap.remove(player.getUniqueId());
            if (entity != null) entity.remove();

            // Remove invisibility
            try {
                handler.removeInvisibility(player);
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "removeInvisibility failed", e);
            }

            // Show the player to others again
            try {
                handler.showRealPlayer(player);
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "showRealPlayer failed", e);
            }
        }

        return previousType;
    }

    // ── Event listeners ──────────────────────────────────────

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        // Hide all existing disguises from the new player
        for (Map.Entry<UUID, Entity> entry : disguiseMap.entrySet()) {
            Player disguised = Bukkit.getPlayer(entry.getKey());
            if (disguised != null) {
                try {
                    handler.hidePlayerFrom(player, disguised);
                } catch (Exception e) {
                    if (debug) plugin.getLogger().log(Level.SEVERE, "hidePlayerFrom failed", e);
                }
            }
        }

        // Cache own profile
        String ownName = player.getName().toLowerCase(Locale.ENGLISH);
        if (!profileCache.containsKey(ownName)) {
            fetchProfile(player.getName(), null);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (isDisguised(event.getPlayer())) {
            undisguise0(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (event.isCancelled()) return;

        Entity entity = disguiseMap.get(player.getUniqueId());
        if (entity == null) return;

        // World change — need to re-spawn in the new world
        // (necessary for 1.8 NMS tracker; harmless on 1.19.3+)
        if (!event.getTo().getWorld().equals(entity.getWorld())) {
            EntityType prevType = entity.getType();
            undisguise0(player);
            Entity newEntity = disguise0(player, prevType);
            try {
                handler.copyEntityMetadata(newEntity, entity);
            } catch (Exception e) {
                if (debug) plugin.getLogger().log(Level.SEVERE, "copyEntityMetadata failed", e);
            }
            return;
        }

        // Same world — follow the player
        teleportToPlayer(entity, player);
        entity.setVelocity(player.getVelocity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityDamageLowest(EntityDamageEvent event) {
        if (!event.getEntity().hasMetadata(METADATA_KEY)) return;

        // Prevent drowning, suffocation, etc. on the fake entity
        String cause = event.getCause().name();
        if (cause.equals("DROWNING") || cause.equals("DRYOUT") || cause.equals("FLY_INTO_WALL") || cause.equals("SUFFOCATION")) {
            event.setCancelled(true);
        }

        if (event instanceof EntityDamageByEntityEvent) {
            Entity damager = ((EntityDamageByEntityEvent) event).getDamager();
            if (damager.hasMetadata(METADATA_KEY)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDamageMonitor(EntityDamageEvent event) {
        if (!event.getEntity().hasMetadata(METADATA_KEY)) return;
        if (event.isCancelled()) return;

        UUID playerId = (UUID) event.getEntity().getMetadata(METADATA_KEY).get(0).value();
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) {
            player.damage(event.getDamage());
            event.setDamage(Double.MIN_VALUE);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityCombust(EntityCombustEvent event) {
        if (event.getEntity().hasMetadata(METADATA_KEY)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityTarget(EntityTargetEvent event) {
        if (event.getTarget() != null && event.getTarget().hasMetadata(METADATA_KEY)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getRightClicked().hasMetadata(METADATA_KEY)) {
            event.setCancelled(true);
            Player disguised = Bukkit.getPlayer(
                (UUID) event.getRightClicked().getMetadata(METADATA_KEY).get(0).value()
            );
            if (disguised != null) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    Bukkit.getPluginManager().callEvent(
                        new PlayerInteractDisguisedPlayerEvent(event.getPlayer(), disguised)
                    );
                }, 1L);
            }
        } else if (event.getRightClicked() instanceof Player
                && playerDisguiseMap.containsKey(((Player) event.getRightClicked()).getUniqueId())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Bukkit.getPluginManager().callEvent(
                    new PlayerInteractDisguisedPlayerEvent(event.getPlayer(), (Player) event.getRightClicked())
                );
            }, 1L);
        }
    }

    // ── Cleanup ──────────────────────────────────────────────

    @Override
    public void shutdown() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isDisguised(player)) {
                undisguise0(player);
            }
        }
        for (Entity entity : disguiseMap.values()) {
            entity.remove();
        }
        disguiseMap.clear();
        playerDisguiseMap.clear();
    }
}
