package com.omnitools.client;

import com.omnitools.core.Log;
import net.fabricmc.api.ClientModInitializer;

/**
 * Optional companion. Its only job is registering the OmniTools channel so the server can detect
 * the mod; every feature still works for 100% vanilla clients thanks to the auto resource pack.
 */
public final class OmniToolsClient implements ClientModInitializer {
    public static final int VERSION = 3;

    @Override
    public void onInitializeClient() {
        Log.info("OmniTools client companion ready");
    }
}
