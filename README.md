# Better Bosses

Survival Boss Balance **1.3.2** is a NeoForge add-on for Minecraft Java **1.21.1**. It sets maximum health for 28 bosses and tunes the damage they deal to players. Health stays fixed as players join or leave a fight. A wounded boss keeps its health percentage when a new profile takes effect.

## Installation

Download the production JAR from the versioned release. [v1.3.2 release](https://github.com/BigUziHert/Better-Bosses/releases/tag/v1.3.2) · [All releases](https://github.com/BigUziHert/Better-Bosses/releases)

1. Stop the server and place `survival-boss-balance-1.3.2.jar` in `mods/`, replacing any older copy. The server handles health and damage.
2. Install the same JAR on clients for matching Twilight Forest Naga segments. Install it on every client for Bosses' Rise cinematic camera suppression.
3. To customize health or damage, copy the example to `config/survival-boss-balance.json`. Existing configs can stay in place. Missing entries use the built-in defaults. [Example configuration](config/survival-boss-balance.json)
4. Start the server and look for `Survival Boss Balance 1.3.2 loaded: 28 fixed-health bosses` in the log.

The stock maximum-health attribute stops at 1,024 HP, while the default boss targets reach 1,700 HP. The tested pack uses AttributeFix 21.1.3 with the range raised to 1,000,000. If your range is lower than a configured target, the add-on uses the achievable maximum and logs both values.

## Encounters and tested versions

The build uses JDK 21 and NeoForge **21.1.264**. These are the boss mod versions used in the pack. Each integration relies on the corresponding mod's native attacks and encounter behavior.

| Source | Bosses covered |
| --- | --- |
| [Minecraft 1.21.1](#minecraft-1211) | Wither, Ender Dragon, Warden |
| [Twilight Forest 4.8.3345](#twilight-forest-483345) | Naga, Lich, Minoshroom, Knight Phantom, Alpha Yeti, Hydra, Ur-Ghast, Snow Queen |
| [Bosses of Mass Destruction 1.3.3](#bosses-of-mass-destruction-133) | Night Lich, Nether Gauntlet, Void Blossom, Obsidilith |
| [Cataclysm 3.33](#cataclysm-333) | Ignis, Maledictus, The Leviathan, Scylla, Ancient Remnant, The Harbinger, Ender Guardian, Netherite Monstrosity |
| [Bosses' Rise 2.1.2](#bosses-rise) | Infernal Dragon, Underworld Knight, Yeti, Sandworm, Kraken |

Bosses' Rise is optional. When installed, its normal mod dependencies, including GeckoLib, are still required. [Tested Bosses' Rise build](https://www.curseforge.com/minecraft/mc-mods/bossesrise/files/8123167)

## Health and damage

Damage settings use **hearts lost on Hard difficulty in full unenchanted diamond armor**. Attacks still use their native armor and enchantment bypass flags. Shields, armor, effects, difficulty and native hit cooldowns affect the final result. For attacks that scale with incoming damage, the table gives the target for an ordinary hit. “Up to” marks a ceiling. Separate hits, falls and status effects can add up during a fight.

### Minecraft 1.21.1

| Boss | Maximum HP | Default reference damage (hearts) |
| --- | ---: | --- |
| Wither | 900 | Direct skull 2.5, skull explosion up to 2, spawn explosion up to 7 |
| Ender Dragon | 1,100 | Head or neck 6, wing 2, perched breath 0.75, fireball cloud 1.25 per application |
| Warden | 1,300 | Melee 8, sonic boom 5.5 with native armor and enchantment bypass |

The Wither's spawn-charge healing scales to its maximum health.

### Twilight Forest 4.8.3345

| Boss | Maximum HP | Default reference damage (hearts) |
| --- | ---: | --- |
| Naga | 1,000 | Head 4.5, body 1.5 |
| Lich | 650 | Bolt 3.75, bomb up to 6, melee 3.75 |
| Minoshroom | 1,000 | Axe 3.5, slam 5.5 |
| Knight Phantom | 180 per knight | Ordinary hit or thrown weapon 2, charge 3.5 |
| Alpha Yeti | 1,100 | Stomp 4.5, falling ice up to 5.25, ice bomb up to 1.5 |
| Hydra | 1,500 | Flame 0.75, bite 7, mortar up to 5.5 |
| Ur-Ghast | 1,100 | Fireball 4.5, explosion up to 6, impact and explosion combined up to 8 per projectile per player, tantrum 0.75 |
| Snow Queen | 1,200 | Contact 6, beam 0.75 |

The Naga uses one-tenth of its maximum health per segment. Knight Phantoms share a group health bar, including when a knight spawns alone.

### Bosses of Mass Destruction 1.3.3

| Boss | Maximum HP | Default reference damage (hearts) |
| --- | ---: | --- |
| Night Lich | 1,300 | Missile 2.5, comet up to 6 |
| Nether Gauntlet | 1,500 | Punch 4.5, laser 0.5, explosion up to 7 |
| Void Blossom | 1,400 | Spikes 4.5, blade 4.5, spore 1.125 |
| Obsidilith | 1,700 | Spikes 4, wave 2, burst 2, anvil explosion up to 7.5 |

### Cataclysm 3.33

| Boss | Maximum HP | Default reference damage (hearts) |
| --- | ---: | --- |
| Ignis | 1,100 | Sword 3.5, heavy hits up to 8, marked ultimate up to 9.5, fireball up to 4, flame pulse up to 0.75 |
| Maledictus | 1,100 | Mace 3–5 as rage rises, heavy hits up to 8, arrow 1.5, Maledictio Anima capped at about 6.795 |
| The Leviathan | 1,100 | Tail 4.5, bite 8, beam 0.5, orb 1.5 |
| Scylla | 1,100 | Melee 4.5, lightning strike 7.5, lightning pulse 0.75 |
| Ancient Remnant | 1,000 | Bite 4.5, charge 7, stomp 3 |
| The Harbinger | 950 | Charge 6, missile 2.25, laser 0.75, explosion up to 6.75, missile and explosion combined up to 8 per projectile per player |
| Ender Guardian | 850 | Punch 4, uppercut 6.5, rune 1 |
| Netherite Monstrosity | 1,200 | Smash 4.5, heavy hits up to 7.5, flame jet 0.75 |

The Leviathan's native phase bar stays within its display range during the transition at half health. Maledictio Anima keeps its previous raw damage cap, equivalent to 6 hearts through Protection IV netherite.

### Bosses' Rise

| Boss | Maximum HP | Default reference damage (hearts) |
| --- | ---: | --- |
| Infernal Dragon | 1,400 | Claw 4.5, bite 4, tail 6, fireball 3.5, blast up to 5, breath 0.75 |
| Underworld Knight | 1,100 per health pool | Melee 4, heavy 6, shockwave 3, soul blast up to 2, rift 1.25, ground wave 2.5, repel up to 0.75 |
| Yeti | 1,100 | Melee 4, smash 6, ice spike 2.5, ice cluster 4.5, ice projectile 2.5, frost 0.75 |
| Sandworm | 1,200 | Full contact 4.5, bite up to 6, slam up to 7, poison spit 2.5, sand column 2.5 |
| Kraken | 1,500 | Tentacle up to 5, cannonball 3, crate 1.5, blast up to 5, minion 1.5, trident 2.5 |

The add-on skips intro and phase cinematic waits and keeps player control during death cameras. The Dragon still unlocks its phases, the Knight resurrects with its second health pool, the Yeti breaks out of its cage and enrages, the Sandworm emerges and completes its scripted death and loot sequence, and the Kraken progresses through its tentacle and body phases. A Kraken's regular tentacles derive their health from its effective maximum, giving them 125 HP each at the default. Pirate reinforcements retain their Kraken damage profile after saving or after their original Kraken disappears. Player-owned weapons keep their normal damage.

## Configuration

The example lists all 28 health values and 103 attack or budget settings. Set `healthTargets` in HP. For plain-diamond damage values in `damageTargets`, include `"schemaVersion": 2` and `"damageReference": "hard_plain_diamond"`. Enter numbers as JSON numbers. The server reads the file at startup and reports unrecognized profile names in the log. [Full configuration](config/survival-boss-balance.json)

Unversioned and schema-1 files migrate in memory. Unchanged legacy attack defaults adopt the current balance. Customized legacy attacks keep their Protection IV netherite reference. An explicit value for a newer attack, such as `ignis.ultimate` or `maledictus.anima`, uses plain-diamond units. If a legacy heavy attack was customized and the newer attack has no explicit value, the newer attack inherits that override in its original units. To express an intentional old-unit attack override in a schema-2 config, put it in `legacyDamageTargets`.

The add-on identifies attacks using their original incoming damage. Fixed targets preserve changes relative to the native raw damage. For example, halving or doubling an incoming Gauntlet punch on Hard halves or doubles its tuned raw damage. The Knight Phantom's native baseline includes its Knightmetal weapon bonus against the victim's armor. Capped and proportional rules use the adjusted input once and enforce their configured ceilings. Combined projectile budgets apply before the player's armor.

## Building and testing

From the repository root, run `./gradlew build` on macOS or Linux, or `.\gradlew.bat build` in Windows PowerShell. The production output is `build/libs/survival-boss-balance-1.3.2.jar`. Keep the separate test-helper JAR in a disposable test server. The harness uses `-Dsurvival.bossBalance.testMode=true`. [Harness setup and commands](tests/TESTING.md)

The 1.3.2 release notes identify the tested artifact, suites and scope. [1.3.2 release notes and verification](docs/releases/1.3.2.md)

### Previous releases

- **1.3.0 and 1.3.1.** Continuous Bosses' Rise encounters completed for the Dragon, Knight and Yeti on 1.3.0, and for the Sandworm and Kraken on 1.3.1. These runs tested encounter progression and death handling with a 10,000-HP avatar. The Kraken run used three boat assists.
- **1.2.0.** The 23-boss regression recorded 7,785 passing assertions. Separate native-client observations recorded one win, 28 lethal knockouts and 17 time limits. [Controlled regression](tests/reports/1.2.0/REGRESSION-1.2.0.md) · [Damage comparison](tests/reports/1.2.0/approved-damage-comparison.md) · [Client observations](tests/reports/1.2.0/client-encounters/fight-summary.md)
- **1.1.0.** The original regression records the earlier boss profiles and pack environment. [1.1.0 regression](tests/reports/REGRESSION-2026-11-04.md)

## Removing the add-on from an existing world

Saved bosses retain their permanent health modifiers after the JAR is removed. To roll back the entire world, restore a pre-install backup. To keep newer progress, back up the current world, stop the server, remove the JAR and disable any older Twilight health script that would reapply its modifier. Verify the following procedure on a copy of the world first.

For each affected living boss, use its UUID in place of `<uuid>`. Keep the boss loaded and pause combat and healing while taking the readings.

1. Record current HP with `/data get entity <uuid> Health` and the effective maximum with `/attribute <uuid> minecraft:generic.max_health get`.
2. Remove the add-on's modifier with `/attribute <uuid> minecraft:generic.max_health modifier remove survival_boss_balance:health`. If the older Twilight script also left its modifier, remove it with `/attribute <uuid> minecraft:generic.max_health modifier remove survival_tweaks:twilight_boss_health_3x`. An absent modifier needs no action.
3. Read the new effective maximum. Multiply it by **old current HP ÷ old maximum HP**. Set the result with `/data modify entity <uuid> Health set value <result>f`. For example, a boss at one-quarter health whose restored maximum is 508 HP should receive `127.0f`. Verify current and maximum HP afterward.

Repeat in each dimension as affected bosses load. Unloaded entities keep their saved modifiers until handled. Reinstalling the add-on reapplies profiles when bosses load.
