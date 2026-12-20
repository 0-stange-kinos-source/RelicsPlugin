# Relics

Permanent potion effects plus soulbound items with abilities for **PaperMC 1.21.x** (Java 21).
Made to run next to NickPlugin and Deathban.

A **relic** is a combination of:
- **permanent effects** (never run out, come back after death, milk and relog)
- **one soulbound item** with a right-click ability (cooldown)

## Included relics

All effects are permanent (they never run out and come back after death, milk and relog).

**Random pool** (a new player gets one of these on the first join):

| Relic | Effects | Extra |
|---|---|---|
| Overworld | Strength I, Regeneration I | Unbreakable Riptide III trident |
| Nether | Fire Resistance I, Resistance I | - |
| End | Speed I | Endless ender pearl (right-click, never runs out) |

**Command only** (`/relic give <player> <relic>`):

| Relic | Effects | Extra |
|---|---|---|
| Sculk | Strength II, Resistance I | Nautilus shell "Warden's Echo": sonic boom beam (right-click, 60 s cooldown) |
| Void | Strength II, Invisibility, Resistance I | Hits apply Wither like a wither skeleton |
| Heavenly (secret) | Strength II, Speed I, Fire Resistance I, Resistance I | - |

A brand new player gets `first-join.amount` random relics (default 1) from the relics with `automatic: true`.
Secret relics (`secret: true`) are hidden from `/relic list`, `/relic info` and tab completion, and the player gets no
message when one is given or taken. You can still give them by typing the exact name.
Everything (effects, items, enchantments, cooldowns, texts, which relics are automatic or secret) can be changed in `config.yml`.
Invisibility hides the player model, worn armor and held items stay visible (vanilla behaviour).

## Soulbound items

Relic items (trident, ender pearl, nautilus shell) are kept on death, cannot be dropped, cannot be put into chests, ender chests, item frames, armor stands,
bundles or crafting grids, and are given back automatically if they are missing (join, respawn, `/relic restore`).

## Commands

| Command | Permission |
|---|---|
| `/relic` (your relics), `/relic restore` | `relics.use` (default: everyone) |
| `/relic list`, `/relic give <player> <relic>`, `/relic take <player> <relic>`, `/relic random <player>`, `/relic restore <player>`, `/relic reload` | `relics.admin` (default: op) |
| `/relic set <relic> cooldown <seconds>` | `relics.admin`, changes the cooldown of an item ability in game |
| `/relic set <relic> damage <value>`, `/relic set <relic> range <blocks>` | `relics.admin`, sonic boom only (damage 0-1000, range 1-100) |

Changes made with `/relic set` are saved to `config.yml` and apply immediately. The target of `give`, `take` and `random` must be online.

Data is stored by UUID in `plugins/Relics/data.yml`, so relics survive nicks (NickPlugin) and deathbans.

## Build

Upload the files to a GitHub repository, the workflow builds the JAR (Actions -> Artifacts),
or run `mvn clean package`. Compiled against Paper API 1.21.11.
