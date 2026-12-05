package com.omnitools.ported;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Method;
import java.util.UUID;

/** Event logic called from Hooks. Every method returns the vanilla-friendly answer when it is not responsible. */
final class Events {
    private static Method textMethod;
    private static boolean textSearched;

    private Events() {}

    private static ServerPlayer attackerOf(Object src) {
        Entity a = ((DamageTypes) src).method_5529();
        return a instanceof ServerPlayer p ? p : null;
    }

    /** true = let the entity die (vanilla), false = death cancelled (a session handled it). */
    static Object allowDeath(Object ent, Object src) {
        if (!(ent instanceof ServerPlayer v)) return Boolean.TRUE;
        MinecraftServer sv = Ticker.server();
        ServerPlayer killer = attackerOf(src);
        if (killer == null && v.method_6065() instanceof ServerPlayer k) killer = k;
        if (sv != null) {
            Object h2 = HProGame.allowDeath(sv, v, killer); // Hunter Pro (clan vs clan): spectator instead of death
            if (h2 != null) return h2;
        }
        if (sv != null && HunterPro.inMatch(Mc.uuid(v))) {
            Object h = HunterPro.allowDeath(sv, v, killer); // Hunter Basic: revive in the castle or a real death
            if (h != null) return h;
        }
        Session s = sv == null ? null : Session.of(Mc.uuid(v));
        if (s == null) return Boolean.TRUE;
        return !s.onDeath(sv, v, killer);
    }

    static Object allowDamage(Object ent, Object src, Object amount) {
        if (Npcs.isNpc(ent)) return Boolean.FALSE; // a click NPC cannot be hurt
        Object r = allowDamage0(ent, src);
        if (Boolean.TRUE.equals(r) && ent instanceof ServerPlayer v) {
            ServerPlayer att = attackerOf(src);
            if (att != null && att != v) PvpCore.onDamage(Mc.uuid(v), Mc.uuid(att), amount instanceof Float f ? f.doubleValue() : 1.0);
            if (att != null && att != v && Ticker.server() != null) HunterPro.onDamage(Ticker.server(), v, att, amount instanceof Float f2 ? f2.doubleValue() : 1.0);
            if (att != null && att != v && Ticker.server() != null) HProGame.onDamage(Ticker.server(), v, att, amount instanceof Float f3 ? f3.doubleValue() : 1.0);
        }
        return r;
    }

    private static Object allowDamage0(Object ent, Object src) {
        ServerPlayer wpn = attackerOf(src);
        if (wpn != null && ent instanceof Entity we && wpn != ent && Ticker.server() != null) { // flag use = false also stops melee weapons
            String it = Mc.empty(Mc.mainHand(wpn)) ? "" : Mc.itemId(Ticker.server(), Mc.mainHand(wpn));
            if ((it.endsWith("_sword") || it.endsWith("_axe") || it.endsWith("_spear") || it.equals("minecraft:trident") || it.equals("minecraft:mace"))
                    && useDenied(wpn, Mc.worldId(wpn.method_51469()), we.method_23317(), we.method_23318(), we.method_23321())) return Boolean.FALSE;
        }
        if (!(ent instanceof ServerPlayer v)) {
            ServerPlayer a = attackerOf(src);
            return a == null || !(ent instanceof Entity e) || entityAllowed(a, e, false) ? Boolean.TRUE : Boolean.FALSE;
        }
        ServerPlayer att = attackerOf(src);
        MinecraftServer hs = Ticker.server();
        if (hs != null) {
            Object hp2 = HProGame.allowDamage(hs, v, att);
            if (hp2 != null) return hp2;
            Object hp = HunterPro.allowDamage(hs, v, att);
            if (hp != null) return hp;
        }
        Session sv = Session.of(Mc.uuid(v));
        Session sa = att == null ? null : Session.of(Mc.uuid(att));
        if (sv != null) return sv.allowDamage(Mc.uuid(v), att == null ? null : Mc.uuid(att));
        if (sa != null) return Boolean.FALSE; // a fighter cannot hurt players outside the match
        Mc.Loc dl = Mc.loc(v);
        String dw = Mc.worldId(dl.world);
        if (!DimProtect.allows(dw, dl.x, dl.y, dl.z, "damage", Mc.uuid(v))) return Boolean.FALSE; // dimension rule: nobody takes damage
        if (String.valueOf(src).contains("(fall)") && !DimProtect.allows(dw, dl.x, dl.y, dl.z, "fall", Mc.uuid(v))) return Boolean.FALSE;
        if (att != null && att != v && !OmniCommand.op(att.method_64396())) {
            Mc.Loc l = Mc.loc(v);
            if (!DimProtect.allows(Mc.worldId(l.world), l.x, l.y, l.z, "pvp", Mc.uuid(att))) return Boolean.FALSE;
            if (Land.noPvpAt(Mc.worldId(l.world), l.x, l.y, l.z)) return Boolean.FALSE;
            if (Clans.blocksDamage(Mc.uuid(v), Mc.uuid(att))) return Boolean.FALSE; // friendly fire inside a clan
        }
        return Boolean.TRUE;
    }

    /** After a player died (and was not protected by a session): open-world PvP kills, streaks, bounties. */
    static void afterDeath(Object ent, Object src) {
        if (!(ent instanceof ServerPlayer v)) return;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return;
        UUID vid = Mc.uuid(v);
        Ext2.onDeath(sv, v); // optional death sound (setting deathsound.*)
        if (HunterPro.inMatch(vid)) {
            HunterPro.afterDeath(sv, v, attackerOf(src));
            return;
        }
        if (Session.of(vid) != null) return;
        ServerPlayer k = attackerOf(src);
        if (k == null) {
            UUID la = PvpCore.lastAttacker(vid);
            if (la != null) k = Mc.playerByUuid(sv, la);
        }
        if (k == null || k == v) {
            PvpCore.clearCombat(vid);
            PvpCore.STREAK.remove(vid);
            return;
        }
        PvpCore.onKill(sv, k, v, "wild", Settings.pvpWild);
    }

    /** A player finished joining. */
    static void onJoin(Object handler) {
        MinecraftServer sv = Ticker.server();
        if (sv == null || !(handler instanceof net.minecraft.server.network.ServerGamePacketListenerImpl h)) return;
        ServerPlayer p = h.method_32311();
        PvpStats.name(Mc.uuid(p), Mc.nameOf(p));
        if (AdminCmd.maintenanceBlocks(p)) {
            Mc.consoleExec(sv, "kick " + Mc.nameOf(p) + " " + AdminCmd.maintenanceMessage());
            return;
        }
        NetGuard.onJoin(sv, p);
        Keys.onJoin(Mc.uuid(p)); // the key-all timer of this player starts now
        HProGame.onJoin(sv, p); // Hunter Pro: items that were not returned come back
        Ranks.forget(Mc.uuid(p));
        Ranks.syncPlayer(sv, p);
        Returns.onJoin(sv, p); // somebody who left during a match / duel comes back to his place at once, not to the arena
        DimSpawns.onJoin(sv, p);
        StarterKit.onJoin(sv, p); // brand new players get the starter kit
        EventSys.onJoin(sv, p);
        Sfx.play(sv, p, "join.welcome");
        Growth.onJoin(sv, p);     // invite code, play time, welcome pages for new players
        HunterPro.onJoin(sv, p);  // a saved Hunter Pro inventory is returned
    }

    /** A player is leaving: combat log penalty, leave the session, forget board state. */
    static void onLeave(Object handler) {
        MinecraftServer sv = Ticker.server();
        if (sv == null || !(handler instanceof net.minecraft.server.network.ServerGamePacketListenerImpl h)) return;
        ServerPlayer p = h.method_32311();
        UUID id = Mc.uuid(p);
        Triggers.onLeave(id);
        Keys.onLeave(id);
        EChest.onLeave(id); Dlg.forget(id);
        PriceTag.forget(id);
        Net.forget(id);
        Clans.onLeave(id);
        NetGuard.onLeave(id);
        LobbyItems.onLeave(id);
        if (Settings.pvpCombatLogKill && PvpCore.inCombat(id) && Session.of(id) == null && Ranks.attr(id, "bypasscombat", 0) <= 0) {
            for (ServerPlayer o : Mc.online(sv)) Mc.tell(o, OmniCommand.P + "\u00a7c" + Mc.nameOf(p) + " logged out during combat!");
            Mc.consoleExec(sv, "kill " + Mc.nameOf(p));
        }
        PvpCore.clearCombat(id);
        Session.leave(id);
        GameModes.forget(id);
        ClickSigns.forget(id);
        ClickActions.forget(id);
        Npcs.forget(id);
        Board.forget(id);
        Shards.forget(id);
        SignInput.forget(Ticker.server(), id);
        if (Ticker.server() != null) HunterPro.onLeave(Ticker.server(), id);
        if (Ticker.server() != null) HProGame.onLeave(Ticker.server(), id);
        Chosen.forget(id);
        Ranks.forget(id);
    }

    static Object allowBreak(Object world, Object player, Object pos) {
        if (!(player instanceof ServerPlayer p) || !(pos instanceof BlockPos bp)) return Boolean.TRUE;
        if (!ClickSigns.allowBreak(p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE;
        if (!ClickActions.allowBreak(p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE;
        if (Ticker.server() != null && Wand.holds(Ticker.server(), p)) return Boolean.FALSE; // the wand never breaks blocks
        if (Ticker.server() != null && HProOres.onBreak(Ticker.server(), p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE; // Hunter Pro ore
        if (Ticker.server() != null && HunterPro.inMatch(Mc.uuid(p)) && HunterPro.onBreak(Ticker.server(), p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE;
        if (Ticker.server() != null && !Farms.allowBreak(Ticker.server(), p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE;
        if (Ticker.server() != null && !Spawners.allowBreak(Ticker.server(), p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260())) return Boolean.FALSE;
        boolean allowed = blockAllowed(p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260(), "break");
        if (allowed) {
            MinecraftServer sv = Ticker.server();
            if (sv != null) Triggers.onBlock(sv, p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260(), "break");
            if (sv != null) EventSys.onBreak(sv, p, Mc.worldIdOf((Level) world), bp.method_10263(), bp.method_10264(), bp.method_10260());
        }
        return allowed;
    }

    /** Left-click on a block (AttackBlockCallback): hit triggers. The click itself is never cancelled here. */
    static Object attackBlock(Object player, Object world, Object pos) {
        if (!(player instanceof ServerPlayer p) || !(pos instanceof BlockPos bp) || !(world instanceof Level w)) return InteractionResult.field_5811;
        MinecraftServer sv = Ticker.server();
        if (sv != null) Triggers.onBlock(sv, p, Mc.worldIdOf(w), bp.method_10263(), bp.method_10264(), bp.method_10260(), "hit");
        if (sv != null && HunterPro.inMatch(Mc.uuid(p)) && HunterPro.onAttackBlock(sv, p, Mc.worldIdOf(w), bp.method_10263(), bp.method_10264(), bp.method_10260())) return InteractionResult.field_5814; // the egg altar (a dragon egg teleports on a left click)
        if (sv != null && LobbyItems.onAttack(p)) return InteractionResult.field_5814;
        return InteractionResult.field_5811;
    }

    /** Flag "use": true when the player may NOT use items here (no right click use, no melee weapon hits). Sends the action bar. */
    private static boolean useDenied(ServerPlayer p, String wid, double x, double y, double z) {
        UUID id = Mc.uuid(p);
        if (Session.of(id) != null || OmniCommand.op(p.method_64396())) return false;
        if (DimProtect.allows(wid, x, y, z, "use", id)) return false;
        DimProtect.deny(p, "use");
        return true;
    }

    /** kind: break, build, interact or containers. */
    private static boolean blockAllowed(ServerPlayer p, String w, int x, int y, int z, String kind) {
        UUID id = Mc.uuid(p);
        Session own = Session.of(id);
        if (own != null) return own.allowBlock(id, kind.equals("break"), w, x, y, z);
        boolean op = OmniCommand.op(p.method_64396());
        if (Session.coveringBlock(w, x, y, z) != null) return op;
        if (op) return true;
        String flag = kind.equals("break") ? "build" : kind;
        if (!DimProtect.allows(w, x + 0.5, y + 0.5, z + 0.5, flag, id) && !(flag.equals("build") && Ranks.power(id) >= 1)) {
            DimProtect.deny(p, flag);
            return false;
        }
        ClaimIndex.Claim c = Land.INDEX.at(w, x, y, z);
        if (c != null && !c.canBuild(id)) {
            Mc.actionBar(p, "\u00a7cThis land belongs to " + c.ownerName + ".");
            return false;
        }
        return true;
    }

    /** May this (non operator) player hit or use this non-player entity? Sends the action bar when msg. */
    private static boolean entityAllowed(ServerPlayer p, Entity e, boolean msg) {
        if (e instanceof Player) return true;
        UUID id = Mc.uuid(p);
        if (Session.of(id) != null || OmniCommand.op(p.method_64396())) return true;
        Mc.Loc l = Mc.loc(p);
        if (DimProtect.allows(Mc.worldId(l.world), e.method_23317(), e.method_23318(), e.method_23321(), "entities", id)) return true;
        if (msg) DimProtect.deny(p, "entities");
        return false;
    }

    /** Left click on a non-player entity (frames, stands, paintings, boats, animals ...). */
    static Object attackEntity(Object player, Object world, Object entity) {
        if (!(player instanceof ServerPlayer p) || !(entity instanceof Entity e)) return InteractionResult.field_5811;
        if (Npcs.isNpc(e)) return InteractionResult.field_5814; // an NPC is only clicked with the right button
        if (LobbyItems.onAttack(p)) return InteractionResult.field_5814; // lobby item with left click
        return entityAllowed(p, e, true) ? InteractionResult.field_5811 : InteractionResult.field_5814;
    }

    /** Returns InteractionResult.FAIL to cancel, PASS to continue. */
    static Object use(Object player, Object world, Object hand, Object hit) {
        if (!(player instanceof ServerPlayer p) || !(hit instanceof BlockHitResult h) || !(world instanceof ServerLevel w)) return InteractionResult.field_5811;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return InteractionResult.field_5811;
        BlockPos bp = h.method_17777();
        int x = bp.method_10263(), y = bp.method_10264(), z = bp.method_10260();
        String wid = Mc.worldIdOf(w);
        if (ClickSigns.onPick(sv, p, w, x, y, z) || GameModes.onSelect(sv, p, w, x, y, z) || ClickActions.onPickBlock(sv, p, w, x, y, z)) return InteractionResult.field_5814; // an operator is picking a sign, chest or block
        if (HunterPro.inMatch(Mc.uuid(p)) && HunterPro.onUseBlock(sv, p, wid, x, y, z)) return InteractionResult.field_5814; // Hunter Pro altar
        if (Wand.onUse(sv, p, w, wid, x, y, z)) return InteractionResult.field_5814; // the OmniTools wand (operators)
        if (HProOres.onUse(sv, p, w, wid, x, y, z)) return InteractionResult.field_5814; // Hunter Pro ore item (placing it is for operators)
        if (Spawners.onUse(sv, p, w, wid, x, y, z)) return InteractionResult.field_5814; // production spawner: open / level up
        if (Farms.onUse(sv, p, w, wid, x, y, z)) return InteractionResult.field_5814; // farm block: panel / placement; normal spawner item: restore its mob
        if (ClickSigns.click(sv, p, wid, x, y, z)) return InteractionResult.field_5814; // shop sign
        if (ClickActions.blockClick(sv, p, wid, x, y, z)) return InteractionResult.field_5814; // click chest / block
        if (LobbyItems.onClick(sv, p, Mc.mainHand(p), "right")) return InteractionResult.field_5814; // a lobby item is never placed or used on a block
        Triggers.onBlock(sv, p, wid, x, y, z, "interact"); // trigger blocks (the use itself continues)
        ItemStack held = Mc.mainHand(p);
        if (!Mc.empty(held) && Mc.itemId(sv, held).equals("minecraft:golden_shovel") && Land.select(p, wid, x, z)) return InteractionResult.field_5814;
        UUID id = Mc.uuid(p);
        Session own = Session.of(id);
        if (own != null && own.isSpectator(id)) return InteractionResult.field_5814;
        String here = Mc.stateAt(w, x, y, z);
        if (EChest.isBlock(here) && !(p.method_5715() && !Mc.empty(held))) { // ender chest block: the OmniTools Ender Chest menu (search and requests)
            if (!blockAllowed(p, wid, x, y, z, "containers")) return InteractionResult.field_5814;
            if (EChest.onUseBlock(sv, p, here, held)) return InteractionResult.field_5814;
        }
        // The item of the hand that is used NOW. The off hand is a separate call: before build 21 only the main hand was looked at,
        // so a lava bucket, a boat or a block in the OFF hand was placed in protected worlds.
        ItemStack used = Mc.heldIn(p, hand);
        if (!Mc.empty(used) && ProtectLogic.clickKind(here, false, p.method_5715()).equals("build") && useDenied(p, wid, x + 0.5, y + 0.5, z + 0.5)) return InteractionResult.field_5814; // flag use = false
        String itemKind = Mc.empty(used) ? "" : ProtectLogic.itemKind(Mc.itemId(sv, used));
        if (!itemKind.isEmpty() && !blockAllowed(p, wid, x, y, z, itemKind)) return InteractionResult.field_5814;
        String kind = ProtectLogic.clickKind(here, Mc.empty(used), p.method_5715());
        if (kind.isEmpty()) return InteractionResult.field_5811; // empty hand on a plain block
        return blockAllowed(p, wid, x, y, z, kind) ? InteractionResult.field_5811 : InteractionResult.field_5814; // doors, signs, buttons, chests ... are checked too
    }

    /** Using an item in the air or against a fluid (buckets, boats, spawn eggs ... never reach the block callback then). */
    static Object useItem(Object player, Object world, Object hand) {
        if (LobbyItems.onUseItem(player, hand) != null) return InteractionResult.field_5814;
        if (!(player instanceof ServerPlayer p)) return InteractionResult.field_5811;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return InteractionResult.field_5811;
        ItemStack used = Mc.heldIn(p, hand);
        if (Mc.empty(used)) return InteractionResult.field_5811;
        Mc.Loc l0 = Mc.loc(p);
        if (useDenied(p, Mc.worldId(l0.world), l0.x, l0.y, l0.z)) return InteractionResult.field_5814; // flag use = false (sword, spear, firework, ender pearl, elytra boost ...)
        String kind = ProtectLogic.itemKind(Mc.itemId(sv, used));
        if (kind.isEmpty()) return InteractionResult.field_5811;
        Mc.Loc l = Mc.loc(p);
        boolean ok = blockAllowed(p, Mc.worldId(l.world), (int) Math.floor(l.x), (int) Math.floor(l.y), (int) Math.floor(l.z), kind);
        return ok ? InteractionResult.field_5811 : InteractionResult.field_5814;
    }

    private static final java.util.Map<UUID, Long> SHOP_LAST = new java.util.HashMap<>();

    /** Right-click on an entity: the bedwars shop villager opens the item shop. Returns FAIL to cancel the vanilla trade screen. */
    static Object useEntity(Object player, Object world, Object entity) {
        if (!(player instanceof ServerPlayer p) || !(world instanceof ServerLevel w) || !(entity instanceof Entity e)) return InteractionResult.field_5811;
        MinecraftServer sv = Ticker.server();
        if (sv == null) return InteractionResult.field_5811;
        if (Npcs.click(sv, p, e)) return InteractionResult.field_5814; // skin NPC (player click)
        if (LobbyItems.onClick(sv, p, Mc.mainHand(p), "right")) return InteractionResult.field_5814; // lobby item used on an entity
        if (!Mc.empty(Mc.mainHand(p)) && useDenied(p, Mc.worldIdOf(w), e.method_23317(), e.method_23318(), e.method_23321())) return InteractionResult.field_5814;
        if (e instanceof ServerPlayer target) return ClickActions.playerClick(sv, p, target) ? InteractionResult.field_5814 : InteractionResult.field_5811; // player click
        if (e instanceof Player) return InteractionResult.field_5811;
        Session shop = GameModes.shopAt(Mc.worldIdOf(w), e.method_23317(), e.method_23318(), e.method_23321());
        if (shop == null) return entityAllowed(p, e, true) ? InteractionResult.field_5811 : InteractionResult.field_5814;
        UUID id = Mc.uuid(p);
        long now = System.currentTimeMillis();
        Long last = SHOP_LAST.get(id);
        if ((last == null || now - last > 400) && Session.of(id) == shop) {
            SHOP_LAST.put(id, now);
            GameShop.open(sv, p, shop);
        }
        return InteractionResult.field_5814;
    }

    /** Chat: returns true to let vanilla send the message, false if Social sent it itself. */
    static Object allowChat(Object signed, Object sender) {
        if (!(sender instanceof ServerPlayer p)) return Boolean.TRUE;
        String text = textOf(signed);
        MinecraftServer sv = Ticker.server();
        if (text == null || sv == null) return Boolean.TRUE;
        if (ChatPrompt.take(sv, p, text)) return Boolean.FALSE;
        if (!NetGuard.allowChat(p)) return Boolean.FALSE;
        try {
            return Social.onChat(sv, p, text);
        } catch (Throwable t) {
            // never lose a chat message because of a bug in the formatting: log it and let vanilla send the message
            Mc.LOG.error("[OmniTools] chat formatting failed, simple chat line used instead", t);
            try {
                String line = "\u00a7f" + Social.displayName(p) + " \u00a77" + text; // "Name message", no < >
                for (ServerPlayer o : Mc.online(sv)) Mc.tell(o, line);
                return Boolean.FALSE;
            } catch (Throwable t2) {
                return Boolean.TRUE;
            }
        }
    }

    private static String textOf(Object signed) {
        try {
            if (!textSearched) {
                textSearched = true;
                for (Method m : signed.getClass().getMethods()) {
                    if (m.getParameterCount() == 0 && m.getReturnType() == String.class && m.getDeclaringClass() != Object.class
                            && !m.getName().equals("toString")) {
                        textMethod = m;
                        break;
                    }
                }
            }
            return textMethod == null ? null : (String) textMethod.invoke(signed);
        } catch (Throwable t) {
            return null;
        }
    }
}
