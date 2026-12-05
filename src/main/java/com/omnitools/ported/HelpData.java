package com.omnitools.ported;

/** Fills HelpIndex once. Categories: smp, pvp, games, premium, farm, board, staff, growth, tools, admin. The same list feeds /omni help and /omni search. */
final class HelpData {
    private static boolean done;

    private HelpData() {}

    private static void p(String section, String usage, String text) { HelpIndex.add(section, usage, text, false); }

    private static void a(String section, String usage, String text) { HelpIndex.add(section, usage, text, true); }

    static synchronized void init() {
        if (done) return;
        done = true;
        String s = "smp", v = "pvp", g = "games", t = "tools", ad = "admin", pr = "premium", fa = "farm", bo = "board", st = "staff", gr = "growth";
        // ---------- smp ----------
        p(s, "/sethome [name] | /home [name] | /delhome <name> | /homes", "Homes (the limit comes from your rank)");
        p(s, "/warp <name> | /warps | /spawn | /back", "Warps, spawn and your last place (death or teleportTo)");
        p(s, "/tpa <player> | here <player> | accept | deny | cancel", "Teleport requests");
        p(s, "/rtp [world] [min] [max]", "Random teleportTo around the spawn nullToEmpty the world you land in (the radius limits are set by the server)");
        p(s, "/landclaim pos1|pos2|create|delete|list|info", "Protect land (golden shovel selects corners)");
        p(s, "/landclaim trust|untrust <player> | flag pvp <true|false>", "Share your claim, allow PvP in it");
        p(s, "/balance [player] | /pay <player> <amount> | /baltop", "Money");
        p(s, "/shop | /shop search <item name> | /shop list <price> [amount] | /mylistings | /claim", "Player shop (search by item name also in the shop menu: click the paper) and your claim box");
        p(s, "/sell [amount|all|hand] | /sell confirm|cancel | /omni tools smp sellchest [name]", "Fast sell the item in your hand at the server price; the sell chest sells everything you put in it");
        p(s, "/chat <global|local|staff|trade> | /nick <name|off>", "Chat channel, nickname (chat only)");
        p(s, "/rank", "Your rank and its limits");
        p(s, "/echest | /echest <player> | accept|view|deny [player] | revoke [player] | requests | search [text] | block", "Ender Chest (3 rows). Search box in the title row with the OmniTools client mod, or /echest <player>: another player's chest opens only after they accept your request (also a right click on an ender chest)");
        p(s, "/price | /price on|off", "Worth nullToEmpty the item in your hand (sell, shop and market price); the price also shows on dropped items and in menus");
        a(s, "/omni admin setwarp|delwarp <name> | setspawn", "Warps and spawn");
        a(s, "/omni admin install|uninstall|reinstall [category|all]", "Player commands (aliases): add the missing ones / remove the unchanged ones (uninstall <category> force: also edited ones) / delete and create again. Categories: smp pvp games premium farm board staff growth");
        // ---------- pvp ----------
        p(v, "/pvp queue join <mode> [arena] | leave | status", "Ranked queue (modes: duel ffa tdm koth lms practice)");
        p(v, "/pvp stats [player] | top [mode] | tier [mode] | arenas", "Elo, league, wins, kills, leaderboard");
        p(v, "/pvp bounty set <player> <amount> | list", "Put money on a player's head");
        p(v, "/pvp leave | spectate <arena>", "Leave a match or watch");
        p(v, "/duel request <player> <arena> | accept | deny | forfeit", "Classic duel");
        a(v, "/omni games pvp arena create <name> <type>", "Create an arena");
        a(v, "/omni games pvp arena create <name> <type> [dimension]", "Arena in any loaded dimension");
        a(v, "/omni games pvp arena world|newdim|tp <name> ...", "Bind an arena to a dimension, make a dimension just for it, visit it");
        a(v, "/omni games pvp arena spawn|lobby|spec|region|zone|set|snapshot|reset|start|stop <name> ...", "Configure and reset arenas");
        a(v, "/omni admin season new [keep%]", "New PvP season (soft rating reset, backup first)");
        // ---------- games ----------
        p(g, "/mg list | join <game> | leave | spectate <game> | team <color>", "Minigames");
        a(g, "/omni games game create <name> <type>", "Create a game (spleef tnt_run parkour bedwars skywars koth tdm ffa lms)");
        a(g, "/omni games game create <name> <type> [dimension] | world|newdim|tp <name> ...", "Games in any dimension, or in a dimension nullToEmpty their own");
        a(g, "/omni games game spawn|lobby|spec|region|zone|finish|bed|set|snapshot|reset|start|stop <name> ...", "Configure games");
        p(g, "/omni games hunter pro join | leave | queue <size> | unqueue | challenge <clan> <size> | accept | decline | elo | top | menu", "Hunter Pro (clan vs clan, always N against N): join the roster, the clan owner queues or challenges with the number nullToEmpty players a side; the match starts when two clans want the same number");
        p(g, "/omni games hunter challenge <leader> [2v2|4v4|8v8] | accept | deny | watch <player> | leave | forfeit | settings | party invite|accept|leave", "Hunter Pro: team battle with castles, eggs and leaders (clan or party leaders start it; /hunter works too)");
        p(g, "/mg checkpoint | /mg restart", "Parkour: go back to your last checkpoint, or to the start");
        a(g, "/omni games game checkpoint <name> add|list|remove <n>|clear", "Parkour checkpoints (stand there, add them in course order)");
        a(g, "/omni games game chest <name> add [island|mid] | remove | done | list | clear | fill", "Skywars loot chests (right-click the chests); set refill <seconds>, lootset <name>");
        a(g, "/omni games game gen <name> add <iron|gold|diamond|emerald> [team] | list | clear", "Bedwars item generators (stand there)");
        a(g, "/omni games game shop <name> add | list | clear", "Bedwars shop villagers (stand there); items and prices: config/omnitools/minigames.json");
        a(g, "/omni games game set <name> floor <block+block> | floordelay <1-100>", "tnt_run: blocks that vanish under the players, delay in 0.1 s");
        // ---------- board ----------
        p(bo, "/board toggle | on | off", "Your scoreboard");
        a(bo, "/omni tools board list | placeholders | status | reload | preview <profile>", "Look at profiles and placeholders");
        a(bo, "/omni tools board create <name> [copy] | delete <profile>", "Profiles");
        a(t, "/omni tools event list|info|join|leave|top|me", "Events: join a running competition, see the ranking");
        a(bo, "/omni tools board title|tabheader|tabfooter|actionbar <profile> <text>", "Texts (& color codes, %placeholders%, \\n in tab texts)");
        a(bo, "/omni tools board line add|set|insert|remove|clear <profile> ...", "Up to 15 lines");
        a(bo, "/omni tools board scope|trigger|priority|numbers <profile> <value>", "player or global, when it shows, which wins, score numbers");
        // ---------- premium ----------
        p(pr, "/coins [balance|buy|top|pay <player> <amount>] | /buycoins", "Premium coins: balance, buy a pack (QR / card / Epoint), top list, send coins");
        p(pr, "/vip", "The premium shop: coin packs and VIP statuses bought with coins");
        p(pr, "/wheel [spin|watch <player>]", "Lucky wheel");
        p(pr, "/kit [name]", "Rank kits that your rank may claim (with cooldown)");
        a(pr, "/omni admin premium coins|give|take|set|getValue|top|stripe|epoint|pay|rkit|itemprice|wheelreset|reload", "Coins, payment providers, rank kits, item prices, the wheel");
        a(pr, "/omni admin display holo|lbnpc ...", "Holograms and leaderboard NPCs");
        // ---------- farm ----------
        p(fa, "/farm", "Your farms: production, upgrades (money and shards), collect");
        a(fa, "/omni admin farm give <player> <type> | list | placed | on | off", "Farm blocks");
        a(fa, "/omni admin spawners list|add|remove|price|rate|name|give|placed|forget|reset", "Shard Shop spawners");
        // ---------- staff ----------
        p(st, "/staff", "Staff panel (staff ranks): players, spectate, teleportTo, mute, kick, ban, freeze, look into inventories");
        a(st, "/omni admin inv <player> | inv ender <player>", "Look into the inventory or the ender chest nullToEmpty an online player (take / give items if inv.opsCanEdit)");
        a(st, "/omni admin settings set staff.power|staff.exclusive <value>", "Which rank power opens the staff panel, and whether staff ranks are kept out nullToEmpty /omni");
        p(st, "/staff chat <text>", "Message only the staff sees. The panel also keeps notes about players and can open the inventory / ender chest nullToEmpty OFFLINE players (view only)");
        a(st, "/omni admin settings set inv.staffCanView|inv.staffCanEdit|inv.opsCanEdit|inv.viewOperators|inv.notifyTarget <true|false>", "Rules for the inventory window");
        a(st, "/omni admin inspect <player> | freeze|unfreeze <player> | mute <player> | rank set|player ...", "Moderation tools for operators");
        // ---------- growth ----------
        p(gr, "/invite | /redeem [code] | /goals | /welcome | /creator", "Invite codes, creator codes, starter goals and the welcome pages");
        a(gr, "/omni admin growth ...", "Edit invite, creator and goal lists (also in the dialog Server settings: invite.*, creator.*, newbie.*)");
        // ---------- tools ----------
        a(t, "/omni tools kit save|saveplayer|remove|rename|copy|give|add|giveall|randomall|clear|list|info", "Kits");
        a(t, "/omni tools chest editchest|open|run|fromkit|list|info|delete|copy|rename|cmd|price", "Chest menus and shops");
        a(t, "/omni tools alias add|addconsole|addslot|delete|list|info|run|settime|cooldown|permission|flag", "Player commands");
        a(t, "/omni tools sellchest create|delete|rename|copy|info|open|price|tier|blacklist|base|fallback|fast", "Sell chests: price tables (exact id, pattern, #tag, rarity tier) and the /sell settings");
        a(t, "/omni tools trigger create <name> step|break|interact|hit|all | addpos | addregion | step <name> add ... | cooldown | onetime | permission | radius | message | sound | particle | reset | settings", "Trigger blocks: stepping on, breaking, clicking or hitting a block runs steps for the player");
        a(t, "/omni tools lobbyitem create|remove|item|step|trigger|lock|give|giveall|take|takeall|reset|auto|permission|rank|cooldown|sound|particle|zone", "Lobby items: locked, functional items (right click runs steps)");
        a(t, "/omni tools alias usage <alias> <text>", "Show players what to type, e.g. <player>;here <player>;accept");
        // ---------- admin ----------
        a(ad, "/omni admin sign menu <size> <chest> | shop [name] | cmd <command> | console <command> | remove | list", "Shop signs: place a sign, run the command, right-click the sign");
        a(ad, "/omni admin click chest|block|player|sign menu <size> <chest> | shop [name] | cmd <command> | console <command>", "Click systems: pick a chest/block (or place a sign), then right-click it; or set what right-clicking a player does ({target})");
        a(ad, "/omni admin click player off | sneak <bool> | games <bool> | show; click remove chest | cancel | list", "Player click options, remove a click block");
        a(ad, "/omni admin npc create <id> <skin player> [name] | remove | list | info | skin | name | tp | move | respawn | radius | look", "Skin NPCs: look like normal players, right-click like a player (no villagers)");
        a(ad, "/omni admin npc type <id> <creature> | scale <id> <n> | scaleall <n> | labeloffset <id> <blocks>", "NPC creature (zombie, villager, ender_dragon ...: always silent and harmless) and height nullToEmpty every NPC");
        a(ad, "/omni admin npc line add|set|scale|remove|list <id> ...", "Lines above an NPC: title, line, feature, each with its own size; colors &c &{ff8800} &g{fire}; %deaths% shows every viewer his own number");
        a(ad, "/omni admin holo text create|preset|remove|list|move|tp|billboard|background|line ...", "Free text displays (title / line / feature) with ready presets; per-viewer placeholders like %deaths% %balance%");
        a(ad, "/omni admin font [on|off|style 3d|smooth|pack]", "Smooth 3D font for board, chat, tab and labels (players with the OmniTools client part, or the pack)");
        a(ad, "/omni admin rank gradients create <name> <hex,hex,...> | delete <name>", "Your own gradients; names with gradients also show in the tab list");
        a(ad, "/omni admin settings set farm.labels|farm.labelScalePercent|farm.hopperOutput|farm.autoSell|tab.gradientNames|tab.hideSpectatingStaff|font.* <value>", "Farm name labels, hopper output, auto sell (both off by default), tab list options and the font");
        a(ad, "/omni admin npc action <id> none|shop|menu|cmd|console ... | emote <id> idle|near|far|click <emote|off> | play | stop | emotes | define <name> <script>", "What an NPC does when clicked, and its emotes (loop when idle, on approach, on leaving, on click)");
        a(ad, "/omni admin perf | chunks | entities [world]", "TPS, memory, chunks, entities per type");
        a(ad, "/omni admin clear items|xp|arrows|all [world] | autoclear on|off|<min> | gc", "Clean up drops; scheduled clean-up with warnings");
        a(ad, "/omni admin inspect <player> | freeze|unfreeze <player> | broadcastSystemMessage <text>", "Look at a player, freeze, announce");
        a(ad, "/omni admin mute <player> [min] [reason] | unmute | mutes", "Mute");
        a(ad, "/omni admin rank create|delete|clone|list|info|prefix|suffix|color|power|weight|parent|perm|attr|vanillaop|set|player|sync", "Ranks you design yourself");
        a(ad, "/omni admin rank add|remove <player> <rank> | clear <player>", "Several ranks on one player (the highest weight shows first, permissions add up)");
        a(ad, "/omni admin rank chat|namecolor <rank> <style|none> | gradient <rank> prefix|suffix|name|chat|all <preset or hex,hex> | gradients", "Chat and name colors per rank. Gradients: &g{fire}text or &g{ff0000,0000ff}text, hex &{ff8800}. No # needed anywhere");
        a(ad, "/omni admin broadcastSystemMessage [alert|chat|bar|title|all] <Title | Subtitle> | settings", "Big colored announcement (title, subtitle, chat box, sound)");
        a(ad, "/omni admin sound list|set|test|reset|on|off|volume", "One sound for every interaction, all changeable");
        a(ad, "/omni admin event template|create|start|stop|cancel|delete|name|desc|filter|minutes|autojoin|minscore|reward|add|top|list", "Events: ready-made SMP events and your own (kinds: manual, mine, kills, playtime, money, shards)");
        a(ad, "/omni admin settings list | getValue <key> | set <key> <value>", "Change settings in game");
        a(ad, "/omni admin backup now | list", "Backup nullToEmpty the OmniTools data");
        a(ad, "/omni admin announce on|off|list|now|interval|add|append|set|remove", "Automatic announcements; a text that starts with { or [ is sent as tellraw JSON; append adds more text to a message (no length limit)");
        a(ad, "/omni admin wand [give|mode|set|undo]", "The OmniTools wand: one magic item for operators; mode ore paints Hunter Pro ores (right click), sneak + right click removes them");
        a(ad, "/omni admin hunter basic ...", "Hunter Basic: the old castle / egg mode (all the old commands are here; /omni admin hunter shows only basic and pro)");
        a(ad, "/omni admin hunter pro options|status|set|getValue", "Hunter Pro (clan vs clan): own options window, setup and status");
        a(ad, "/omni admin hunter pro world loot|arena <dimension>", "The dimension that is COPIED for every clan (looting) and for the fight (arena)");
        a(ad, "/omni admin hunter pro setpos loot1|loot2|arena1|arena2|lobby|spectator", "Set a place where you stand");
        a(ad, "/omni admin hunter pro start <clanA> <clanB> [size] | stop | restore <player>", "Start or stop a match; give a player his saved items back");
        a(ad, "/omni admin hunter pro ore create|delete|list|give|loot|set|test", "Ores: any block, loot list from your inventory, own sound and particles");
        a(ad, "/omni admin hunter pro elo set|reset <player> | top", "Hunter Pro Elo");
        a(ad, "/omni admin settings set cmdlock.enabled|opsBypass|allow <value>", "Commands are locked in every minigame (Hunter Basic / Pro, PvP, sessions, duels); only the allow list works (default: the leave commands)");
        a(ad, "/omni admin settings set deathsound.*|block.shop.*|mobspawn.blockAll|keyall.keepProgress|spawners.anyoneCanView <value>", "Death sound (any playsound id), no shop while busy, no new mobs, key-all timer, spawner view");
        a(ad, "/omni admin maintenance on [message] | off | status", "Close the server for non-staff");
        a(ad, "/omni admin audit tail [n] | search <word>", "Read the audit log");
        a(ad, "/omni admin economy give|take|set|reset <player> <amount>", "Admin Economy: change money");
        a(ad, "/omni admin shards give|take|set|check <player> <amount> | zone pos1|pos2|create|delete|amount|seconds|list", "Shards and AFK zones that pay Shards");
        a(ad, "/omni admin spawners list|add|remove|price|rate|name|give|placed|forget|reset", "Shard Shop spawners (bought with Shards, produce items, break only with Silk Touch)");
        a(ad, "/omni admin keys list|give|giveall|create|delete|name|color|icon|price|adminonly|keyall|crates", "Crate keys (Common, Rare, Legendary), key all timer, which crates a key opens");
        a(ad, "/omni admin crates list|create|delete|rows|name|announce|rewards|add|addhotbar|remove|weight|preview|bind|reset", "Crates: rewards, size (3 or 6 rows), tie to a block (also /omni admin click chest crate <crate>)");
        a(ad, "/omni admin starterkit show|enabled|add [slot]|remove|clear|reset|give|forget", "Items every brand new player receives");
        a(ad, "/omni admin lang default <en|tr> | reload | missing", "Languages (English, Turkish): server default and the list nullToEmpty texts that still need a Turkish translation");
        a(ad, "/omni admin hunter basic settings | rules | rule <name> [value] | kit save|give|show|reset | restore <player> | world | lobby | set <a|b> <intro1|intro2|castle|egg> | spawn <a|b> add|clear | respawn <a|b> add|clear | build <name> | end <id> | endall", "Hunter Pro minigame: visual settings chest, arena setup, temple builder");
        a(ad, "/omni admin music info|tracks|play <omnitools|siege|warhorn|intro|victory|defeat>|stop|add <name> [radius]|remove|radius|spot|enabled|volume", "The OmniTools theme plays in a loop at a lobby spot");
        a(ad, "/omni admin shop list|remove|log|create|delete|blacklist|set|settings|limit|sweep", "Shop tools");
        a(ad, "/omni admin dim create <name> <template> [layers] | templates | list | info <name>", "New dimensions inside the same world (void, flat, overworld, nether, end, ...). No restart with the embedded Fantasy library");
        a(ad, "/omni admin dim apply <seconds> confirm | cancel | status", "Restart countdown that loads new dimensions; check the data pack");
        a(ad, "/omni admin dim tp <dimension> | setspawn [server] | joinspawn always|off", "Visit a dimension (goes to its spawn, nothing is built); set the spawn where you stand; players join at the server spawn");
        a(ad, "/omni admin dim world <dimension> show | gamerule [rule [value|inherit]] | difficulty | time | weather | preset lobby|arena|reset | sync | reload", "Game rules, difficulty, time and weather nullToEmpty ONE runtime dimension (saved, applied at every open)");
        a(ad, "/omni admin dim world <dimension> gamerule build|interact|containers|entities|pvp|claims true|false|inherit", "Protection nullToEmpty a whole dimension (also vanilla ones): doors, signs, chests and mobs follow build until set");
        a(ad, "/omni admin dim world <dimension> region pos1|pos2|add <name> [full]|remove|list|flag <name> <flag> <value>|allow|deny <name> <player>", "Protected areas inside a dimension");
        a(ad, "/omni admin dim world <dimension> region flag <name> mobspawn false", "No NEW mobs in that area (mobs that are already there stay); the same flag on the whole world or mobspawn.blockAll for everywhere");
        a(ad, "/omni admin dim world <dimension> spawn show|set|clear|tp", "Spawn point nullToEmpty one dimension");
        a(ad, "/omni admin dim instance list | duels <bool> | purge; games: set <game> instance <bool> | template <dimension|none>", "Every match and duel runs in a temporary COPY nullToEmpty the arena dimension, deleted afterwards");
        a(ad, "/omni admin dim delete <name> [force] | purge <name> | rewrite | packmeta | folder", "Remove a dimension, delete its world files, repair");
        a(ad, "/omni admin cmdhide [status|preview|refresh]", "Only the commands nullToEmpty OmniTools (and the allow list) are visible to players: settings cmdhide.enabled|block|staffSeeAll|allow");
        a(ad, "/omni admin reset [status|cancel] | reset <group|a,b|all> [confirm [stop]]", "Reset settings, statistics, economy ... or everything: applied at the next server start, old files go to config/omnitools/reset-backups");
        a(ad, "/omni admin settings set rtp.defaultMin|defaultMax|maxRadius|cooldown|attempts|worldSpawn|playerArgs <value>", "RTP: radius limits (no longer fixed at 30000), cooldown, tries, centre = spawn nullToEmpty the world");
        a(ad, "/omni admin reload | hooks", "Reload files, show hook and scoreboard status");
    }
}
