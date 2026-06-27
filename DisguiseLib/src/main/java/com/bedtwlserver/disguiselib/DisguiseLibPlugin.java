package com.bedtwlserver.disguiselib;

import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import com.bedtwlserver.disguiselib.api.DisguiseAPI;

/**
 * Standalone DisguiseLib Bukkit plugin.
 * <p>
 * Registers the DisguiseAPI as a Bukkit service so other plugins
 * can obtain it via:
 * <pre>{@code
 * DisguiseAPI api = Bukkit.getServicesManager()
 *     .getRegistration(DisguiseAPI.class)
 *     .getProvider();
 * }</pre>
 * <p>
 * Also available for direct shading — see {@link DisguiseLib#create}.
 */
public class DisguiseLibPlugin extends JavaPlugin {

    private DisguiseAPI api;

    @Override
    public void onEnable() {
        boolean debug = getConfig().getBoolean("debug", false);

        try {
            api = DisguiseLib.create(this)
                .debug(debug)
                .build();
        } catch (UnsupportedOperationException e) {
            getLogger().severe("Failed to initialise: " + e.getMessage());
            getPluginLoader().disablePlugin(this);
            return;
        }

        // Register as a Bukkit service so other plugins can find us
        Bukkit.getServicesManager().register(
            DisguiseAPI.class, api, this, ServicePriority.Normal
        );

        getLogger().info("DisguiseLib v" + getDescription().getVersion() + " enabled!");
    }

    @Override
    public void onDisable() {
        if (api != null) {
            api.shutdown();
        }
        getLogger().info("DisguiseLib disabled.");
    }
}
