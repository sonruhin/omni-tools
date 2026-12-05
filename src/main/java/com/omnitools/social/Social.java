package com.omnitools.social;

import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.Msg;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Friends, mail, parties, anti-spam and mention pings. */
public final class Social {
    public static final class Party {
        public String leaderId = "";
        public String leaderName = "";
        public final List<String> members = new ArrayList<>();
        public final List<String> invites = new ArrayList<>();
    }

    private static final Map<String, Party> PARTIES = new LinkedHashMap<>();
    private static final Map<UUID, Long> LAST_CHAT = new HashMap<>();

    private Social() {}

    public static void init() {
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            if (!Cfg.get().social.antiSpam) return true;
            long now = System.currentTimeMillis();
            Long last = LAST_CHAT.put(sender.getUUID(), now);
            if (last != null && now - last < Cfg.get().social.antiSpamMs) {
                sender.sendSystemMessage(Msg.c("&cSlow down a little."));
                return false;
            }
            if (Cfg.get().social.mentions) {
                String text = message.signedContent();
                for (ServerPlayer p : sender.level().getServer().getPlayerList().getPlayers()) {
                    if (p != sender && text.toLowerCase().contains(p.getName().getString().toLowerCase())) {
                        p.sendSystemMessage(Msg.c("&e" + sender.getName().getString() + " &7mentioned you."));
                        Acoustic.play(p, Acoustic.Cue.ALERT);
                    }
                }
            }
            return true;
        });
        com.omnitools.core.Sched.mainEvery(Social::cleanup, 1200, "social-cleanup");
    }

    private static void cleanup() {
        long now = System.currentTimeMillis();
        PARTIES.values().removeIf(p -> p.members.isEmpty());
        LAST_CHAT.entrySet().removeIf(e -> now - e.getValue() > 600_000L);
    }

    // ---- friends ----
    public static String friend(ServerPlayer p, String name) {
        UUID id = Data.uuidByName(p.level().getServer(), name);
        if (id == null) return "Unknown player.";
        if (id.equals(p.getUUID())) return "You are your own friend already.";
        Data.PlayerData d = Data.get(p);
        Data.PlayerData other = Data.get(id);
        if (!other.friendsEnabled) return "That player disabled friend requests.";
        if (d.friends.contains(id.toString())) return "Already friends.";
        d.friends.add(id.toString());
        if (!other.friends.contains(p.getUUID().toString())) other.friends.add(p.getUUID().toString());
        Data.markDirty();
        ServerPlayer online = p.level().getServer().getPlayerList().getPlayer(id);
        if (online != null) online.sendSystemMessage(Msg.c("&a" + p.getName().getString() + " &7added you as a friend."));
        return null;
    }

    public static String unfriend(ServerPlayer p, String name) {
        UUID id = Data.uuidByName(p.level().getServer(), name);
        if (id == null) return "Unknown player.";
        Data.get(p).friends.remove(id.toString());
        Data.get(id).friends.remove(p.getUUID().toString());
        Data.markDirty();
        return null;
    }

    // ---- mail ----
    public static String mail(ServerPlayer p, String to, String text) {
        if (!Cfg.get().social.mail) return "Mail is disabled.";
        UUID id = Data.uuidByName(p.level().getServer(), to);
        if (id == null) return "Unknown player.";
        Data.PlayerData target = Data.get(id);
        String entry = p.getName().getString() + "|" + System.currentTimeMillis() + "|" + text;
        target.mail.add(entry);
        while (target.mail.size() > 50) target.mail.remove(0);
        Data.markDirty();
        ServerPlayer online = p.level().getServer().getPlayerList().getPlayer(id);
        if (online != null) online.sendSystemMessage(Msg.c("&bNew mail &7from &f" + p.getName().getString()));
        return null;
    }

    public static void openMail(ServerPlayer p, int page) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Mailbox", 6);
        panel.fill(Icons.filler());
        List<String> mail = Data.get(p).mail;
        int perPage = 45;
        int start = page * perPage;
        int slot = 0;
        for (int i = start; i < Math.min(mail.size(), start + perPage); i++) {
            String m = mail.get(i);
            String[] parts = m.split("\\|", 3);
            panel.put(slot++, Icons.of(Items.PAPER, "&fMail from &b" + (parts.length > 0 ? parts[0] : "?"),
                    "&7" + (parts.length > 2 ? parts[2] : m)));
        }
        if (page > 0) panel.put(45, Icons.prev(), p2 -> openMail(p2, page - 1));
        if (start + perPage < mail.size()) panel.put(53, Icons.next(), p2 -> openMail(p2, page + 1));
        panel.put(49, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static void clearMail(ServerPlayer p) {
        Data.get(p).mail.clear();
        Data.markDirty();
    }

    // ---- parties ----
    public static Party partyOf(UUID id) {
        for (Party p : PARTIES.values()) if (p.members.contains(id.toString())) return p;
        return null;
    }

    public static String partyInvite(ServerPlayer p, ServerPlayer target) {
        if (!Cfg.get().social.parties) return "Parties are disabled.";
        Party party = partyOf(p.getUUID());
        if (party == null) {
            party = new Party();
            party.leaderId = p.getUUID().toString();
            party.leaderName = p.getName().getString();
            party.members.add(p.getUUID().toString());
            PARTIES.put(party.leaderId, party);
        }
        if (partyOf(target.getUUID()) != null) return "That player is already in a party.";
        if (!party.invites.contains(target.getUUID().toString())) party.invites.add(target.getUUID().toString());
        target.sendSystemMessage(Msg.c("&bParty invite from &f" + p.getName().getString() + " &7- &f/party join "
                + p.getName().getString()));
        return null;
    }

    public static String partyJoin(ServerPlayer p, String leaderName) {
        for (Party party : PARTIES.values()) {
            if (party.leaderName.equalsIgnoreCase(leaderName) && party.invites.contains(p.getUUID().toString())) {
                party.invites.remove(p.getUUID().toString());
                party.members.add(p.getUUID().toString());
                partyChat(party, "&a" + p.getName().getString() + " joined the party!");
                return null;
            }
        }
        return "No invite from that party.";
    }

    public static String partyLeave(ServerPlayer p) {
        Party party = partyOf(p.getUUID());
        if (party == null) return "You are not in a party.";
        party.members.remove(p.getUUID().toString());
        if (party.members.isEmpty()) PARTIES.remove(party.leaderId);
        else if (party.leaderId.equals(p.getUUID().toString())) {
            party.leaderId = party.members.get(0);
            party.leaderName = Data.nameOf(UUID.fromString(party.leaderId));
        }
        return null;
    }

    public static void partyChat(Party party, String msg) {
        MinecraftServer server = com.omnitools.OmniTools.server();
        if (server == null) return;
        for (String id : party.members) {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(id));
                if (p != null) p.sendSystemMessage(Msg.c("&9[Party] &7" + msg));
            } catch (Exception ignored) {
            }
        }
    }

    public static void partyChat(ServerPlayer p, String msg) {
        Party party = partyOf(p.getUUID());
        if (party != null) partyChat(party, p.getName().getString() + ": " + msg);
    }

    public static void openFriends(ServerPlayer p) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Friends", 6);
        panel.fill(Icons.filler());
        Data.PlayerData d = Data.get(p);
        int slot = 10;
        for (String id : d.friends) {
            if (slot > 43) break;
            String name = Data.nameOf(parse(id));
            boolean online = parse(id) != null && p.level().getServer().getPlayerList().getPlayer(parse(id)) != null;
            panel.put(slot++, Icons.of(Items.PLAYER_HEAD, "&f" + name,
                    online ? "&aOnline" : "&7Offline",
                    "&8Click: message them"));
        }
        panel.put(45, Icons.back(), UiService::close);
        panel.put(53, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    private static UUID parse(String s) {
        try {
            return UUID.fromString(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static int friendCount(ServerPlayer p) {
        return Data.get(p).friends.size();
    }

    public static Map<String, Party> parties() {
        return PARTIES;
    }

    public static boolean hasMail(ServerPlayer p) {
        return !Data.get(p).mail.isEmpty();
    }
}
