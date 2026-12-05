# OmniTools 3.0.1 — Project Rebirth

**An all-in-one Fabric server suite for Minecraft 1.21.11.** Economy, auction house, clans, claims, combat and
ranked duels, battle pass, quests, crates, skills, homes/warps, holiday events, anti-cheat, performance tools,
a lobby, per-dimension rules, a generated resource pack and a complete chest-GUI admin panel — all driven by
`/omni` and short player aliases.

- **Version:** 3.0.1 (Project Rebirth)
- **Minecraft:** 1.21.11
- **Fabric Loader:** 0.16.0 or newer (tested with 0.18.1)
- **Fabric API:** required (`fabric-api`)
- **Java:** 21
- **License:** MIT
- **Author:** @sonruhin

> v3 is a full rewrite. Old v2 `settings.json` data is **not** migrated automatically; back it up before upgrading.

---

## What's new in 3.0.1
- **Menus that actually work.** Every OmniTools screen is a self-handling `PanelMenu`: clicks never pick up,
  shift-click, throw or drag an item, and they always run the button's action. This fixes the 3.0.0 bug where
  GUI items behaved like a normal chest inventory.
- **One player hub.** `/menu` (alias `/hub`) opens the player menu with shop, auction, bounties, mail, friends,
  stats, warps, homes, skills, quests, battle pass, crates, wheel, clans, claims, duels, kits, arenas, KOTH and
  the advent calendar.
- **Professional dark UI.** A dark teal-accented chest theme, 53 flat icon buttons, and the smooth Poppins font,
  all shipped in the mod's own resource pack so every player sees the same interface.
- **The pack is required by default.** New installs (and configs upgraded from 3.0.0) push the pack as required;
  `/omni pack force on|off` and the Resource Pack screen toggle it live. `127.0.0.1`/`localhost` URLs are never
  forced, so single-player testing cannot lock you out.
- `/omni pack url <address>` sets the public pack address, `/omni pack pushall` re-sends it to everyone.

## Install

1. Install Fabric Loader 0.16+ for Minecraft 1.21.11 on the server.
2. Drop [Fabric API](https://modrinth.com/mod/fabric-api) into `mods/`.
3. Drop `omnitools-3.0.1.jar` into `mods/`.
4. Start the server once. OmniTools creates `config/omnitools/` with all config and data files.
5. Run `/omni admin` in game (permission level 3 or the `omnitools.admin` permission) to open the control panel.

The mod works server-side only. Vanilla clients can join; the optional client entrypoint only registers
keybinds/UI helpers and is not required.

---

## v3 modules

| Module | What is implemented | Status |
| --- | --- | --- |
| Core | Config, JSON data store with async saves, scheduler, message parser (`&`, `&#RRGGBB`, gradients), permissions, item codec, audit log | ✅ |
| Resource pack | Builds a server pack from `config/omnitools/custom_resources`, serves it over the built-in HTTP server, SHA-1 tracking, force/optional mode, live rebuild | ✅ |
| Fonts & icons | Bundled Poppins TTF + icon sheet fonts, used by every GUI title and item icon | ✅ |
| Acoustic UI | Click/open/close/success/error cues through a custom sound event, volume in config | ✅ |
| Admin panel | Chest-GUI panel: health, players, economy, anti-cheat, worlds, packs, audit, reload | ✅ (chest GUI only) |
| Lobby | Spawn lobby world handling, join/leave routing, lobby items, void return | ✅ |
| Worlds | Per-dimension game rules, nether-roof guard, void routing, per-dimension inventories/XP (optional), scheduled soft resets | ✅ |
| Economy | Balance/bank/pay, shop with dynamic prices, baltop, sell/buy GUI, transaction log | ✅ |
| Auction house | Listings, buyout, bidding, tax, expiry and offline payout, persisted `auction.json` | ✅ |
| Bounties | Place/claim bounties, kill payout, broadcast, persisted | ✅ |
| Social | Friends, mail, parties, chat channels, mentions, anti-spam, ignore list | ✅ |
| Clans | Create/invite/join/leave, ranks, clan bank, tag display, GUI browser | ✅ |
| Claims | Chunk claims, trust list, block break/place/interact protection, claim map GUI | ✅ |
| Combat | PvP tagging, killstreaks, Elo (corrected underdog/favorite maths), kill rewards, anti-farm | ✅ |
| Duels | Request/accept, wagers, arena teleport, loadout snapshot/restore, Elo on ranked duels | ✅ |
| Arenas | Named arena points, snapshots, automatic block reset, GUI administration | ✅ |
| KOTH | Hill zone, capture timer, score, rewards, scheduled rounds | ✅ |
| Supply drops | Timed chest drops with loot tables, announcement, map marker | ✅ |
| Tournaments | Bracket join/leave/start, entry fee, prizes, broadcast | ✅ |
| Kits & loadouts | Named kit save/give, cooldowns, permission-aware, duel loadouts | ✅ |
| Progression | Battle pass (free/premium tracks), daily/weekly quests, crates with keys, lucky wheel, skills (mining/combat/farming/fishing/crafting) | ✅ |
| Homes / warps / RTP | Named homes with limits, admin warps, random teleport with safety search | ✅ |
| Holiday | December advent calendar, snowfall, aurora particles, midnight fireworks, snowball arena, boss-bar countdown | ✅ |
| Anti-cheat | Movement, reach, fly, speed, no-fall, fast-break checks with violation decay, punishment ladder, webhook alerts | ✅ (conservative) |
| Performance | Entity caps per chunk, item merge, item clear, TPS/MSPT sampling, chunk unload hints | ✅ |
| Client | Optional client entrypoint, keybind stubs, pack status bridge | ✅ |
| Unit tests | `Num`, `Msg`, `Skills`, `BattlePass`, Elo | ✅ |

### Deliberately not included

- **Payment providers (Stripe/Epoint/etc.):** no payment, checkout or card code ships in this build. Nothing in the
  mod touches banking or payment data. If you need store checkout, keep it on your website and grant purchases with
  console commands.
- **Native 1.21.11 dialog screens for admins:** the admin UI is a chest GUI. Everything is usable in game, but it is
  not a custom-rendered settings app.
- **v2 data migration:** v3 uses new files under `config/omnitools/`.

---

## Player commands

```
/bal /balance /baltop /pay <player> <amount>
/bank deposit|withdraw <amount>
/shop /sell /ah /auction /bounty
/home /sethome /delhome /homes /warp /warps /rtp /back
/friend /mail /party /chat /msg
/clan /claim /unclaim /trust
/duel /accept /arena /koth /tournament /stats
/battlepass /quests /crates /wheel /skills
/kit /kits
/advent /snowball
```

## Admin commands

```
/omni admin                 open the chest-GUI control panel
/omni reload                live reload of config and modules
/omni status                server/module status
/omni eco give|take|set ... economy administration
/omni ac ...                anti-cheat presets, violations, punishment
/omni perf ...              performance snapshot and cleanup
/omni audit ...             audit log reader
/omni warpadmin ...         create/remove warps
/omni arenaadmin ...        create/edit arenas
/omni supplydrop ...        trigger/schedule supply drops
/omni crate ...             crate keys and rewards
/omni worldreset ...        schedule/run soft world resets
/omni maintenance ...       maintenance mode
/omni pack rebuild|push     resource pack rebuild/push
/omni lobby ...             lobby configuration
/omni font|surfaces|preview UI/font diagnostics
```

Brigadier requirements use the server permission system (`Permissions.COMMANDS_MODERATOR/GAMEMASTER/ADMIN/OWNER`)
plus optional `omnitools.*` nodes.

---

## Resource pack pipeline

- Source folder: `config/omnitools/custom_resources/`
- Built pack: `config/omnitools/pack/`
- HTTP: `config/omnitools/pack_http` settings in `config.json` (bind address/port)
- `/omni pack rebuild` rebuilds off-thread and updates the SHA-1; `/omni pack push` re-sends the prompt.
- `force = true` kicks players who decline; `false` lets them play without it.

## Configuration

All files live in `config/omnitools/`:

| File | Contents |
| --- | --- |
| `config.json` | All module switches, limits, prices, anti-cheat, packs, lobby, holidays |
| `data.json` | Player balances, homes, skills, quests, battle-pass progress, cooldowns |
| `clans.json`, `claims.json`, `auction.json`, `bounties.json`, `warps.json`, `arenas.json`, `kits.json`, `crates.json`, `worlds.json` | Feature data |
| `audit.log` | Staff action log |

Saves are debounced and written off the main thread; a `.bak` copy is kept.

---

## Anti-cheat notes

Checks are intentionally conservative to avoid false positives on laggy players: movement speed, fly, no-fall,
reach and fast-break, each with a configurable threshold and violation decay. Punishments escalate
(warn → kick → temporary ban → ban) and every action can post to a Discord webhook. This is not a kernel-level
anti-cheat; pair it with your server's existing moderation.

## Performance notes

- No per-tick command spam; periodic tasks are scheduled centrally.
- Entity caps are enforced per chunk with a soft despawn.
- Item merge/clear and chunk hints are config-gated.
- JSON writes and resource-pack builds run off the server thread.

---

## Build from source

Requirements: JDK 21, Gradle 9.x (or the wrapper).

```bash
gradle test
gradle build
# jar: build/libs/omnitools-3.0.1.jar
```

CI (`.github/workflows/build.yml`) runs `gradle test` and `gradle build` on every push and uploads the jar and
test report as artifacts.

Mappings: Mojang official (`loom.officialMojangMappings()`), Fabric Loom 1.14-SNAPSHOT, Fabric Loader 0.18.1,
Fabric API 0.141.7+1.21.11.

---

## Known limits

- Admin screens are chest GUIs, not native dialogs.
- Arena/world snapshots are block-level and bounded by config radius; very large builds should use a world backup.
- Anti-cheat is heuristic, not perfect.
- Client entrypoint is optional and currently limited to registration/bridge code.

## License

MIT — see [LICENSE](LICENSE).
