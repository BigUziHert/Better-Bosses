# Independent Bosses' Rise native lifecycle probes

This test-only mod has no production add-on dependency, calls to add-on classes, or mixins. Run the same jar in two disposable Minecraft1.21.1/NeoForge21.1.264 instances. Both instances need the same Bosses' Rise2.1.2, GeckoLib4.9.3, AttributeFix and native configuration; the comparison instance additionally contains the production add-on. AttributeFix keeps the same health attribute range in both instances.

Build with:

```powershell
./build.ps1 -RuntimeRoot '../../run-regression'
```

Commands:

```text
risenative baseline
risenative addon
risenative baseline sandworm
risenative status
```

The baseline/addon commands verify the loaded-mod identity before proceeding. An optional short boss ID selects a single probe; otherwise all five run concurrently in separate forced arenas. Logs and per-boss summaries go to `native-baseline-results/<mode-timestamp>` beneath the runtime. `RISE_NATIVE_COMPLETE` signals completion of every selected probe. A native incomplete terminal sequence is recorded as an observation, distinct from a fixture exception or completed removal.

Boss AI, actual world time, entity ticks, native cinematic entities, effects and callbacks run normally. The fixture stages health thresholds and applies native player-source damage to avoid full fights. It never sets completion phases, cinematic flags, state timers or death timers. The witness has10000 initial HP, advances native player effects, and is repositioned to remain nearby; it is not a survival-play test.

Dragon uses its native spawner callback. Knight starts in the native dormant structure phase and activates by proximity; its native `placeMark` API constructs staged weak points, which receive real native mark damage. Read-only health-gate flags and attack-pattern state are recorded. Yeti retains the native STRUCTURE dormant flag, activates via a real ice break, proceeds through enrage/ultimate/death, remains a frozen corpse for40ticks, then receives a separate ordinary1HP hit to observe breakup and item counts. Only the trigger ice block is supplied, not an original complete cage.

Sandworm starts through native patrol/intro, then receives one ordinary lethal hit. No additional hit follows: the full dying/dead callback sequence is observed for up to1200ticks, including any native loop. Its75/50/25 selector results are separately inspected on an unjoined actor and explicitly do not claim gate-animation completion.

Kraken uses shipped ship templates and its actual spawner/POI/pirate-death gate. Native pirates receive10HP player-source hits at21tick intervals. The native spawner creates the boss; owned tentacles receive ordinary lethal damage and run their normal death/removal timers. Both cinematics, the body phase and final death are left to actual world ticks. The template fixture lacks a generated StructureStart destruction cache.

Server black-screen flags, witness effects and cinematic entity counts are observations of server behavior. They do not establish rendered client-camera behavior; the separate client A/B probe supplies that evidence. Never install this helper on the supplied server or modify its mods/config folders.
