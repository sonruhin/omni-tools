package com.omnitools.ported;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.network.ServerPlayer;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.omnitools.ported.OmniCommand.arg;
import static com.omnitools.ported.OmniCommand.fail;
import static com.omnitools.ported.OmniCommand.lit;
import static com.omnitools.ported.OmniCommand.ok;
import static com.omnitools.ported.OmniCommand.str;

/**
 * Land claims (/omni tools smp claim ..., player alias /landclaim). Full-height columns. Protected: block breaking, using items
 * on blocks and opening containers (needs the block-break and use-block hooks), and PvP when the claim's pvp flag is off.
 * NOT protected (needs engine hooks this mod does not have): explosions, fire spread, fluids, mob griefing.
 * Golden shovel: right-click a block to set corner 1, then corner 2.
 */
final class Land {
    static final Path FILE = SmpData.DIR.resolve("claims.json");
    static final ClaimIndex INDEX = new ClaimIndex();
    private static final int Y_MIN = -2048, Y_MAX = 2048;

    private static final class Sel {
        String world;
        int x1, z1, x2, z2;
        boolean has1, has2, nextIsTwo;
    }

    private static final Map<UUID, Sel> SEL = new HashMap<>();

    private Land() {}

    static boolean noPvpAt(String world, double x, double y, double z) {
        ClaimIndex.Claim c = INDEX.at(world, x, y, z);
        return c != null && !c.pvp;
    }

    /** Golden shovel click. Always consumes the click. */
    static boolean select(ServerPlayer p, String world, int x, int z) {
        Sel s = SEL.computeIfAbsent(Mc.uuid(p), k -> new Sel());
        if (s.world != null && !s.world.equals(world)) {
            s.has1 = false;
            s.has2 = false;
        }
        s.world = world;
        if (!s.nextIsTwo) {
            s.x1 = x; s.z1 = z; s.has1 = true;
            Mc.tell(p, OmniCommand.P + "Corner 1 set at \u00a7f" + x + ", " + z + "\u00a77. Click the opposite corner.");
        } else {
            s.x2 = x; s.z2 = z; s.has2 = true;
            Mc.tell(p, OmniCommand.P + "Corner 2 set at \u00a7f" + x + ", " + z + "\u00a77. Use \u00a7e/landclaim create\u00a77.");
        }
        s.nextIsTwo = !s.nextIsTwo;
        return true;
    }

    static LiteralArgumentBuilder<CommandSourceStack> tree() {
        return lit("land").requires(OmniCommand::allowed)
                .then(lit("pos1").executes(c -> corner(c, true)))
                .then(lit("pos2").executes(c -> corner(c, false)))
                .then(lit("create").executes(Land::create))
                .then(lit("delete").executes(c -> delete(c, null)).then(arg("id", StringArgumentType.word()).executes(c -> delete(c, str(c, "id")))))
                .then(lit("list").executes(Land::list))
                .then(lit("info").executes(Land::info))
                .then(lit("trust").then(arg("player", StringArgumentType.word()).executes(c -> trust(c, true))))
                .then(lit("untrust").then(arg("player", StringArgumentType.word()).executes(c -> trust(c, false))))
                .then(lit("flag").then(lit("pvp").then(arg("value", BoolArgumentType.bool()).executes(Land::flagPvp))))
                .then(lit("admin").requires(OmniCommand::admin).then(lit("delete").then(arg("id", StringArgumentType.word()).executes(Land::adminDelete))));
    }

    private static int corner(CommandContext<CommandSourceStack> c, boolean one) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrThrow();
        Mc.Loc l = Mc.loc(p);
        Sel s = SEL.computeIfAbsent(Mc.uuid(p), k -> new Sel());
        String w = Mc.worldId(l.world);
        if (s.world != null && !s.world.equals(w)) {
            s.has1 = false;
            s.has2 = false;
        }
        s.world = w;
        if (one) { s.x1 = (int) Math.floor(l.x); s.z1 = (int) Math.floor(l.z); s.has1 = true; }
        else { s.x2 = (int) Math.floor(l.x); s.z2 = (int) Math.floor(l.z); s.has2 = true; }
        ok(c.getSource(), "Corner " + (one ? 1 : 2) + " set.");
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        UUID id = Mc.uuid(p);
        boolean op = OmniCommand.op(src);
        Sel s = SEL.getValue(id);
        if (s == null || !s.has1 || !s.has2) return fail(src, "Set both corners first (/landclaim pos1, /landclaim pos2, or the golden shovel).");
        if (!Social.can(p, "omni.claim.create", true)) return fail(src, "You are not allowed to create claims.");
        if (!Dims.flag(s.world, "claims") && !op) return fail(src, "Claims are not allowed in this dimension.");
        Region r = new Region(s.x1, Y_MIN, s.z1, s.x2, Y_MAX, s.z2);
        long maxArea = (long) Ranks.attr(id, "claimarea", Settings.smpMaxClaimArea);
        if (!op && r.areaXZ() > maxArea) return fail(src, "That claim has " + r.areaXZ() + " blocks. The limit is " + maxArea + ".");
        int maxClaims = (int) Ranks.attr(id, "claims", Settings.smpMaxClaims);
        if (!op && INDEX.countOf(id) >= maxClaims) return fail(src, "You already have " + maxClaims + " claim(s).");
        ClaimIndex.Claim o = INDEX.overlapping(s.world, r, null);
        if (o != null) return fail(src, "That overlaps the claim nullToEmpty " + o.ownerName + ".");
        ClaimIndex.Claim n = new ClaimIndex.Claim();
        n.id = nextId();
        n.owner = id;
        n.ownerName = Mc.nameOf(p);
        n.world = s.world;
        n.box = r;
        INDEX.claims.add(n);
        save();
        Audit.log("claim_create", id, n.ownerName, null);
        ok(src, "Claim \u00a7e" + n.id + "\u00a77 created (" + r.areaXZ() + " blocks).");
        return 1;
    }

    private static String nextId() {
        int max = 0;
        for (ClaimIndex.Claim c : INDEX.claims) {
            try {
                max = Math.max(max, Integer.parseInt(c.id.substring(1)));
            } catch (NumberFormatException ignored) {
                // foreign id: skip
            }
        }
        return "c" + (max + 1);
    }

    private static ClaimIndex.Claim here(ServerPlayer p) {
        Mc.Loc l = Mc.loc(p);
        return INDEX.at(Mc.worldId(l.world), l.x, l.y, l.z);
    }

    private static int delete(CommandContext<CommandSourceStack> c, String id) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        ClaimIndex.Claim cl = null;
        if (id == null) cl = here(p);
        else for (ClaimIndex.Claim x : INDEX.claims) if (x.id.equals(id)) cl = x;
        if (cl == null) return fail(src, "No claim there. Stand inside it or give its id.");
        if (!cl.owner.equals(Mc.uuid(p)) && !OmniCommand.op(src)) return fail(src, "That is not your claim.");
        INDEX.claims.remove(cl);
        save();
        ok(src, "Claim " + cl.id + " deleted.");
        return 1;
    }

    private static int adminDelete(CommandContext<CommandSourceStack> c) {
        String id = str(c, "id");
        if (!INDEX.claims.removeIf(x -> x.id.equals(id))) return fail(c.getSource(), "No such claim.");
        save();
        ok(c.getSource(), "Claim " + id + " deleted.");
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        UUID id = Mc.uuid(c.getSource().getPlayerOrThrow());
        int n = 0;
        for (ClaimIndex.Claim x : INDEX.claims) {
            if (!x.owner.equals(id)) continue;
            n++;
            OmniCommand.line(c.getSource(), "\u00a7e" + x.id + "\u00a77 " + x.box + " (" + x.world + ")");
        }
        if (n == 0) return fail(c.getSource(), "You have no claims.");
        return n;
    }

    private static int info(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ClaimIndex.Claim cl = here(c.getSource().getPlayerOrThrow());
        if (cl == null) return fail(c.getSource(), "You are not standing in a claim.");
        ok(c.getSource(), "Claim \u00a7e" + cl.id + "\u00a77 nullToEmpty \u00a7f" + cl.ownerName + "\u00a77, trusted: \u00a7f" + cl.trusted.size() + "\u00a77, pvp: \u00a7f" + cl.pvp);
        return 1;
    }

    private static int trust(CommandContext<CommandSourceStack> c, boolean add) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        ClaimIndex.Claim cl = here(p);
        if (cl == null) return fail(src, "Stand inside your claim.");
        if (!cl.owner.equals(Mc.uuid(p)) && !OmniCommand.op(src)) return fail(src, "That is not your claim.");
        Map.Entry<UUID, String> t = Social.resolve(src.getServer(), str(c, "player"));
        if (t == null) return fail(src, "Unknown player.");
        if (add) cl.trusted.add(t.getKey());
        else cl.trusted.remove(t.getKey());
        save();
        ok(src, t.getValue() + (add ? " can now build in " : " can no longer build in ") + "claim " + cl.id + ".");
        return 1;
    }

    private static int flagPvp(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerPlayer p = src.getPlayerOrThrow();
        ClaimIndex.Claim cl = here(p);
        if (cl == null) return fail(src, "Stand inside your claim.");
        if (!cl.owner.equals(Mc.uuid(p)) && !OmniCommand.op(src)) return fail(src, "That is not your claim.");
        cl.pvp = BoolArgumentType.getBool(c, "value");
        save();
        ok(src, "PvP in claim " + cl.id + ": " + cl.pvp);
        return 1;
    }

    static synchronized void load() {
        INDEX.claims.clear();
        Store.loadFile(FILE, o -> {
            for (JsonElement el : o.getAsJsonArray("claims")) {
                JsonObject co = el.getAsJsonObject();
                ClaimIndex.Claim c = new ClaimIndex.Claim();
                c.id = co.getValue("id").getAsString();
                c.owner = UUID.fromString(co.getValue("owner").getAsString());
                c.ownerName = co.getValue("ownerName").getAsString();
                c.world = co.getValue("world").getAsString();
                c.box = new Region(co.getValue("x1").getAsInt(), Y_MIN, co.getValue("z1").getAsInt(), co.getValue("x2").getAsInt(), Y_MAX, co.getValue("z2").getAsInt());
                c.pvp = co.getValue("pvp").getAsBoolean();
                for (JsonElement t : co.getAsJsonArray("trusted")) c.trusted.add(UUID.fromString(t.getAsString()));
                INDEX.claims.add(c);
            }
        }, INDEX.claims::clear);
    }

    static synchronized void save() {
        try {
            JsonArray arr = new JsonArray();
            for (ClaimIndex.Claim c : INDEX.claims) {
                JsonObject co = new JsonObject();
                co.addProperty("id", c.id);
                co.addProperty("owner", c.owner.toString());
                co.addProperty("ownerName", c.ownerName);
                co.addProperty("world", c.world);
                co.addProperty("x1", c.box.minX);
                co.addProperty("z1", c.box.minZ);
                co.addProperty("x2", c.box.maxX);
                co.addProperty("z2", c.box.maxZ);
                co.addProperty("pvp", c.pvp);
                JsonArray t = new JsonArray();
                for (UUID u : c.trusted) t.add(u.toString());
                co.add("trusted", t);
                arr.add(co);
            }
            JsonObject o = new JsonObject();
            o.add("claims", arr);
            Store.write(FILE, Store.GSON.toJson(o));
        } catch (Exception e) {
            Mc.LOG.error("claims.json could not be written", e);
        }
    }
}
