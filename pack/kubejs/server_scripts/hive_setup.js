// priority: -1000
// HiveCraft modpack setup + game-data dump. One file to ship with the pack.
//
//   /hivesetup  (op level 2)  does everything below and reports each step in chat; it is also the
//                             only way to write the dump by hand (the old /hivedump is gone)
//
// 1. Game-data dump: every dimension, block with tags, item, fluid, Mekanism chemical, every recipe
//    in the recipe manager and MineColonies' crafter recipes -> <instance>/local/hive-game-data.json
//    for the API to import (POST /api/game-data/imports). Also runs when a world finishes loading.
// 2. Enhanced Celestials: the lunar events keep every effect, but their start/end announcements are
//    silenced (text_components.*_notification.type = NONE). Done with KubeJS generated data in the
//    "after_mods" stage, which sits above mod datapacks, so it applies automatically on every load.
//    The definitions below are copies of Enhanced Celestials 6.0.2.5's own; if a newer version
//    changes an event, re-copy its JSON here and keep the NONE types. (A full-screen advert on login
//    is a different thing: it came with Enhanced Celestials 6.0.2.6 and has no switch, so the pack
//    pins 6.0.2.5.)
// 3. (Gone 2026-12-08: Railcraft Reborn left the pack, Create's trains do its work, and its seasons
//    switch went with it.)
// 4. Game rules, applied on every world load when they are not set already: snowAccumulationHeight 0.
//    (maxEntityCramming 100 was set for Railcraft Reborn's carts until 2026-12-08; it is no longer set,
//    so a world that had it keeps 100 until `/gamerule maxEntityCramming 24` puts vanilla's back.)
// 5. Recipes: pocket computers take a diamond battery (hive:pocket_computer_normal and _advanced, in
//    place of CC: Tweaked's own two recipes; see HIVE_RECIPES.pocket_computer). Recipe scripts apply at
//    every data load (world start, /reload), so a new world has
//    them from the first load; /hivesetup checks the recipe manager and, when the recipes are not
//    in yet (the script was copied in while the world ran), runs /reload itself and writes the
//    dump once the reload is through.
// 6. Redstone peripherals: the pack does redstone through CC: Tweaked's own redstone relay and the
//    computer's sides, so the duplicates that Tom's Peripherals (Redstone Port) and CC:C Bridge
//    (RedRouter) add are taken out of play. Neither mod has a switch for it: their recipes are removed
//    (the Redstone Port is a conversion to and from the redstone relay, both directions go) and the
//    items are hidden from JEI. A block already placed keeps working; creative mode can still place it.
//    Advanced Peripherals' NBT Storage (peripheral nbtStorage: a block a computer writes any data into
//    and reads back) goes the same way, and that mod does have a switch: the pack ships
//    config/advancedperipherals/peripherals.toml with enableNBTStorage = false, so a block already
//    placed is no peripheral any more and its read() and writeJson()/writeTable() are gone with it.
// 7. CC: Tweaked may not move items or fluids: Refined Storage and Mekanism move things, computers only
//    look. CC: Tweaked's generic peripheral gives every inventory on a wired network pushItems/pullItems
//    (and pushFluid/pullFluid for tanks); the server config `disabled_generic_methods` turns those four
//    off while list/size/getItemDetail stay. CC: Tweaked reads the list when the server starts, so the
//    pack ships config/computercraft-server.toml with it set; /hivesetup reads the live value back and
//    reports it, and tries the config API when the file was not shipped (a restart still applies it).
//    Advanced Peripherals can do the same (RS bridge and inventory manager, to any peripheral named on
//    the network) and has no setting for it: the wT: HiveCraft mod (mod/ in this repo) patches that,
//    leaving transfers to a side of the block ('@top') and to the player ('@').
// 8. No late-game drops from mobs: Improved Mobs may dress a rare mob in diamond or netherite for the
//    look of it, but a dying monster never drops the items in HIVE_NO_DROP_FROM_MONSTERS (its own
//    `Drop Chance` stays for everything else). Vanilla drops of those items from monsters go too, which
//    only matters for a zombie that picked one up. Diamond gear is the exception since the salvaging
//    table runs by itself: the items in HIVE_RARE_DROP_FROM_MONSTERS keep HIVE_RARE_DROP_CHANCE of the
//    drops they would have had; netherite, the backtank and the scuba set still never drop.
// 9. Difficulty follows the colony, not the calendar. Improved Mobs' own clock is off (the pack config
//    sets GLOBAL difficulty with no increase) and this script sets the value once a minute from the
//    MineColonies colonies: nothing until a colony is founded, then a band per town hall level
//    (HIVE_DIFFICULTY.tiers) that drifts up HIVE_DIFFICULTY.drift_per_day inside the band and jumps to
//    the next band's floor when the town hall is upgraded; capped at HIVE_DIFFICULTY.cap. With several
//    colonies the highest value wins (one colony per player is MineColonies' own rule,
//    allowinfinitecolonies=false). State lives in the world (server.persistentData.hive_difficulty), so
//    the band's start day survives restarts. `/hivesetup` reports the current value and its reason.
//    The mod draws the value on the players' screens (Improved Mobs' own display is off in the pack
//    config): each pass tells it with `/hivecraft difficulty <value>`, or `none` while no colony exists,
//    when the mod shows no counter.
// 10. (gone) The world status file, the player history, the command file and the Hive Mind are not
//    part of the pack any more (the mod keeps: no transfers through the network, the Colony Bridge,
//    disk space by computer kind, the silk mining turtle, the recharging turtle, wake timers, the Backpack Manager). The API needs none of them: it reads the save folder, JourneyMap's
//    tiles and the dump under local/, and everything else comes from the computers in the world.
// 11. (Gone: the Chunky pregeneration. The mod starts it now, out to the radius the host sets on the
//    Host Game screen, and holds the players still until it is done.)
// 15. (Gone 2026-12-08 with Railcraft Reborn: its tin, lead and zinc ores, which doubled Mekanism's and
//    Create's, were switched off here.)
// 16. One item per material: where two mods make the same item (tags make recipes accept either, but the
//    items never stack, so storage shows both), one wins and the other is unobtainable and hidden. Since
//    Railcraft Reborn left (2026-12-08) one pair is left: Mekanism's obsidian dust wins over Create's
//    powdered obsidian. HIVE_UNIFY.rewrites holds Create's crushing of obsidian with Mekanism's dust in
//    place of the powder, re-added under a hive:unify/ id; the original is removed. The table is tied to
//    Create 6.0.10: after a mod update, run /hivesetup, which flags a removed id that is back or a
//    hive:unify/ id that failed to load.
// 17. No creative items: the creative-only items of Create, Mekanism and Refined Storage with
//    its add-ons (HIVE_CREATIVE_ITEMS) are hidden from JEI, and any recipe that makes one is removed (none
//    does today). A script can do no more: the items stay registered, so /give and creative mode still
//    hand them out. The mod refuses placing Mekanism's four (bin, chemical tank, energy cube, fluid tank:
//    world/RemovedBlocks, since 2.77.0), every one of Refined Storage and its add-ons (2.80.0) and Create's
//    creative motor, crate and fluid tank (2.81.0), and deletes those items wherever a player has them.
//    Since 2.82.0 the rest go too: Create's creative blaze cake and handheld worldshaper are deleted and
//    cannot be used.
// 18. No Refined Storage fluid storage: the fluid storage parts, disks and blocks (HIVE_RS_FLUID_STORAGE)
//    lose their recipes and are hidden from JEI. Same limit as 17: one already in a world keeps working
//    until the mod removes the items.
// 19. Modular Force Field System (MFFS, added 2026-12-01): its own steel (a steel compound from iron and
//    coal on a crafting table, smelted into mffs:steel_ingot) would be steel without a machine and a
//    second steel ingot, so both recipes go and both items are hidden (HIVE_RECIPES.mffs_steel); every
//    MFFS recipe asks for #c:ingots/steel, so Mekanism's steel builds all of it. Its Infinite Power Card
//    is in HIVE_CREATIVE_ITEMS. What a hit on a field costs and the computer methods are the mod's.
// 20. Osmium needs an iron pickaxe (2026-12-06): Mekanism 10.7.14 puts its osmium ore and deepslate
//    osmium ore in minecraft:needs_stone_tool; HIVE_IRON_TOOL_ORES moves them to
//    minecraft:needs_iron_tool, so a stone pickaxe breaks the ore and drops nothing. It is a tag, read
//    when the world loads: ore in chunks already generated follows it with no change to the world, and
//    osmium a team already holds stays theirs.
// 21. No QIO (2026-12-07): Mekanism's QIO storage network duplicates Refined Storage, and a public QIO
//    frequency would open a team's storage to every other team. Its ten items (HIVE_QIO: five blocks,
//    the portable dashboard and four drives) lose their recipes and are hidden from JEI
//    (HIVE_RECIPES.qio); no other recipe takes one. The mod refuses placing the blocks and using the
//    portable dashboard (world/RemovedBlocks), so one from creative or /give does nothing either.
// 22. Refined Storage through the app (2026-12-08): players are to reach the hive's storage and order its
//    crafts through the HiveCraft app, so the ways round it go (HIVE_RS_APP_ONLY): the wireless grid,
//    Quartz Arsenal's wireless crafting grid, the wireless autocrafting monitor, the wireless transmitter
//    and the autocrafting monitor in every colour, and the autocrafting upgrade (an exporter or interface
//    ordering crafts of its own). They lose their recipes, recolouring included, and are hidden; no other
//    recipe takes one. Autocrafting itself stays: the pattern grid and the autocrafter are the Crafting
//    module's parts, and the app orders crafts through an RS Bridge. The mod refuses placing the blocks and
//    opening the wireless items (world/RemovedBlocks) and refuses a player's own craft order from a grid
//    (mixin/RsGridAutocraftingMixin). The network transmitter and receiver stay. Since the mod's 2.79.0
//    every one of these items is deleted wherever a player has it (Curios slots included) and never lands
//    as a dropped item; the autocrafting upgrade fits no upgrade slot and one fitted before does nothing
//    (mixin/RsRemovedUpgradesMixin). Since 2.80.0 the same goes for every creative item and block of
//    Refined Storage and its add-ons in HIVE_CREATIVE_ITEMS (controllers, storage blocks and disks,
//    portable grid, range upgrade), and the blocks cannot be placed.
// 23. No ME Bridge (2026-12-08): Advanced Peripherals' bridge to Applied Energistics, which is not in the
//    pack. Its recipe loads only with AE2, so it has none; the pack's peripherals.toml switches the
//    peripheral off (enableMeBridge = false). It is hidden here (HIVE_HIDDEN_ITEMS), and since the mod's
//    2.83.0 it cannot be placed and the item is deleted wherever a player has it (world/RemovedBlocks).
// 24. Teleporting (decided 2026-12-10; pack/unlock_gates.xlsx): every teleport starts at a block a player
//    walked to. Every recipe of Waystones goes: a waystone is made of three Waystone Fragments and of
//    nothing else (the mod's own recipe, hivecraft:waystone_from_fragments, by hand only), and fragments
//    come from the wild stones (the mod's compat/WaystoneRules). Out, with their recipes removed and the
//    items hidden (HIVE_TELEPORTS): Waystones' other styles of stone, sharestones, portstones, warp plates
//    and their shards and dust, its scrolls and warp stone; Corail Tombstone's teleport tablets (its
//    config switches them off too); MineColonies' two teleport scrolls (the enchanter's recipes are
//    MineColonies' own data, replaced below with a removal); Mekanism's portable teleporter and the
//    Meka-Tool's teleportation unit. Since the mod's 2.85.0 all but the other styles of stone are deleted
//    wherever one turns up (world/RemovedBlocks). What a warp costs is config/waystones-common.toml.
// 25. No magic that undoes death, and no rerolled gear (decided 2026-12-11). Corail Tombstone's magic is out,
//    all of it: the voodoo poppet, both receptacles, every scroll and book with the strange scroll they are
//    written on, and the Tablet of Guard with the strange tablet (HIVE_MAGIC; its config switches each off
//    too, and most are made by Tombstone's own rituals, which no recipe event sees), and since 2026-12-13
//    the rest it brings beside its graves (dusts, smoke ball, seeker rod, gemstones, ankh, bone scepter and
//    needle, flute, fishing rod, bag of seeds, impregnated diamond, gifts). Graves, the grave key (an ender
//    pearl still enchants it), grave dust, essence of undeath and the flying carpet stay; the marbles and the
//    decorative graves, with the memorial plaque, went the same day. Apotheosis' reforging and augmenting tables and both enchantment libraries
//    go with them. Recipes removed, hidden, and since the mod's 2.86.0 deleted wherever one turns up and
//    the blocks not placed (world/RemovedBlocks). Since the mod's 2.89.0 all that stays of Tombstone is the
//    graves players leave, the grave key and the flying carpet: every other item of it is deleted.
// 26. No gems (the host, 2026-12-13: no gem functionality). Apotheosis drops no gems: its three loot modifiers
//    that add them (from monsters, from monsters killed by a real player, and into chests) are replaced with
//    ones that have no entries. The gem, gem dust, gem fused slate, the gem cutting table and every sigil
//    (each is made of that slate) lose their recipes and are hidden (HIVE_GEMS), with the recipes that cut,
//    socket, withdraw and salvage gems; since the mod's 2.89.0 they are deleted wherever one turns up and the
//    table is not placed. Sockets still show on gear that has them, and take nothing. The salvaging table
//    stays, and is what turns unwanted gear into its material (a golden helmet into 1 to 3 gold ingots): its
//    recipe took gem dust and takes flint instead, and the three upgrade smithing templates took gem fused
//    slate and take deepslate (hive:salvaging_table, hive:*_upgrade_smithing_template).
//
// Install: copy to <instance>/minecraft/kubejs/server_scripts/hive_setup.js, then run /hivesetup
// once in the world. When the file replaces an older version in a world that is already running,
// /reload first (the running command is still the old one), then /hivesetup. Anything that cannot
// be encoded in the dump is listed under "errors" rather than stopping it. Inside functions use
// `let`: KubeJS's Rhino rejects a `const` in a callback run more than once.

const HIVE_DUMP_PATH = 'local/hive-game-data.json'
const HIVE_DUMP_FORMAT = 1

const $BuiltInRegistries = Java.loadClass('net.minecraft.core.registries.BuiltInRegistries')
const $Recipe = Java.loadClass('net.minecraft.world.item.crafting.Recipe')
const $BlockItem = Java.loadClass('net.minecraft.world.item.BlockItem')
const $ItemStack = Java.loadClass('net.minecraft.world.item.ItemStack')
const $JsonOps = Java.loadClass('com.mojang.serialization.JsonOps')

function hiveTags(holder) {
  let out = []
  holder.tags().toList().forEach(t => out.push(String(t.location())))
  return out
}

function hiveDimensions(server, errors) {
  let out = []
  try {
    server.getAllLevels().forEach(level => {
      // KubeJS's level wrapper exposes `dimension` as a property holding the id itself (a ResourceLocation);
      // on a raw ServerLevel it is the ResourceKey, whose location() gives the id
      let key = typeof level.dimension === 'function' ? level.dimension() : level.dimension
      let loc = key
      if (key != null && typeof key.location === 'function') loc = key.location()
      else if (key != null && key.location != null) loc = key.location
      let name = String(loc)
      if (name.indexOf(':') < 0) errors.push({ what: 'dimension', error: `unexpected dimension value ${name} (${typeof key})` })
      else out.push(name)
    })
  } catch (e) {
    errors.push({ what: 'dimensions', error: String(e) })
  }
  return out
}

function hiveBlocks(errors) {
  let out = []
  $BuiltInRegistries.BLOCK.keySet().forEach(id => {
    try {
      let block = $BuiltInRegistries.BLOCK.get(id)
      out.push({ id: String(id), tags: hiveTags(block.builtInRegistryHolder()) })
    } catch (e) {
      errors.push({ what: 'block', id: String(id), error: String(e) })
    }
  })
  return out
}

function hiveItems(errors) {
  let out = []
  $BuiltInRegistries.ITEM.keySet().forEach(id => {
    try {
      let item = $BuiltInRegistries.ITEM.get(id)
      let entry = { id: String(id), tags: hiveTags(item.builtInRegistryHolder()) }
      try { entry.name = String(new $ItemStack(item).getHoverName().getString()) } catch (e) { entry.name = null }
      try { entry.max_stack = item.getDefaultMaxStackSize() } catch (e) { }
      if (item instanceof $BlockItem) entry.block = String($BuiltInRegistries.BLOCK.getKey(item.getBlock()))
      out.push(entry)
    } catch (e) {
      errors.push({ what: 'item', id: String(id), error: String(e) })
    }
  })
  return out
}

function hiveFluids(errors) {
  let out = []
  $BuiltInRegistries.FLUID.keySet().forEach(id => {
    try {
      let fluid = $BuiltInRegistries.FLUID.get(id)
      if (String(id) === 'minecraft:empty' || !fluid.defaultFluidState().isSource()) return  // flowing variants are not stored
      let entry = { id: String(id), tags: hiveTags(fluid.builtInRegistryHolder()) }
      try { entry.name = String(fluid.getFluidType().getDescription().getString()) } catch (e) { entry.name = null }
      out.push(entry)
    } catch (e) {
      errors.push({ what: 'fluid', id: String(id), error: String(e) })
    }
  })
  return out
}

function hiveChemicals(errors) {
  let out = []
  if (!Platform.isLoaded('mekanism')) return out
  let registry
  try {
    registry = Java.loadClass('mekanism.api.MekanismAPI').CHEMICAL_REGISTRY
  } catch (e) {
    errors.push({ what: 'chemicals', error: String(e) })
    return out
  }
  registry.keySet().forEach(id => {
    try {
      if (String(id) === 'mekanism:empty') return
      let chemical = registry.get(id)
      let entry = { id: String(id), tags: [] }
      try { entry.tags = hiveTags(chemical.getAsHolder()) } catch (e) { }
      try { entry.name = String(chemical.getTextComponent().getString()) } catch (e) { entry.name = null }
      out.push(entry)
    } catch (e) {
      errors.push({ what: 'chemical', id: String(id), error: String(e) })
    }
  })
  return out
}

function hiveRecipes(server, errors, unencodable) {
  let out = []
  let ops = server.registryAccess().createSerializationContext($JsonOps.INSTANCE)
  server.getRecipeManager().getRecipes().forEach(holder => {
    let id = String(holder.id())
    let recipe = holder.value()
    let type = null
    try { type = String($BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())) } catch (e) { }
    try {
      let json = $Recipe.CODEC.encodeStart(ops, recipe).getOrThrow()
      out.push({ id: id, type: type, data: JSON.parse(String(json.toString())) })
    } catch (e) {
      out.push({ id: id, type: type, data: null })
      // a recipe whose own codec refuses to write it back out (Refined Storage's fortune and silk touch
      // upgrades say "Cannot encode unpacked recipe") is not something the dump can fix: it is listed
      // under `unencodable` with data null, not counted as an error
      if (String(e).indexOf('Cannot encode') >= 0) unencodable.push({ id: id, type: type, error: String(e) })
      else errors.push({ what: 'recipe', id: id, type: type, error: String(e) })
    }
  })
  return out
}

function hiveStack(stack) {
  if (stack == null || stack.isEmpty()) return null
  return { id: String($BuiltInRegistries.ITEM.getKey(stack.getItem())), count: stack.getCount() }
}

function hiveColonyRecipes(errors) {
  let out = []
  if (!Platform.isLoaded('minecolonies')) return out
  let all
  try {
    all = Java.loadClass('com.minecolonies.core.colony.crafting.CustomRecipeManager').getInstance().getAllRecipes()
  } catch (e) {
    errors.push({ what: 'colony_recipes', error: String(e) })
    return out
  }
  all.forEach((crafter, byId) => {
    byId.forEach((rid, r) => {
      let id = String(rid)
      try {
        let data = { crafter: String(crafter), inputs: [], result: hiveStack(r.getPrimaryOutput()), alternate_outputs: [], secondary_outputs: [] }
        r.getInputs().forEach(s => data.inputs.push({ id: String($BuiltInRegistries.ITEM.getKey(s.getItem())), count: s.getAmount() }))
        try { r.getAltOutputs().forEach(s => { let o = hiveStack(s); if (o) data.alternate_outputs.push(o) }) } catch (e) { }
        try { r.getSecondaryOutput().forEach(s => { let o = hiveStack(s); if (o) data.secondary_outputs.push(o) }) } catch (e) { }
        try { data.min_building_level = r.getMinBuildingLevel(); data.max_building_level = r.getMaxBuildingLevel() } catch (e) { }
        try { let tool = r.getRequiredTool(); if (tool != null) data.required_tool = String(tool) } catch (e) { }
        try { let block = r.getIntermediate(); if (block != null) data.intermediate = String($BuiltInRegistries.BLOCK.getKey(block)) } catch (e) { }
        try { let ids = []; r.getRequiredResearchIds().forEach(x => ids.push(String(x))); if (ids.length) data.required_research = ids } catch (e) { }
        out.push({ id: id, type: 'minecolonies:crafter', crafter: String(crafter), data: data })
      } catch (e) {
        errors.push({ what: 'colony_recipe', id: id, error: String(e) })
      }
    })
  })
  return out
}

function hiveMods() {
  let out = {}
  try {
    Platform.getMods().forEach((id, mod) => { out[String(id)] = String(mod.getVersion()) })
  } catch (e) { }
  return out
}

function hiveDump(server) {
  let started = Date.now()
  let errors = []
  let unencodable = []
  let dump = {
    format: HIVE_DUMP_FORMAT,
    generator: 'hive_setup.js',
    minecraft: String(server.getServerVersion()),
    at: new Date().toISOString(),
    mods: hiveMods(),
    dimensions: hiveDimensions(server, errors),
    blocks: hiveBlocks(errors),
    items: hiveItems(errors),
    fluids: hiveFluids(errors),
    chemicals: hiveChemicals(errors),
    recipes: hiveRecipes(server, errors, unencodable),
    colony_recipes: hiveColonyRecipes(errors),
    unencodable: unencodable,
    errors: errors,
  }
  JsonIO.write(HIVE_DUMP_PATH, dump)
  let msg = `hive dump: ${dump.dimensions.length} dimensions, ${dump.blocks.length} blocks, ${dump.items.length} items, ${dump.fluids.length} fluids, ${dump.chemicals.length} chemicals, ` +
    `${dump.recipes.length} recipes, ${dump.colony_recipes.length} colony recipes, ${unencodable.length} unencodable, ${errors.length} errors ` +
    `in ${Date.now() - started} ms -> ${HIVE_DUMP_PATH}`
  console.info(msg)
  return msg
}

// ---- 2. Enhanced Celestials: effects on, announcements off ---------------------------------------

const HIVE_QUIET_LUNAR_EVENTS = {
  "blood_moon": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "990000",
        "sky_light_color": "990000"
      },
      "moon_size": 20.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:blood_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.1,
        "min_number_of_nights_between": 4,
        "valid_moon_phases": [
          0,
          1,
          2,
          3,
          4,
          5,
          6,
          7
        ]
      }
    },
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:any"
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": true,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {
        "monster": 2.25
      }
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.blood_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.blood_moon",
        "style": {
          "color": "red"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.blood_moon.rise",
          "style": {
            "color": "red"
          }
        }
      }
    },
    "xp_amplifier": 1.0
  },
  "blue_moon": {
    "anvil_cost_amplifier": 0.5,
    "beacon_radius_amplifier": 1.5,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "9999",
        "sky_light_color": "9999"
      },
      "moon_size": 20.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:blue_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.1,
        "min_number_of_nights_between": 4,
        "valid_moon_phases": [
          0,
          1,
          2,
          3,
          4,
          5,
          6,
          7
        ]
      }
    },
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 0.5,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [
        {
          "filter": {
            "type": "corgilib:any"
          },
          "mob_effect": {
            "ambient": true,
            "amplifier": 0,
            "duration_in_ticks": 1210,
            "effect": "minecraft:luck",
            "show_icon": false,
            "visible": false
          }
        }
      ],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.blue_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.blue_moon",
        "style": {
          "color": "aqua"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.blue_moon.rise",
          "style": {
            "color": "aqua"
          }
        }
      }
    },
    "xp_amplifier": 2.0
  },
  "default": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "ffffff",
        "sky_light_color": "3333ff"
      },
      "moon_size": 20.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png"
    },
    "dimension_chances": {},
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "name": {
        "key": "enhancedcelestials.name.moon"
      }
    },
    "xp_amplifier": 1.0
  },
  "harvest_moon": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "665828",
        "sky_light_color": "99833b"
      },
      "moon_size": 20.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:harvest_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.1,
        "min_number_of_nights_between": 4,
        "valid_moon_phases": [
          0,
          1,
          2,
          3,
          4,
          5,
          6,
          7
        ]
      }
    },
    "drops": {
      "drop_enhancer": {
        "#enhancedcelestials:harvest_moon_crops": 2.0
      }
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.harvest_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.harvest_moon",
        "style": {
          "color": "yellow"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.harvest_moon.rise",
          "style": {
            "color": "yellow"
          }
        }
      }
    },
    "xp_amplifier": 1.0
  },
  "super_blood_moon": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "ff0000",
        "sky_light_color": "ff0000"
      },
      "moon_size": 40.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:blood_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.05,
        "min_number_of_nights_between": 20,
        "valid_moon_phases": [
          0
        ]
      }
    },
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:any"
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": true,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {
        "monster": 4.5
      }
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.blood_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.super_blood_moon",
        "style": {
          "color": "red"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_blood_moon.rise",
          "style": {
            "bold": true,
            "color": "red"
          }
        }
      }
    },
    "xp_amplifier": 1.0
  },
  "super_blue_moon": {
    "anvil_cost_amplifier": 0.25,
    "beacon_radius_amplifier": 2.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "ffff",
        "sky_light_color": "ffff"
      },
      "moon_size": 40.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:blue_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.05,
        "min_number_of_nights_between": 20,
        "valid_moon_phases": [
          0
        ]
      }
    },
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 0.25,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [
        {
          "filter": {
            "type": "corgilib:any"
          },
          "mob_effect": {
            "ambient": true,
            "amplifier": 4,
            "duration_in_ticks": 1210,
            "effect": "minecraft:luck",
            "show_icon": false,
            "visible": false
          }
        }
      ],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_blue_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.super_blue_moon",
        "style": {
          "color": "aqua"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_blue_moon.rise",
          "style": {
            "color": "aqua"
          }
        }
      }
    },
    "xp_amplifier": 4.0
  },
  "super_harvest_moon": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "ffdb63",
        "sky_light_color": "ffdb63"
      },
      "moon_size": 40.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png",
      "sound_track": {
        "sound_id": "enhancedcelestials:harvest_moon"
      }
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.05,
        "min_number_of_nights_between": 20,
        "valid_moon_phases": [
          0
        ]
      }
    },
    "drops": {
      "drop_enhancer": {
        "#enhancedcelestials:harvest_moon_crops": 4.0
      }
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": false,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_harvest_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.super_harvest_moon",
        "style": {
          "color": "yellow"
        }
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_harvest_moon.rise",
          "style": {
            "bold": true,
            "color": "yellow"
          }
        }
      }
    },
    "xp_amplifier": 1.0
  },
  "super_moon": {
    "anvil_cost_amplifier": 1.0,
    "beacon_radius_amplifier": 1.0,
    "client_settings": {
      "color_settings": {
        "moon_texture_color": "ffffff",
        "sky_light_color": "6766ff"
      },
      "moon_size": 40.0,
      "moon_texture_location": "minecraft:textures/environment/moon_phases.png"
    },
    "dimension_chances": {
      "minecraft:overworld": {
        "chance": 0.05,
        "min_number_of_nights_between": 20,
        "valid_moon_phases": [
          0
        ]
      }
    },
    "drops": {
      "drop_enhancer": {}
    },
    "enchantment_table_cost_amplifier": 1.0,
    "mob_settings": {
      "blocks_sleeping": {
        "type": "corgilib:flipped",
        "condition_to_flip": {
          "type": "corgilib:any"
        }
      },
      "lunar_spawn_settings": {
        "force_surface_spawning": false,
        "mob_spawn_settings": {
          "spawn_costs": {},
          "spawners": {
            "ambient": [],
            "axolotls": [],
            "creature": [],
            "misc": [],
            "monster": [],
            "underground_water_creature": [],
            "water_ambient": [],
            "water_creature": []
          }
        },
        "slimes_spawn_everywhere": true,
        "use_biome_spawn_settings": true
      },
      "mob_effects": [],
      "spawn_category_multiplier": {}
    },
    "text_components": {
      "end_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_moon.set"
        }
      },
      "name": {
        "key": "enhancedcelestials.name.super_moon"
      },
      "start_notification": {
        "type": "NONE",
        "component": {
          "key": "enhancedcelestials.notification.super_moon.rise"
        }
      }
    },
    "xp_amplifier": 1.0
  }
}

ServerEvents.generateData('after_mods', event => {
  if (!Platform.isLoaded('enhancedcelestials')) return
  let n = 0
  for (let name in HIVE_QUIET_LUNAR_EVENTS) {
    event.json(`enhancedcelestials:enhancedcelestials/lunar/event/${name}`, HIVE_QUIET_LUNAR_EVENTS[name])
    n++
  }
  console.info(`[hive] Enhanced Celestials: ${n} lunar events with announcements off`)
})

// ---- 3b. CC: Tweaked: computers look, they do not carry --------------------------------------------

// generic methods CC: Tweaked must not offer; the group form (computercraft:inventory) would also take
// list/size/getItemDetail away, which the hive's monitoring needs
const HIVE_CC_DISABLED_GENERIC_METHODS = [
  'computercraft:inventory#pushItems', 'computercraft:inventory#pullItems',
  'computercraft:fluid_storage#pushFluid', 'computercraft:fluid_storage#pullFluid',
]

function hiveCcGenericMethodsOff() {
  if (!Platform.isLoaded('computercraft')) return 'cc: not installed, nothing to do'
  let value
  try {
    value = Java.loadClass('dan200.computercraft.shared.config.ConfigSpec').disabledGenericMethods
  } catch (e) {
    return `cc: config not reachable from KubeJS (${e}); the shipped computercraft-server.toml carries disabled_generic_methods`
  }
  let current = []
  try { value.get().forEach(x => current.push(String(x))) } catch (e) { return `cc: could not read disabled_generic_methods (${e})` }
  let missing = HIVE_CC_DISABLED_GENERIC_METHODS.filter(m => current.indexOf(m) < 0)
  if (!missing.length) return `cc: item and fluid moving disabled (${current.length} generic methods off)`
  // not in the live config: the file was not shipped or was edited. Try the config API; CC: Tweaked
  // applies the list at server start, so even a successful set wants a restart.
  if (typeof value.set === 'function') {
    try {
      value.set(current.concat(missing))
      return `cc: disabled_generic_methods set (${missing.join(', ')}); restart the world for it to apply`
    } catch (e) {
      return `cc: could not set disabled_generic_methods (${e}); add ${missing.join(', ')} to config/computercraft-server.toml`
    }
  }
  return `cc: disabled_generic_methods is missing ${missing.join(', ')}: add them to config/computercraft-server.toml and restart`
}

// ---- 3c. no late-game drops from monsters ---------------------------------------------------------

// Diamond gear is let through once in a while: it is worth salvaging now that the salvaging table runs
// by itself. A piece that would have dropped (Improved Mobs' `Drop Chance`, 0.1 in the pack config)
// stays in the drops with this chance, so about one worn diamond piece in fifty reaches the floor.
const HIVE_RARE_DROP_CHANCE = 0.05 // fixed: not a setting a host can change
const HIVE_RARE_DROP_FROM_MONSTERS = [
  'minecraft:diamond_sword', 'minecraft:diamond_axe', 'minecraft:diamond_helmet', 'minecraft:diamond_chestplate',
  'minecraft:diamond_leggings', 'minecraft:diamond_boots',
]

const HIVE_NO_DROP_FROM_MONSTERS = [
  'minecraft:netherite_sword', 'minecraft:netherite_axe', 'minecraft:netherite_helmet', 'minecraft:netherite_chestplate',
  'minecraft:netherite_leggings', 'minecraft:netherite_boots',
  'create:netherite_backtank', 'mekanism:scuba_mask', 'mekanism:scuba_tank',
]

const $Monster = Java.loadClass('net.minecraft.world.entity.monster.Monster')

EntityEvents.drops(event => {
  try {
    if (!(event.entity instanceof $Monster)) return
    let removed = []
    event.drops.removeIf(drop => {
      let id = String(drop.item.id)
      if (HIVE_RARE_DROP_FROM_MONSTERS.indexOf(id) >= 0) {
        if (Math.random() < HIVE_RARE_DROP_CHANCE) return false
      } else if (HIVE_NO_DROP_FROM_MONSTERS.indexOf(id) < 0) return false
      removed.push(id)
      return true
    })
    if (removed.length) console.info(`[hive] drops: kept ${removed.join(', ')} from ${event.entity.type}`)
  } catch (e) {
    console.error(`[hive] drops filter failed: ${e}`)
  }
})

// ---- 3d. difficulty from the colony -----------------------------------------------------------------

const HIVE_DIFFICULTY = {
  // town hall level -> [floor, ceiling] of Improved Mobs difficulty while the colony sits at that level
  tiers: { 1: [0, 15], 2: [15, 30], 3: [30, 45], 4: [45, 60], 5: [60, 80] },
  drift_per_day: 0.5,     // climb inside the band per colony day (IColony.getDay)
  cap: 80,
  every_ticks: 1200,      // once a minute
}

// The town hall of a colony, or null. MineColonies moves this around between versions, so three ways.
function hiveTownHall(colony) {
  let tries = [
    () => colony.getBuildingManager().getTownHall(),
    () => colony.getCommonBuildingManager().getTownHall(),
    () => colony.getServerBuildingManager().getTownHall(),
  ]
  for (let i = 0; i < tries.length; i++) { try { let th = tries[i](); if (th != null) return th } catch (e) { } }
  try {
    let found = null
    colony.getBuildings().forEach((pos, b) => { if (!found && String(b.getClass().getSimpleName()).indexOf('TownHall') >= 0) found = b })
    return found
  } catch (e) { return null }
}

// What the colonies say: [{id, name, owner, day, level}] (level 0 = town hall not built yet)
function hiveColonies(server) {
  let out = []
  if (!Platform.isLoaded('minecolonies')) return out
  let all
  try { all = Java.loadClass('com.minecolonies.api.colony.IColonyManager').getInstance().getAllColonies() } catch (e) { return out }
  all.forEach(colony => {
    let c = { id: -1, name: '?', owner: '?', day: 0, level: 0 }
    try { c.id = colony.getID() } catch (e) { }
    try { c.name = String(colony.getName()) } catch (e) { }
    try { c.owner = String(colony.getPermissions().getOwnerName()) } catch (e) { }
    try { c.day = colony.getDay() } catch (e) { }
    try { let th = hiveTownHall(colony); if (th != null) c.level = th.getBuildingLevel() } catch (e) { }
    out.push(c)
  })
  return out
}

// The difficulty a colony earns, with the band start remembered per colony in the world's data.
// Returns { value, why }.
function hiveColonyDifficulty(state, c) {
  let level = Math.max(1, Math.min(5, c.level || 1))
  let band = HIVE_DIFFICULTY.tiers[level]
  let key = `colony_${c.id}`
  let rec = state[key] || { level: 0, since_day: c.day }
  if (rec.level !== level) { rec = { level: level, since_day: c.day }; state[key] = rec }
  let daysIn = Math.max(0, c.day - rec.since_day)
  let value = Math.min(band[1], band[0] + HIVE_DIFFICULTY.drift_per_day * daysIn)
  value = Math.min(HIVE_DIFFICULTY.cap, value)
  return { value: value, why: `${c.name} (${c.owner}): town hall ${level}, day ${c.day}, ${daysIn} in band [${band[0]}, ${band[1]}]` }
}

// Improved Mobs' difficulty (GLOBAL): read and set through its API, else its command. { ok, current, note }
// Improved Mobs 1.16.0 keeps it by server, not by level: DifficultyData.get(MinecraftServer) and
// setDifficulty(double, MinecraftServer), which saves it and tells the players. Until 2026-12-02 this asked
// with the overworld, which no version in the pack takes, so nothing was ever set and the log said so
// once a minute.
function hiveImprovedMobsSet(server, value) {
  if (!Platform.isLoaded('improvedmobs')) return { ok: false, current: null, note: 'improved mobs not installed' }
  try {
    let data = Java.loadClass('io.github.flemmli97.improvedmobs.common.difficulty.DifficultyData').get(server)
    let current = data.getDifficulty()
    if (Math.abs(current - value) < 0.005) return { ok: true, current: current, note: 'unchanged' }
    data.setDifficulty(value, server)
    return { ok: true, current: data.getDifficulty(), note: `api: ${current.toFixed(2)} -> ${value.toFixed(2)}` }
  } catch (e) {
    let r = 0
    try { r = server.runCommandSilent(`improvedmobs difficulty set ${value.toFixed(2)}`) } catch (e2) { return { ok: false, current: null, note: `api failed (${e}), command failed (${e2})` } }
    return { ok: r > 0, current: value, note: `command (api said ${e})` }
  }
}

function hiveDifficultyState(server) {
  let data = server.persistentData
  if (!data.contains('hive_difficulty')) data.put('hive_difficulty', {})
  return data.get('hive_difficulty')
}

// One pass: compute, apply, report. Returns the report line.
function hiveDifficultyTick(server) {
  if (!Platform.isLoaded('improvedmobs')) return 'difficulty: improved mobs not installed'
  let colonies = hiveColonies(server)
  let stateTag = hiveDifficultyState(server)
  // the NBT tag is read into a plain object, written back below
  let state = {}
  try { stateTag.getAllKeys().forEach(k => { let t = stateTag.getCompound(k); state[k] = { level: t.getInt('level'), since_day: t.getInt('since_day') } }) } catch (e) { }
  let best = { value: 0, why: 'no colony founded yet' }
  colonies.forEach(c => { let d = hiveColonyDifficulty(state, c); if (d.value >= best.value) best = d })
  for (let k in state) { stateTag.put(k, { level: state[k].level, since_day: state[k].since_day }) }
  let set = hiveImprovedMobsSet(server, best.value)
  // the counter on the players' screens is the mod's: it shows from the first colony on, and not before
  try { server.runCommandSilent(colonies.length > 0 ? `hivecraft difficulty ${best.value.toFixed(1)}` : 'hivecraft difficulty none') } catch (e) { }
  return `difficulty: ${best.value.toFixed(1)} (${best.why}); ${set.ok ? set.note : 'NOT applied: ' + set.note}`
}

// A failure is logged when it first happens and when it changes, not once a minute for as long as it lasts;
// the first pass that works again says so.
let hiveDifficultyProblem = ''

ServerEvents.tick(event => {
  if (event.server.tickCount % HIVE_DIFFICULTY.every_ticks !== 0) return
  let line
  let problem = ''
  try {
    line = hiveDifficultyTick(event.server)
    if (line.indexOf('NOT applied') >= 0) problem = line.substring(line.indexOf('NOT applied'))
  } catch (e) {
    line = `difficulty tick failed: ${e}`
    problem = line
  }
  if (problem) {
    if (problem !== hiveDifficultyProblem) console.error(`[hive] ${line} (not logged again while it stays so)`)
  } else if (hiveDifficultyProblem || line.indexOf('unchanged') < 0) {
    console.info(`[hive] ${line}`)
  }
  hiveDifficultyProblem = problem
})

// ---- 4. game rules ------------------------------------------------------------------------------

const $GameRules = Java.loadClass('net.minecraft.world.level.GameRules')

// name -> [the GameRules key, the value the pack wants]
const HIVE_GAME_RULES = {
  snowAccumulationHeight: [$GameRules.RULE_SNOW_ACCUMULATION_HEIGHT, 0],
}

function hiveGameRule(server, name) {
  let [key, want] = HIVE_GAME_RULES[name]
  let current = -1
  try { current = server.getGameRules().getInt(key) } catch (e) { }
  if (current === want) return `${name} already ${want}`
  server.runCommandSilent(`gamerule ${name} ${want}`)
  return `${name} ${want} (was ${current})`
}

function hiveGameRules(server) {
  let lines = []
  for (let name in HIVE_GAME_RULES) {
    try { lines.push(hiveGameRule(server, name)) } catch (e) { lines.push(`game rule ${name} failed: ${e}`) }
  }
  return lines
}

// ---- 5. recipes ---------------------------------------------------------------------------------
// The pack's own recipes, keyed under hive:. Each entry: the recipes it adds (id -> what /hivesetup
// expects in the recipe manager), the mod recipes it keeps on purpose (`keeps`: reported, and a
// missing one is flagged) and the ones it removes. HIVE_RECIPES is both the script
// (ServerEvents.recipes below) and the check (/hivesetup, the loaded event).

// Losers -> winners for the unified materials (header point 16). `rewrites` are the mod recipes that made
// a loser, as the recipe manager serialised them for the pack's dump (Create 6.0.10), with every loser id
// swapped for the winner; `from` is the recipe they replace, `id` the one they are added under.
const HIVE_UNIFY = {
  losers: {
    'create:powdered_obsidian': 'mekanism:dust_obsidian',
  },
  rewrites: [
  { from: "create:crushing/obsidian", id: "hive:unify/create/crushing/obsidian", json: {"ingredients":[{"item":"minecraft:obsidian"}],"results":[{"id":"mekanism:dust_obsidian"},{"id":"minecraft:obsidian","chance":0.75}],"processing_time":500,"type":"create:crushing"} },
  ],
}

// Header point 17: every creative-only item in the pack. None has a recipe in the pack's dump; any a mod
// update adds is removed by output, and all are hidden from the recipe viewer.
const HIVE_CREATIVE_ITEMS = [
  'create:creative_motor', 'create:creative_crate', 'create:creative_fluid_tank', 'create:creative_blaze_cake', 'create:handheld_worldshaper',
  'mekanism:creative_energy_cube', 'mekanism:creative_bin', 'mekanism:creative_fluid_tank', 'mekanism:creative_chemical_tank',
  'refinedstorage:creative_controller', 'refinedstorage:creative_range_upgrade', 'refinedstorage:creative_storage_disk',
  'refinedstorage:creative_storage_block', 'refinedstorage:creative_fluid_storage_disk', 'refinedstorage:creative_fluid_storage_block',
  'refinedstorage:creative_wireless_grid', 'refinedstorage:creative_portable_grid', 'refinedstorage:creative_wireless_autocrafting_monitor',
  'refinedstorage_mekanism_integration:creative_chemical_storage_disk', 'refinedstorage_mekanism_integration:creative_chemical_storage_block',
  'refinedstorage_quartz_arsenal:creative_wireless_crafting_grid',
  'mffs:infinite_power_card',
].concat(['white', 'orange', 'magenta', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
  .map(c => `refinedstorage:${c}_creative_controller`))

// Header point 18: Refined Storage's fluid storage, every size: the part, the disk and the block. (The
// creative disk and block are in HIVE_CREATIVE_ITEMS.)
const HIVE_RS_FLUID_STORAGE = [].concat.apply([], ['64b', '256b', '1024b', '4096b'].map(size => [
  `refinedstorage:${size}_fluid_storage_part`, `refinedstorage:${size}_fluid_storage_disk`, `refinedstorage:${size}_fluid_storage_block`,
]))

// Header point 21: every QIO item of Mekanism 10.7: the blocks, then the portable dashboard and the drives.
const HIVE_QIO = ['qio_drive_array', 'qio_dashboard', 'qio_importer', 'qio_exporter', 'qio_redstone_adapter',
  'portable_qio_dashboard', 'qio_drive_base', 'qio_drive_hyper_dense', 'qio_drive_time_dilating', 'qio_drive_supermassive',
].map(path => `mekanism:${path}`)

// Header point 22: Refined Storage's ways round the app. RS's colours, the light blue one being the plain id.
const HIVE_RS_COLOURS = ['white', 'orange', 'magenta', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue',
  'brown', 'green', 'red', 'black']
const HIVE_RS_APP_ONLY = ['refinedstorage:wireless_grid', 'refinedstorage:wireless_autocrafting_monitor', 'refinedstorage:autocrafting_upgrade',
  'refinedstorage:wireless_transmitter', 'refinedstorage:autocrafting_monitor', 'refinedstorage_quartz_arsenal:wireless_crafting_grid',
].concat(HIVE_RS_COLOURS.map(c => `refinedstorage:${c}_wireless_transmitter`), HIVE_RS_COLOURS.map(c => `refinedstorage:${c}_autocrafting_monitor`))

// Header point 24: what teleports and is out of the game. Waystones' colours for sharestones and portstones.
const HIVE_WAYSTONE_COLOURS = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple',
  'blue', 'brown', 'green', 'red', 'black']
const HIVE_TELEPORTS = ['waystones:sandy_waystone', 'waystones:blackstone_waystone', 'waystones:deepslate_waystone', 'waystones:end_stone_waystone',
  'waystones:sharestone', 'waystones:portstone', 'waystones:warp_plate', 'waystones:attuned_shard', 'waystones:crumbling_attuned_shard',
  'waystones:dormant_shard', 'waystones:deepslate_shard', 'waystones:warp_dust', 'waystones:warp_scroll', 'waystones:return_scroll',
  'waystones:bound_scroll', 'waystones:blank_scroll', 'waystones:warp_stone',
  'tombstone:tablet_of_recall', 'tombstone:tablet_of_home', 'tombstone:tablet_of_assistance', 'tombstone:tablet_of_cupidity', 'tombstone:lost_tablet',
  'minecolonies:scroll_tp', 'minecolonies:scroll_area_tp',
  'mekanism:portable_teleporter', 'mekanism:module_teleportation_unit',
].concat(HIVE_WAYSTONE_COLOURS.map(c => `waystones:${c}_sharestone`), HIVE_WAYSTONE_COLOURS.map(c => `waystones:${c}_portstone`))

// Header point 25: Tombstone's magic, and Apotheosis' tables and libraries.
const HIVE_MAGIC = ['voodoo_poppet', 'receptacle_of_soul', 'receptacle_of_familiar', 'tablet_of_guard', 'strange_tablet', 'strange_scroll',
  'magic_scroll', 'readable_scroll', 'scroll_of_aquatic_life', 'scroll_of_feather_fall', 'scroll_of_frost_resistance', 'scroll_of_knowledge',
  'scroll_of_lightning_resistance', 'scroll_of_mercy', 'scroll_of_preservation', 'scroll_of_projectile_reflection', 'scroll_of_purification',
  'scroll_of_reach', 'scroll_of_true_sight', 'scroll_of_unstable_intangibility', 'book_of_disenchantment', 'book_of_magic_impregnation',
  'book_of_oblivion', 'book_of_recycling', 'book_of_repairing', 'book_of_scribe', 'book_of_soulbound',
  // the rest beside its graves (the host, 2026-12-13)
  'dust_of_frost', 'dust_of_vanishing', 'smoke_ball', 'seeker_rod', 'gemstone_of_familiar',
  'gemstone_of_guardian', 'gemstone_of_merchant', 'gemstone_of_prayer', 'ankh_of_prayer', 'bone_scepter',
  'bone_needle', 'ritual_flute', 'fishing_rod_of_misadventure', 'bag_of_seeds', 'impregnated_diamond',
  'lollipop', 'christmas_hat', 'christmas_gift', 'gift', 'villager_gift',
].concat(['blue', 'carmin', 'dark', 'green', 'white'].reduce((all, colour) => all.concat(
  [`${colour}_marble`, `${colour}_marble_slab`, `${colour}_marble_stairs`, `${colour}_marble_wall`]), []),
  // its decorations (the host, 2026-12-13)
  ['decorative_grave_cross', 'decorative_grave_normal', 'decorative_grave_original', 'decorative_grave_simple', 'decorative_subaraki_grave',
    'decorative_tombstone', 'grave_plate'],
  // and the last of it: only the graves players leave, the grave key and the flying carpet stay
  ['grave_dust', 'essence_of_undeath', 'thornveil', 'abandoned_grave'],
).map(path => `tombstone:${path}`).concat(['apotheosis:reforging_table', 'apotheosis:simple_reforging_table', 'apotheosis:augmenting_table',
  'apothic_enchanting:library', 'apothic_enchanting:ender_library'])

// Header point 26: Apotheosis' gems, and what is made of them or for them.
const HIVE_GEMS = ['gem', 'gem_dust', 'gem_fused_slate', 'gem_cutting_table', 'sigil_of_socketing', 'sigil_of_withdrawal', 'sigil_of_enhancement',
  'sigil_of_rebirth', 'sigil_of_unnaming', 'sigil_of_malice'].map(path => `apotheosis:${path}`)
// The recipes of Apotheosis that make, cut, socket, withdraw or salvage a gem, and the four whose gem dust or
// slate the pack swaps for something else.
const HIVE_GEM_RECIPES = ['gem_cutting_table', 'gem_fused_slate', 'gem_cutting/chipped', 'gem_cutting/cracked', 'gem_cutting/flawed', 'gem_cutting/flawless',
  'gem_cutting/normal', 'salvaging/gem/chipped', 'salvaging/gem/cracked', 'salvaging/gem/flawed', 'salvaging/gem/flawless', 'salvaging/gem/normal',
  'salvaging/gem/perfect', 'socketing', 'widthdrawal', 'sigil_add_sockets', 'sigil_of_socketing', 'sigil_of_withdrawal', 'sigil_of_enhancement',
  'sigil_of_rebirth', 'sigil_of_unnaming', 'malice', 'unnaming',
  'salvaging_table', 'iron_upgrade_smithing_template', 'gold_upgrade_smithing_template', 'diamond_upgrade_smithing_template'].map(path => `apotheosis:${path}`)

// Apotheosis adds gems to drops and chests with three loot modifiers of its own, which no recipe or loot event
// sees: each is replaced with one that adds nothing.
ServerEvents.generateData('after_mods', event => {
  if (!Platform.isLoaded('apotheosis')) return
  ;['gem_entity_drops', 'gem_entity_drops_from_real_players', 'gem_loot_injection'].forEach(name => {
    event.json(`apotheosis:loot_modifiers/${name}`, { type: 'apotheosis:gems', conditions: [], entries: [] })
  })
  console.info('[hive] Apotheosis: no gems drop')
})

// MineColonies' enchanter makes the two teleport scrolls from its own data, which no recipe event sees:
// each file is replaced with one that only removes.
ServerEvents.generateData('after_mods', event => {
  if (!Platform.isLoaded('minecolonies')) return
  ;['scroll_tp', 'scroll_area_tp'].forEach(name => {
    event.json(`minecolonies:crafterrecipes/enchanter/${name}`, { type: 'remove', 'recipe-id-to-remove': `minecolonies:enchanter/${name}` })
  })
  console.info('[hive] MineColonies: the enchanter makes no teleport scrolls')
})

const HIVE_RECIPES = {
  // No gems (header point 26). The salvaging table and the upgrade templates are made without them.
  gems: {
    when: 'apotheosis',
    adds: {
      'hive:salvaging_table': '3 copper ingots + iron pickaxe + smithing table + iron axe + 2 flint + lava bucket -> salvaging table',
      'hive:iron_upgrade_smithing_template': 'common material + 4 stone + 2 deepslate -> 2 iron upgrade templates',
      'hive:gold_upgrade_smithing_template': 'uncommon material + 4 stone + 2 deepslate -> 2 gold upgrade templates',
      'hive:diamond_upgrade_smithing_template': 'rare material + 4 stone + 2 deepslate -> 2 diamond upgrade templates',
    },
    keeps: { 'apotheosis:salvaging/other/gold_armor': 'golden armour salvages into 1 to 3 gold ingots' },
    removes: HIVE_GEM_RECIPES,
    apply: event => {
      HIVE_GEM_RECIPES.forEach(id => event.remove({ id: id }))
      HIVE_GEMS.forEach(id => event.remove({ output: id }))
      event.shaped('apotheosis:salvaging_table', ['III', 'RSO', 'GLG'], { I: '#c:ingots/copper', R: 'minecraft:iron_pickaxe', S: 'minecraft:smithing_table',
        O: 'minecraft:iron_axe', G: 'minecraft:flint', L: 'minecraft:lava_bucket' }).id('hive:salvaging_table')
      ;[['iron', 'common'], ['gold', 'uncommon'], ['diamond', 'rare']].forEach(pair => {
        event.shaped(`2x apotheosis:${pair[0]}_upgrade_smithing_template`, [' M ', 'SGS', 'SGS'],
          { M: `apotheosis:${pair[1]}_material`, S: 'minecraft:stone', G: 'minecraft:deepslate' }).id(`hive:${pair[0]}_upgrade_smithing_template`)
      })
    },
  },
  // Tombstone's magic and Apotheosis' tables and libraries (header point 25), by output. The ids named are
  // the ones the mods ship as recipes, for the check. No `when`: three mods.
  magic: {
    adds: {},
    keeps: {},
    removes: ['tombstone:tablet_of_guard', 'tombstone:strange_tablet', 'apotheosis:reforging_table', 'apotheosis:simple_reforging_table',
      'apotheosis:augmenting_table', 'apothic_enchanting:library', 'apothic_enchanting:ender_library'],
    apply: event => {
      HIVE_MAGIC.forEach(id => { if (Platform.isLoaded(id.split(':')[0])) event.remove({ output: id }) })
    },
  },
  // Teleporting (header point 24). Every Waystones recipe goes by its mod; the rest by output. The ids
  // named are the ones the mods ship, for the check. No `when`: four mods, each checked on its own.
  teleports: {
    adds: {},
    keeps: {},
    removes: ['waystones:waystone', 'waystones:mossy_waystone', 'waystones:mossy_waystone_from_moss_blocks', 'waystones:mossy_waystone_from_vines',
      'waystones:sandy_waystone', 'waystones:warp_plate', 'waystones:warp_stone', 'waystones:warp_scroll', 'waystones:return_scroll',
      'waystones:blank_scroll', 'waystones:warp_dust', 'waystones:sharestone', 'waystones:portstone',
      'tombstone:tablet_of_recall', 'tombstone:tablet_of_home', 'tombstone:tablet_of_assistance', 'tombstone:tablet_of_cupidity',
      'mekanism:portable_teleporter', 'mekanism:module_teleportation_unit'],
    apply: event => {
      if (Platform.isLoaded('waystones')) event.remove({ mod: 'waystones' })
      HIVE_TELEPORTS.forEach(id => { if (Platform.isLoaded(id.split(':')[0])) event.remove({ output: id }) })
    },
  },
  // creative items: no pack recipe makes one today, so `removes` names none; removing by output keeps it
  // that way after a mod update. No `when`: the list spans several mods, each checked on its own.
  creative: {
    adds: {},
    keeps: {},
    removes: [],
    apply: event => {
      HIVE_CREATIVE_ITEMS.forEach(id => { if (Platform.isLoaded(id.split(':')[0])) event.remove({ output: id }) })
    },
  },
  // Refined Storage fluid storage: every recipe that makes a fluid storage part, disk or block goes (the
  // ids are Refined Storage 2.0.9's). The 64B part's recipe goes with the rest, so nothing is left to
  // upgrade from. Refined Storage still moves fluids and reaches tanks through an External Storage.
  rs_fluid_storage: {
    when: 'refinedstorage',
    adds: {},
    keeps: {},
    removes: ['64b_fluid_storage_part', '64b_fluid_storage_disk', '64b_fluid_storage_disk_from_storage_housing', '64b_fluid_storage_block'].concat(
      [].concat.apply([], ['256b', '1024b', '4096b'].map(size => [
        `${size}_fluid_storage_part`, `${size}_fluid_storage_disk`, `${size}_fluid_storage_disk_from_storage_housing`, `${size}_fluid_storage_disk_upgrade`,
        `${size}_fluid_storage_block`, `${size}_fluid_storage_block_upgrade`,
      ]))).map(path => `refinedstorage:${path}`),
    apply: event => {
      HIVE_RS_FLUID_STORAGE.forEach(id => event.remove({ output: id }))
    },
  },
  // MFFS steel (header point 19): the steel compound and the ingot smelted from it go; MFFS's machines
  // are built from Mekanism's steel through #c:ingots/steel. The ids are MFFS 5.4.44's.
  mffs_steel: {
    when: 'mffs',
    adds: {},
    keeps: { 'mffs:projector': 'the projector, from #c:ingots/steel (MFFS)' },
    removes: ['mffs:steel_compound', 'mffs:steel_ingot'],
    apply: event => {
      event.remove({ output: 'mffs:steel_compound' })
      event.remove({ output: 'mffs:steel_ingot' })
    },
  },
  // pocket computers: each player has one (the mod's world/PocketLimit) and it needs no power, so the
  // recipe carries the cost: CC: Tweaked's own (7 stone, or 7 gold ingots for an advanced one, round a
  // golden apple over a glass pane) with a diamond battery (CC: Battery, any charge) in place of the top
  // middle. CC: Tweaked's two recipes go; its upgrade of a pocket computer to an advanced one stays, since
  // the pocket computer it takes has cost its battery already.
  pocket_computer: {
    when: 'cc_battery',
    adds: {
      'hive:pocket_computer_normal': '6 stone + diamond battery + golden apple + glass pane -> pocket computer',
      'hive:pocket_computer_advanced': '6 gold ingots + diamond battery + golden apple + glass pane -> advanced pocket computer',
    },
    keeps: { 'computercraft:pocket_computer_advanced_upgrade': 'pocket computer + 7 gold ingots -> advanced pocket computer (CC: Tweaked)' },
    removes: ['computercraft:pocket_computer_normal', 'computercraft:pocket_computer_advanced'],
    apply: event => {
      event.remove({ id: 'computercraft:pocket_computer_normal' })
      event.remove({ id: 'computercraft:pocket_computer_advanced' })
      let rest = { B: 'cc_battery:battery_diamond', A: 'minecraft:golden_apple', G: '#c:glass_panes' }
      event.shaped('computercraft:pocket_computer_normal', ['#B#', '#A#', '#G#'], Object.assign({ '#': 'minecraft:stone' }, rest)).id('hive:pocket_computer_normal')
      event.shaped('computercraft:pocket_computer_advanced', ['#B#', '#A#', '#G#'], Object.assign({ '#': '#c:ingots/gold' }, rest)).id('hive:pocket_computer_advanced')
    },
  },
  // One item per material (header point 16): HIVE_UNIFY below holds the losers and the rewritten recipes.
  unify: {
    when: 'mekanism',
    adds: HIVE_UNIFY.rewrites.reduce((acc, r) => { acc[r.id] = `${r.from} with the winner`; return acc }, {}),
    keeps: {},
    removes: HIVE_UNIFY.rewrites.map(r => r.from),
    apply: event => {
      HIVE_UNIFY.rewrites.forEach(r => {
        event.remove({ id: r.from })
        event.custom(r.json).id(r.id)
      })
    },
  },
  // Tom's Peripherals' Redstone Port (peripheral tm_rsPort) duplicates CC: Tweaked's redstone relay.
  // Its recipe is a conversion from the relay and there is one back; both go. `when` names the mod
  // the entry needs: without it the entry is skipped and reported as such.
  redstone_port: {
    when: 'toms_peripherals',
    adds: {},
    keeps: {},
    removes: ['toms_peripherals:redstone_port', 'toms_peripherals:redstone_relay'],
    apply: event => {
      event.remove({ output: 'toms_peripherals:redstone_port' })
      event.remove({ id: 'toms_peripherals:redstone_relay' })
    },
  },
  // CC:C Bridge's RedRouter (peripheral redrouter) is a stand-alone remote redstone block; same reason.
  redrouter: {
    when: 'cccbridge',
    adds: {},
    keeps: {},
    removes: ['cccbridge:redrouter_block'],
    apply: event => {
      event.remove({ output: 'cccbridge:redrouter_block' })
    },
  },
  // Advanced Peripherals' NBT Storage: out of the pack (header point 6). The recipe goes here; the
  // peripheral and its methods are switched off in the pack's peripherals.toml.
  nbt_storage: {
    when: 'advancedperipherals',
    adds: {},
    keeps: {},
    removes: ['advancedperipherals:nbt_storage'],
    apply: event => {
      event.remove({ output: 'advancedperipherals:nbt_storage' })
    },
  },
  // Mekanism's QIO (header point 21): each item's one recipe has the item's own id. Removing by output
  // also catches a recipe a later Mekanism adds.
  qio: {
    when: 'mekanism',
    adds: {},
    keeps: {},
    removes: HIVE_QIO,
    apply: event => {
      HIVE_QIO.forEach(id => event.remove({ output: id }))
    },
  },
  // Refined Storage through the app (header point 22). The ids are Refined Storage 2.0.9's and Quartz Arsenal
  // 1.0.8's: each item's own recipe, and the recolouring of the transmitter and monitor into each colour
  // (light blue makes the plain one). Removing by output catches any the ids miss. No `when`: two mods.
  rs_app_only: {
    adds: {},
    keeps: {},
    removes: ['refinedstorage:wireless_grid', 'refinedstorage:wireless_autocrafting_monitor', 'refinedstorage:autocrafting_upgrade',
      'refinedstorage:wireless_transmitter', 'refinedstorage:autocrafting_monitor', 'refinedstorage_quartz_arsenal:wireless_crafting_grid',
    ].concat([].concat.apply([], HIVE_RS_COLOURS.concat(['light_blue']).map(c => [
      `refinedstorage:coloring/${c}_wireless_transmitter`, `refinedstorage:coloring/${c}_autocrafting_monitor`,
    ]))),
    apply: event => {
      HIVE_RS_APP_ONLY.forEach(id => { if (Platform.isLoaded(id.split(':')[0])) event.remove({ output: id }) })
    },
  },
}

// Items the pack hides from the recipe viewer (JEI, REI or EMI); the mod is read from the id.
// Sophisticated Core's bucket of experience is hidden too: the pack's liquid experience is Mob Grinding Utils'.
const HIVE_HIDDEN_ITEMS = ['toms_peripherals:redstone_port', 'cccbridge:redrouter_block', 'advancedperipherals:nbt_storage', 'advancedperipherals:me_bridge', 'sophisticatedcore:xp_bucket',
  'computercraft:computer_command', // out of play: the mod refuses placing one (world/RemovedBlocks)
  'mffs:steel_compound', 'mffs:steel_ingot'].concat(
  Object.keys(HIVE_UNIFY.losers),
  HIVE_CREATIVE_ITEMS,
  HIVE_RS_FLUID_STORAGE,
  HIVE_QIO,
  HIVE_RS_APP_ONLY,
  HIVE_TELEPORTS,
  HIVE_MAGIC,
  HIVE_GEMS)

// ---- 5b. ore mining levels ---------------------------------------------------------------------

// Header point 20: the ores that need an iron pickaxe though their mod asks for stone.
const HIVE_IRON_TOOL_ORES = ['mekanism:osmium_ore', 'mekanism:deepslate_osmium_ore']

ServerEvents.tags('block', event => {
  let ores = HIVE_IRON_TOOL_ORES.filter(id => Platform.isLoaded(id.split(':')[0]))
  if (!ores.length) return
  try {
    event.remove('minecraft:needs_stone_tool', ores)
    event.add('minecraft:needs_iron_tool', ores)
    console.info(`[hive] tools: ${ores.length} ores need an iron pickaxe (${ores.join(', ')})`)
  } catch (e) {
    console.error(`[hive] tools: iron pickaxe tag failed: ${e}`)
  }
})

function hiveRecipeEntryActive(r) {
  return !r.when || Platform.isLoaded(r.when)
}

ServerEvents.recipes(event => {
  for (let name in HIVE_RECIPES) {
    if (!hiveRecipeEntryActive(HIVE_RECIPES[name])) { console.info(`[hive] recipes: ${name} skipped (${HIVE_RECIPES[name].when} not installed)`); continue }
    try {
      HIVE_RECIPES[name].apply(event)
      console.info(`[hive] recipes: ${name} applied`)
    } catch (e) {
      console.error(`[hive] recipes: ${name} failed: ${e}`)
    }
  }
})

// KubeJS 2101 (1.21+) hides items from JEI/REI/EMI through RecipeViewerEvents; the old JEIEvents are
// gone. The event exists on both sides, so one server script covers it. Guarded so an older KubeJS
// without the event still loads the rest of this file.
if (typeof RecipeViewerEvents !== 'undefined') {
  RecipeViewerEvents.removeEntries('item', event => {
    let n = 0
    HIVE_HIDDEN_ITEMS.forEach(id => {
      if (!Platform.isLoaded(id.split(':')[0])) return
      try { event.remove(id); n++ } catch (e) { console.error(`[hive] hide ${id} failed: ${e}`) }
    })
    console.info(`[hive] recipe viewer: ${n} items hidden`)
  })
} else {
  console.warn('[hive] RecipeViewerEvents not available: the items the pack takes out are not hidden from JEI')
}

const $ResourceLocation = Java.loadClass('net.minecraft.resources.ResourceLocation')

function hiveHasRecipe(server, id) {
  return server.getRecipeManager().byKey($ResourceLocation.parse(id)).isPresent()
}

// What the recipe manager holds right now: { ok, lines }. Not ok when a recipe the script adds is
// missing or one it removes is still there, which is the state of a world the script was copied
// into while it ran (its recipes event has not run yet).
function hiveRecipeCheck(server) {
  let lines = [], ok = true
  for (let name in HIVE_RECIPES) {
    let r = HIVE_RECIPES[name]
    if (!hiveRecipeEntryActive(r)) { lines.push(`recipes ${name}: skipped, ${r.when} not installed`); continue }
    for (let id in r.adds) {
      if (hiveHasRecipe(server, id)) lines.push(`recipe ${id}: ${r.adds[id]}`)
      else { ok = false; lines.push(`recipe ${id} missing`) }
    }
    for (let id in (r.keeps || {})) {
      if (hiveHasRecipe(server, id)) lines.push(`recipe ${id}: ${r.keeps[id]}`)
      else { ok = false; lines.push(`recipe ${id} missing (a mod recipe the pack keeps; is the mod installed?)`) }
    }
    r.removes.forEach(id => {
      if (hiveHasRecipe(server, id)) { ok = false; lines.push(`recipe ${id} still present`) }
      else lines.push(`recipe ${id} removed`)
    })
  }
  return { ok: ok, lines: lines }
}

// ---- wiring -------------------------------------------------------------------------------------

// Everything but the dump; returns the report lines. `recipes` is hiveRecipeCheck's result.
function hiveApply(server, recipes) {
  let lines = []
  hiveGameRules(server).forEach(line => lines.push(line))
  try { lines.push(hiveCcGenericMethodsOff()) } catch (e) { lines.push(`cc failed: ${e}`) }
  try { lines.push(hiveDifficultyTick(server)) } catch (e) { lines.push(`difficulty failed: ${e}`) }
  lines.push(`drops: ${HIVE_NO_DROP_FROM_MONSTERS.length} late-game items never drop from monsters, ${HIVE_RARE_DROP_FROM_MONSTERS.length} diamond items rarely (${HIVE_RARE_DROP_CHANCE * 100}% of the drops they would have been)`)
  lines.push(Platform.isLoaded('enhancedcelestials') ? `enhanced celestials: ${Object.keys(HIVE_QUIET_LUNAR_EVENTS).length} lunar events, announcements off (applied at data load)` : 'enhanced celestials: not installed')
  recipes.lines.forEach(line => lines.push(line))
  return lines
}

ServerEvents.loaded(event => {
  let recipes = { ok: true, lines: [] }
  try { recipes = hiveRecipeCheck(event.server) } catch (e) { recipes = { ok: false, lines: [`recipe check failed: ${e}`] } }
  hiveApply(event.server, recipes).forEach(line => {
    if (line.indexOf('failed') >= 0 || line.indexOf('could not') >= 0 || line.indexOf('missing') >= 0 || line.indexOf('still present') >= 0 || line.indexOf('restart') >= 0) console.error(`[hive] ${line}`)
    else console.info(`[hive] ${line}`)
  })
  try { hiveDump(event.server) } catch (e) { console.error(`hive dump failed: ${e}`) }
})

ServerEvents.commandRegistry(event => {
  let { commands: Commands } = event
  let say = (ctx, line) => {
    let failed = line.indexOf('failed') >= 0 || line.indexOf('could not') >= 0
    ctx.source.sendSystemMessage(failed ? Text.of(line).red() : Text.of(line))
    return !failed
  }
  event.register(Commands.literal('hivesetup')
    .requires(src => src.hasPermission(2))
    .executes(ctx => {
      let server = ctx.source.server
      let ok = true
      let recipes
      try { recipes = hiveRecipeCheck(server) } catch (e) { recipes = { ok: false, lines: [`recipe check failed: ${e}`] } }
      if (!recipes.ok) {
        // the script's recipes are not in the recipe manager: a reload applies them (and loads
        // this file afresh). The reload runs in the background, so the rest waits for it: every
        // two seconds, up to a minute, until the recipe manager has the recipes, then the report
        // and the dump.
        say(ctx, `recipes not applied yet (${recipes.lines.join('; ')}): reloading data packs, the dump follows (run /hivesetup again if it does not)`)
        server.runCommandSilent('reload')
        let waited = 0
        let finish = () => {
          let again
          try { again = hiveRecipeCheck(server) } catch (e) { again = { ok: false, lines: [`recipe check failed: ${e}`] } }
          waited += 2
          if (!again.ok && waited < 60) { server.scheduleInTicks(40, finish); return }
          hiveApply(server, again).forEach(line => say(ctx, line))
          if (!again.ok) say(ctx, 'recipes failed to apply after the reload: check the log for [hive] recipes')
          try { say(ctx, hiveDump(server)) } catch (e) { say(ctx, `hive dump failed: ${e}`) }
        }
        try {
          server.scheduleInTicks(40, finish)
        } catch (e) {
          say(ctx, `could not wait for the reload (${e}): run /hivesetup again in a moment`)
          return 0
        }
        return 1
      }
      hiveApply(server, recipes).forEach(line => { if (!say(ctx, line)) ok = false })
      try { say(ctx, hiveDump(server)) } catch (e) { say(ctx, `hive dump failed: ${e}`); ok = false }
      return ok ? 1 : 0
    }))
})
