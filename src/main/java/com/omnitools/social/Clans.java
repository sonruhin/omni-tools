package com.omnitools.social;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.economy.Economy;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Clans with bank, ranks, invites and a browsable GUI. */
public final class Clans {
    public static final class Clan {
        public String id = UUID.randomUUID().toString();
        public String name = "";
        public String tag = "";
        public String leaderId = "";
        public double bank = 0;
        public long created = System.currentTimeMillis();
        public final List<String> members = new ArrayList<>();
        public final List<String> invites = new ArrayList<>();
        public final Map<String, String> ranks = new LinkedHashMap<>();
    }

    private static final Map<String, Clan> CLANS = new LinkedHashMap<>();
    private static Path file;

    private Clans() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("clans.json");
        @SuppressWarnings("unchecked")
        Map<String, Clan> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) CLANS.putAll(raw);
        Log.info("Clans armed: " + CLANS.size());
    }

    public static Clan byName(String name) {
        for (Clan c : CLANS.values()) if (c.name.equalsIgnoreCase(name) || c.tag.equalsIgnoreCase(name)) return c;
        return null;
    }

    public static Clan of(UUID player) {
        Data.PlayerData d = Data.get(player);
        return d.clanId.isBlank() ? null : CLANS.get(d.clanId);
    }

    public static Clan of(ServerPlayer p) {
        return of(p.getUUID());
    }

    public static String create(ServerPlayer p, String name, String tag) {
        if (!Cfg.get().social.clans) return "Clans are disabled.";
        if (of(p) != null) return "You are already in a clan.";
        if (name.length() < 3 || name.length() > 16) return "Clan name must be 3-16 characters.";
        if (tag.length() < 2 || tag.length() > 5) return "Tag must be 2-5 characters.";
        if (byName(name) != null || byName(tag) != null) return "That name or tag is taken.";
        int cost = Cfg.get().social.clanCreateCost;
        if (!Economy.take(Data.get(p), cost)) return "You need " + Num.fmt(cost) + " coins.";
        Clan c = new Clan();
        c.name = name;
        c.tag = tag.toUpperCase();
        c.leaderId = p.getUUID().toString();
        c.members.add(c.leaderId);
        c.ranks.put(c.leaderId, "leader");
        CLANS.put(c.id, c);
        Data.get(p).clanId = c.id;
        Data.markDirty();
        save();
        return null;
    }

    public static String invite(ServerPlayer inviter, ServerPlayer target) {
        Clan c = of(inviter);
        if (c == null) return "You have no clan.";
        if (!c.leaderId.equals(inviter.getUUID().toString())) return "Only the leader can invite.";
        if (c.members.size() >= 20) return "Clan is full (20).";
        if (of(target) != null) return "That player is already in a clan.";
        if (!c.invites.contains(target.getUUID().toString())) c.invites.add(target.getUUID().toString());
        save();
        target.sendSystemMessage(Msg.c("&bClan invite: &f" + c.name + " &8[&b" + c.tag + "&8] &7- &f/clan join " + c.name));
        return null;
    }

    public static String join(ServerPlayer p, String clanName) {
        Clan c = byName(clanName);
        if (c == null) return "Clan not found.";
        if (!c.invites.contains(p.getUUID().toString())) return "You are not invited.";
        if (of(p) != null) return "Leave your current clan first.";
        c.invites.remove(p.getUUID().toString());
        c.members.add(p.getUUID().toString());
        c.ranks.put(p.getUUID().toString(), "member");
        Data.get(p).clanId = c.id;
        Data.markDirty();
        save();
        broadcast(c, "&a" + p.getName().getString() + " joined the clan!");
        return null;
    }

    public static String leave(ServerPlayer p) {
        Clan c = of(p);
        if (c == null) return "You have no clan.";
        if (c.leaderId.equals(p.getUUID().toString()) && c.members.size() > 1) {
            return "Transfer leadership first or kick everyone.";
        }
        c.members.remove(p.getUUID().toString());
        c.ranks.remove(p.getUUID().toString());
        Data.get(p).clanId = "";
        Data.markDirty();
        if (c.members.isEmpty()) CLANS.remove(c.id);
        save();
        return null;
    }

    public static String kick(ServerPlayer leader, String targetName) {
        Clan c = of(leader);
        if (c == null) return "You have no clan.";
        if (!c.leaderId.equals(leader.getUUID().toString())) return "Only the leader can kick.";
        MinecraftServer server = leader.level().getServer();
        UUID target = Data.uuidByName(server, targetName);
        if (target == null || !c.members.contains(target.toString())) return "Not a member.";
        if (target.equals(leader.getUUID())) return "You cannot kick yourself.";
        c.members.remove(target.toString());
        c.ranks.remove(target.toString());
        Data.get(target).clanId = "";
        Data.markDirty();
        save();
        ServerPlayer online = server.getPlayerList().getPlayer(target);
        if (online != null) online.sendSystemMessage(Msg.c("&cYou were kicked from " + c.name));
        return null;
    }

    public static String deposit(ServerPlayer p, double amount) {
        Clan c = of(p);
        if (c == null) return "You have no clan.";
        if (!Economy.take(Data.get(p), amount)) return "Not enough coins.";
        c.bank += amount;
        save();
        return null;
    }

    public static void broadcast(Clan c, String msg) {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        for (String id : c.members) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(id));
                if (p != null) p.sendSystemMessage(Msg.c("&8[" + Cfg.get().social.clanTagFormat.replace("%tag%", c.tag) + "&8] &7" + msg));
            } catch (Exception ignored) {
            }
        }
    }

    public static void open(ServerPlayer p, int page) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bClans", 6);
        panel.fill(Icons.filler());
        Clan mine = of(p);
        if (mine != null) {
            panel.put(4, Icons.of(Items.SHIELD, "&b&l" + mine.name + " &8[&b" + mine.tag + "&8]",
                    "&7Members: &f" + mine.members.size() + "/20",
                    "&7Bank: &6" + Num.fmt(mine.bank),
                    "&7Leader: &f" + Data.nameOf(UUID.fromString(mine.leaderId))));
            panel.put(8, Icons.of(Items.BOOK, "&a&lClan bank",
                    "&7/f clan deposit <amount>"));
        } else {
            panel.put(4, Icons.info("&b&lNo clan", "&7Create one: &f/clan create <name> <tag>",
                    "&7Cost: &6" + Num.fmt(Cfg.get().social.clanCreateCost)));
        }
        List<Clan> list = new ArrayList<>(CLANS.values());
        list.sort(Comparator.comparingDouble((Clan c) -> c.bank).reversed());
        int perPage = 28;
        int start = page * perPage;
        int slot = 10;
        for (int i = start; i < Math.min(list.size(), start + perPage); i++) {
            Clan c = list.get(i);
            panel.put(slot, Icons.of(Items.WHITE_BANNER, "&b" + c.name + " &8[&b" + c.tag + "&8]",
                    "&7Members: &f" + c.members.size(),
                    "&7Bank: &6" + Num.fmt(c.bank),
                    "&8Click to view / join if invited"), p2 -> {
                        if (mine == null && c.invites.contains(p2.getUUID().toString())) {
                            String err = join(p2, c.name);
                            p2.sendSystemMessage(Msg.c(err == null ? "&aJoined " + c.name : "&c" + err));
                        } else {
                            p2.sendSystemMessage(Msg.c("&7Clan &f" + c.name + " &7| members &f" + c.members.size()
                                    + " &7| bank &6" + Num.fmt(c.bank)));
                            Acoustic.play(p2, Acoustic.Cue.TAB_SWITCH);
                        }
                    });
            slot++;
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> open(p2, page - 1));
        if (start + perPage < list.size()) panel.put(53, Icons.next(), p2 -> open(p2, page + 1));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, CLANS);
    }

    public static Map<String, Clan> all() {
        return CLANS;
    }
}
