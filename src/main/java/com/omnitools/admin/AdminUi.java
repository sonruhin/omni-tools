package com.omnitools.admin;

import com.omnitools.OmniTools;
import com.omnitools.audio.Acoustic;
import com.omnitools.core.Cfg;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
import com.omnitools.core.Sched;
import com.omnitools.fonts.Fonts;
import com.omnitools.resources.PackDistributor;
import com.omnitools.resources.PackHttp;
import com.omnitools.ui.Icons;
import com.omnitools.ui.Panel;
import com.omnitools.ui.UiService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Admin dashboard: the whole config, live, from client-rendered OmniTools panels. Every click
 * mutates {@link Cfg}, saves it, records an audit entry and repaints the panel.
 */
public final class AdminUi {
    private static final String[] THEMES = {"crystal", "minimal", "synthwave", "wooden", "festive", "silent"};
    private static final String[] FONTS = {
            "omnitools:smooth", "omnitools:smooth3d", "omnitools:mono",
            "omnitools:pixel_clean", "omnitools:festive", "minecraft:default"
    };

    private AdminUi() {}

    public static void open(ServerPlayer p) {
        if (!com.omnitools.core.Perm.admin(p)) {
            p.sendSystemMessage(Msg.c("&cYou need admin permissions."));
            return;
        }
        Acoustic.play(p, Acoustic.Cue.MENU_OPEN);
        UiService.open(p, home(p));
    }

    private static Panel home(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bControl Center");
        panel.fill(Icons.filler());
        panel.put(10, Icons.icon("overview", "&f&lOverview",
                        "&7Version: &f" + OmniTools.VERSION,
                        "&7Uptime: &f" + Num.duration(OmniTools.uptimeMs() / 1000),
                        "&7Online: &f" + online(),
                        "&7Pack: &f" + PackDistributor.fileCount() + " files",
                        "&7Audit entries: &f" + Audit.size()),
                p2 -> open(p2));
        panel.put(11, Icons.icon("modules", "&e&lModules",
                        "&7Toggle every subsystem",
                        "&7without restarting"),
                p2 -> UiService.open(p2, modules(p2)));
        panel.put(12, Icons.icon("pack", "&6&lResource Pack",
                        "&7Files: &f" + PackDistributor.fileCount(),
                        "&7Size: &f" + PackDistributor.bytes() + " B",
                        "&7SHA1: &f" + shortSha(),
                        "&7HTTP: " + (PackHttp.running() ? "&arunning" : "&cstopped")),
                p2 -> UiService.open(p2, pack(p2)));
        panel.put(13, Icons.icon("audio", "&d&lAcoustic Engine",
                        "&7Theme: &f" + Cfg.get().acoustic.theme,
                        "&7Volume: &f" + Math.round(Cfg.get().acoustic.volume * 100) + "%",
                        "&7Cooldown: &f" + Cfg.get().acoustic.cooldownMs + "ms"),
                p2 -> UiService.open(p2, acoustic(p2)));
        panel.put(14, Icons.icon("font", "&9&lFont Studio",
                        "&7Route fonts per surface",
                        "&7Chat, tab, bossbar, HUD..."),
                p2 -> UiService.open(p2, fonts(p2)));
        panel.put(15, Icons.icon("warning", "&c&lMaintenance",
                        "&7State: " + (Cfg.get().admin.maintenance ? "&cON" : "&aoff"),
                        "&7Kick message configured"),
                p2 -> {
                    Cfg.get().admin.maintenance = !Cfg.get().admin.maintenance;
                    save(p2, "maintenance=" + Cfg.get().admin.maintenance);
                    AdminUi.homeRefresh(p2);
                });
        panel.put(16, Icons.icon("players", "&a&lPlayers",
                        "&7Online: &f" + online(),
                        "&7Manage, teleport, kick"),
                p2 -> UiService.open(p2, players(p2)));
        panel.put(20, Icons.icon("audit", "&f&lAudit Log",
                        "&7Last " + Math.min(28, Audit.size()) + " actions"),
                p2 -> UiService.open(p2, audit(p2)));
        panel.put(21, Icons.icon("performance", "&b&lPerformance",
                        "&7TPS, memory, entities",
                        "&7Limiters and lag clear"),
                p2 -> UiService.open(p2, perf(p2)));
        panel.put(22, Icons.icon("economy", "&a&lEconomy",
                        "&7Coins: &f" + Num.fmt(totalCoins()),
                        "&7Interest: &f" + Cfg.get().economy.interestRatePerHour + "/h",
                        "&7Auction tax: &f" + Math.round(Cfg.get().economy.auctionTax * 100) + "%"),
                p2 -> UiService.open(p2, economy(p2)));
        panel.put(23, Icons.icon("combat", "&c&lCombat",
                        "&7PvP: " + onOff(Cfg.get().combat.pvp),
                        "&7Elo: " + onOff(Cfg.get().combat.elo),
                        "&7Duels: " + onOff(Cfg.get().combat.duels),
                        "&7Kits: " + onOff(Cfg.get().combat.kits)),
                p2 -> UiService.open(p2, combat(p2)));
        panel.put(24, Icons.icon("anticheat", "&4&lAnti-Cheat",
                        "&7Enabled: " + onOff(Cfg.get().anticheat.enabled),
                        "&7Preset: &f" + Cfg.get().anticheat.preset,
                        "&7Punish: &f" + Cfg.get().anticheat.punishLadder),
                p2 -> UiService.open(p2, anticheat(p2)));
        panel.put(28, Icons.icon("world", "&2&lWorlds",
                        "&7Rules: &f" + Cfg.get().worlds.rules.size(),
                        "&7Resets: &f" + Cfg.get().worlds.resets.size()),
                p2 -> UiService.open(p2, worlds(p2)));
        panel.put(29, Icons.icon("map", "&b&lLobby",
                        "&7Enabled: " + onOff(Cfg.get().lobby.enabled),
                        "&7Spawn: &f" + (int) Cfg.get().lobby.spawnX + " " + (int) Cfg.get().lobby.spawnY + " " + (int) Cfg.get().lobby.spawnZ),
                p2 -> UiService.open(p2, lobby(p2)));
        panel.put(30, Icons.icon("gift", "&d&lHoliday",
                        "&7Enabled: " + onOff(Cfg.get().holiday.enabled),
                        "&7Fireworks: " + onOff(Cfg.get().holiday.fireworksAtMidnight)),
                p2 -> UiService.open(p2, holiday(p2)));
        panel.put(31, Icons.icon("tag", "&6&lClaims / Bounties",
                        "&7Land claims & bounties",
                        "&7Manage player systems"),
                p2 -> UiService.open(p2, claimsBounties(p2)));
        panel.put(32, Icons.of(Items.COMMAND_BLOCK, "&d&lMore Systems",
                        "&7Ranks, Quests, Crates, Shop, Wheel, RTP, Homes...",
                        "&7All modules & commands"),
                p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(26, Icons.icon("reload", "&6&lReload Config",
                        "&7Re-read config.json live"),
                p2 -> {
                    Cfg.reload();
                    Audit.log(p2.getName().getString(), "reload", "config.json");
                    p2.sendSystemMessage(Msg.c("&aConfiguration reloaded."));
                    AdminUi.homeRefresh(p2);
                });
        panel.put(27, Icons.icon("close", "&c&lClose"), UiService::close);
        return panel;
    }

    private static Panel modules(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bModules", 6);
        panel.fill(Icons.filler());
        Map<String, Boolean> map = Cfg.get().modules.asMap();
        int slot = 10;
        for (Map.Entry<String, Boolean> e : map.entrySet()) {
            String key = e.getKey();
            panel.put(slot++, Icons.toggle("&b" + capitalize(key), e.getValue(),
                    "&7Click to " + (e.getValue() ? "disable" : "enable")), p2 -> {
                boolean next = !Cfg.get().modules.asMap().getOrDefault(key, true);
                Cfg.get().modules.set(key, next);
                Cfg.save();
                Audit.log(p2.getName().getString(), "module", key + "=" + next);
                Acoustic.play(p2, next ? Acoustic.Cue.TOGGLE_ON : Acoustic.Cue.TOGGLE_OFF);
                UiService.open(p2, modules(p2));
            });
        }
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel pack(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bResource Pack", 5);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&b&lStatus",
                "&7Enabled: " + onOff(Cfg.get().pack.enabled),
                "&7Files: &f" + PackDistributor.fileCount(),
                "&7Bytes: &f" + PackDistributor.bytes(),
                "&7SHA-1: &f" + shortSha(),
                "&7URL: &f" + PackHttp.publicUrl()));
        panel.put(12, Icons.of(Items.HOPPER, "&e&lRebuild now",
                        "&7Rebuild the zip from jar assets",
                        "&7and config/omnitools/custom_resources"),
                p2 -> {
                    Sched.async(() -> {
                        PackDistributor.rebuild();
                        Sched.main(() -> {
                            p2.sendSystemMessage(Msg.c("&aPack rebuilt: &f" + PackDistributor.fileCount()
                                    + " files, SHA1 " + shortSha()));
                            if (UiService.hasOpenPanel(p2)) UiService.open(p2, pack(p2));
                        });
                    });
                });
        panel.put(14, Icons.of(Items.ENDER_PEARL, "&a&lPush to everyone",
                        "&7Re-send the pack prompt"),
                p2 -> {
                    int n = 0;
                    for (ServerPlayer t : p2.level().getServer().getPlayerList().getPlayers()) {
                        PackDistributor.push(t);
                        n++;
                    }
                    p2.sendSystemMessage(Msg.c("&aPack pushed to " + n + " players."));
                });
        panel.put(16, Icons.toggle("&b&lForce pack", Cfg.get().pack.force,
                        "&7Kicks players who decline"),
                p2 -> {
                    Cfg.get().pack.force = !Cfg.get().pack.force;
                    Cfg.save();
                    UiService.open(p2, pack(p2));
                });
        panel.put(20, Icons.of(Items.PAPER, "&f&lYour state",
                "&7State: &f" + PackDistributor.stateName(p),
                "&7Has resources: " + onOff(PackDistributor.hasResources(p))));
        panel.put(28, Icons.of(Items.CLOCK, "&b&lRebuild timer",
                        "&7Every &f" + Cfg.get().pack.rebuildMinutes + " &7minutes",
                        "&7Click to change: 5/15/30/60/off"),
                p2 -> {
                    int cur = Cfg.get().pack.rebuildMinutes;
                    int next = cur <= 5 ? 15 : cur <= 15 ? 30 : cur <= 30 ? 60 : 0;
                    Cfg.get().pack.rebuildMinutes = next;
                    Cfg.save();
                    p2.sendSystemMessage(Msg.c("&7Pack rebuild: &f" + (next == 0 ? "manual only" : next + " min")));
                    UiService.open(p2, pack(p2));
                });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel acoustic(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bAcoustic Engine", 5);
        panel.fill(Icons.filler());
        Cfg.Acoustic a = Cfg.get().acoustic;
        panel.put(10, Icons.of(Items.NOTE_BLOCK, "&d&lTheme: &f" + a.theme,
                        "&7Click to cycle",
                        "&7" + String.join(", ", THEMES)),
                p2 -> {
                    int idx = 0;
                    for (int i = 0; i < THEMES.length; i++) if (THEMES[i].equals(a.theme)) idx = i;
                    a.theme = THEMES[(idx + 1) % THEMES.length];
                    Cfg.save();
                    Acoustic.play(p2, Acoustic.Cue.CHIME);
                    UiService.open(p2, acoustic(p2));
                });
        panel.put(11, Icons.of(Items.LEVER, "&e&lVolume: &f" + Math.round(a.volume * 100) + "%",
                        "&7Left-click +10%, right-click -10%"),
                p2 -> {
                    a.volume = Math.min(1.0, a.volume + 0.1);
                    Cfg.save();
                    Acoustic.play(p2, Acoustic.Cue.SLIDER_TICK);
                    UiService.open(p2, acoustic(p2));
                });
        panel.put(12, Icons.of(Items.CLOCK, "&b&lCooldown: &f" + a.cooldownMs + "ms",
                        "&7Click: 30 / 60 / 120 / 250"),
                p2 -> {
                    a.cooldownMs = a.cooldownMs <= 30 ? 60 : a.cooldownMs <= 60 ? 120 : a.cooldownMs <= 120 ? 250 : 30;
                    Cfg.save();
                    Acoustic.play(p2, Acoustic.Cue.SLIDER_TICK);
                    UiService.open(p2, acoustic(p2));
                });
        panel.put(13, Icons.toggle("&a&lEnabled", a.enabled, "&7All acoustic cues"), p2 -> {
            a.enabled = !a.enabled;
            Cfg.save();
            UiService.open(p2, acoustic(p2));
        });
        panel.put(14, Icons.toggle("&b&lJoin chime", a.joinSound, "&7Play on join"), p2 -> {
            a.joinSound = !a.joinSound;
            Cfg.save();
            UiService.open(p2, acoustic(p2));
        });
        int slot = 19;
        for (Acoustic.Cue cue : Acoustic.Cue.values()) {
            if (slot > 25) break;
            panel.put(slot++, Icons.of(Items.JUKEBOX, "&f" + capitalize(cue.name().toLowerCase()),
                            "&7Preview this cue"),
                    p2 -> {
                        Acoustic.play(p2, cue);
                        p2.sendSystemMessage(Msg.c("&7Cue: &f" + cue));
                    });
        }
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel fonts(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bFont Studio", 6);
        panel.fill(Icons.filler());
        int slot = 10;
        for (String surface : Fonts.SURFACES) {
            String current = Cfg.get().fonts.forSurface(surface);
            panel.put(slot++, Icons.of(Items.NAME_TAG, "&b" + capitalize(surface),
                            "&7Font: &f" + current,
                            "&7Click to cycle",
                            "&7Preview: &fAa Bb 0123 ə ğ ı ş ü"),
                    p2 -> {
                        int idx = 0;
                        for (int i = 0; i < FONTS.length; i++) if (FONTS[i].equals(current)) idx = i;
                        Cfg.get().fonts.surfaces.put(surface, FONTS[(idx + 1) % FONTS.length]);
                        Cfg.save();
                        Acoustic.play(p2, Acoustic.Cue.SLIDER_TICK);
                        UiService.open(p2, fonts(p2));
                    });
        }
        panel.put(45, Icons.of(Items.WRITTEN_BOOK, "&a&lSend preview",
                        "&7Chat sample of every surface"), Fonts::preview);
        panel.put(46, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel players(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bPlayers", 6);
        panel.fill(Icons.filler());
        int slot = 10;
        for (ServerPlayer t : p.level().getServer().getPlayerList().getPlayers()) {
            if (slot > 43) break;
            final java.util.UUID tid = t.getUUID();
            panel.put(slot++, Icons.playerHead(t, "&f" + t.getName().getString(),
                            "&7Ping: &f" + t.connection.latency() + "ms",
                            "&7World: &f" + t.level().dimension().identifier(),
                            "&7Position: &f" + (int) t.getX() + ", " + (int) t.getY() + ", " + (int) t.getZ(),
                            "&8Click: manage player"),
                    p2 -> {
                        ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
                        if (target == null) {
                            p2.sendSystemMessage(Msg.c("&cPlayer is offline."));
                            UiService.open(p2, players(p2));
                            return;
                        }
                        UiService.open(p2, playerDetail(p2, target));
                    });
        }
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel playerDetail(ServerPlayer p, ServerPlayer t) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &b" + t.getName().getString(), 5);
        panel.fill(Icons.filler());
        final java.util.UUID tid = t.getUUID();
        panel.put(10, Icons.playerHead(t, "&f" + t.getName().getString(),
                "&7Ping: &f" + t.connection.latency() + "ms",
                "&7HP: &f" + (int) t.getHealth() + "/" + (int) t.getMaxHealth(),
                "&7World: &f" + t.level().dimension().identifier(),
                "&7Pos: &f" + (int) t.getX() + ", " + (int) t.getY() + ", " + (int) t.getZ()));
        panel.put(12, Icons.of(Items.ENDER_PEARL, "&a&lTeleport to", "&7Go to this player"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            p2.teleportTo(target.level(), target.getX(), target.getY(), target.getZ(), java.util.Set.of(), target.getYRot(), target.getXRot(), false);
            Audit.log(p2.getName().getString(), "teleport", "to " + target.getName().getString());
            p2.sendSystemMessage(Msg.c("&aTeleported to &f" + target.getName().getString() + "&a."));
            UiService.close(p2);
        });
        panel.put(13, Icons.of(Items.CHORUS_FRUIT, "&a&lBring here", "&7Teleport player to you"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            target.teleportTo(p2.level(), p2.getX(), p2.getY(), p2.getZ(), java.util.Set.of(), p2.getYRot(), p2.getXRot(), false);
            Audit.log(p2.getName().getString(), "teleport", "brought " + target.getName().getString());
            p2.sendSystemMessage(Msg.c("&aBrought &f" + target.getName().getString() + "&a."));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(14, Icons.of(Items.GOLDEN_APPLE, "&e&lHeal", "&7Restore health"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            target.setHealth(target.getMaxHealth());
            target.getFoodData().setFoodLevel(20);
            target.getFoodData().setSaturation(20f);
            Audit.log(p2.getName().getString(), "heal", target.getName().getString());
            p2.sendSystemMessage(Msg.c("&aHealed &f" + target.getName().getString() + "&a."));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(15, Icons.of(Items.COOKED_BEEF, "&e&lFeed", "&7Restore hunger"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            target.getFoodData().setFoodLevel(20);
            target.getFoodData().setSaturation(20f);
            p2.sendSystemMessage(Msg.c("&aFed &f" + target.getName().getString() + "&a."));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(16, Icons.of(Items.DIAMOND_SWORD, "&b&lToggle Gamemode", "&7Survival <-> Creative"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            boolean creative = target.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.CREATIVE;
            target.setGameMode(creative ? net.minecraft.world.level.GameType.SURVIVAL : net.minecraft.world.level.GameType.CREATIVE);
            Audit.log(p2.getName().getString(), "gamemode", target.getName().getString() + "=" + (!creative ? "creative" : "survival"));
            p2.sendSystemMessage(Msg.c("&aGamemode toggled for &f" + target.getName().getString() + "&a."));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(20, Icons.of(Items.ENDER_CHEST, "&b&lEnder Chest", "&7Saved items, no container window"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            UiService.open(p2, enderChest(p2, target));
        });
        panel.put(21, Icons.of(Items.HOPPER, "&c&lClear Inventory", "&7Clear player's inventory"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            target.getInventory().clearContent();
            Audit.log(p2.getName().getString(), "clear_inv", target.getName().getString());
            p2.sendSystemMessage(Msg.c("&cCleared inventory of &f" + target.getName().getString() + "&c."));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(22, Icons.of(Items.BARRIER, "&c&lKick", "&7Kick player from server"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            Audit.log(p2.getName().getString(), "kick", target.getName().getString());
            target.connection.disconnect(net.minecraft.network.chat.Component.literal("Kicked by admin."));
            p2.sendSystemMessage(Msg.c("&cKicked &f" + target.getName().getString() + "&c."));
            UiService.open(p2, players(p2));
        });
        panel.put(23, Icons.of(Items.TNT, "&4&lBan (temp cmd)", "&7Use /ban for permanent; this kicks"), p2 -> {
            ServerPlayer target = p2.level().getServer().getPlayerList().getPlayer(tid);
            if (target == null) { p2.sendSystemMessage(Msg.c("&cPlayer offline.")); UiService.open(p2, players(p2)); return; }
            p2.sendSystemMessage(Msg.c("&eUse command: &f/ban " + target.getName().getString() + " <reason>"));
            UiService.open(p2, playerDetail(p2, target));
        });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, players(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    /** Ender chest as a client panel: click an item to move it into your inventory. */
    private static Panel enderChest(ServerPlayer viewer, ServerPlayer target) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bEnder Chest", 6);
        panel.fill(Icons.filler());
        var inv = target.getEnderChestInventory();
        for (int i = 0; i < inv.getContainerSize() && i < 27; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            int idx = i;
            panel.put(i, stack.copy(), p2 -> {
                ItemStack current = inv.getItem(idx);
                if (current.isEmpty()) { UiService.open(p2, enderChest(p2, target)); return; }
                ItemStack take = current.copy();
                inv.setItem(idx, ItemStack.EMPTY);
                if (!p2.getInventory().add(take)) p2.drop(take, false);
                Audit.log(p2.getName().getString(), "ender_withdraw", target.getName().getString() + ":" + take.getCount());
                UiService.open(p2, enderChest(p2, target));
            });
        }
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, playerDetail(p2, target)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel audit(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bAudit Log", 6);
        panel.fill(Icons.filler());
        List<Map<String, Object>> recent = Audit.recent(28);
        int slot = 10;
        for (Map<String, Object> m : recent) {
            if (slot > 43) break;
            panel.put(slot++, Icons.of(Items.PAPER,
                    "&f" + m.getOrDefault("action", "?"),
                    "&7by &f" + m.getOrDefault("actor", "?"),
                    "&7" + m.getOrDefault("detail", ""),
                    "&8" + m.getOrDefault("at", "")));
        }
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel perf(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bPerformance", 5);
        panel.fill(Icons.filler());
        MinecraftServer server = p.level().getServer();
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024;
        long max = rt.maxMemory() / 1024 / 1024;
        int entities = 0;
        for (var level : server.getAllLevels()) {
            for (Object ignored : level.getAllEntities()) entities++;
        }
        panel.put(10, Icons.info("&b&lServer",
                "&7TPS: &f" + String.format(java.util.Locale.ROOT, "%.2f", com.omnitools.perf.Perf.tps()),
                "&7Tick time: &f" + com.omnitools.perf.Perf.lastTickMs() + "ms",
                "&7Memory: &f" + used + " / " + max + " MB",
                "&7Entities: &f" + entities,
                "&7Players: &f" + online()));
        panel.put(12, Icons.toggle("&e&lLag clear", Cfg.get().perf.lagClear,
                        "&7Every &f" + Cfg.get().perf.lagClearMinutes + " min"), p2 -> {
            Cfg.get().perf.lagClear = !Cfg.get().perf.lagClear;
            Cfg.save();
            UiService.open(p2, perf(p2));
        });
        panel.put(13, Icons.toggle("&e&lItem merge", Cfg.get().perf.itemMerge), p2 -> {
            Cfg.get().perf.itemMerge = !Cfg.get().perf.itemMerge;
            Cfg.save();
            UiService.open(p2, perf(p2));
        });
        panel.put(14, Icons.toggle("&e&lEntity limiter", Cfg.get().perf.entityLimiter,
                "&7Max &f" + Cfg.get().perf.maxEntitiesPerChunk + " &7per chunk"), p2 -> {
            Cfg.get().perf.entityLimiter = !Cfg.get().perf.entityLimiter;
            Cfg.save();
            UiService.open(p2, perf(p2));
        });
        panel.put(15, Icons.of(Items.BUCKET, "&b&lClear items now", "&7Remove dropped items"),
                p2 -> {
                    int n = com.omnitools.perf.Perf.clearItems();
                    p2.sendSystemMessage(Msg.c("&aRemoved &f" + n + " &adropped items."));
                    com.omnitools.perf.Perf.runGcHint();
                });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel economy(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bEconomy", 5);
        panel.fill(Icons.filler());
        Cfg.Economy e = Cfg.get().economy;
        panel.put(10, Icons.info("&a&lSettings",
                "&7Symbol: &f" + e.symbol,
                "&7Start balance: &f" + Num.fmt(e.startBalance),
                "&7Interest: &f" + (e.interestRatePerHour * 100) + "%/h",
                "&7Bank cap: &f" + Num.fmt(e.maxBank),
                "&7Auction tax: &f" + Math.round(e.auctionTax * 100) + "%",
                "&7Auction time: &f" + e.auctionHours + "h"));
        panel.put(12, Icons.toggle("&b&lBank interest", e.bankInterest), p2 -> {
            e.bankInterest = !e.bankInterest;
            Cfg.save();
            UiService.open(p2, economy(p2));
        });
        panel.put(13, Icons.toggle("&b&lDynamic prices", e.dynamicPrices), p2 -> {
            e.dynamicPrices = !e.dynamicPrices;
            Cfg.save();
            UiService.open(p2, economy(p2));
        });
        panel.put(14, Icons.toggle("&b&lAuction house", e.auctionEnabled), p2 -> {
            e.auctionEnabled = !e.auctionEnabled;
            Cfg.save();
            UiService.open(p2, economy(p2));
        });
        panel.put(15, Icons.toggle("&b&lBounties", e.bounties), p2 -> {
            e.bounties = !e.bounties;
            Cfg.save();
            UiService.open(p2, economy(p2));
        });
        panel.put(16, Icons.of(Items.GOLD_INGOT, "&6&lTop balances", "&7Live leaderboard"),
                com.omnitools.economy.Economy::openBaltop);
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel combat(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bCombat", 5);
        panel.fill(Icons.filler());
        Cfg.Combat c = Cfg.get().combat;
        panel.put(10, Icons.toggle("&c&lPvP", c.pvp), p2 -> {
            c.pvp = !c.pvp;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(11, Icons.toggle("&c&lCombat tag", c.combatTag,
                "&7" + c.combatTagSeconds + "s, blocks commands"), p2 -> {
            c.combatTag = !c.combatTag;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(12, Icons.toggle("&c&lElo ranking", c.elo), p2 -> {
            c.elo = !c.elo;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(13, Icons.toggle("&c&lKillstreaks", c.killstreaks), p2 -> {
            c.killstreaks = !c.killstreaks;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(14, Icons.toggle("&c&lDuels", c.duels), p2 -> {
            c.duels = !c.duels;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(15, Icons.toggle("&c&lKits", c.kits), p2 -> {
            c.kits = !c.kits;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(16, Icons.toggle("&c&lKing of the Hill", c.koth), p2 -> {
            c.koth = !c.koth;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(17, Icons.toggle("&c&lSupply drops", c.supplyDrops), p2 -> {
            c.supplyDrops = !c.supplyDrops;
            Cfg.save();
            UiService.open(p2, combat(p2));
        });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel anticheat(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bAnti-Cheat", 6);
        panel.fill(Icons.filler());
        Cfg.AntiCheat ac = Cfg.get().anticheat;
        panel.put(10, Icons.toggle("&4&lEnabled", ac.enabled, "&7Preset: &f" + ac.preset,
                "&7Grim: &f" + com.omnitools.anticheat.GrimBridge.status()), p2 -> {
            ac.enabled = !ac.enabled;
            Cfg.save();
            UiService.open(p2, anticheat(p2));
        });
        panel.put(11, Icons.of(Items.COMPARATOR, "&4&lPreset: &f" + ac.preset,
                        "&7Click: lenient / medium / strict"),
                p2 -> {
                    ac.preset = switch (ac.preset) {
                        case "lenient" -> "medium";
                        case "medium" -> "strict";
                        default -> "lenient";
                    };
                    com.omnitools.anticheat.AntiCheat.applyPreset(ac);
                    Cfg.save();
                    UiService.open(p2, anticheat(p2));
                });
        String[] checks = {"fly", "speed", "bhop", "noSlow", "jesus", "step", "blink", "timer",
                "reach", "killAura", "aimAssist", "autoClicker", "velocity", "nuker", "badPackets", "inventory", "antiXray"};
        int slot = 19;
        for (String check : checks) {
            boolean on = checkValue(ac, check);
            panel.put(slot++, Icons.toggle("&f" + capitalize(check), on), p2 -> {
                setCheck(ac, check, !checkValue(ac, check));
                Cfg.save();
                UiService.open(p2, anticheat(p2));
            });
        }
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel worlds(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &2Worlds", 5);
        panel.fill(Icons.filler());
        var worlds = Cfg.get().worlds;
        panel.put(10, Icons.info("&2&lWorld Manager",
                "&7Rule sets: &f" + worlds.rules.size(),
                "&7Resets: &f" + worlds.resets.size(),
                "&7Per-dim inventory: " + onOff(worlds.perDimensionInventory),
                "&7Nether roof protect: " + onOff(worlds.protectNetherRoof)));
        int slot = 19;
        for (var e : worlds.rules.entrySet()) {
            if (slot > 25) break;
            panel.put(slot++, Icons.of(net.minecraft.world.item.Items.GRASS_BLOCK,
                    "&a" + e.getKey(),
                    "&7Custom rules configured",
                    "&8Edit in config.json"));
        }
        for (var job : worlds.resets) {
            if (slot > 34) break;
            panel.put(slot++, Icons.of(net.minecraft.world.item.Items.CLOCK,
                    "&eReset: " + job.id,
                    "&7World: &f" + job.world,
                    "&7Every: &f" + job.everyMinutes + " min",
                    "&7Enabled: " + onOff(job.enabled)));
        }
        panel.put(28, Icons.of(net.minecraft.world.item.Items.CLOCK, "&e&lRun reset now",
                        "&7Runs first configured reset job"),
                p2 -> {
                    if (worlds.resets.isEmpty()) {
                        p2.sendSystemMessage(Msg.c("&cNo reset jobs configured in config.json."));
                    } else {
                        com.omnitools.world.WorldReset.start(worlds.resets.get(0));
                        p2.sendSystemMessage(Msg.c("&aReset started: &f" + worlds.resets.get(0).id));
                        Audit.log(p2.getName().getString(), "world-reset", worlds.resets.get(0).id);
                    }
                    UiService.open(p2, worlds(p2));
                });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel lobby(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bLobby", 5);
        panel.fill(Icons.filler());
        var l = Cfg.get().lobby;
        panel.put(10, Icons.toggle("&b&lLobby enabled", l.enabled), p2 -> {
            l.enabled = !l.enabled; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(11, Icons.of(net.minecraft.world.item.Items.COMPASS, "&a&lSet spawn here",
                        "&7Saves your position as lobby spawn"),
                p2 -> {
                    l.spawnWorld = p2.level().dimension().identifier().toString();
                    l.spawnX = p2.getX(); l.spawnY = p2.getY(); l.spawnZ = p2.getZ();
                    l.spawnYaw = p2.getYRot();
                    Cfg.save();
                    Audit.log(p2.getName().getString(), "lobby-spawn", l.spawnWorld);
                    p2.sendSystemMessage(Msg.c("&aLobby spawn set."));
                    UiService.open(p2, lobby(p2));
                });
        panel.put(12, Icons.of(net.minecraft.world.item.Items.ENDER_PEARL, "&b&lTeleport to spawn",
                        "&7Go to lobby spawn now"),
                p2 -> {
                    com.omnitools.lobby.Lobby.teleportSpawn(p2);
                    p2.sendSystemMessage(Msg.c("&aTeleported to lobby spawn."));
                });
        panel.put(13, Icons.toggle("&e&lVoid rescue", l.voidRescue,
                "&7Teleport from void below Y " + (int) l.voidY), p2 -> {
            l.voidRescue = !l.voidRescue; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(14, Icons.toggle("&e&lNo block break", l.noBlockBreak), p2 -> {
            l.noBlockBreak = !l.noBlockBreak; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(15, Icons.toggle("&e&lNo block place", l.noBlockPlace), p2 -> {
            l.noBlockPlace = !l.noBlockPlace; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(16, Icons.toggle("&e&lNo hunger", l.noHunger), p2 -> {
            l.noHunger = !l.noHunger; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(19, Icons.toggle("&e&lNo PvP", l.noPvp), p2 -> {
            l.noPvp = !l.noPvp; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(20, Icons.toggle("&e&lDouble jump", l.doubleJump), p2 -> {
            l.doubleJump = !l.doubleJump; Cfg.save(); UiService.open(p2, lobby(p2));
        });
        panel.put(21, Icons.of(net.minecraft.world.item.Items.NETHER_STAR, "&d&lLobby info",
                "&7World: &f" + l.spawnWorld,
                "&7Title: &f" + com.omnitools.core.Msg.strip(l.title)),
                p2 -> UiService.open(p2, lobby(p2)));
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel holiday(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &dHoliday", 5);
        panel.fill(Icons.filler());
        var h = Cfg.get().holiday;
        panel.put(10, Icons.toggle("&d&lHoliday enabled", h.enabled), p2 -> {
            h.enabled = !h.enabled; Cfg.save(); UiService.open(p2, holiday(p2));
        });
        panel.put(11, Icons.toggle("&b&lFireworks at midnight", h.fireworksAtMidnight), p2 -> {
            h.fireworksAtMidnight = !h.fireworksAtMidnight; Cfg.save(); UiService.open(p2, holiday(p2));
        });
        panel.put(12, Icons.of(net.minecraft.world.item.Items.SNOWBALL, "&f&lSnowball arena",
                        "&7Give snowball item now"),
                p2 -> {
                    p2.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SNOWBALL, 16));
                    p2.sendSystemMessage(Msg.c("&aGave 16 snowballs."));
                });
        panel.put(13, Icons.of(net.minecraft.world.item.Items.FIREWORK_ROCKET, "&e&lFireworks",
                        "&7Fireworks run at midnight",
                        "&7when holiday.newYear is on"),
                p2 -> p2.sendSystemMessage(Msg.c("&dFireworks are automatic at midnight (holiday.newYear=true).")));
        panel.put(14, Icons.of(net.minecraft.world.item.Items.CHEST, "&6&lOpen Advent",
                        "&7Open advent calendar"),
                com.omnitools.holiday.Holiday::openAdvent);
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel claimsBounties(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &6Claims & Bounties", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.of(net.minecraft.world.item.Items.GOLDEN_SHOVEL, "&6&lClaims",
                "&7Open claims panel"), com.omnitools.social.Claims::open);
        panel.put(12, Icons.of(net.minecraft.world.item.Items.IRON_SWORD, "&c&lBounties",
                "&7Open bounties panel"), p2 -> com.omnitools.economy.Bounties.open(p2, 0));
        panel.put(14, Icons.of(net.minecraft.world.item.Items.PLAYER_HEAD, "&e&lClans",
                "&7Open clans panel"), p2 -> com.omnitools.social.Clans.open(p2, 0));
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }


    private static Panel moreSystems(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &dMore Systems", 6);
        panel.fill(Icons.filler());
        panel.put(10, Icons.of(Items.BOOK, "&6&lQuests", "&7Open quests panel"), p2 -> com.omnitools.progression.Quests.open(p2));
        panel.put(11, Icons.of(Items.EXPERIENCE_BOTTLE, "&a&lSkills", "&7Open skills panel"), p2 -> com.omnitools.progression.Skills.open(p2));
        panel.put(12, Icons.of(Items.NETHER_STAR, "&d&lBattle Pass", "&7Open battle pass"), p2 -> com.omnitools.progression.BattlePass.open(p2));
        panel.put(13, Icons.of(Items.RED_BED, "&b&lHomes", "&7Open homes panel"), p2 -> com.omnitools.progression.Homes.open(p2));
        panel.put(14, Icons.of(Items.ENDER_EYE, "&5&lWarps", "&7Open warps panel"), p2 -> com.omnitools.progression.Warps.open(p2));
        panel.put(15, Icons.of(Items.ENDER_PEARL, "&b&lRTP", "&7Random teleport now"), p2 -> { { String err=com.omnitools.progression.Rtp.random(p2); if(err!=null) p2.sendSystemMessage(Msg.c("&c"+err)); UiService.close(p2); } });
        panel.put(16, Icons.of(Items.SUNFLOWER, "&e&lWheel", "&7Open reward wheel"), p2 -> com.omnitools.progression.Wheel.open(p2));
        panel.put(19, Icons.of(Items.CHEST, "&6&lCrates", "&7Open crates"), p2 -> com.omnitools.progression.Crates.openMenu(p2));
        panel.put(20, Icons.of(Items.EMERALD, "&a&lShop", "&7Open shop"), p2 -> { p2.sendSystemMessage(Msg.c("&eUse: &f/shop")); UiService.close(p2); });
        panel.put(21, Icons.of(Items.GOLD_INGOT, "&6&lAuction House", "&7Open auction"), p2 -> com.omnitools.economy.Auction.open(p2, 0));
        panel.put(22, Icons.of(Items.IRON_SWORD, "&c&lDuels", "&7Open duels panel"), p2 -> com.omnitools.combat.Duels.open(p2));
        panel.put(23, Icons.of(Items.DIAMOND_SWORD, "&c&lArenas", "&7List/create arenas (command)"), p2 -> { p2.sendSystemMessage(Msg.c("&eUse: &f/arenaadmin create <name>")); UiService.open(p2, moreSystems(p2)); });
        panel.put(24, Icons.of(Items.SHIELD, "&b&lKits", "&7Open kits"), p2 -> com.omnitools.combat.Kits.open(p2));
        panel.put(25, Icons.of(Items.BEACON, "&d&lKOTH", "&7Start/stop KOTH"), p2 -> { com.omnitools.combat.Koth.start(p2); p2.sendSystemMessage(Msg.c("&aKOTH started (if configured).")); UiService.open(p2, moreSystems(p2)); });
        panel.put(28, Icons.of(Items.TNT, "&c&lSupply Drop", "&7Force a supply drop"), p2 -> { com.omnitools.combat.SupplyDrops.force(); p2.sendSystemMessage(Msg.c("&aSupply drop triggered.")); UiService.open(p2, moreSystems(p2)); });
        panel.put(29, Icons.of(Items.WRITABLE_BOOK, "&e&lBroadcast", "&7Use /broadcast <msg>"), p2 -> { p2.sendSystemMessage(Msg.c("&eUse: &f/broadcast <message>")); UiService.open(p2, moreSystems(p2)); });
        panel.put(30, Icons.of(Items.NAME_TAG, "&b&lRanks", "&7Ranks/permissions info"), p2 -> UiService.open(p2, ranksPanel(p2)));
        panel.put(31, Icons.of(Items.OAK_SIGN, "&a&lSigns/Triggers", "&7Sign & trigger info"), p2 -> UiService.open(p2, triggersPanel(p2)));
        panel.put(32, Icons.of(Items.VILLAGER_SPAWN_EGG, "&a&lNPCs/Holograms", "&7NPC & hologram info"), p2 -> UiService.open(p2, npcPanel(p2)));
        panel.put(33, Icons.of(Items.MAP, "&e&lRegions/Claims", "&7Region & claim tools"), p2 -> com.omnitools.social.Claims.open(p2));
        panel.put(34, Icons.of(Items.PLAYER_HEAD, "&d&lPremium/SMP", "&7Premium & SMP modules"), p2 -> UiService.open(p2, premiumPanel(p2)));
        panel.put(37, Icons.of(Items.CLOCK, "&b&lSchedulers/Events", "&7Events & schedules"), p2 -> UiService.open(p2, eventsPanel(p2)));
        panel.put(38, Icons.of(Items.COMMAND_BLOCK_MINECART, "&c&lAntiCheat (full)", "&7All AC checks"), p2 -> UiService.open(p2, anticheat(p2)));
        panel.put(39, Icons.of(Items.GRASS_BLOCK, "&2&lWorlds/Reset", "&7World manager"), p2 -> UiService.open(p2, worlds(p2)));
        panel.put(40, Icons.of(Items.BOOKSHELF, "&f&lReload All", "&7Reload config & modules"), p2 -> {
            Cfg.reload();
            try { com.omnitools.resources.PackBuilder.build(com.omnitools.OmniTools.data()); } catch (Throwable ignored) {}
            Cfg.save();
            Audit.log(p2.getName().getString(), "reload", "all");
            p2.sendSystemMessage(Msg.c("&aReloaded config and modules."));
            UiService.open(p2, moreSystems(p2));
        });
        panel.put(45, Icons.back(), p2 -> UiService.open(p2, home(p2)));
        panel.put(53, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel ranksPanel(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bRanks & Perms", 5);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&b&lRanks",
                "&7Ranks are configured in config.json (ranks).",
                "&7Use LuckPerms for permissions (detected).",
                "&7Commands:",
                "&f/rank &7- show rank info",
                "&f/omni-admin &7- admin panel"));
        panel.put(12, Icons.of(Items.PAPER, "&e&lLuckPerms", "&7Open LuckPerms status"), p2 -> {
            boolean lp = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("luckperms");
            p2.sendSystemMessage(Msg.c(lp ? "&aLuckPerms is installed." : "&cLuckPerms not found."));
            UiService.open(p2, ranksPanel(p2));
        });
        panel.put(36, Icons.back(), p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(44, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel triggersPanel(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &aSigns & Triggers", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&a&lTriggers/Signs",
                "&7Click-signs, triggers and aliases are available",
                "&7via commands/config (ported module set).",
                "&f/omni alias &7- alias commands",
                "&f/omni sign &7- sign actions"));
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel npcPanel(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &aNPCs & Holograms", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&a&lNPCs / Holograms",
                "&7NPC and hologram systems are ported modules.",
                "&7Use commands to place/manage:",
                "&f/omni npc &7- npc tools",
                "&f/omni holo &7- hologram tools"));
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel premiumPanel(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &dPremium / SMP", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&d&lPremium",
                "&7Premium features & packs.",
                "&7Configure in config.json premium section."));
        panel.put(12, Icons.info("&b&lSMP",
                "&7SMP utilities (homes/warps/rtp/tpa/claims).",
                "&7All available in player menu & commands."));
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }

    private static Panel eventsPanel(ServerPlayer p) {
        Panel panel = Panel.of("&f&lOMNITOOLS &8» &bEvents & Schedules", 4);
        panel.fill(Icons.filler());
        panel.put(10, Icons.info("&b&lEvents",
                "&7World reset schedules: &f" + Cfg.get().worlds.resets.size(),
                "&7Lag clear: " + onOff(Cfg.get().perf.lagClear),
                "&7Use /worldreset <id> to run a reset."));
        panel.put(12, Icons.of(Items.CLOCK, "&e&lRun first reset", "&7Trigger configured reset"), p2 -> {
            var resets = Cfg.get().worlds.resets;
            if (resets.isEmpty()) p2.sendSystemMessage(Msg.c("&cNo reset jobs configured."));
            else { com.omnitools.world.WorldReset.start(resets.get(0)); p2.sendSystemMessage(Msg.c("&aReset started.")); }
            UiService.open(p2, eventsPanel(p2));
        });
        panel.put(27, Icons.back(), p2 -> UiService.open(p2, moreSystems(p2)));
        panel.put(35, Icons.close(), UiService::close);
        return panel;
    }
    // ---- helpers ----
    private static void homeRefresh(ServerPlayer p) {
        if (UiService.hasOpenPanel(p)) UiService.open(p, home(p));
    }

    private static void save(ServerPlayer p, String what) {
        Cfg.save();
        Audit.log(p.getName().getString(), "toggle", what);
    }

    private static String onOff(boolean b) {
        return b ? "&aON" : "&cOFF";
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String shortSha() {
        String s = PackDistributor.sha1();
        return s.length() > 10 ? s.substring(0, 10) : s;
    }

    private static int online() {
        var s = OmniTools.server();
        return s == null ? 0 : s.getPlayerList().getPlayerCount();
    }

    private static double totalCoins() {
        double sum = 0;
        for (var d : com.omnitools.core.Data.all().values()) sum += d.coins;
        return sum;
    }

    public static boolean checkValue(Cfg.AntiCheat ac, String k) {
        return switch (k) {
            case "fly" -> ac.fly;
            case "speed" -> ac.speed;
            case "bhop" -> ac.bhop;
            case "noSlow" -> ac.noSlow;
            case "jesus" -> ac.jesus;
            case "step" -> ac.step;
            case "blink" -> ac.blink;
            case "timer" -> ac.timer;
            case "reach" -> ac.reach;
            case "killAura" -> ac.killAura;
            case "aimAssist" -> ac.aimAssist;
            case "autoClicker" -> ac.autoClicker;
            case "velocity" -> ac.velocity;
            case "nuker" -> ac.nuker;
            case "badPackets" -> ac.badPackets;
            case "inventory" -> ac.inventory;
            case "antiXray" -> ac.antiXray;
            default -> false;
        };
    }

    public static void setCheck(Cfg.AntiCheat ac, String k, boolean v) {
        switch (k) {
            case "fly" -> ac.fly = v;
            case "speed" -> ac.speed = v;
            case "bhop" -> ac.bhop = v;
            case "noSlow" -> ac.noSlow = v;
            case "jesus" -> ac.jesus = v;
            case "step" -> ac.step = v;
            case "blink" -> ac.blink = v;
            case "timer" -> ac.timer = v;
            case "reach" -> ac.reach = v;
            case "killAura" -> ac.killAura = v;
            case "aimAssist" -> ac.aimAssist = v;
            case "autoClicker" -> ac.autoClicker = v;
            case "velocity" -> ac.velocity = v;
            case "nuker" -> ac.nuker = v;
            case "badPackets" -> ac.badPackets = v;
            case "inventory" -> ac.inventory = v;
            case "antiXray" -> ac.antiXray = v;
            default -> { }
        }
    }
}
