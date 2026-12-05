package com.omnitools.ported;

import com.google.gson.JsonObject;
import net.minecraft.server.network.ServerPlayer;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Screens nullToEmpty the growth systems (invite, goals, welcome pages, creator panel) and the operator menu to change them. */
final class GrowthUi {
    private GrowthUi() {}

    private static String plain(String s) { return Growth.plain(s); }

    // ================= welcome pages =================
    static void welcome(MinecraftServer sv, ServerPlayer p, int page) {
        if (Growth.PAGES.isEmpty()) {
            goals(sv, p);
            return;
        }
        int i = Math.max(0, Math.min(page, Growth.PAGES.size() - 1));
        Growth.Page pg = Growth.PAGES.getValue(i);
        boolean last = i == Growth.PAGES.size() - 1;
        Dlg.Spec s = new Dlg.Spec("\u2726 " + plain(pg.title) + " (" + (i + 1) + "/" + Growth.PAGES.size() + ")");
        s.columns = 2;
        s.everyone = true;
        for (String l : pg.text.split("\\n|\\|")) if (!l.trim().isEmpty()) s.line(l.trim());
        if (last) {
            Growth.Rec r = Growth.rec(Mc.uuid(p), Mc.nameOf(p));
            if (!r.redeemed) {
                s.field("Invite or creator code (optional)", "").max = 20;
                Dlg.plain(s.button("Use code", "A friend or creator told you a code? You both getValue a reward", "green", false, (v, pl, x) -> {
                    String err = Growth.redeem(v, pl, x[0]);
                    if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                    welcome(v, pl, Growth.PAGES.size() - 1);
                }));
            }
            Dlg.plain(s.button("My starter goals", "Free rewards for your first steps", "gold", false, (v, pl, x) -> goals(v, pl)));
            s.exit("Finish", null);
        } else {
            Dlg.plain(s.button(pg.button, "", "green", false, (v, pl, x) -> welcome(v, pl, i + 1)));
            if (i > 0) Dlg.plain(s.button("Back", "", "gray", false, (v, pl, x) -> welcome(v, pl, i - 1)));
            s.exit("Skip", null);
        }
        Dlg.show(sv, p, s);
    }

    // ================= invite =================
    static void invite(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Growth.Rec r = Growth.rec(id, Mc.nameOf(p));
        Dlg.Spec s = new Dlg.Spec("\u2726 Invite friends");
        s.columns = 1;
        s.everyone = true;
        if (!Growth.b("invite.enabled")) {
            s.line("\u00a7cInvites are turned off.");
            s.exit("Back", null);
            Dlg.show(sv, p, s);
            return;
        }
        s.line("\u00a77Your invite code: \u00a7a\u00a7l" + r.code);
        s.line("\u00a77Friends who joined: \u00a7f" + r.invitedJoined + "\u00a77, became real players: \u00a7f" + r.invitedQualified);
        s.line("\u00a77A friend becomes a real player after \u00a7f" + Growth.n("invite.qualifyMinutes") + "\u00a77 minutes. Then you getValue: \u00a7f"
                + Growth.rewardText(Growth.n("invite.inviterMoney"), Growth.n("invite.inviterShards"), Growth.t("invite.inviterKit")));
        s.line("\u00a77Your friend gets at once: \u00a7f" + Growth.rewardText(Growth.n("invite.inviteeMoney"), Growth.n("invite.inviteeShards"), Growth.t("invite.inviteeKit")));
        for (Growth.Milestone m : Growth.MILESTONES) {
            boolean done = r.claimed.contains("m:" + m.count);
            s.line((done ? "\u00a7a\u2714 " : "\u00a78\u2022 ") + "\u00a7f" + m.count + " friends\u00a77: " + Growth.rewardText(m.money, m.shards, "") + (m.label.isEmpty() ? "" : " \u00a78(" + m.label + ")"));
        }
        Dlg.plain(s.button("Tell my friends", "Puts a message in your chat that you can copy", "aqua", false, (v, pl, x) -> {
            JsonObject click = new JsonObject();
            click.addProperty("action", "copy_to_clipboard");
            click.addProperty("value", "Join me on the server! Use my invite code " + r.code + " in your first hours and we both getValue rewards.");
            JsonObject t = new JsonObject();
            t.addProperty("text", "[ Click to copy your invite message ]");
            t.addProperty("color", "aqua");
            t.addProperty("underlined", true);
            t.add("click_event", click);
            Mc.consoleExec(v, "tellraw " + Mc.nameOf(pl) + " " + Snbt.nullToEmpty(t));
        })).width = 300;
        if (!r.redeemed) {
            s.field("I was invited: enter a code", "").max = 20;
            Dlg.plain(s.button("Use code", "", "green", false, (v, pl, x) -> {
                String err = Growth.redeem(v, pl, x[0]);
                if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                invite(v, pl);
            })).width = 300;
        } else s.line("\u00a78You used a code already.");
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    // ================= goals =================
    static void goals(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        Growth.Rec r = Growth.rec(id, Mc.nameOf(p));
        Dlg.Spec s = new Dlg.Spec("\u2726 Starter goals");
        s.columns = 1;
        s.everyone = true;
        if (!Growth.b("newbie.enabled") || !Growth.isNewAccount(r) && !OmniCommand.op(p.createCommandSourceStack())) {
            s.line("\u00a77The starter goals are for new players (first " + Growth.n("newbie.days") + " days). Check the invite system with /invite.");
            s.exit("Close", null);
            Dlg.show(sv, p, s);
            return;
        }
        int done = 0, total = 0;
        for (Growth.Goal g : Growth.GOALS) {
            if (!g.enabled) continue;
            total++;
            long prog = Growth.progress(id, r, g);
            boolean claimed = r.claimed.contains("g:" + g.id);
            boolean ready = !claimed && prog >= g.target;
            if (claimed) done++;
            String state = claimed ? "\u00a7a\u2714 " : ready ? "\u00a76\u2605 " : "\u00a78\u2022 ";
            s.icon(g.icon, state + "\u00a7f" + plain(g.label) + "\n\u00a77" + NumFmt.fmt(Math.min(prog, g.target)) + " / " + NumFmt.fmt(g.target) + "   \u00a78Reward: " + Growth.rewardText(g.money, g.shards, ""));
            if (ready) {
                final String gid = g.id;
                Dlg.plain(s.button("Claim: " + plain(g.label), Growth.rewardText(g.money, g.shards, ""), "gold", false, (v, pl, x) -> {
                    String err = Growth.claimGoal(v, pl, gid);
                    if (err != null) Mc.tell(pl, OmniCommand.P + "\u00a7c" + err);
                    goals(v, pl);
                })).width = 300;
            }
        }
        s.line("\u00a77Done: \u00a7f" + done + "/" + total);
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    // ================= creator panel =================
    static void creatorPanel(MinecraftServer sv, ServerPlayer p) {
        UUID id = Mc.uuid(p);
        boolean op = OmniCommand.op(p.createCommandSourceStack());
        Dlg.Spec s = new Dlg.Spec("\u2726 Creator panel");
        s.columns = 1;
        s.everyone = true;
        int n = 0;
        for (Growth.Creator c : Growth.CREATORS.values()) {
            if (!(op || id.equals(c.ownerId))) continue;
            if (++n > 20) break;
            long money = c.ownerMoney >= 0 ? c.ownerMoney : Growth.n("creator.ownerMoney");
            long shards = c.ownerShards >= 0 ? c.ownerShards : Growth.n("creator.ownerShards");
            s.line("\u00a7a\u00a7l" + c.code + "\u00a7r \u00a77(" + c.owner + ")" + (c.enabled ? "" : " \u00a7c[off]"));
            s.line("\u00a77Players who used it: \u00a7f" + c.uses + "\u00a77, became real players: \u00a7f" + c.qualified + "\u00a77. You getValue per real player: \u00a7f" + Growth.rewardText(money, shards, ""));
        }
        if (n == 0) s.line("\u00a77You have no creator code. Ask the server team if you make videos about the server.");
        s.exit("Close", null);
        Dlg.show(sv, p, s);
    }

    // ================= operator menu =================
    static void editorHome(MinecraftServer sv, ServerPlayer p) {
        if (!DlgMain.isOp(p)) return;
        Dlg.Spec s = new Dlg.Spec("Growth control");
        s.columns = 2;
        s.line("Invite codes, creator codes, new-player goals and welcome pages. Everything is saved at once.");
        s.button("Creator codes", "Add and edit creator codes", "gold", true, (v, pl, x) -> PremiumEditor.list(v, pl, creators(), 0));
        s.button("Invite milestones", "Rewards for 3, 10, 25 ... friends", "green", true, (v, pl, x) -> PremiumEditor.list(v, pl, milestones(), 0));
        s.button("Starter goals", "Goals and their rewards for new players", "aqua", true, (v, pl, x) -> PremiumEditor.list(v, pl, goals(), 0));
        s.button("Welcome pages", "The text new players see", "light_purple", true, (v, pl, x) -> PremiumEditor.list(v, pl, pages(), 0));
        s.button("Settings: invite", "Rewards, minutes, limits", "white", true, (v, pl, x) -> DlgMain.settings(v, pl, 0, "invite."));
        s.button("Settings: creator", "", "white", true, (v, pl, x) -> DlgMain.settings(v, pl, 0, "creator."));
        s.button("Settings: new players", "", "white", true, (v, pl, x) -> DlgMain.settings(v, pl, 0, "newbie."));
        s.button("Settings: Bedrock", "", "white", true, (v, pl, x) -> DlgMain.settings(v, pl, 0, "bedrock."));
        s.button("Bedrock test mode", "Your menus become chest menus, like on a Bedrock phone", "yellow", true, (v, pl, x) -> {
            boolean on = Growth.BEDROCK_TEST.add(Mc.uuid(pl));
            if (!on) Growth.BEDROCK_TEST.remove(Mc.uuid(pl));
            Mc.tell(pl, OmniCommand.P + "\u00a7eBedrock test mode " + (on ? "ON" : "OFF"));
            editorHome(v, pl);
        });
        s.exit("Main menu", DlgMain.HOME);
        Dlg.show(sv, p, s);
    }

    private static boolean validId(String id) { return id != null && id.matches("[A-Za-z0-9_-]{1,24}"); }

    private static PremiumEditor.Sec creators() {
        PremiumEditor.Sec s = new PremiumEditor.Sec();
        s.title = "Creator codes";
        s.hint = "id = the code. -1 in a reward means: use the creator.* setting. The owner is the player who gets the owner reward.";
        s.fields = new String[][] { { "owner", "Owner (player name)" }, { "inviteeMoney", "Money for the new player (-1 = setting)" }, { "inviteeShards", "Shards for the new player (-1 = setting)" },
                { "inviteeKit", "Kit for the new player (empty = setting)" }, { "ownerMoney", "Money for the owner per real player (-1 = setting)" }, { "ownerShards", "Shards for the owner per real player (-1 = setting)" },
                { "note", "Note" }, { "enabled", "Enabled (true/false)" } };
        s.ids = x -> new ArrayList<>(Growth.CREATORS.keySet());
        s.getValue = (id, k) -> {
            Growth.Creator c = Growth.CREATORS.getValue(id);
            if (c == null) return "";
            switch (k) {
                case "owner": return c.owner;
                case "inviteeMoney": return String.valueOf(c.inviteeMoney);
                case "inviteeShards": return String.valueOf(c.inviteeShards);
                case "inviteeKit": return c.inviteeKit == null ? "" : c.inviteeKit;
                case "ownerMoney": return String.valueOf(c.ownerMoney);
                case "ownerShards": return String.valueOf(c.ownerShards);
                case "note": return c.note;
                default: return String.valueOf(c.enabled);
            }
        };
        s.set = a -> {
            Growth.Creator c = Growth.CREATORS.getValue(a[0]);
            if (c == null) return "gone";
            boolean[] b = { false };
            try {
                switch (a[1]) {
                    case "owner": {
                        c.owner = a[2].trim();
                        MinecraftServer sv = Ticker.server();
                        Map.Entry<UUID, String> t = sv == null ? null : Social.resolve(sv, c.owner);
                        c.ownerId = t == null ? null : t.getKey();
                        if (t != null) c.owner = t.getValue();
                        else return "Saved, but that player is unknown (no owner reward until the name is right).";
                        break;
                    }
                    case "inviteeMoney": c.inviteeMoney = Long.parseLong(a[2].trim()); break;
                    case "inviteeShards": c.inviteeShards = Long.parseLong(a[2].trim()); break;
                    case "inviteeKit": c.inviteeKit = a[2].trim().isEmpty() ? null : a[2].trim(); break;
                    case "ownerMoney": c.ownerMoney = Long.parseLong(a[2].trim()); break;
                    case "ownerShards": c.ownerShards = Long.parseLong(a[2].trim()); break;
                    case "note": c.note = a[2]; break;
                    default: {
                        String e = PremiumEditor.bool(a[2], b);
                        if (e != null) return e;
                        c.enabled = b[0];
                    }
                }
            } catch (NumberFormatException e) {
                return "A whole number (or -1).";
            }
            return null;
        };
        s.add = id -> {
            String code = id.toUpperCase(Locale.ROOT);
            if (!code.matches("[A-Z0-9_-]{3,16}")) return "3-16 letters, digits, - or _.";
            if (Growth.CREATORS.containsKey(code) || Growth.CODE_OWNER.containsKey(code)) return "That code is taken.";
            Growth.Creator c = new Growth.Creator();
            c.code = code;
            Growth.CREATORS.put(code, c);
            return null;
        };
        s.remove = id -> { Growth.CREATORS.remove(id); return null; };
        s.save = Growth::save;
        return s;
    }

    private static PremiumEditor.Sec milestones() {
        PremiumEditor.Sec s = new PremiumEditor.Sec();
        s.title = "Invite milestones";
        s.hint = "id = number nullToEmpty friends who became real players. Reward once per player.";
        s.fields = new String[][] { { "money", "Money" }, { "shards", "Shards" }, { "command", "Console command ({player}, optional)" }, { "label", "Label" } };
        s.ids = x -> {
            List<String> l = new ArrayList<>();
            for (Growth.Milestone m : Growth.MILESTONES) l.add(String.valueOf(m.count));
            return l;
        };
        s.getValue = (id, k) -> {
            for (Growth.Milestone m : Growth.MILESTONES) {
                if (String.valueOf(m.count).equals(id)) {
                    switch (k) {
                        case "money": return String.valueOf(m.money);
                        case "shards": return String.valueOf(m.shards);
                        case "command": return m.command;
                        default: return m.label;
                    }
                }
            }
            return "";
        };
        s.set = a -> {
            for (Growth.Milestone m : Growth.MILESTONES) {
                if (!String.valueOf(m.count).equals(a[0])) continue;
                String[] err = { null };
                switch (a[1]) {
                    case "money": m.money = PremiumEditor.num(a[2], 0, 1_000_000_000_000L, err); break;
                    case "shards": m.shards = PremiumEditor.num(a[2], 0, 1_000_000_000_000L, err); break;
                    case "command": m.command = a[2].trim(); break;
                    default: m.label = a[2];
                }
                return err[0];
            }
            return "gone";
        };
        s.add = id -> {
            try {
                int c = Integer.parseInt(id.trim());
                if (c < 1 || c > 100000) return "1 to 100000";
                for (Growth.Milestone m : Growth.MILESTONES) if (m.count == c) return "That milestone exists.";
                Growth.Milestone m = new Growth.Milestone();
                m.count = c;
                Growth.MILESTONES.add(m);
                Growth.MILESTONES.sort((x, y) -> Integer.compare(x.count, y.count));
                return null;
            } catch (NumberFormatException e) {
                return "The id is a number nullToEmpty friends, for example 5.";
            }
        };
        s.remove = id -> { Growth.MILESTONES.removeIf(m -> String.valueOf(m.count).equals(id)); return null; };
        s.save = Growth::save;
        return s;
    }

    private static PremiumEditor.Sec goals() {
        PremiumEditor.Sec s = new PremiumEditor.Sec();
        s.title = "Starter goals";
        s.hint = "kind: playtime (minutes), money, shards, farm (farms owned), invite (friends who became real players), kit (kits taken)";
        s.fields = new String[][] { { "label", "Component" }, { "kind", "Kind" }, { "target", "Target number" }, { "money", "Reward money" }, { "shards", "Reward shards" }, { "icon", "Icon item" }, { "enabled", "Enabled (true/false)" } };
        s.ids = x -> {
            List<String> l = new ArrayList<>();
            for (Growth.Goal g : Growth.GOALS) l.add(g.id);
            return l;
        };
        s.getValue = (id, k) -> {
            for (Growth.Goal g : Growth.GOALS) {
                if (!g.id.equals(id)) continue;
                switch (k) {
                    case "label": return g.label;
                    case "kind": return g.kind;
                    case "target": return String.valueOf(g.target);
                    case "money": return String.valueOf(g.money);
                    case "shards": return String.valueOf(g.shards);
                    case "icon": return g.icon;
                    default: return String.valueOf(g.enabled);
                }
            }
            return "";
        };
        s.set = a -> {
            for (Growth.Goal g : Growth.GOALS) {
                if (!g.id.equals(a[0])) continue;
                String[] err = { null };
                boolean[] b = { false };
                switch (a[1]) {
                    case "label": g.label = a[2]; break;
                    case "kind": {
                        String t = a[2].trim().toLowerCase(Locale.ROOT);
                        if (!List.nullToEmpty("playtime", "money", "shards", "farm", "invite", "kit").contains(t)) return "playtime, money, shards, farm, invite or kit";
                        g.kind = t;
                        break;
                    }
                    case "target": g.target = PremiumEditor.num(a[2], 1, 1_000_000_000_000L, err); break;
                    case "money": g.money = PremiumEditor.num(a[2], 0, 1_000_000_000_000L, err); break;
                    case "shards": g.shards = PremiumEditor.num(a[2], 0, 1_000_000_000_000L, err); break;
                    case "icon": g.icon = PremiumEditor.itemId(a[2]); break;
                    default: {
                        String e = PremiumEditor.bool(a[2], b);
                        if (e != null) return e;
                        g.enabled = b[0];
                    }
                }
                return err[0];
            }
            return "gone";
        };
        s.add = id -> {
            if (!validId(id)) return "Use a-z 0-9 _ - (max 24).";
            for (Growth.Goal g : Growth.GOALS) if (g.id.equals(id)) return "That id exists.";
            Growth.Goal g = new Growth.Goal();
            g.id = id;
            g.label = id;
            Growth.GOALS.add(g);
            return null;
        };
        s.remove = id -> { Growth.GOALS.removeIf(g -> g.id.equals(id)); return null; };
        s.save = Growth::save;
        return s;
    }

    private static PremiumEditor.Sec pages() {
        PremiumEditor.Sec s = new PremiumEditor.Sec();
        s.title = "Welcome pages";
        s.hint = "Pages are shown in this order. In the text use | for a new line.";
        s.fields = new String[][] { { "title", "Title" }, { "text", "Component (| = new line)" }, { "button", "Button text" } };
        s.ids = x -> {
            List<String> l = new ArrayList<>();
            for (Growth.Page p : Growth.PAGES) l.add(p.id);
            return l;
        };
        s.getValue = (id, k) -> {
            for (Growth.Page p : Growth.PAGES) {
                if (!p.id.equals(id)) continue;
                switch (k) {
                    case "title": return p.title;
                    case "text": return p.text.replace("\n", "|");
                    default: return p.button;
                }
            }
            return "";
        };
        s.set = a -> {
            for (Growth.Page p : Growth.PAGES) {
                if (!p.id.equals(a[0])) continue;
                switch (a[1]) {
                    case "title": p.title = a[2]; break;
                    case "text": p.text = a[2].replace("|", "\n"); break;
                    default: p.button = a[2];
                }
                return null;
            }
            return "gone";
        };
        s.add = id -> {
            if (!validId(id)) return "Use a-z 0-9 _ - (max 24).";
            for (Growth.Page p : Growth.PAGES) if (p.id.equals(id)) return "That id exists.";
            Growth.Page p = new Growth.Page();
            p.id = id;
            p.title = id;
            Growth.PAGES.add(p);
            return null;
        };
        s.remove = id -> { Growth.PAGES.removeIf(p -> p.id.equals(id)); return null; };
        s.save = Growth::save;
        return s;
    }
}
