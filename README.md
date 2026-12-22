# Relics

Permanent potion effects plus soulbound items with abilities for **PaperMC 1.21.x** (Java 21).
Made to run next to NickPlugin and Deathban.

A **relic** is a combination of:
- **permanent effects** (never run out, come back after death, milk and relog)
- **one soulbound item** with a right-click ability (cooldown)

## Included relics

All effects are permanent (they never run out and come back after death, milk and relog).

**Random pool** (a new player gets one of these on the first join, 25 % each):

| Relic | Effects | Extra |
|---|---|---|
| Overworld | Regeneration I, Water Breathing | Unbreakable Riptide III trident |
| Nether | Fire Resistance I, Resistance I, Strength I | - |
| End | Speed I | Endless ender pearl (right-click, never runs out) |
| Cloud | Weaving I | No fall damage (no slow falling needed). "Cloud Feather": right-click for Levitation (5 s, 20 s cooldown) |

**Command only** (`/relic give <player> <relic>`):

| Relic | Effects | Extra |
|---|---|---|
| Sculk | Strength II, Resistance I | Nautilus shell "Warden's Echo": sonic boom beam (right-click, 60 s cooldown) |
| Void | Strength I, Speed I, Weaving I, Resistance I | Hits apply Wither like a wither skeleton |
| Satan | Fire Resistance I, Resistance I, Strength I | Fire charge "Satan's Fireball": exploding fireball (damage, radius, range adjustable, no block damage) |
| Heavenly (secret) | Speed II, Strength II, Resistance II, Fire Resistance I | Three items, see below |

**Heavenly items** (all soulbound, all settings can be changed in game):

| Item (id) | Material | Ability |
|---|---|---|
| "Divine Punishment" (`lightning`) | Nether Star | Storm of lightning bolts where you look, damages everything in a radius |
| "Divine Concealment" (`concealment`) | Splash potion (invisibility) | Invisibility for a configurable time |
| "Divine Punishment" (`tnt`) | Wither Rose | Rings of primed TNT fall where you look (orbital strike cannon style). The TNT breaks blocks and hurts you too if you stand in it |

Both the lightning item and the TNT item are called "Divine Punishment" in the default config. Change the `name:` of one of them in
`config.yml` if you want different names.

A brand new player gets `first-join.amount` random relics (default 1) from the relics with `automatic: true` and sees a big
title on their own screen (`announcement` in the config). With `max-relics-per-player` (default 1) a player can only have that
many relics at once: giving a new one replaces the oldest. Set it to 0 for no limit.

Secret relics (`secret: true`) are hidden from `/relic list`, `/relic info` and tab completion, and the player gets no
message when one is given or taken. You can still give them by typing the exact name.
Everything (effects, items, enchantments, cooldowns, texts, which relics are automatic or secret) can be changed in `config.yml`.

## Soulbound items

Relic items are kept on death, cannot be dropped, cannot be put into chests, ender chests, item frames, armor stands,
bundles or crafting grids, and are given back automatically if they are missing (join, respawn, `/relic restore`).

## Commands

| Command | Permission |
|---|---|
| `/relic` or `/relic info` (your relics), `/relic restore` | `relics.use` (default: everyone) |
| `/relic info <player>` (relics of another player, secret ones are hidden) | `relics.admin` |
| `/relic list`, `/relic give <player> <relic>`, `/relic take <player> <relic>`, `/relic random <player>`, `/relic restore <player>`, `/relic reload` | `relics.admin` (default: op) |
| `/relic resetcooldown <player> [relic]` (without a relic: all cooldowns of the player) | `relics.admin` |
| `/relic set <relic> [item] <setting> <value>` | `relics.admin` |

`/relic set` changes a setting of a relic item, saves it to `config.yml` and applies it immediately. The item name is only needed
for relics with several items (Heavenly: `lightning`, `concealment`, `tnt`).

| Setting | Works for | Allowed values |
|---|---|---|
| `cooldown` | every item with an ability | 0-86400 seconds |
| `damage` | Sculk, Satan, Heavenly `lightning` | 1-1000 |
| `range` | Sculk, Satan, Heavenly `lightning` and `tnt` | 1-100 blocks |
| `radius` | Satan, Heavenly `lightning` and `tnt` | 1-30 blocks |
| `bolts` | Heavenly `lightning` | 1-100 lightning bolts |
| `amount` | Heavenly `tnt` | 1-200 TNT |
| `duration` | Cloud (levitation), Heavenly `concealment` | 1-60 s (levitation), 1-3600 s (concealment) |

Examples: `/relic set heavenly lightning damage 50`, `/relic set heavenly tnt amount 60`,
`/relic set heavenly concealment duration 120`, `/relic set satan radius 6`, `/relic set cloud duration 8`.
The target of `give`, `take`, `random` and `resetcooldown` must be online.

Data is stored by UUID in `plugins/Relics/data.yml`, so relics survive nicks (NickPlugin) and deathbans.

## Updating

When you update from an older version, delete the old `plugins/Relics/config.yml` once so the new relics and messages are created.
Keep `data.yml` if you want to keep who owns which relic. Infinite effects that were applied by an older config stay on a player until they
are removed (for example with `/effect clear <player>`, then `/relic restore <player>`).

## Build

Upload the files to a GitHub repository, the workflow builds the JAR (Actions -> Artifacts),
or run `mvn clean package`. Compiled against Paper API 1.21.11.
