<div align="center">

# MagicKPvP

**Custom kits, unique abilities and progression for Paper PvP servers.**

[![Wiki](https://img.shields.io/badge/Wiki-Read_the_docs-3884FF?logo=gitbook&logoColor=white)](https://magickpvp.wispbyte.org)
[![Discord](https://img.shields.io/badge/Discord-Join_the_community-5865F2?logo=discord&logoColor=white)](https://discord.gg/mmyqGbKRqQ)
[![Modrinth](https://img.shields.io/badge/Modrinth-Download-00AF5C?logo=modrinth&logoColor=white)](https://modrinth.com/plugin/magickpvp/)

[![Version](https://img.shields.io/badge/version-1.2.6-2ea44f)](https://modrinth.com/plugin/magickpvp/versions)
[![Paper](https://img.shields.io/badge/Paper-1.21.8-222222)](https://papermc.io/)
[![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white)](https://adoptium.net/)

</div>

---

MagicKPvP turns a Paper server into a kit PvP arena. Kits are plain YAML: every item can carry enchantments, attributes, lore, cooldowns and one or more abilities. Players buy, sell and select kits from a paged menu while coins, XP, ranks, stats, leaderboards and advancements track their progress.

> **New here?** The [wiki](https://magickpvp.wispbyte.org) covers installation, configuration and every ability in depth.

## Features

**Kits and items**

- Multi-item kits defined in `items.yml`, with names, lore, enchantments, attributes, potion data, glow, `unbreakable` items and buy/sell prices.
- [16 ability types](#ability-types): auras, dashes, summons, totems, decoys, black holes, chain lightning, rewinds, silences and more.
- Per-player item cooldowns (`10s`, `500ms`, `2m`), optional permission-based reduction and an action-bar countdown.
- Optional XP and kill requirements before a kit can be bought.
- [Nexo](https://docs.nexomc.com/) item support for custom textures and models on kit items, spawn selector items, stats menu icons and advancement menu icons.

**Economy and progression**

- Buy, sell and select kits with commands or the paged menu, including read-only previews of kits you do not own.
- Coin and XP rewards for kills and damage contribution, plus configurable kill-streak rewards.
- XP ranks synced to LuckPerms groups, with rank-up broadcasts.
- Kills, deaths, K/D, current and best streaks, cached leaderboards and custom advancements with rewards.
- Daily and monthly kills/XP tracking, a weighted daily score and configurable top-three reward commands that run when those players are online after a reset.

**Menus and items**

- Kit selector, stats and advancements items given on join and respawn, protected from dropping and storing.
- Configurable menu size, pages, border decoration, and per-kit slot and lore.
- Left click to buy or select, right click to preview an unowned kit or open a sell confirmation for an owned one. The confirm screen's accept and cancel buttons are configurable and support Nexo items.

**Server control**

- Combat tagging blocks `/spawn` and kit switching, with a punishment for combat logging.
- Spawn teleport with countdown, join/respawn teleport and a kit reset on `/spawn`.
- Arena teleporter with random or menu-based spot selection, restricted to spawn.
- Kit-item protection and optional non-kit item prevention.
- Spawn regions flagged with WorldGuard block abilities and projectile launches.
- SQLite or MySQL storage and live reload with `/magickpvp reload`.

**1. Requirements**

| | |
| --- | --- |
| **Server** | [Paper](https://papermc.io/) 1.21.8 or newer. The plugin needs Java 21+; Paper 26.x servers need Java 25+. |
| **Required** | [Vault](https://www.spigotmc.org/resources/vault.34315/) |
| **Economy features** | A Vault-compatible economy plugin |
| **Optional** | [WorldGuard](https://enginehub.org/worldguard), [LuckPerms](https://luckperms.net/), [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/), [Nexo](https://docs.nexomc.com/) |

- **WorldGuard** adds the `magickpvp-spawn` (blocks abilities and projectile launches) and `magickpvp-kit-switch` region flags.
- **1.21.8** uses an ArmorStand decoy; **1.21.9 and newer** use Paper's native Mannequin. Both are included in the same JAR.
- **LuckPerms** is needed for XP ranks.
- **PlaceholderAPI** exposes the `%magickpvp_...%` placeholders.
- **Nexo** lets kit items, the spawn selector items, stats menu icons and advancement menu icons use Nexo items for custom textures. Set the `nexo` option next to `material` (or `icon`) to a Nexo item id.

**2. Installation**

1. Download the latest release from [Modrinth](https://modrinth.com/plugin/magickpvp/) or [build it from source](#building-from-source).
2. Install [Vault](https://www.spigotmc.org/resources/vault.34315/) and an economy plugin.
3. Drop `MagicKPvP-1.2.4.jar` into your server's `plugins/` folder and start the server.
4. Edit the generated files in `plugins/MagicKPvP/`, then run `/magickpvp reload`.

Default files are only written when missing. Delete a file to regenerate it with the current defaults.

**3. Set spawn and open the menu** in game:

```text
/magickpvp setspawn
/magickpvp menu
```

See the wiki's [Configuration Overview](https://malusic-network.gitbook.io/magickpvp/server-administration/configuration-overview) for every option, and [Creating Kits & Items](https://malusic-network.gitbook.io/magickpvp/kits-and-abilities/creating-kits-and-items) for the full item syntax.

## Commands

The main command is `/magickpvp`, with `/mkp` as an alias. `/spawn` is a shortcut for `/magickpvp spawn`.

| Command | Description | Permission |
| --- | --- | --- |
| `/magickpvp menu` | Open the kit selection menu | `magickpvp.menu` |
| `/magickpvp select <kit>` | Select a kit you own | `magickpvp.select` |
| `/magickpvp buy <kit>` | Buy a kit | `magickpvp.buy` |
| `/magickpvp sell <kit>` | Sell a previously purchased kit | `magickpvp.sell` |
| `/magickpvp info` | Show plugin information | `magickpvp.info` |
| `/magickpvp xp` | Show your XP and rank progress | `magickpvp.xp` |
| `/magickpvp xp <add\|remove\|set> <player> <amount>` | Change a player's XP | `magickpvp.xp.admin` |
| `/magickpvp stats [player]` | Show your stats or another player's | `magickpvp.stats` |
| `/magickpvp top [xp\|kills\|deaths\|streak\|daily\|daily-kills\|daily-xp\|daily-streak\|monthly-kills\|monthly-xp]` | Show a leaderboard | `magickpvp.top` |
| `/magickpvp kitusage [page]` | Show how often each kit was purchased | `magickpvp.kitusage` |
| `/magickpvp advancements` | Open the advancements menu | `magickpvp.advancements` |
| `/magickpvp spawn` or `/spawn` | Teleport to spawn and reset your kit | `magickpvp.spawn` |
| `/magickpvp setspawn [x y z] [yaw pitch]` | Set the spawn point | `magickpvp.setspawn` |
| `/magickpvp arena` | Open the arena menu or teleport to a random spot | `magickpvp.arena` |
| `/magickpvp arena <set\|add\|remove> <name> ...` | Manage arena spots | `magickpvp.arena.admin` |
| `/magickpvp reload` | Reload all configuration files | `magickpvp.reload` |
| `/magickpvp reset confirm` | Erase all plugin data (kits, XP, stats, advancements, kit usage). Without `confirm` it only prints a warning | `magickpvp.reset` |

## Permissions

<details>
<summary><b>Show all permissions</b></summary>

| Permission | Default | Description |
| --- | --- | --- |
| `magickpvp.command` | Everyone | Main command |
| `magickpvp.menu` | Everyone | Open the kit menu |
| `magickpvp.select` | Everyone | Select owned kits |
| `magickpvp.buy` | Everyone | Buy kits |
| `magickpvp.sell` | Everyone | Sell purchased kits |
| `magickpvp.reset` | Operators | Erase all plugin data |
| `magickpvp.info` | Everyone | View plugin information |
| `magickpvp.xp` | Everyone | View your own XP |
| `magickpvp.xp.admin` | Operators | Change player XP |
| `magickpvp.stats` | Everyone | View player stats |
| `magickpvp.top` | Everyone | View leaderboards |
| `magickpvp.kitusage` | Operators | View kit purchase statistics |
| `magickpvp.advancements` | Everyone | Open the advancements menu |
| `magickpvp.spawn` | Everyone | Teleport to spawn |
| `magickpvp.setspawn` | Operators | Set the spawn point |
| `magickpvp.arena` | Everyone | Use the arena teleporter |
| `magickpvp.arena.admin` | Operators | Manage arena spots |
| `magickpvp.reload` | Operators | Reload configuration |
| `magickpvp.bypass` | Operators | Ignore kit item protection |
| `magickpvp.kit.*` | Nobody | Grants ownership of all kits |
| `magickpvp.kit.<id>` | Nobody | Grants ownership of one kit |
| `magickpvp.admin` | Operators | All of the above |

</details>

## Ability types

| Type | Trigger | What it does |
| --- | --- | --- |
| `potion_effect` | Passive | Keeps `effects` active while the item is held or worn |
| `flight` | Right click | Grants flight for `duration` and warns before it ends |
| `radiuseffect` | Hold the item | Applies `effects` in a `circular`, `box` or `sphere` area |
| `randomized_target` | Right click | Runs commands, messages and particles on a random player in `range` |
| `projected` | Projectile hit | Runs effects on the player hit by your projectile |
| `swap` | Right click a player, or projectile hit | Swaps positions with the target |
| `guardians` | Right click | Summons mobs that follow and fight for you |
| `totem` | Right click | Places a totem that pulses effects, healing or damage |
| `decoy` | Right click | Leaves a decoy copy of you and turns you invisible |
| `blackhole` | Right click | Pulls nearby entities toward the target spot, then bursts them away |
| `chain_lightning` | Right click or projectile hit | Strikes a target, then jumps to nearby players |
| `dash` | Right click | Launches you forward, damaging players you pass through |
| `rewind` | Right click | Returns you to an earlier position and health |
| `bloodlust` | On kill | Stacks buffs for each kill |
| `silence` | Right click or projectile hit | Blocks abilities and stops active ones |
| `headhunter` | Bow or crossbow shot | Fires an instant laser that damages the first player in `range`, optionally ignoring armor. Arrows keep working during the cooldown |

Aliases: `radius_effect`, `randomizedtarget`, `black_hole`, `chainlightning`. Full options for each ability are in the [Ability Options](https://malusic-network.gitbook.io/magickpvp/kits-and-abilities/ability-options) page.

## Included kits

The shipped `items.yml` defines seven ready-to-play kits covering every ability type.

| Kit | Playstyle | Abilities |
| --- | --- | --- |
| `pyromancer` | Area burn | `radiuseffect`, `potion_effect` |
| `stormcaller` | Burst and mobility | `chain_lightning`, `dash` |
| `shadow` | Trickery | `rewind`, `decoy`, `bloodlust` |
| `summoner` | Summons and support | `guardians`, `totem` |
| `voidwalker` | Control | `blackhole`, `flight`, `silence` |
| `trickster` | Utility | `projected`, `silence`, `swap`, `randomized_target` |
| `warden` | Tank | `radiuseffect`, `potion_effect`, potion item |

## Configuration files

| File | Contents |
| --- | --- |
| `config.yml` | Menu, arena mode, spawn, storage, rewards, ranks, combat, daily/monthly stats, cooldowns, item protection and the sell confirmation screen |
| `items.yml` | Kits, items and abilities; each top-level key is a kit ID |
| `arena.yml` | Arena teleport spots |
| `advancements.yml` | Advancements and their rewards |
| `messages.yml` | Every player-facing message, using MiniMessage |

Missing options are appended automatically on start and `/magickpvp reload`; existing content is never changed.

## Placeholders

With PlaceholderAPI installed, the plugin registers placeholders such as:

| Placeholder | Value |
| --- | --- |
| `%magickpvp_xp%` | XP |
| `%magickpvp_rank%` | Current rank group |
| `%magickpvp_kills%`, `%magickpvp_deaths%` | Kills and deaths |
| `%magickpvp_kdr%` | Kills per death |
| `%magickpvp_streak%`, `%magickpvp_best_streak%` | Current and best kill streak |
| `%magickpvp_kit%`, `%magickpvp_kit_name%` | Selected kit ID and name |
| `%magickpvp_combattag%` | Seconds left of the combat tag |
| `%magickpvp_cooldown%` | Seconds left on the last used ability |
| `%magickpvp_top_<stat>_<position>_name%` | Leaderboard name |

The complete list is in the [PlaceholderAPI Reference](https://magickpvp.wispbyte.org/#/reference-and-troubleshooting/placeholderapi-reference).

## Developer API

Other plugins can add their own abilities or replace built-in ones. Get the service from Bukkit's services manager:

```kotlin
val api = Bukkit.getServicesManager().load(AbilityApi::class.java)
api?.register(yourPlugin, MyAbility())
```

- `register(owner, behavior)` adds an ability, or replaces the one already under the same key. Reuse a built-in key, such as `dash`, to override it.
- `unregister(key)` removes an ability and returns `true` if one was removed.
- `get(key)` returns the ability registered under a key, or `null`.

Abilities registered by a plugin are removed automatically when that plugin is disabled. Add `depend: [MagickPvP]` (or `softdepend`) to your `plugin.yml` so MagicKPvP loads first, and call the API from the main server thread.

## Building from source

Requires JDK 25 to build; the plugin itself runs on Java 21+.

```bash
git clone https://github.com/malusic23354/MagicKPvP.git
cd MagicKPvP
./gradlew build
```

The plugin JAR is written to `build/libs/MagicKPvP-version.jar` or `run/plugins/MagicKPvP-version.jar` using shadowJar.

### Multi-version source layout

- `src/main/kotlin` contains the common plugin, compiled against the oldest supported Paper API (1.21.8).
- `src/versions/1_21_8/Version.kt` contains all 1.21.8-specific code (the ArmorStand decoy fallback).
- `src/versions/1_21_9/Version.kt` contains all 1.21.9+-specific code (the native Mannequin decoy).
- `src/main/kotlin/net/malusic/magickpvp/VersionAPI.kt` contains `VersionAPI`, which detects the server version and loads the matching `VersionAdapter` by class name.

To add another version, create `src/versions/<version>/Version.kt`, register a source set and its Paper API dependency in `build.gradle.kts`, implement `VersionAdapter`, and add the new class name to the version range in `VersionAPI`. One file per version is enough; unrelated abilities stay in the common source set.

To run a local test server, place a Paper JAR at `run/paper.jar` and use:

```bash
./gradlew runServer
```

## Support

- **Documentation:** https://magickpvp.wispbyte.org
- **Discord:** https://discord.gg/mmyqGbKRqQ
- **Downloads:** https://modrinth.com/plugin/magickpvp/
- **Issues:** https://github.com/malusic23354/MagicKPvP/issues

Bug reports and pull requests are welcome. When reporting a problem, include your server version, plugin version and the relevant console output.