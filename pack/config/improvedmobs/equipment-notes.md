# Mob equipment notes

`equipment.json` here is what Improved Mobs lets mobs carry in the pack. Rules agreed 2026-11-07: no ranged or
thrown items (skeletons keep their vanilla bow), nothing late game except a few very rare cosmetics that never drop
(hive_setup.js strips them from monster drops; since 2026-11-25 diamond gear drops once in a while), no Mekanism gear, nothing silly; entertaining props stay.

## Rare, never dropped

minecraft:netherite_axe, minecraft:netherite_sword, minecraft:netherite_helmet, mekanism:scuba_mask, minecraft:netherite_chestplate, create:netherite_backtank, mekanism:scuba_tank, minecraft:netherite_leggings, minecraft:netherite_boots

## Rare, rarely dropped (2026-11-25)

minecraft:diamond_axe, minecraft:diamond_sword, minecraft:diamond_helmet, minecraft:diamond_chestplate, minecraft:diamond_boots

Jack asked for a small chance of diamond gear now that the salvaging table runs by itself. hive_setup.js lets a
diamond piece through one time in five (`HIVE_RARE_DROP_CHANCE`) of the times it would have dropped; with
"Drop Chance" 0.1 that is about one worn piece in fifty.

## Fishing rods: removed 2026-11-15

minecraft:fishing_rod and tombstone:fishing_rod_of_misadventure were kept on 2026-11-10 as entertaining props
(a mob casts the rod and reels its target in). Jack had them removed on 2026-11-15.

## Cut from the generated table, and why

- CHEST: create:cardboard_chestplate: silly
- CHEST: mekanism:hazmat_gown: Mekanism
- CHEST: mekanism:hdpe_elytra: Mekanism + late
- CHEST: mekanism:jetpack: Mekanism
- CHEST: mekanism:jetpack_armored: Mekanism
- CHEST: mekanism:mekasuit_bodyarmor: Mekanism
- CHEST: minecraft:elytra: late game
- FEET: create:cardboard_boots: silly
- FEET: create:netherite_diving_boots: late game
- FEET: mekanism:free_runners: Mekanism
- FEET: mekanism:free_runners_armored: Mekanism
- FEET: mekanism:hazmat_boots: Mekanism
- FEET: mekanism:mekasuit_boots: Mekanism
- HEAD: create:cardboard_helmet: silly
- HEAD: create:netherite_diving_helmet: late game
- HEAD: mekanism:hazmat_mask: Mekanism
- HEAD: mekanism:mekasuit_helmet: Mekanism
- LEGS: create:cardboard_leggings: silly
- LEGS: mekanism:hazmat_pants: Mekanism
- LEGS: mekanism:mekasuit_pants: Mekanism
- LEGS: minecraft:diamond_leggings: late game
- MAINHAND: create:cardboard_sword: silly
- MAINHAND: minecolonies:spear: thrown (it is a trident under another name, and Improved Mobs throws any trident)
- MAINHAND: minecraft:crossbow: ranged
- MAINHAND: minecraft:enchanted_book: silly (a zombie reading)
- MAINHAND: minecraft:lava_bucket: places lava: burns the colony
- MAINHAND: minecraft:trident: thrown
- MAINHAND: mob_grinding_utils:null_sword: utility item, odd in a mob hand
- OFFHAND: mekanism:electric_bow: ranged + Mekanism
- OFFHAND: minecolonies:pharaoscepter: ranged + silly
- OFFHAND: minecraft:bow: ranged (skeletons keep their own)
- OFFHAND: minecraft:ender_pearl: thrown
- OFFHAND: minecraft:flint_and_steel: lights fires: burns the colony
- OFFHAND: minecraft:lingering_potion (minecraft:harming): thrown
- OFFHAND: minecraft:snowball: thrown
- OFFHAND: minecraft:tnt: thrown, and it blows up the colony
- OFFHAND: minecraft:splash_potion (minecraft:harming): thrown
- OFFHAND: minecraft:wind_charge: thrown

## Weapons from other mods (2026-11-15)
`equipment.json` only covers what Improved Mobs hands out. Apotheosis gives 12% of naturally spawned monsters
a random affix item (`apothic_augments/random_affix_items.json`), which can be a bow, crossbow or trident, and
Improved Mobs lets any mob fire what it holds: a spider shot Jack with arrows. So `common.toml` "Item Use
Blacklist" now names minecraft:bow, minecraft:crossbow, minecraft:trident, mekanism:electric_bow and
minecolonies:spear: a mob may still carry one but only hits with it. Skeletons, pillagers and drowned shoot
through their vanilla AI, which this list does not touch.
