package com.omnitools.ported;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Who is a Java player and who is a Bedrock player (Geyser / Floodgate). Both bridges are OPTIONAL: they are reached by reflection, so
 * the module compiles and runs without them. A player is never guessed: when nothing can say, the platform is UNKNOWN and the
 * detection code applies the larger leniency and no automatic punishment.
 *
 * Order nullToEmpty evidence (decide()):
 *  1. Floodgate API answers            -> authoritative
 *  2. Geyser API answers               -> authoritative
 *  3. OmniTools' own Bedrock heuristic (Floodgate-style UUID / name prefix) says Bedrock -> BEDROCK, source "heuristic"
 *  4. no bridge is installed at all    -> JAVA (nobody can be a Bedrock player), source "no-bridge"
 *  5. otherwise                        -> UNKNOWN
 */
final class AcPlatform {
    private AcPlatform() {}

    static final class Result {
        final AcPlayer.Platform platform;
        final String source;
        final String floodgate;

        Result(AcPlayer.Platform platform, String source, String floodgate) {
            this.platform = platform;
            this.source = source;
            this.floodgate = floodgate;
        }
    }

    /** Pure decision. fgAnswer / geyserAnswer are null when that API is not available or did not answer. */
    static Result decide(Boolean fgAnswer, Boolean geyserAnswer, boolean heuristicBedrock, boolean bridgeInstalled, boolean fgInstalled) {
        String fgText = fgAnswer != null ? (fgAnswer ? "player" : "not a floodgate player") : (fgInstalled ? "unknown" : "not installed");
        if (fgAnswer != null) return new Result(fgAnswer ? AcPlayer.Platform.BEDROCK : AcPlayer.Platform.JAVA, "floodgate", fgText);
        if (geyserAnswer != null) return new Result(geyserAnswer ? AcPlayer.Platform.BEDROCK : AcPlayer.Platform.JAVA, "geyser", fgText);
        if (heuristicBedrock) return new Result(AcPlayer.Platform.BEDROCK, "heuristic", fgText);
        if (!bridgeInstalled) return new Result(AcPlayer.Platform.JAVA, "no-bridge", fgText);
        return new Result(AcPlayer.Platform.UNKNOWN, "unverified", fgText);
    }

    // ---------- reflection ----------
    private static boolean searched;
    private static Object fgApi;
    private static Method fgIs;
    private static Object geyserApi;
    private static Method geyserIs;
    private static boolean fgPresent, geyserPresent;

    private static synchronized void search() {
        if (searched) return;
        searched = true;
        try {
            Class<?> c = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            fgPresent = true;
            fgApi = c.getMethod("getInstance").invoke(null);
            fgIs = c.getMethod("isFloodgatePlayer", UUID.class);
        } catch (ClassNotFoundException e) {
            fgPresent = false;
        } catch (Throwable t) {
            fgPresent = true; // the class exists but the API is not ready: counts as installed, answer unknown
            fgApi = null;
            Mc.LOG.warn("[OmniTools] anticheat: Floodgate API found but not usable: {}", t.toString());
        }
        try {
            Class<?> c = Class.forName("org.geysermc.geyser.api.GeyserApi");
            geyserPresent = true;
            geyserApi = c.getMethod("api").invoke(null);
            geyserIs = c.getMethod("isBedrockPlayer", UUID.class);
        } catch (ClassNotFoundException e) {
            geyserPresent = false;
        } catch (Throwable t) {
            geyserPresent = true;
            geyserApi = null;
        }
    }

    /** The API object can appear later than the class (the bridge starts after us): ask again until it answers. */
    private static synchronized void refresh() {
        if (fgPresent && fgApi == null) {
            try {
                Class<?> c = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                fgApi = c.getMethod("getInstance").invoke(null);
                fgIs = c.getMethod("isFloodgatePlayer", UUID.class);
            } catch (Throwable ignored) {
                // still not ready
            }
        }
        if (geyserPresent && geyserApi == null) {
            try {
                Class<?> c = Class.forName("org.geysermc.geyser.api.GeyserApi");
                geyserApi = c.getMethod("api").invoke(null);
                geyserIs = c.getMethod("isBedrockPlayer", UUID.class);
            } catch (Throwable ignored) {
                // still not ready
            }
        }
    }

    private static Boolean ask(Object api, Method m, UUID id) {
        if (api == null || m == null) return null;
        try {
            Object r = m.invoke(api, id);
            return r instanceof Boolean ? (Boolean) r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Live detection. heuristicBedrock = Bedrock.is(player) nullToEmpty OmniTools. */
    static Result detect(UUID id, boolean heuristicBedrock) {
        search();
        refresh();
        Boolean fg = AcCfg.bool("platform.floodgate") ? ask(fgApi, fgIs, id) : null;
        Boolean gy = ask(geyserApi, geyserIs, id);
        return decide(fg, gy, heuristicBedrock, fgPresent || geyserPresent, fgPresent);
    }

    static synchronized String floodgateState() { search(); return fgPresent ? (fgApi != null ? "API ready" : "API not ready") : "not installed"; }

    static synchronized String geyserState() { search(); return geyserPresent ? (geyserApi != null ? "API ready" : "API not ready") : "not installed"; }

    static synchronized String bridgeStatus() {
        search();
        return "Floodgate: " + (fgPresent ? (fgApi != null ? "API ready" : "present, API not ready") : "not installed")
                + ", Geyser: " + (geyserPresent ? (geyserApi != null ? "API ready" : "present, API not ready") : "not installed");
    }

    /** Threshold multiplier for a platform. */
    static double leniency(AcPlayer.Platform p) {
        switch (p) {
            case BEDROCK: return AcCfg.dbl("platform.bedrock.leniency");
            case UNKNOWN: return AcCfg.dbl("platform.unknown.leniency");
            default: return 1.0;
        }
    }
}
