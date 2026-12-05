package com.omnitools.ported;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.UNMAPPED_class_265;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.UNMAPPED_class_2664;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.UNMAPPED_class_2743;
import net.minecraft.UNMAPPED_class_2777;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every Minecraft read of the AntiCheat module lives here (like Mc.java for the rest of the mod).
 *
 * Names used WITHOUT reflection are the ones the rest of OmniTools already uses and that the notes list as confirmed:
 *  position getters, rotation, uuid, world, block state at a position, game mode, ping (Board.ping).
 *
 * Signals whose intermediary names were not in the first dumps (on-ground, in-water, climbing, vehicle, gliding, effects, abilities, target size)
 * are found by reflection from a list of candidate names. All candidates below were CONFIRMED by the owner's dump of 2026-11-01
 * (99_extra.txt: Entity level/5799/5771/5765/17681/17682, LivingEntity method_6101/6128/6088 -> Map, Player method_31549 -> class_1656
 * with boolean fields field_7480/7479/7478/7477/7476). A candidate is only accepted when its shape matches
 * (public, no arguments, expected return type). If no candidate matches, the signal is "missing": it reads as UNKNOWN and the movement
 * checks that need it do not judge (no data = no detection). signalReport() lists what was found, for the GUI and the dump request
 * (tools/dump_anticheat.bat prints the real names so the candidates can be confirmed).
 */
public final class AcMc {
    private AcMc() {}

    /** One reflective signal with its candidate names. */
    static final class Sig {
        final String label;
        final Class<?> returns;
        final String[] candidates;
        Method method;
        boolean searched;
        String foundName = "";

        Sig(String label, Class<?> returns, String... candidates) {
            this.label = label;
            this.returns = returns;
            this.candidates = candidates;
        }
    }

    static final Sig ON_GROUND = new Sig("on ground", boolean.class, "level");
    static final Sig IN_WATER = new Sig("touching water", boolean.class, "method_5799");
    static final Sig IN_LAVA = new Sig("in lava", boolean.class, "method_5771");
    static final Sig CLIMBING = new Sig("climbing", boolean.class, "method_6101");
    static final Sig VEHICLE = new Sig("riding a vehicle", boolean.class, "method_5765");
    static final Sig GLIDING = new Sig("gliding (elytra)", boolean.class, "method_6128");
    static final Sig EFFECTS = new Sig("active potion effects", Map.class, "method_6088");
    static final Sig WIDTH = new Sig("entity width", float.class, "method_17681");
    static final Sig HEIGHT = new Sig("entity height", float.class, "method_17682");
    static final Sig GRAVITY = new Sig("effective gravity", double.class, "method_61426", "method_56989");
    static final Sig JUMP_VEL = new Sig("jump velocity", float.class, "method_6106");
    static final Sig ABILITIES = new Sig("player abilities", Object.class, "method_31549");
    private static final String[] ABILITY_FLY_FIELDS = { "field_7479", "field_7478" }; // flying / mayfly (either one exempts)

    static final Sig[] ALL_SIGS = { ON_GROUND, IN_WATER, IN_LAVA, CLIMBING, VEHICLE, GLIDING, EFFECTS, WIDTH, HEIGHT, ABILITIES, GRAVITY, JUMP_VEL };

    private static void resolve(Object sample, Sig s) {
        if (s.searched) return;
        s.searched = true;
        for (String name : s.candidates) {
            for (Class<?> c = sample.getClass(); c != null && s.method == null; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    if (!m.getName().equals(name) || m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())) continue;
                    boolean shape = s.returns == Object.class ? !m.getReturnType().isPrimitive() : s.returns.isAssignableFrom(m.getReturnType()) || m.getReturnType() == s.returns;
                    if (!shape) continue;
                    try {
                        m.setAccessible(true);
                        s.method = m;
                        s.foundName = name;
                    } catch (RuntimeException e) {
                        // not accessible: try the next candidate
                    }
                }
            }
            if (s.method != null) break;
        }
        if (s.method == null) Mc.LOG.warn("[OmniTools] anticheat signal '{}' not found (candidates {}): checks that need it will not judge. Run tools\\dump_anticheat.bat and send dump\\99_extra.txt", s.label, String.join(",", s.candidates));
    }

    private static Object call(Object target, Sig s) {
        resolve(target, s);
        if (s.method == null) return null;
        try {
            return s.method.invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** true / false / null (unknown) */
    static Boolean flag(Object target, Sig s) {
        Object r = call(target, s);
        return r instanceof Boolean ? (Boolean) r : null;
    }

    private static int tri(Boolean b) { return b == null ? AcMove.UNKNOWN : b ? AcMove.YES : AcMove.NO; }

    // ---------- forced movement (knockback, teleports done by OmniTools or other code that reports here) ----------
    private static final Map<UUID, Long> FORCED = new ConcurrentHashMap<>(); // written by the network threads too (outbound), read by the server thread

    static void noteForced(UUID id, long now) { FORCED.put(id, now); }

    static long sinceForced(UUID id, long now) {
        Long t = FORCED.get(id);
        return t == null ? Long.MAX_VALUE : Math.max(0, now - t);
    }

    static void forget(UUID id) {
        FORCED.remove(id);
        TELEPORTED.remove(id);
        KB.remove(id);
    }

    // ---------- the server's own packets: last teleport and last push (written by network threads, read by the server thread) ----------
    private static final Map<UUID, Long> TELEPORTED = new ConcurrentHashMap<>();
    private static final Map<UUID, double[]> KB = new ConcurrentHashMap<>(); // {time ms, vx, vy, vz} of the newest velocity packet of the player itself

    static long sinceTeleport(UUID id, long now) {
        Long t = TELEPORTED.get(id);
        return t == null ? Long.MAX_VALUE : Math.max(0, now - t);
    }

    /** The newest push (velocity packet) that was not looked at yet, or null. Taking it clears it. */
    static double[] takeKb(UUID id) { return KB.remove(id); }

    // ---------- forced movement seen in the packets the SERVER sends to the player ----------
    /**
     * Called from the send mixin for every packet to a player (any thread). Only four packet kinds matter, everything else leaves at once:
     * class_2743 velocity update of the player itself (knockback, damage push), class_2664 explosion WITH knockback for this player (TNT, creeper, wind charge),
     * ClientboundSetEntityMotionPacket position/look correction (any server teleport: /tp, ender pearl, portal, rubber band), class_2777 entity position of the player itself.
     * Never throws, never changes the packet.
     */
    public static void outbound(Object handler, Object pkt) {
        try {
            if (!(pkt instanceof class_2743) && !(pkt instanceof class_2664) && !(pkt instanceof ClientboundSetEntityMotionPacket) && !(pkt instanceof class_2777)) return;
            if (!(handler instanceof ServerGamePacketListenerImpl h)) return;
            ServerPlayer p = h.field_14140;
            if (p == null) return;
            int id = p.method_5628();
            boolean mine;
            if (pkt instanceof class_2743 v) mine = v.method_11818() == id;
            else if (pkt instanceof class_2777 e) mine = e.comp_3237() == id;
            else if (pkt instanceof class_2664 x) mine = x.comp_2884().isPresent();
            else mine = true;
            if (mine) {
                long now = System.currentTimeMillis();
                UUID uid = p.method_5667();
                noteForced(uid, now);
                if (pkt instanceof class_2743 v) {
                    Vec3 vel = v.method_73085();
                    if (vel != null) KB.put(uid, new double[] { now, vel.field_1352, vel.field_1351, vel.field_1350 });
                } else if (pkt instanceof ClientboundSetEntityMotionPacket) {
                    TELEPORTED.put(uid, now);
                }
            }
        } catch (Throwable t) {
            // a hook must never disturb the connection
        }
    }

    /** Riptide trident dash (LivingEntity.method_6123 = isUsingRiptide). */
    private static boolean riptide(ServerPlayer p) {
        try {
            return p.method_6123();
        } catch (Throwable t) {
            return false;
        }
    }

    /** A block that is being pushed by a piston (it carries and moves entities); the plain extended piston does not. */
    static boolean movingPiston(String blockText) { return blockText != null && blockText.contains("minecraft:moving_piston"); }

    // ---------- block text ----------
    private static boolean airLike(String s) {
        return s.startsWith("Block{minecraft:air}") || s.startsWith("Block{minecraft:cave_air}") || s.startsWith("Block{minecraft:void_air}");
    }

    private static boolean liquid(String s) { return s.startsWith("Block{minecraft:water}") || s.startsWith("Block{minecraft:lava}") || s.startsWith("Block{minecraft:bubble_column}"); }

    private static final String[] SPECIAL = { "cobweb", "vine", "ladder", "scaffolding", "powder_snow", "bubble_column", "honey_block", "slime_block", "sweet_berry",
            "_bed", "twisting", "weeping", "cave_vines", "snow[layers", "moss_carpet" };

    private static boolean special(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        for (String k : SPECIAL) if (l.contains(k)) return true;
        return false;
    }

    private static String at(ServerLevel w, int x, int y, int z) { return w.method_8320(new BlockPos(x, y, z)).toString(); }

    // ---------- game mode ----------
    /** 0 survival-like (checked), 1 creative, 2 spectator, -1 unknown */
    static int modeOf(ServerPlayer p) {
        try {
            GameRules m = p.field_13974.method_14257();
            String n = String.valueOf(m);
            if ("CREATIVE".equalsIgnoreCase(n) || m == GameRules.field_9220) return 1;
            if ("SPECTATOR".equalsIgnoreCase(n)) return 2;
            return 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Flight allowed or active through the abilities object; null = unknown. */
    static Boolean mayFly(ServerPlayer p) {
        Object ab = call(p, ABILITIES);
        if (ab == null) return null;
        boolean any = false, found = false;
        for (String f : ABILITY_FLY_FIELDS) {
            try {
                Field fl = ab.getClass().getField(f);
                if (fl.getType() == boolean.class) {
                    found = true;
                    any |= fl.getBoolean(ab);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                // this candidate does not exist
            }
        }
        return found ? any : null;
    }

    /**
     * Fly enforcement helpers. Names from the dump of 2026-11-08: class_1656 (PlayerAbilities) field_7478 allowFlying, field_7479 flying,
     * Player.method_7355 sendAbilitiesUpdate, Entity.method_5859 requestTeleport(x, y, z), MinecraftServer.method_3718 isFlightEnabled,
     * MinecraftDedicatedServer (class_3176).method_73595 setAllowFlight(boolean). NOT verified in the game.
     * Takes the flight ability away; true when something was changed.
     */
    static boolean denyFlight(ServerPlayer p) {
        try {
            Object ab = call(p, ABILITIES);
            if (ab == null) return false;
            boolean changed = false;
            for (String f : new String[] { "field_7478", "field_7479" }) {
                try {
                    Field fl = ab.getClass().getField(f);
                    if (fl.getType() == boolean.class && fl.getBoolean(ab)) {
                        fl.setBoolean(ab, false);
                        changed = true;
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // this field does not exist
                }
            }
            if (changed) p.method_7355();
            return changed;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Pulls the player to a position (the server's own teleport with the client confirmation). */
    static boolean setback(ServerPlayer p, double x, double y, double z) {
        try {
            p.method_5859(x, y, z);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Switches the server's allow-flight off. Returns 1 = was on and is now off, 0 = already off, -1 = unknown / failed. */
    static int denyServerFlight(Object server) {
        try {
            if (server == null) return -1;
            Boolean on = (Boolean) server.getClass().getMethod("method_3718").invoke(server);
            if (on == null || !on) return 0;
            server.getClass().getMethod("method_73595", boolean.class).invoke(server, false);
            return 1;
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---------- the movement sample ----------
    /** Reads one movement sample from the live player. Server thread only. */
    static AcMove.Sample sample(ServerPlayer p, long now, AcMove.Sample prev) {
        AcMove.Sample s = new AcMove.Sample();
        s.t = now;
        s.x = p.method_23317();
        s.y = p.method_23318();
        s.z = p.method_23321();
        ServerLevel w = p.method_51469();
        s.worldKey = Mc.worldId(w).hashCode();
        if (riptide(p)) noteForced(Mc.uuid(p), now); // the dash moves the player far faster than walking
        int bx = (int) Math.floor(s.x), by = (int) Math.floor(s.y), bz = (int) Math.floor(s.z);
        String feet = at(w, bx, by, bz);
        String below = at(w, bx, (int) Math.floor(s.y - 0.2), bz);
        boolean feetLiquid = liquid(feet);
        Boolean water = flag(p, IN_WATER), lava = flag(p, IN_LAVA);
        s.inLiquid = feetLiquid || Boolean.TRUE.equals(water) || Boolean.TRUE.equals(lava) ? AcMove.YES
                : (water == null && lava == null ? AcMove.NO /* the block text already says "not in liquid" */ : AcMove.NO);
        String under = at(w, bx, (int) Math.floor(s.y - 0.1), bz);
        s.liquidBelow = liquid(under) && !feetLiquid && airLike(feet) ? AcMove.YES : AcMove.NO;
        String belowLower = below.toLowerCase(Locale.ROOT);
        s.slippery = belowLower.contains("ice") || belowLower.contains("slime_block") || belowLower.contains("honey_block") ? AcMove.YES : AcMove.NO;
        s.special = special(feet) || special(below) ? AcMove.YES : AcMove.NO;
        s.climbing = tri(flag(p, CLIMBING));
        s.vehicle = tri(flag(p, VEHICLE));
        s.gliding = tri(flag(p, GLIDING));
        Boolean fly = mayFly(p);
        s.flying = tri(fly);
        Boolean claimed = flag(p, ON_GROUND);
        boolean supported = AcGeo.standsOn(blocks(w), s.x, s.y, s.z); // standing on a collision shape (fence, wall, gate, slab ...): never a hover
        if (supported) s.onGround = AcMove.YES;
        else if (claimed == null) s.onGround = AcMove.UNKNOWN;
        else if (claimed && groundIsAir(w, s.x, s.y, s.z)) s.onGround = AcMove.NO; // the client says "on ground" but nothing is under the feet
        else s.onGround = claimed ? AcMove.YES : AcMove.NO;
        // piston: only looked for when the player moved noticeably (about 0.5 block in one sample), so a standing or slow player costs nothing extra
        if (prev != null && Math.hypot(s.x - prev.x, s.z - prev.z) + Math.abs(s.y - prev.y) > 0.5) {
            int hy = by + 1;
            if (movingPiston(feet) || movingPiston(at(w, bx, hy, bz)) || movingPiston(at(w, bx, by - 1, bz)) || movingPiston(at(w, bx + 1, by, bz)) || movingPiston(at(w, bx - 1, by, bz))
                    || movingPiston(at(w, bx, by, bz + 1)) || movingPiston(at(w, bx, by, bz - 1))) noteForced(Mc.uuid(p), now);
        }
        s.sinceForced = sinceForced(Mc.uuid(p), now);
        s.sinceTeleport = sinceTeleport(Mc.uuid(p), now);
        readEffects(p, s);
        Object gv = call(p, GRAVITY), jv = call(p, JUMP_VEL);
        if (gv instanceof Number n) s.gravity = n.doubleValue();
        if (jv instanceof Number n) s.jumpVel = n.doubleValue();
        s.usingSlow = usingSlowItem(p);
        s.rocketHeld = rocketInHand(p);
        readBody(p, w, s, prev);
        return s;
    }

    /**
     * NoSlow signal. Names from the dump of 2026-11-02: LivingEntity.method_6115 = is using an item, method_6030 = the item in use (ItemStack),
     * ItemStack.getItem = its item (Item), Items constants field_8102 BOW, field_8399 CROSSBOW, field_8255 SHIELD, field_27070 SPYGLASS, field_8547 TRIDENT.
     * YES = using one of these, NO = not using or another item, UNKNOWN = the read failed.
     */
    /** ElytraFly signal: a firework rocket (Items.field_8639) in the main hand (LivingEntity.getHealth) or the off hand (method_6079). */
    private static int rocketInHand(ServerPlayer p) {
        try {
            ItemStack a = p.getHealth(), b = p.method_6079();
            boolean r = a != null && a.getItem() == Items.field_8639 || b != null && b.getItem() == Items.field_8639;
            return r ? AcMove.YES : AcMove.NO;
        } catch (Throwable t) {
            return AcMove.UNKNOWN;
        }
    }

    /** Any item in use (LivingEntity.method_6115): YES / NO / UNKNOWN. */
    static int usingAny(ServerPlayer p) {
        try {
            return p.method_6115() ? AcMove.YES : AcMove.NO;
        } catch (Throwable t) {
            return AcMove.UNKNOWN;
        }
    }

    /** A container window other than the player's own is open: Player.field_7498 (own screen handler) differs from ServerPlayer.field_7512 (the current one). */
    static int containerOpen(ServerPlayer p) {
        try {
            if (p.field_7512 == null || p.field_7498 == null) return AcMove.UNKNOWN;
            return p.field_7512 != p.field_7498 ? AcMove.YES : AcMove.NO;
        } catch (Throwable t) {
            return AcMove.UNKNOWN;
        }
    }

    private static int usingSlowItem(ServerPlayer p) {
        try {
            if (!p.method_6115()) return AcMove.NO;
            ItemStack st = p.method_6030();
            if (st == null) return AcMove.UNKNOWN;
            Item it = st.getItem();
            boolean slow = it == Items.field_8102 || it == Items.field_8399 || it == Items.field_8255 || it == Items.field_27070 || it == Items.field_8547;
            return slow ? AcMove.YES : AcMove.NO;
        } catch (Throwable t) {
            return AcMove.UNKNOWN;
        }
    }

    /**
     * Fall counter, wall contact and the block geometry around the body. Names (dump 2026-11-01): Entity.field_6017 (public double fall counter),
     * field_5976 (public boolean horizontal collision), BlockState -> class_4971.method_26220 (collision shape) -> class_265.method_1090 (list of AABB boxes).
     * The geometry is only looked at when it can matter: the body box is re-tested when the player moved, the path only for steps of half a block or more,
     * and nothing at all while the player is in the 2.5 s after a forced move (the movement checks ignore those samples anyway).
     */
    private static void readBody(ServerPlayer p, ServerLevel w, AcMove.Sample s, AcMove.Sample prev) {
        try {
            s.fallDistance = p.field_6017;
            s.hCollide = p.field_5976 ? AcMove.YES : AcMove.NO;
        } catch (Throwable t) {
            s.fallDistance = Double.NaN;
            s.hCollide = AcMove.UNKNOWN;
        }
        if (s.sinceForced < 2500) {
            s.insideSolid = AcMove.NO;
            s.crossedSolid = AcMove.NO;
            return;
        }
        double[] box = boxOf(p);
        if (Double.isNaN(box[0]) || Double.isNaN(box[1])) {
            s.insideSolid = AcMove.UNKNOWN;
            s.crossedSolid = AcMove.UNKNOWN;
            return;
        }
        AcGeo.Blocks b = blocks(w);
        boolean sameWorld = prev != null && prev.worldKey == s.worldKey;
        double moved = sameWorld ? Math.hypot(s.x - prev.x, s.z - prev.z) + Math.abs(s.y - prev.y) : 99;
        if (sameWorld && moved < 0.02 && prev.insideSolid != AcMove.UNKNOWN) s.insideSolid = prev.insideSolid;
        else s.insideSolid = AcGeo.bodyInside(b, s.x, s.y, s.z, box[0], box[1], 0.1) ? AcMove.YES : AcMove.NO;
        s.crossedSolid = sameWorld && moved >= 0.5 && moved < 10
                && AcGeo.pathCrosses(b, prev.x, prev.y, prev.z, s.x, s.y, s.z, box[1], 0.1) ? AcMove.YES : AcMove.NO;
    }

    // ---------- block geometry ----------
    private static final double[][] NO_BOXES = new double[0][];

    private static double[][] boxesOf(ServerLevel w, int x, int y, int z) {
        try {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState st = w.method_8320(pos);
            class_265 sh = st.method_26220((BlockGetter) w, pos);
            if (sh == null || sh.method_1110()) return NO_BOXES;
            List<AABB> l = sh.method_1090();
            double[][] r = new double[l.size()][];
            for (int i = 0; i < r.length; i++) {
                AABB q = l.get(i);
                r[i] = new double[] { q.field_1323, q.field_1322, q.field_1321, q.field_1320, q.field_1325, q.field_1324 };
            }
            return r;
        } catch (Throwable t) {
            return NO_BOXES; // unknown block = nothing to collide with (never a false 'solid')
        }
    }

    /** A world view for AcGeo with a small per-call cache (one entry per cell). */
    static AcGeo.Blocks blocks(ServerLevel w) {
        final Map<Long, double[][]> cache = new HashMap<>();
        return (x, y, z) -> {
            long k = ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
            double[][] r = cache.get(k);
            if (r == null) {
                r = boxesOf(w, x, y, z);
                cache.put(k, r);
            }
            return r;
        };
    }

    /** Line of sight where only OPAQUE blocks block the view (glass, leaves, fences do not): used for hiding, so a player behind a window is never hidden. */
    static boolean entityVisibleOpaque(ServerPlayer p, double tx, double ty, double tz, double w, double h) {
        try {
            final ServerLevel world = p.method_51469();
            final AcGeo.Blocks base = blocks(world);
            AcGeo.Blocks opaque = (x, y, z) -> {
                BlockState st = world.method_8320(new BlockPos(x, y, z));
                return st != null && st.method_26225() ? base.boxes(x, y, z) : null;
            };
            return AcGeo.entityVisible(opaque, p.method_23317(), p.method_23318() + AcCombat.EYE_HEIGHT, p.method_23321(), tx, ty, tz, w, h);
        } catch (Throwable t) {
            return true;
        }
    }

    /** True when the ore at bp had no air or liquid next to it except the cell of the previous break prev ({x,y,z} or null). Unreadable = false. */
    static boolean blindOre(ServerPlayer p, BlockPos bp, int[] prev) {
        try {
            ServerLevel w = p.method_51469();
            int x = bp.method_10263(), y = bp.method_10264(), z = bp.method_10260();
            int[][] d = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 1, 0 }, { 0, -1, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
            for (int[] o : d) {
                int nx = x + o[0], ny = y + o[1], nz = z + o[2];
                if (prev != null && prev[0] == nx && prev[1] == ny && prev[2] == nz) continue;
                String t = at(w, nx, ny, nz);
                if (airLike(t) || liquid(t)) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- events: break progress, line of sight, push ----------
    /** The game's own break progress per tick of this block for this player (class_4971.method_26165), NaN when it cannot be read. */
    static double breakDelta(ServerPlayer p, Object state, BlockPos pos) {
        try {
            if (!(state instanceof BlockState st)) return Double.NaN;
            return st.method_26165(p, (BlockGetter) p.method_51469(), pos);
        } catch (Throwable t) {
            return Double.NaN;
        }
    }

    /** Can the player's eye see the block (or the clicked point 'aim' inside it)? Unknown (any failure) = true. */
    static boolean blockVisible(ServerPlayer p, BlockPos pos, double[] aim) {
        try {
            AcGeo.Blocks b = blocks(p.method_51469());
            return AcGeo.cellVisible(b, p.method_23317(), p.method_23318() + AcCombat.EYE_HEIGHT, p.method_23321(), pos.method_10263(), pos.method_10264(), pos.method_10260(), aim);
        } catch (Throwable t) {
            return true;
        }
    }

    /** Can the player's eye see the target entity (box width/height known)? Unknown = true. */
    static boolean entityVisible(ServerPlayer p, double tx, double ty, double tz, double w, double h) {
        try {
            if (Double.isNaN(w) || Double.isNaN(h)) return true;
            return AcGeo.entityVisible(blocks(p.method_51469()), p.method_23317(), p.method_23318() + AcCombat.EYE_HEIGHT, p.method_23321(), tx, ty, tz, w, h);
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * A push that cannot be judged: a raised shield, or a solid block right behind the player in the push direction (he cannot move that way).
     * (vx,vz) = blocks per tick. Any failure = not judged (true).
     */
    static boolean pushBlocked(ServerPlayer p, double vx, double vz) {
        try {
            if (p.method_6039()) return true;
            double h = Math.hypot(vx, vz);
            if (h < 1e-6) return true;
            double ux = vx / h, uz = vz / h;
            AcGeo.Blocks b = blocks(p.method_51469());
            double x = p.method_23317(), y = p.method_23318(), z = p.method_23321();
            for (double d : new double[] { 0.5, 0.8, 1.2 }) {
                for (double hy : new double[] { 0.3, 1.0, 1.6 }) if (AcGeo.pointInside(b, x + ux * d, y + hy, z + uz * d, 0.0)) return true;
            }
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    /** Live values for the Criticals check: {fall counter, claimed on-ground as YES/NO/UNKNOWN}. */
    static double[] fallState(ServerPlayer p) {
        double fall = Double.NaN;
        try {
            fall = p.field_6017;
        } catch (Throwable t) {
            // stays NaN
        }
        return new double[] { fall, tri(flag(p, ON_GROUND)) };
    }

    // ---------- potion effects ----------
    /**
     * Fills the Speed / Jump Boost / Levitation / Slow Falling levels of the sample. Names (dump 2026-11-01): LivingEntity.method_6088 (public Map of
     * RegistryEntry -> MobEffectInstance), MobEffectInstance.method_5579 (effect entry) + method_5578 (amplifier), Holder.method_55840 (id text such as "minecraft:speed").
     * Other effects are ignored on purpose (none of them can make a player faster, higher or float). Unreadable effects: effectsKnown = false, all levels stay -1.
     */
    static void readEffects(ServerPlayer p, AcMove.Sample s) {
        Object eff = call(p, EFFECTS);
        if (!(eff instanceof Map)) {
            s.effectsKnown = false;
            return;
        }
        try {
            for (Object v : ((Map<?, ?>) eff).values()) {
                if (!(v instanceof MobEffectInstance inst)) continue;
                Object type = inst.method_5579();
                if (!(type instanceof Holder<?> entry)) continue;
                String id = entry.method_55840();
                int amp = inst.method_5578();
                applyEffect(s, id, amp);
            }
            s.effectsKnown = true;
        } catch (Throwable t) {
            s.effectsKnown = false;
            s.speedAmp = s.jumpAmp = s.levitationAmp = -1;
            s.slowFalling = false;
        }
    }

    /** Pure part of the effect reading (tested): id text + amplifier -> sample fields. */
    static void applyEffect(AcMove.Sample s, String id, int amp) {
        if (id == null) return;
        switch (id) {
            case "minecraft:speed" -> s.speedAmp = Math.max(s.speedAmp, amp);
            case "minecraft:jump_boost" -> s.jumpAmp = Math.max(s.jumpAmp, amp);
            case "minecraft:levitation" -> s.levitationAmp = Math.max(s.levitationAmp, amp);
            case "minecraft:slow_falling" -> s.slowFalling = true;
            default -> { }
        }
    }

    // ---------- interaction range attributes ----------
    private static boolean rangeRead, rangeFailed;

    /**
     * Reads the player's real reach: LivingEntity.method_45325(RegistryEntry) with MobSpawnType.field_47759 (entity interaction range, vanilla 3.0)
     * and MobSpawnType.field_47758 (block interaction range, vanilla 4.5). On any failure the values stay NaN and the vanilla defaults apply.
     */
    static void readRanges(ServerPlayer p, AcCtx c) {
        try {
            c.entityRange = p.method_45325(MobSpawnType.field_47759);
            c.blockRange = p.method_45325(MobSpawnType.field_47758);
            rangeRead = true;
        } catch (Throwable t) {
            rangeFailed = true;
            c.entityRange = Double.NaN;
            c.blockRange = Double.NaN;
        }
    }

    /** The server's own check of a claimed ground contact: all five columns under the feet are air. */
    private static boolean groundIsAir(ServerLevel w, double x, double y, double z) {
        int by = (int) Math.floor(y - 0.2);
        double[][] off = { { 0, 0 }, { 0.31, 0 }, { -0.31, 0 }, { 0, 0.31 }, { 0, -0.31 } };
        for (double[] o : off) {
            String st = at(w, (int) Math.floor(x + o[0]), by, (int) Math.floor(z + o[1]));
            if (!airLike(st)) return false;
        }
        return true;
    }

    // ---------- targets ----------
    /** Width and height of an entity box, or NaN when the getters are not available. */
    static double[] boxOf(Entity e) {
        Object w = call(e, WIDTH), h = call(e, HEIGHT);
        if (w instanceof Float && h instanceof Float) return new double[] { (Float) w, (Float) h };
        return new double[] { Double.NaN, Double.NaN };
    }

    // ---------- reporting ----------
    static List<String> signalReport(ServerPlayer anyPlayer) {
        List<String> l = new ArrayList<>();
        for (Sig s : ALL_SIGS) {
            if (anyPlayer != null) resolve(anyPlayer, s);
            l.add(s.label + ": " + (!s.searched ? "not tried yet" : s.method != null ? "found" : "MISSING"));
        }
        l.add("interaction range attributes: " + (rangeFailed ? "MISSING" : rangeRead ? "found" : "not tried yet"));
        return l;
    }

    /** True when the signals the movement checks need are all present. */
    static boolean movementSignalsOk() {
        return ON_GROUND.method != null && VEHICLE.method != null && GLIDING.method != null && CLIMBING.method != null;
    }

    // ---------- vehicle in the air (boat): reflective, never throws ----------
    private static java.lang.reflect.Field boatLoc;
    private static boolean boatLocSearched;

    /** the vehicle the player rides, or null */
    static Object vehicleOf(ServerPlayer p) {
        try {
            return p.method_5854();
        } catch (Throwable t) {
            return null;
        }
    }

    /** true / false for a boat whose location field (class_10255.field_54433, enum Location) is readable, null for anything else */
    static Boolean boatInAir(Object vehicle) {
        if (vehicle == null) return null;
        try {
            if (!boatLocSearched) {
                boatLocSearched = true;
                for (Class<?> k = vehicle.getClass(); k != null && boatLoc == null; k = k.getSuperclass()) {
                    try {
                        java.lang.reflect.Field f = k.getDeclaredField("field_54433");
                        f.setAccessible(true);
                        boatLoc = f;
                    } catch (NoSuchFieldException e) {
                        // look in the superclass
                    }
                }
            }
            if (boatLoc == null || !boatLoc.getDeclaringClass().isInstance(vehicle)) return null;
            Object v = boatLoc.get(vehicle);
            if (!(v instanceof Enum<?> en)) return null;
            return en.name().equals("field_7720") || en.name().equals("IN_AIR");
        } catch (Throwable t) {
            return null;
        }
    }

    static double vehicleY(Object vehicle) {
        try {
            return vehicle instanceof Entity e ? e.method_23318() : Double.NaN;
        } catch (Throwable t) {
            return Double.NaN;
        }
    }
}
