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
| Nether | Fire Resistance I, Strength I | "Fireball": single fireball, weak block damage |
| End | Speed I | Endless ender pearl (right-click, never runs out) |
| Aether | Weaving I | No fall damage. "Aether Feather": right-click calls lightning where you look |

**Command only** (`/relic give <player> <relic>`):

| Relic | Effects | Extra |
|---|---|---|
| Sculk | Strength II, Resistance I | Nautilus shell "Warden's Echo": sonic boom beam (right-click, 60 s cooldown) |
| Void | Strength I, Speed I, Weaving I, Resistance I | Hits apply Wither like a wither skeleton |
| Satan | Fire Resistance I, Resistance I, Strength I | "Satan's Fireball": fireballs rain where you look, break blocks, leave fire |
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
| `damage` | Nether, Aether, Sculk, Satan, Heavenly `lightning` | 1-1000 |
| `range` (aim distance) | Nether, Aether, Sculk, Satan, Heavenly `lightning` and `tnt` | 1-100 blocks |
| `radius` (area) | Aether, Satan, Heavenly `lightning` and `tnt` | 1-30 blocks |
| `damageradius` | Nether, Satan | 1-30 blocks |
| `explosionradius` (block damage) | Nether, Satan | 0-10 (0 = no block damage, no fire) |
| `fire` | Nether, Satan | on / off |
| `bolts` (looks only) | Aether, Heavenly `lightning` | 1-100 |
| `amount` | Satan (fireballs), Heavenly `tnt` | 1-200 |
| `duration` | Heavenly `concealment` | 1-3600 s |

Examples: `/relic set satan fire off`, `/relic set satan amount 40`, `/relic set nether explosionradius 3`,
`/relic set aether bolts 20`.
The target of `give`, `take`, `random` and `resetcooldown` must be online.

Data is stored by UUID in `plugins/Relics/data.yml`, so relics survive nicks (NickPlugin) and deathbans.

## Updating

From 1.2.0: just replace the JAR and restart. `config.yml` is updated automatically (Satan, Nether and Cloud/Aether are
reset to the new defaults, a copy of the old file is saved as `config-backup-1.2.yml`). Owners of Cloud become owners of Aether.

## Build

Upload the files to a GitHub repository, the workflow builds the JAR (Actions -> Artifacts),
or run `mvn clean package`. Compiled against Paper API 1.21.11.
