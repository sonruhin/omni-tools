package com.omnitools.client;

import com.omnitools.core.Log;
import com.omnitools.net.Net;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * Client companion: draws the real OmniTools screen and answers its clicks.
 *
 * <p>Players without it keep working through the chest fallback, so the mod stays optional on the
 * client side.</p>
 */
public final class OmniToolsClient implements ClientModInitializer {
    public static final int VERSION = 4;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Net.OpenPanel.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    if (context.client().screen instanceof OmniScreen old) old.suppressClosePacket();
                    context.client().setScreen(new OmniScreen(payload));
                }));

        ClientPlayNetworking.registerGlobalReceiver(Net.ClosePanel.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    if (context.client().screen instanceof OmniScreen old) {
                        old.suppressClosePacket();
                        context.client().setScreen(null);
                    }
                }));

        Log.info("OmniTools client GUI ready (" + VERSION + ")");
    }
}
