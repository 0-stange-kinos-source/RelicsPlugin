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
| Heavenly (secret) | Strength II, Speed I, Fire Resistance I, Resistance I | Nether star "Heavenly Judgement": a storm of lightning where you look, damages everything in a radius |

A brand new player gets `first-join.amount` random relics (default 1) from the relics with `automatic: true`.
Secret relics (`secret: true`) are hidden from `/relic list`, `/relic info` and tab completion, and the player gets no
message when one is given or taken. You can still give them by typing the exact name.
Everything (effects, items, enchantments, cooldowns, texts, which relics are automatic or secret) can be changed in `config.yml`.

## Soulbound items

Relic items (trident, ender pearl, feather, nautilus shell, nether star) are kept on death, cannot be dropped, cannot be put into
chests, ender chests, item frames, armor stands, bundles or crafting grids, and are given back automatically if they are
missing (join, respawn, `/relic restore`).

## Commands

| Command | Permission |
|---|---|
| `/relic` or `/relic info` (your relics), `/relic restore` | `relics.use` (default: everyone) |
| `/relic info <player>` (relics of another player, secret ones are hidden) | `relics.admin` |
| `/relic list`, `/relic give <player> <relic>`, `/relic take <player> <relic>`, `/relic random <player>`, `/relic restore <player>`, `/relic reload` | `relics.admin` (default: op) |
| `/relic resetcooldown <player> [relic]` (without a relic: all cooldowns of the player) | `relics.admin` |
| `/relic set <relic> <setting> <value>` | `relics.admin` |

Settings for `/relic set` (saved to `config.yml`, applied immediately):

| Setting | Works for | Allowed values |
|---|---|---|
| `cooldown` | every relic item with an ability (End, Cloud, Sculk, Heavenly) | 0-86400 seconds |
| `damage` | Sculk (sonic boom), Heavenly (judgement) | 1-1000 |
| `range` | Sculk, Heavenly | 1-100 blocks |
| `radius` | Heavenly | 1-30 blocks |
| `bolts` | Heavenly | 1-100 lightning bolts |
| `duration` | Cloud (levitation) | 1-60 seconds |

Example: `/relic set heavenly damage 50`, `/relic set cloud duration 8`, `/relic set sculk cooldown 90`.
The target of `give`, `take`, `random` and `resetcooldown` must be online.

Data is stored by UUID in `plugins/Relics/data.yml`, so relics survive nicks (NickPlugin) and deathbans.

## Updating

When you update from an older version, delete the old `plugins/Relics/config.yml` once so the new relics and messages are created.
Keep `data.yml` if you want to keep who owns which relic. Infinite effects that were applied by an older config stay on a player until they
are removed (for example with `/effect clear <player>`, then `/relic restore <player>`).

## Build

Upload the files to a GitHub repository, the workflow builds the JAR (Actions -> Artifacts),
or run `mvn clean package`. Compiled against Paper API 1.21.11.
