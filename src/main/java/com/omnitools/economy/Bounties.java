package com.omnitools.economy;

import com.omnitools.core.Cfg;
import com.omnitools.core.Data;
import com.omnitools.core.JsonFile;
import com.omnitools.core.Log;
import com.omnitools.core.Msg;
import com.omnitools.core.Num;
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

/** Player bounties: anyone can add coins to a target's head; the killer claims the pot. */
public final class Bounties {
    public static final class Bounty {
        public String targetId = "";
        public String targetName = "";
        public double amount = 0;
        public final Map<String, Double> contributors = new LinkedHashMap<>();
    }

    private static final Map<String, Bounty> BOUNTIES = new LinkedHashMap<>();
    private static Path file;

    private Bounties() {}

    public static void init(Path dataDir) {
        file = dataDir.resolve("bounties.json");
        @SuppressWarnings("unchecked")
        Map<String, Bounty> raw = JsonFile.load(file, Map.class, LinkedHashMap::new);
        if (raw != null) BOUNTIES.putAll(raw);
        Log.info("Bounties armed: " + BOUNTIES.size());
    }

    public static boolean place(ServerPlayer from, String targetName, double amount) {
        if (!Cfg.get().economy.bounties) return false;
        MinecraftServer server = from.level().getServer();
        UUID target = Data.uuidByName(server, targetName);
        if (target == null || amount <= 0) return false;
        Data.PlayerData payer = Data.get(from);
        if (!Economy.take(payer, amount)) return false;
        Bounty b = BOUNTIES.computeIfAbsent(target.toString(), k -> {
            Bounty nb = new Bounty();
            nb.targetId = k;
            nb.targetName = targetName;
            return nb;
        });
        b.targetName = targetName;
        b.amount += amount;
        b.contributors.merge(from.getUUID().toString(), amount, Double::sum);
        save();
        return true;
    }

    public static double claim(ServerPlayer killer, ServerPlayer victim) {
        Bounty b = BOUNTIES.remove(victim.getUUID().toString());
        if (b == null || b.amount <= 0) return 0;
        Economy.give(Data.get(killer), b.amount);
        save();
        return b.amount;
    }

    public static double amount(UUID target) {
        Bounty b = BOUNTIES.get(target.toString());
        return b == null ? 0 : b.amount;
    }

    public static void open(ServerPlayer p, int page) {
        Panel panel = Panel.of("&8&lOmniTools &8» &7Bounties", 5);
        panel.fill(Icons.filler());
        panel.put(4, Icons.of(Items.GOLD_INGOT, "&6&lYour balance: &f" + Num.fmt(Data.get(p).coins),
                "&7Use &f/bounty <player> <amount>", "&7The killer of the target claims the pot."));
        List<Bounty> list = new ArrayList<>(BOUNTIES.values());
        list.sort(Comparator.comparingDouble((Bounty b) -> b.amount).reversed());
        int slot = 10;
        int start = page * 21;
        for (int i = start; i < Math.min(list.size(), start + 21); i++) {
            Bounty b = list.get(i);
            panel.put(slot++, Icons.of(Items.PLAYER_HEAD, "&c&l" + b.targetName,
                    "&7Bounty: &6" + Num.fmt(b.amount),
                    "&7Contributors: &f" + b.contributors.size(),
                    "&8Click to add 100"));
            if ((slot - 10) % 7 == 0) slot += 2;
        }
        if (page > 0) panel.put(36, Icons.prev(), p2 -> open(p2, page - 1));
        if (start + 21 < list.size()) panel.put(44, Icons.next(), p2 -> open(p2, page + 1));
        panel.put(40, Icons.close(), UiService::close);
        UiService.open(p, panel);
    }

    public static void save() {
        if (file != null) JsonFile.saveAsync(file, BOUNTIES);
    }

    public static Map<String, Bounty> all() {
        return BOUNTIES;
    }

    public static boolean addTo(ServerPlayer from, Bounty b, double amount) {
        return place(from, b.targetName, amount);
    }

    public static String top() {
        return BOUNTIES.values().stream().max(Comparator.comparingDouble(b -> b.amount))
                .map(b -> b.targetName + " (" + Num.fmt(b.amount) + ")").orElse("none");
    }
}
