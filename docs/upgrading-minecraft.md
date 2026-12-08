# Upgrading Minecraft: what it would take

Checked 2026-11-30. HiveCraft v2 runs Minecraft 1.21.1 on NeoForge 21.1.265; the latest release is 26.3.
Every jar in the `HiveCraft v2` instance (102 of them) was looked up on Modrinth and CurseForge for the
newest Minecraft version it has a NeoForge build for, and for its licence.

## The answer

We are waiting on other people's mods. About 20 jars have no build past 1.21.1, among them Mekanism,
Create, MineColonies and Advanced Peripherals. The best target today would be 26.1.2, not 26.3, because
KubeJS, Refined Storage and Apotheosis stop there. (Railcraft Reborn did too; it left the pack on
2026-12-08.)

Most of the big blockers are open source, so the wait is for the porting work, not for licences. Only a
few small mods are closed, and two of those matter to the pack.

## Mods with no build past 1.21.1

| Mod | Licence | Could we port it ourselves? |
| --- | --- | --- |
| Mekanism, Mekanism Generators | MIT | Legally yes, but it is a huge mod |
| Just Enough Mekanism Multiblocks, Refined Storage Mekanism Integration | MIT | Yes, but they follow Mekanism |
| Advanced Peripherals | Apache-2.0 | Yes |
| MineColonies, Structurize, BlockUI, Domum Ornamentum, MultiPiston | GPL3 | Legally yes, but very large |
| Create | its own "Create Mod License" | Not checked: its terms were not read |
| CC:C Bridge | Apache-2.0 | Yes, but it follows Create |
| Enhanced Celestials | LGPL-3.0 | Yes (its library CorgiLib is at 1.21.11) |
| Tom's Peripherals, More Overlays Updated | MIT | Yes; both are small |
| Custom Raids for MineColonies | MIT (from the jar) | Yes, but it follows MineColonies |
| Improved Mobs, TenshiLib | All rights reserved | No, wait for the author |
| CC: Battery | All rights reserved | No |
| Mob Grinding Utils | All rights reserved | No |
| TownTalk | All rights reserved | No; its last file is from August 2024 |

The closed ones that matter:

- **Improved Mobs** drives the pack's colony-based difficulty (`hive_setup.js` sets its value from the
  town hall level).
- **CC: Battery** is in the recharging turtle's recipe in our own mod.

Mob Grinding Utils and TownTalk could be dropped or replaced. Noisium stops at 1.21.6 and can be dropped
too: it is only a world-generation speed-up.

Not verified: FTB Chunks, FTB Library, FTB Teams and FTB Ultimine (all rights reserved in the jar), whose
listings were not found. FTB Backups 3 has a 26.1.2 build, so FTB is porting. All the Leaks was not found
either.

## Where the rest of the pack stands

| Newest build | Mods |
| --- | --- |
| 26.3 | About 50 jars: JEI, CC: Tweaked, Sophisticated Backpacks and Core, JourneyMap, Waystones, Balm, Crafting Tweaks, Sodium, Iris, Lithium, Curios, Jade, Architectury, Cloth Config, Chunky, Trash Cans, and most of the libraries and village or structure mods |
| 26.2 | Comforts, Corail Tombstone |
| 26.1.2 | KubeJS and Rhino, Refined Storage and its Curios, JEI and Quartz Arsenal add-ons, Apotheosis and the Apothic mods, Placebo, Patchouli, ModernFix, YUNG's API, Utilitarian, Inventory Tweaks, Director's Camera, FTB Backups 3 |

Added after the check: Modular Force Field System (2026-12-01, 5.4.44 on 1.21.1) has a NeoForge build for
26.1.2, so it does not hold the pack back. Its code is MIT and its assets are all rights reserved.

## Our own work once the mods exist

- **The mod** (`mod/`): port `hivecraft` to the new NeoForge. It hooks into CC: Tweaked, Advanced
  Peripherals, Modular Force Field System, CC: Battery, Apotheosis, Sophisticated Backpacks and MineColonies, so it cannot move before
  Advanced Peripherals and MineColonies do.
- **KubeJS scripts** (`pack/kubejs/`): port `hive_setup.js` and `hive_chunk_analysis.js` to the new
  KubeJS, and recheck every recipe removal and the Enhanced Celestials and Improved Mobs overrides.
- **Configs** (`pack/config/`): redo the shipped configs against the new mod versions, then run
  `pack/tools/depcheck.py` on the new mods folder.
- **The world**: an existing modded world would have to be carried across. Upgrading before a world
  matters to anyone avoids that.

## When to look again

Mekanism and Create have had no release since April 2026, so there is no sign of when they will move.
Look again when either of them, MineColonies or Advanced Peripherals publishes a build for 26.x: those four
decide it. The versions above are from the mod listings on the day of the check and will go out of date.
