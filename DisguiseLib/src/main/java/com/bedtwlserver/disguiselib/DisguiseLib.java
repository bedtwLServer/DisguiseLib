package com.bedtwlserver.disguiselib;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import com.bedtwlserver.disguiselib.api.DisguiseAPI;
import com.bedtwlserver.disguiselib.internal.DisguiseLibImpl;
import com.bedtwlserver.disguiselib.internal.ModernHandler;
import com.bedtwlserver.disguiselib.internal.VersionHandler;

/**
 * Main entry point for DisguiseLib.
 * <p>
 * Usage in your plugin's {@code onEnable()}:
 * <pre>{@code
 * DisguiseAPI api = DisguiseLib.create(this).build();
 * api.disguise(player, EntityType.CREEPER);
 * }</pre>
 * <p>
 * Supported versions:
 * <ul>
 *   <li>Minecraft 1.8.x (v1_8_R3)</li>
 *   <li>Minecraft 1.19.3+</li>
 * </ul>
 */
public class DisguiseLib {

    private static final Pattern VERSION_PATTERN = Pattern.compile("([0-9]+)\\.([0-9]+)(?:\\.([0-9]+))?");

    private final JavaPlugin plugin;
    private final boolean debug;
    private DisguiseLibImpl impl;

    private DisguiseLib(JavaPlugin plugin, boolean debug) {
        this.plugin = plugin;
        this.debug = debug;
    }

    /**
     * Create a new DisguiseLib builder.
     *
     * @param plugin your plugin instance (used for event registration)
     * @return a builder to configure the library
     */
    public static Builder create(JavaPlugin plugin) {
        return new Builder(plugin);
    }

    /**
     * Builder for DisguiseLib.
     */
    public static class Builder {
        private final JavaPlugin plugin;
        private boolean debug = false;

        Builder(JavaPlugin plugin) {
            this.plugin = plugin;
        }

        /**
         * Enable debug logging.
         */
        public Builder debug(boolean debug) {
            this.debug = debug;
            return this;
        }

        /**
         * Build and initialise the DisguiseLib instance.
         *
         * @return the DisguiseAPI
         * @throws UnsupportedOperationException if the server version is not supported
         */
        public DisguiseAPI build() {
            DisguiseLib lib = new DisguiseLib(plugin, debug);
            lib.init();
            return lib.impl;
        }
    }

    @SuppressWarnings("unchecked")
    private void init() {
        // ── Detect Minecraft version ──
        int[] version = parseVersion();
        if (version == null) {
            throw new UnsupportedOperationException("Could not detect Minecraft version");
        }

        int major = version[0];
        int minor = version[1];
        int patch = version.length > 2 ? version[2] : 0;

        VersionHandler handler;

        if (major == 1 && minor == 8) {
            // 1.8.x — load legacy handler from impl module
            handler = loadLegacyHandler();
            if (handler == null) {
                throw new UnsupportedOperationException(
                    "1.8 legacy handler not found. Ensure DisguiseLib-v1_8_R3 is on the classpath."
                );
            }
        } else if (major > 1 || (major == 1 && (minor > 19 || (minor == 19 && patch >= 3)))) {
            // 1.19.3+
            handler = new ModernHandler();
        } else {
            throw new UnsupportedOperationException(
                "Unsupported Minecraft version: " + major + "." + minor + "." + patch
                + ". Supported: 1.8.x and 1.19.3+"
            );
        }

        plugin.getLogger().info("DisguiseLib initialised for Minecraft " + major + "." + minor + "." + patch);
        if (debug) {
            plugin.getLogger().info("DisguiseLib debug mode enabled");
        }

        impl = new DisguiseLibImpl(plugin, handler, debug);
    }

    /**
     * Try to load the legacy 1.8 handler from the impl module via reflection.
     */
    private VersionHandler loadLegacyHandler() {
        try {
            Class<?> clazz = Class.forName("com.bedtwlserver.disguiselib.impl.v1_8_R3.LegacyHandler");
            return (VersionHandler) clazz.getConstructor().newInstance();
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to load 1.8 legacy handler: " + e.getMessage());
            return null;
        }
    }

    /**
     * Parse the Minecraft version from Bukkit's version string.
     */
    private static int[] parseVersion() {
        try {
            Matcher m = VERSION_PATTERN.matcher(Bukkit.getBukkitVersion());
            if (m.find()) {
                int[] v = new int[m.group(3) != null ? 3 : 2];
                v[0] = Integer.parseInt(m.group(1));
                v[1] = Integer.parseInt(m.group(2));
                if (m.group(3) != null) {
                    v[2] = Integer.parseInt(m.group(3));
                }
                return v;
            }
        } catch (Exception ignored) {}
        return null;
    }
}
