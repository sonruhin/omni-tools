package com.omnitools.anticheat;

import com.omnitools.core.Log;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Soft hook into GrimAC (if installed). OmniTools does not replace Grim; when Grim is present we
 * can read its state and avoid double-punishing. Grim is detected at runtime only (no hard dep).
 */
public final class GrimBridge {
    private static Boolean loaded;

    private GrimBridge() {}

    public static boolean isLoaded() {
        if (loaded == null) {
            loaded = FabricLoader.getInstance().isModLoaded("grimac")
                    || classExists("ac.grim.grimac.GrimAPI");
            if (loaded) Log.info("GrimAC detected - OmniTools AC will defer to Grim where possible.");
        }
        return loaded;
    }

    public static String status() {
        if (!isLoaded()) return "not installed";
        try {
            Class<?> api = Class.forName("ac.grim.grimac.GrimAPI");
            Object inst = api.getField("INSTANCE").get(null);
            Object playerData = api.getMethod("getPlayerDataManager").invoke(inst);
            return "active (" + playerData.getClass().getSimpleName() + ")";
        } catch (Throwable t) {
            return "installed (API not reachable: " + t.getClass().getSimpleName() + ")";
        }
    }

    private static boolean classExists(String name) {
        try { Class.forName(name); return true; } catch (Throwable t) { return false; }
    }
}
