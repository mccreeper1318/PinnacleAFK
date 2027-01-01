package fixture;

import com.pinnaclesmp.pinnacleafk.api.v1.PinnacleAfkApi;
import com.pinnaclesmp.pinnacleafk.api.v1.PlayerEnterAfkEvent;
import com.pinnaclesmp.pinnacleafk.api.v1.PlayerLeaveAfkEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** CI only. No API classes or pAFK implementation are packaged in this plugin. */
public final class AfkApiProbe extends JavaPlugin {
    @Override
    public void onEnable() {
        Plugin provider = getServer().getPluginManager().getPlugin("PinnacleAFK");
        if (provider == null || !provider.isEnabled()) {
            throw new IllegalStateException("PinnacleAFK must be running for this probe");
        }
        ClassLoader loader = provider.getClass().getClassLoader();
        if (PinnacleAfkApi.class.getClassLoader() != loader
                || PlayerEnterAfkEvent.class.getClassLoader() != loader
                || PlayerLeaveAfkEvent.class.getClassLoader() != loader) {
            throw new IllegalStateException("API was not loaded from PinnacleAFK");
        }
        getLogger().info("Shared PinnacleAFK API identity verified");
    }
}
