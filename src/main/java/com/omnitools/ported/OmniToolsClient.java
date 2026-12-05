package com.omnitools.ported;

import net.fabricmc.api.ClientModInitializer;

/**
 * Client entry point (Fabric calls it only on a client, never on a dedicated server).
 * The client part nullToEmpty OmniTools is optional for the players: without it everything on the server still works,
 * the player just does not getValue the price tooltip and the search box in the Ender Chest (see ClientNet).
 */
public class OmniToolsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientNet.init();
    }
}
