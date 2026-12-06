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
// 3. Railcraft Reborn: seasonsEnabled=false, christmas=2, halloween=2 through its config API (the
//    pack also ships railcraft-common.toml with the same values). boilersExplode stays on.
// 4. Game rules, applied on every world load when they are not set already: snowAccumulationHeight 0;
//    maxEntityCramming 100 (Railcraft Reborn explodes a pile of carts at or above this rule, 24 by
//    default, so stacking carts is a trap; 0 would explode every cart, Railcraft has no check for it).
// 5. Recipes: pocket computers take a diamond battery (hive:pocket_computer_normal and _advanced, in
//    place of CC: Tweaked's own two recipes; see HIVE_RECIPES.pocket_computer). Rails from 6 iron ingots and a stick (hive:rail, 16 rails: the vanilla recipe
//    Railcraft Reborn takes away) alongside Mekanism's 6 osmium and a stick (mekanism:rails, 24
//    rails, kept). Bronze: Railcraft Reborn's crafting-grid alloy (1 tin + 3 copper -> 4 bronze) is
//    removed so bronze comes from Mekanism's metallurgic infuser (tin infusion on copper dust or
//    ingots); Railcraft's bronze ore, block and nugget conversions stay. Recipe scripts apply at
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
// 15. One ore per metal: Railcraft Reborn adds tin, lead and zinc ores next to Mekanism's tin and lead
//    and Create's zinc, with identical generation for tin and lead (Railcraft copied Mekanism's veins) and
//    a thinner one for zinc (7 veins of 6 against Create's 8 of 12). Railcraft has no switch for its ores,
//    so the script overrides its biome modifiers (data/railcraft/neoforge/biome_modifier/add_*.json) with
//    `neoforge:none` in the generated data pack (HIVE_RAILCRAFT_ORES_OFF), removes every recipe that makes
//    Railcraft's tin, lead or zinc ingot, nugget or block, and hides those items with the ores and raw
//    items from JEI. Railcraft's nickel, silver, sulfur, saltpeter and firestone are its alone and stay.
//    /hivesetup reads the biome modifier registry back and reports which of the four are off.
// 16. One item per material: where two mods make the same ingot, nugget, block, plate or dust (tags make
//    recipes accept either, but the items never stack, so storage shows both), one wins and the other is
//    unobtainable and hidden. Mekanism wins steel, bronze and the coal, charcoal, obsidian and sulfur
//    dusts; Create wins brass and the iron, copper, gold and brass sheets (Railcraft calls them plates).
//    HIVE_UNIFY.rewrites is every Railcraft and Create recipe that made a loser, copied from the pack's
//    recipe dump with the loser swapped for the winner (Railcraft's blast furnace now gives Mekanism steel,
//    its rolling machine gives Create sheets, its crusher gives Mekanism dusts), re-added under hive:unify/
//    ids; the originals and Railcraft's own ingot/nugget/block conversions for those metals are removed.
//    The table is tied to Railcraft Reborn 1.2.16 and Create 6.0.10: after a mod update, run /hivesetup,
//    which flags a removed id that is back or a hive:unify/ id that failed to load.
//    Recipes are not the only source: Railcraft fills dungeon, mineshaft, stronghold and village chests
//    from item tags built on the c: tags (so a chest rolls either mod's steel ingot), and its sulfur ore
//    drops its own sulfur dust. HIVE_LOOT_TAGS rebuilds those loot tags without the losers and the sulfur
//    ore loot tables are replaced in the generated data pack (section 5b). Not covered: Railcraft's
//    villager trades name its steel, bronze, brass, tin and zinc ingots in code.
// 17. No creative items: the creative-only items of Create, Mekanism, Railcraft and Refined Storage with
//    its add-ons (HIVE_CREATIVE_ITEMS) are hidden from JEI, and any recipe that makes one is removed (none
//    does today). A script can do no more: the items stay registered, so /give and creative mode still
//    hand them out until the mod takes them out of the game.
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

// ---- 2b. Railcraft Reborn's duplicate ores off --------------------------------------------------

// Railcraft's biome modifiers (data/railcraft/neoforge/biome_modifier/<name>.json) that add its tin, lead
// and zinc ore features to every overworld biome. Each is replaced by a `neoforge:none` modifier in the
// generated data pack, which loads after the mods' own, so the feature is never added. Mekanism's tin
// and lead and Create's zinc generate as before.
const HIVE_RAILCRAFT_ORES_OFF = ['add_tin_ore_large', 'add_tin_ore_small', 'add_lead_ore', 'add_zinc_ore']

ServerEvents.generateData('after_mods', event => {
  if (!Platform.isLoaded('railcraft')) return
  HIVE_RAILCRAFT_ORES_OFF.forEach(name => event.json(`railcraft:neoforge/biome_modifier/${name}`, { type: 'neoforge:none' }))
  console.info(`[hive] Railcraft: ${HIVE_RAILCRAFT_ORES_OFF.length} ore biome modifiers replaced with none`)
})

// ---- 3. Railcraft Reborn seasons off ------------------------------------------------------------

function hiveRailcraftSeasonsOff() {
  if (!Platform.isLoaded('railcraft')) return 'railcraft: not installed, nothing to do'
  let common
  try {
    common = Java.loadClass('mods.railcraft.RailcraftConfig').COMMON
  } catch (e) {
    return `railcraft: config not reachable from KubeJS (${e}); the shipped railcraft-common.toml carries the same values`
  }
  let changed = []
  try {
    if (common.seasonsEnabled.get()) { common.seasonsEnabled.set(false); changed.push('seasonsEnabled=false') }
    if (common.christmas.get() != 2) { common.christmas.set(2); changed.push('christmas=2') }
    if (common.halloween.get() != 2) { common.halloween.set(2); changed.push('halloween=2') }
    if (changed.length) { try { common.seasonsEnabled.save() } catch (e) { /* older NeoForge saves on set() */ } }
  } catch (e) {
    return `railcraft: could not change the config (${e}); check railcraft-common.toml by hand`
  }
  return changed.length ? `railcraft: seasons off (${changed.join(', ')})` : 'railcraft: seasons already off'
}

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
  // Railcraft Reborn primes an explosion on a cart with at least this many carts around it
  // (and with 0, on every cart); vanilla cramming damage needs this many mobs in one block
  maxEntityCramming: [$GameRules.RULE_MAX_ENTITY_CRAMMING, 100],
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

// Losers -> winners for the unified materials (header point 16). `conversions` are Railcraft's own
// crafting-grid ingot <-> nugget <-> block recipes for those metals, which would otherwise keep the
// losers craftable from each other. `rewrites` are the mod recipes that made a loser, as the recipe
// manager serialised them for the pack's dump (Railcraft Reborn 1.2.16, Create 6.0.10), with every
// loser id swapped for the winner; `from` is the recipe they replace, `id` the one they are added under.
const HIVE_UNIFY = {
  losers: {
    'railcraft:steel_ingot': 'mekanism:ingot_steel', 'railcraft:steel_nugget': 'mekanism:nugget_steel', 'railcraft:steel_block': 'mekanism:block_steel',
    'railcraft:bronze_ingot': 'mekanism:ingot_bronze', 'railcraft:bronze_nugget': 'mekanism:nugget_bronze', 'railcraft:bronze_block': 'mekanism:block_bronze',
    'railcraft:brass_ingot': 'create:brass_ingot', 'railcraft:brass_nugget': 'create:brass_nugget', 'railcraft:brass_block': 'create:brass_block',
    'railcraft:brass_plate': 'create:brass_sheet', 'railcraft:copper_plate': 'create:copper_sheet', 'railcraft:gold_plate': 'create:golden_sheet', 'railcraft:iron_plate': 'create:iron_sheet',
    'railcraft:coal_dust': 'mekanism:dust_coal', 'railcraft:charcoal_dust': 'mekanism:dust_charcoal', 'railcraft:obsidian_dust': 'mekanism:dust_obsidian', 'railcraft:sulfur_dust': 'mekanism:dust_sulfur',
    'create:powdered_obsidian': 'mekanism:dust_obsidian',
  },
  conversions: [].concat.apply([], ['steel', 'bronze', 'brass'].map(m => [
    `railcraft:${m}_ingot`, `railcraft:${m}_ingot_from_${m}_nugget`, `railcraft:${m}_nugget`, `railcraft:${m}_block_from_${m}_ingot`,
  ])).concat(['railcraft:brass_ingot_crafted_with_ingots']),  // the crafting-grid brass alloy (zinc + 3 copper), like the bronze one: the machine makes brass
  rewrites: [
  { from: "railcraft:crusher/crushing_charcoal", id: "hive:unify/railcraft/crusher/crushing_charcoal", json: {"ingredient":{"item":"minecraft:charcoal"},"outputs":[{"result":{"item":"mekanism:dust_charcoal"},"probability":1}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_steel_boots", id: "hive:unify/railcraft/blast_furnace/blasting_steel_boots", json: {"experience":0,"cookingTime":600,"ingredient":{"item":"railcraft:steel_boots"},"result":{"id":"mekanism:ingot_steel","count":3},"type":"railcraft:blasting"} },
  { from: "railcraft:crusher/crushing_coal", id: "hive:unify/railcraft/crusher/crushing_coal", json: {"ingredient":{"item":"minecraft:coal"},"outputs":[{"result":{"item":"mekanism:dust_coal"},"probability":1}],"type":"railcraft:crusher"} },
  { from: "railcraft:crusher/crushing_obsidian", id: "hive:unify/railcraft/crusher/crushing_obsidian", json: {"ingredient":{"item":"minecraft:obsidian"},"outputs":[{"result":{"item":"railcraft:crushed_obsidian"},"probability":1},{"result":{"item":"mekanism:dust_obsidian"},"probability":0.25}],"type":"railcraft:crusher"} },
  { from: "railcraft:rolling/gold_plate", id: "hive:unify/railcraft/rolling/gold_plate", json: {"key":{"a":{"tag":"c:ingots/gold"}},"pattern":["aa","aa"],"result":{"id":"create:golden_sheet","count":4},"type":"railcraft:rolling"} },
  { from: "railcraft:rolling/brass_plate", id: "hive:unify/railcraft/rolling/brass_plate", json: {"key":{"a":{"tag":"c:ingots/brass"}},"pattern":["aa","aa"],"result":{"id":"create:brass_sheet","count":4},"type":"railcraft:rolling"} },
  { from: "railcraft:crusher/crushing_coal_block", id: "hive:unify/railcraft/crusher/crushing_coal_block", json: {"ingredient":{"item":"minecraft:coal_block"},"outputs":[{"result":{"item":"mekanism:dust_coal"},"count":9,"probability":1}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_iron_hoe", id: "hive:unify/railcraft/blast_furnace/blasting_iron_hoe", json: {"experience":0,"cookingTime":800,"slagOutput":2,"ingredient":{"item":"minecraft:iron_hoe"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_boots", id: "hive:unify/railcraft/blast_furnace/blasting_iron_boots", json: {"experience":0,"cookingTime":1600,"slagOutput":4,"ingredient":{"item":"minecraft:iron_boots"},"result":{"id":"mekanism:ingot_steel","count":4},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_hoe", id: "hive:unify/railcraft/blast_furnace/blasting_steel_hoe", json: {"experience":0,"cookingTime":200,"ingredient":{"item":"railcraft:steel_hoe"},"result":{"id":"mekanism:ingot_steel","count":1},"type":"railcraft:blasting"} },
  { from: "railcraft:crusher/crushing_tags_ores_lapis", id: "hive:unify/railcraft/crusher/crushing_tags_ores_lapis", json: {"ingredient":{"tag":"c:ores/lapis"},"outputs":[{"result":{"item":"minecraft:lapis_lazuli"},"count":8,"probability":1},{"result":{"item":"minecraft:lapis_lazuli"},"probability":0.85},{"result":{"item":"minecraft:lapis_lazuli"},"probability":0.35},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.2}],"type":"railcraft:crusher"} },
  { from: "railcraft:crusher/crushing_tags_ores_sulfur", id: "hive:unify/railcraft/crusher/crushing_tags_ores_sulfur", json: {"ingredient":{"tag":"c:ores/sulfur"},"outputs":[{"result":{"item":"mekanism:dust_sulfur"},"count":5,"probability":1},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.85},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.35}],"type":"railcraft:crusher"} },
  { from: "railcraft:crusher/crushing_tags_ores_quartz", id: "hive:unify/railcraft/crusher/crushing_tags_ores_quartz", json: {"ingredient":{"tag":"c:ores/quartz"},"outputs":[{"result":{"item":"minecraft:quartz"},"count":3,"probability":1},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.25}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_iron_helmet", id: "hive:unify/railcraft/blast_furnace/blasting_iron_helmet", json: {"experience":0,"cookingTime":2000,"slagOutput":5,"ingredient":{"item":"minecraft:iron_helmet"},"result":{"id":"mekanism:ingot_steel","count":5},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_shovel", id: "hive:unify/railcraft/blast_furnace/blasting_iron_shovel", json: {"experience":0,"slagOutput":1,"ingredient":{"item":"minecraft:iron_shovel"},"result":{"id":"mekanism:ingot_steel","count":1},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_helmet", id: "hive:unify/railcraft/blast_furnace/blasting_steel_helmet", json: {"experience":0,"cookingTime":800,"ingredient":{"item":"railcraft:steel_helmet"},"result":{"id":"mekanism:ingot_steel","count":4},"type":"railcraft:blasting"} },
  { from: "railcraft:crusher/crushing_personal_world_spike", id: "hive:unify/railcraft/crusher/crushing_personal_world_spike", json: {"ingredient":[{"item":"railcraft:personal_world_spike"},{"item":"railcraft:world_spike"}],"outputs":[{"result":{"item":"railcraft:crushed_obsidian"},"probability":1},{"result":{"item":"railcraft:crushed_obsidian"},"probability":0.5},{"result":{"item":"minecraft:obsidian"},"probability":0.25},{"result":{"item":"mekanism:dust_obsidian"},"probability":0.25},{"result":{"item":"minecraft:gold_nugget"},"count":16,"probability":1},{"result":{"item":"minecraft:gold_nugget"},"count":8,"probability":0.5},{"result":{"item":"minecraft:gold_nugget"},"count":8,"probability":0.5},{"result":{"item":"minecraft:gold_nugget"},"count":4,"probability":0.5},{"result":{"item":"minecraft:emerald"},"probability":0.5}],"type":"railcraft:crusher"} },
  { from: "railcraft:crusher/crushing_blaze_rod", id: "hive:unify/railcraft/crusher/crushing_blaze_rod", json: {"ingredient":{"item":"minecraft:blaze_rod"},"outputs":[{"result":{"item":"minecraft:blaze_powder"},"count":2,"probability":1},{"result":{"item":"minecraft:blaze_powder"},"probability":0.65},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.5},{"result":{"item":"minecraft:blaze_powder"},"probability":0.25},{"result":{"item":"minecraft:blaze_powder"},"probability":0.25}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_iron_pickaxe", id: "hive:unify/railcraft/blast_furnace/blasting_iron_pickaxe", json: {"experience":0,"cookingTime":1200,"slagOutput":3,"ingredient":{"item":"minecraft:iron_pickaxe"},"result":{"id":"mekanism:ingot_steel","count":3},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_chestplate", id: "hive:unify/railcraft/blast_furnace/blasting_steel_chestplate", json: {"experience":0,"cookingTime":1400,"ingredient":{"item":"railcraft:steel_chestplate"},"result":{"id":"mekanism:ingot_steel","count":7},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_door", id: "hive:unify/railcraft/blast_furnace/blasting_iron_door", json: {"experience":0,"cookingTime":800,"slagOutput":2,"ingredient":{"item":"minecraft:iron_door"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_sword", id: "hive:unify/railcraft/blast_furnace/blasting_iron_sword", json: {"experience":0,"cookingTime":800,"slagOutput":2,"ingredient":{"item":"minecraft:iron_sword"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "create:crushing/obsidian", id: "hive:unify/create/crushing/obsidian", json: {"ingredients":[{"item":"minecraft:obsidian"}],"results":[{"id":"mekanism:dust_obsidian"},{"id":"minecraft:obsidian","chance":0.75}],"processing_time":500,"type":"create:crushing"} },
  { from: "railcraft:blast_furnace/blasting_iron_crowbar", id: "hive:unify/railcraft/blast_furnace/blasting_iron_crowbar", json: {"experience":0,"ingredient":{"item":"railcraft:iron_crowbar"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_horse_armor", id: "hive:unify/railcraft/blast_furnace/blasting_iron_horse_armor", json: {"experience":0,"cookingTime":1600,"slagOutput":4,"ingredient":{"item":"minecraft:iron_horse_armor"},"result":{"id":"mekanism:ingot_steel","count":4},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_axe", id: "hive:unify/railcraft/blast_furnace/blasting_iron_axe", json: {"experience":0,"cookingTime":1200,"slagOutput":3,"ingredient":{"item":"minecraft:iron_axe"},"result":{"id":"mekanism:ingot_steel","count":3},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_bucket", id: "hive:unify/railcraft/blast_furnace/blasting_bucket", json: {"experience":0,"cookingTime":1200,"slagOutput":3,"ingredient":{"item":"minecraft:bucket"},"result":{"id":"mekanism:ingot_steel","count":3},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_leggings", id: "hive:unify/railcraft/blast_furnace/blasting_steel_leggings", json: {"experience":0,"cookingTime":1200,"ingredient":{"item":"railcraft:steel_leggings"},"result":{"id":"mekanism:ingot_steel","count":6},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_axe", id: "hive:unify/railcraft/blast_furnace/blasting_steel_axe", json: {"experience":0,"ingredient":{"item":"railcraft:steel_axe"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_shears", id: "hive:unify/railcraft/blast_furnace/blasting_steel_shears", json: {"experience":0,"cookingTime":200,"ingredient":{"item":"railcraft:steel_shears"},"result":{"id":"mekanism:ingot_steel","count":1},"type":"railcraft:blasting"} },
  { from: "railcraft:crusher/crushing_tags_ores_coal", id: "hive:unify/railcraft/crusher/crushing_tags_ores_coal", json: {"ingredient":{"tag":"c:ores/coal"},"outputs":[{"result":{"item":"mekanism:dust_coal"},"count":2,"probability":1},{"result":{"item":"mekanism:dust_coal"},"probability":0.65},{"result":{"item":"mekanism:dust_sulfur"},"probability":0.15},{"result":{"item":"minecraft:coal"},"probability":0.15},{"result":{"item":"minecraft:diamond"},"probability":0.001}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_steel_pickaxe", id: "hive:unify/railcraft/blast_furnace/blasting_steel_pickaxe", json: {"experience":0,"ingredient":{"item":"railcraft:steel_pickaxe"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_trapdoor", id: "hive:unify/railcraft/blast_furnace/blasting_iron_trapdoor", json: {"experience":0,"cookingTime":1600,"slagOutput":4,"ingredient":{"item":"minecraft:iron_trapdoor"},"result":{"id":"mekanism:ingot_steel","count":4},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_block", id: "hive:unify/railcraft/blast_furnace/blasting_steel_block", json: {"experience":0,"cookingTime":3600,"slagOutput":9,"ingredient":{"tag":"c:storage_blocks/iron"},"result":{"id":"mekanism:block_steel","count":1},"type":"railcraft:blasting"} },
  { from: "railcraft:rolling/copper_plate", id: "hive:unify/railcraft/rolling/copper_plate", json: {"key":{"a":{"tag":"c:ingots/copper"}},"pattern":["aa","aa"],"result":{"id":"create:copper_sheet","count":4},"type":"railcraft:rolling"} },
  { from: "railcraft:blast_furnace/blasting_iron_leggings", id: "hive:unify/railcraft/blast_furnace/blasting_iron_leggings", json: {"experience":0,"cookingTime":2800,"slagOutput":7,"ingredient":{"item":"minecraft:iron_leggings"},"result":{"id":"mekanism:ingot_steel","count":7},"type":"railcraft:blasting"} },
  { from: "railcraft:rolling/iron_plate", id: "hive:unify/railcraft/rolling/iron_plate", json: {"key":{"a":{"tag":"c:ingots/iron"}},"pattern":["aa","aa"],"result":{"id":"create:iron_sheet","count":4},"type":"railcraft:rolling"} },
  { from: "railcraft:blast_furnace/blasting_shears", id: "hive:unify/railcraft/blast_furnace/blasting_shears", json: {"experience":0,"cookingTime":800,"slagOutput":2,"ingredient":{"item":"minecraft:shears"},"result":{"id":"mekanism:ingot_steel","count":2},"type":"railcraft:blasting"} },
  { from: "railcraft:crusher/crushing_crushed_obsidian", id: "hive:unify/railcraft/crusher/crushing_crushed_obsidian", json: {"ingredient":{"item":"railcraft:crushed_obsidian"},"outputs":[{"result":{"item":"mekanism:dust_obsidian"},"probability":1},{"result":{"item":"mekanism:dust_obsidian"},"probability":0.25}],"type":"railcraft:crusher"} },
  { from: "railcraft:blast_furnace/blasting_iron_chestplate", id: "hive:unify/railcraft/blast_furnace/blasting_iron_chestplate", json: {"experience":0,"cookingTime":3200,"slagOutput":8,"ingredient":{"item":"minecraft:iron_chestplate"},"result":{"id":"mekanism:ingot_steel","count":8},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_iron_ingot", id: "hive:unify/railcraft/blast_furnace/blasting_iron_ingot", json: {"experience":0,"slagOutput":1,"ingredient":{"tag":"c:ingots/iron"},"result":{"id":"mekanism:ingot_steel","count":1},"type":"railcraft:blasting"} },
  { from: "railcraft:blast_furnace/blasting_steel_sword", id: "hive:unify/railcraft/blast_furnace/blasting_steel_sword", json: {"experience":0,"cookingTime":200,"ingredient":{"item":"railcraft:steel_sword"},"result":{"id":"mekanism:ingot_steel","count":1},"type":"railcraft:blasting"} },
  ],
}

// Header point 17: every creative-only item in the pack. None has a recipe in the pack's dump; any a mod
// update adds is removed by output, and all are hidden from the recipe viewer.
const HIVE_CREATIVE_ITEMS = [
  'create:creative_motor', 'create:creative_crate', 'create:creative_fluid_tank', 'create:creative_blaze_cake', 'create:handheld_worldshaper',
  'mekanism:creative_energy_cube', 'mekanism:creative_bin', 'mekanism:creative_fluid_tank', 'mekanism:creative_chemical_tank',
  'railcraft:creative_locomotive',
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

const HIVE_RECIPES = {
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
  // rails: the vanilla recipe (6 iron ingots around a stick, 16 rails) that Railcraft Reborn takes
  // away, added back next to Mekanism's 6 osmium ingots and a stick (24 rails), so either metal
  // makes rails. Railcraft's own rail recipes (standard rail + railbed) stay too.
  rail: {
    adds: { 'hive:rail': '6 iron ingots + stick -> 16 rails' },
    keeps: { 'mekanism:rails': '6 osmium ingots + stick -> 24 rails (Mekanism)' },
    removes: [],
    apply: event => {
      event.shaped(Item.of('minecraft:rail', 16), ['X X', 'X#X', 'X X'], { X: '#c:ingots/iron', '#': '#c:rods/wooden' }).id('hive:rail')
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
  // bronze: Railcraft Reborn alloys bronze in the crafting grid (one tin ingot and three copper for four
  // railcraft:bronze_ingot). That skips the machine, so it goes; bronze is made in Mekanism's metallurgic
  // infuser (tin infusion on three copper dusts or ingots -> four bronze dusts or ingots). Railcraft's
  // bronze ore generation is config (railcraft-common.toml), not a recipe, and stays on; its bronze
  // block, nugget and plate conversions stay too. Both mods' bronze share the c:ingots/bronze tag.
  bronze: {
    when: 'railcraft',
    adds: {},
    keeps: {
      'mekanism:processing/bronze/dust/from_infusing': '3 copper dust + tin infusion -> 4 bronze dust (metallurgic infuser)',
      'mekanism:processing/bronze/ingot/from_infusing': '3 copper ingots + tin infusion -> 4 bronze ingots (metallurgic infuser)',
    },
    removes: ['railcraft:bronze_ingot_crafted_with_ingots'],
    apply: event => {
      event.remove({ id: 'railcraft:bronze_ingot_crafted_with_ingots' })
    },
  },
  // Railcraft's tin, lead and zinc: the ores no longer generate (see HIVE_RAILCRAFT_ORES_OFF), so the
  // whole chain goes: ore and raw item smelting and blasting (Railcraft registers those under the
  // minecraft: namespace), ingot from block and from nuggets, nugget and block. Nothing outside Railcraft
  // asks for these by item; every recipe takes the c:ingots/* tag, which Mekanism's and Create's fill.
  railcraft_ores: {
    when: 'railcraft',
    adds: {},
    keeps: {
      'mekanism:processing/tin/ingot/from_raw_smelting': 'Mekanism raw tin -> tin ingot',
      'mekanism:processing/lead/ingot/from_raw_smelting': 'Mekanism raw lead -> lead ingot',
      'create:smelting/zinc_ingot_from_raw_ore': 'Create raw zinc -> zinc ingot',
    },
    removes: [].concat.apply([], ['tin', 'lead', 'zinc'].map(m => [
      `minecraft:${m}_ingot_from_smelting_${m}_ore`, `minecraft:${m}_ingot_from_blasting_${m}_ore`,
      `minecraft:${m}_ingot_from_smelting_deepslate_${m}_ore`, `minecraft:${m}_ingot_from_blasting_deepslate_${m}_ore`,
      `minecraft:${m}_ingot_from_smelting_${m}_raw`, `minecraft:${m}_ingot_from_blasting_${m}_raw`,
      `railcraft:${m}_ingot`, `railcraft:${m}_ingot_from_${m}_nugget`, `railcraft:${m}_nugget`, `railcraft:${m}_block_from_${m}_ingot`,
    ])),
    apply: event => {
      ['tin', 'lead', 'zinc'].forEach(m => {
        event.remove({ output: `railcraft:${m}_ingot` })
        event.remove({ output: `railcraft:${m}_nugget` })
        event.remove({ output: `railcraft:${m}_block` })
      })
    },
  },
  // One item per material (header point 16): HIVE_UNIFY below holds the losers and the rewritten recipes.
  unify: {
    when: 'railcraft',
    adds: HIVE_UNIFY.rewrites.reduce((acc, r) => { acc[r.id] = `${r.from} with the winner`; return acc }, {}),
    keeps: {},
    removes: HIVE_UNIFY.conversions.concat(HIVE_UNIFY.rewrites.map(r => r.from)),
    apply: event => {
      HIVE_UNIFY.conversions.forEach(id => event.remove({ id: id }))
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
}

// Items the pack hides from the recipe viewer (JEI, REI or EMI); the mod is read from the id.
// Sophisticated Core's bucket of experience is hidden too: the pack's liquid experience is Mob Grinding Utils'.
const HIVE_HIDDEN_ITEMS = ['toms_peripherals:redstone_port', 'cccbridge:redrouter_block', 'advancedperipherals:nbt_storage', 'sophisticatedcore:xp_bucket',
  'mffs:steel_compound', 'mffs:steel_ingot'].concat(
  [].concat.apply([], ['tin', 'lead', 'zinc'].map(m => [
    `railcraft:${m}_ore`, `railcraft:deepslate_${m}_ore`, `railcraft:${m}_raw`, `railcraft:${m}_ingot`, `railcraft:${m}_nugget`, `railcraft:${m}_block`,
  ])),
  Object.keys(HIVE_UNIFY.losers),
  HIVE_CREATIVE_ITEMS,
  HIVE_RS_FLUID_STORAGE)

// ---- 5b. the losers out of loot -----------------------------------------------------------------
// Railcraft's chest loot (its own loot tables, added to dungeon, mineshaft, stronghold and village
// armorer chests by its loot modifiers) rolls from item tags that are lists of c: tags:
// railcraft:ingot_chest_loot is #c:ingots/steel, tin, lead, zinc, brass, invar, bronze, nickel, silver,
// railcraft:plate_chest_loot the same for plates. A roll picks any member, so a chest gave Railcraft's
// steel ingot as often as Mekanism's. The two tags are rebuilt as plain item lists: what they held in
// this pack minus the hidden items. The c: tags themselves are left alone, so a loser already in a
// world still works in every recipe. (railcraft:gear_chest_loot holds only Railcraft's gears.)
const HIVE_LOOT_TAGS = {
  'railcraft:ingot_chest_loot': [
    'mekanism:ingot_steel', 'mekanism:ingot_tin', 'mekanism:ingot_lead', 'mekanism:ingot_bronze', 'create:zinc_ingot', 'create:brass_ingot',
    'railcraft:invar_ingot', 'railcraft:nickel_ingot', 'railcraft:silver_ingot',
  ],
  'railcraft:plate_chest_loot': [
    'create:iron_sheet', 'create:copper_sheet', 'create:golden_sheet', 'create:brass_sheet',
    'railcraft:steel_plate', 'railcraft:tin_plate', 'railcraft:lead_plate', 'railcraft:zinc_plate', 'railcraft:invar_plate', 'railcraft:bronze_plate',
    'railcraft:nickel_plate', 'railcraft:silver_plate',
  ],
}

ServerEvents.tags('item', event => {
  if (!Platform.isLoaded('railcraft')) return
  for (let tag in HIVE_LOOT_TAGS) {
    try {
      event.removeAll(tag)
      event.add(tag, HIVE_LOOT_TAGS[tag].filter(id => Platform.isLoaded(id.split(':')[0])))
    } catch (e) {
      console.error(`[hive] loot tag ${tag} failed: ${e}`)
    }
  }
  console.info(`[hive] loot: ${Object.keys(HIVE_LOOT_TAGS).length} Railcraft chest loot tags rebuilt without the hidden items`)
})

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

// Railcraft's sulfur ore and deepslate sulfur ore drop railcraft:sulfur_dust, a loser (Mekanism's dust
// wins). Their loot tables, as Railcraft Reborn 1.2.16 ships them, with the dust swapped; silk touch
// still drops the ore block.
function hiveSulfurOreLoot(block) {
  return {
    type: 'minecraft:block',
    pools: [{
      bonus_rolls: 0.0,
      entries: [{
        type: 'minecraft:alternatives',
        children: [
          {
            type: 'minecraft:item',
            conditions: [{ condition: 'minecraft:match_tool', predicate: { predicates: { 'minecraft:enchantments': [{ enchantments: 'minecraft:silk_touch', levels: { min: 1 } }] } } }],
            name: `railcraft:${block}`,
          },
          {
            type: 'minecraft:item',
            functions: [
              { add: false, count: { type: 'minecraft:uniform', max: 5.0, min: 2.0 }, function: 'minecraft:set_count' },
              { enchantment: 'minecraft:fortune', formula: 'minecraft:ore_drops', function: 'minecraft:apply_bonus' },
              { function: 'minecraft:explosion_decay' },
            ],
            name: 'mekanism:dust_sulfur',
          },
        ],
      }],
      rolls: 1.0,
    }],
    random_sequence: `railcraft:blocks/${block}`,
  }
}

ServerEvents.generateData('after_mods', event => {
  if (!Platform.isLoaded('railcraft') || !Platform.isLoaded('mekanism')) return
  ;['sulfur_ore', 'deepslate_sulfur_ore'].forEach(block => event.json(`railcraft:loot_table/blocks/${block}`, hiveSulfurOreLoot(block)))
  console.info('[hive] loot: Railcraft sulfur ores drop mekanism:dust_sulfur')
})

// A hidden item still in one of the rebuilt loot tags means the tags event did not win.
function hiveLootCheck() {
  if (!Platform.isLoaded('railcraft')) return 'loot: railcraft not installed, nothing to do'
  let leaks = []
  HIVE_HIDDEN_ITEMS.forEach(id => {
    let key = $ResourceLocation.parse(id)
    if (!$BuiltInRegistries.ITEM.containsKey(key)) return
    hiveTags($BuiltInRegistries.ITEM.get(key).builtInRegistryHolder()).forEach(t => { if (HIVE_LOOT_TAGS[t]) leaks.push(`${id} in ${t}`) })
  })
  if (leaks.length) return `loot: could not take the hidden items out of Railcraft's chest loot (${leaks.join(', ')})`
  return `loot: Railcraft chest loot holds no hidden item (${Object.keys(HIVE_LOOT_TAGS).length} tags rebuilt); sulfur ores drop Mekanism's dust`
}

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

// Reads the biome modifier registry back: a Railcraft ore modifier is off when the registry holds a
// NoneBiomeModifier under its name (or nothing at all); anything else means the override did not win.
function hiveRailcraftOresCheck(server) {
  if (!Platform.isLoaded('railcraft')) return 'ores: railcraft not installed, nothing to do'
  let registry
  try {
    let key = Java.loadClass('net.neoforged.neoforge.registries.NeoForgeRegistries$Keys').BIOME_MODIFIERS
    registry = server.registryAccess().registryOrThrow(key)
  } catch (e) {
    return `ores: biome modifier registry not reachable (${e}); check the worldgen by hand`
  }
  let on = [], off = []
  HIVE_RAILCRAFT_ORES_OFF.forEach(name => {
    let modifier = registry.get($ResourceLocation.parse(`railcraft:${name}`))
    // String(modifier), not getClass(): Rhino hides getClass on this object ("Cannot find function getClass")
    if (modifier == null || String(modifier).indexOf('NoneBiomeModifier') >= 0) off.push(name)
    else on.push(`${name} (${String(modifier).split('[')[0].split('@')[0]})`)
  })
  if (on.length) return `ores: railcraft generation still on for ${on.join(', ')}; the generated data pack did not override them`
  return `ores: railcraft tin, lead and zinc generation off (${off.length} biome modifiers none); Mekanism tin and lead, Create zinc`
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
  try { lines.push(hiveRailcraftSeasonsOff()) } catch (e) { lines.push(`railcraft failed: ${e}`) }
  try { lines.push(hiveRailcraftOresCheck(server)) } catch (e) { lines.push(`ores check failed: ${e}`) }
  try { lines.push(hiveLootCheck()) } catch (e) { lines.push(`loot check failed: ${e}`) }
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
