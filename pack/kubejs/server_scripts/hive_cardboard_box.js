// What Mekanism's Cardboard Box may not pick up. The box stays in the pack (four sawdust, Mekanism's own
// recipe): it moves a chest or a machine with everything in it. But it lifts a block with no break event
// and sets it down with no place event, so the pack's rules never see the move: a boxed block is not
// struck off its team's limit, an unboxed one is not counted or checked for where it stands, and what
// only its owner may open leaves with whoever boxed it.
//
// Two lists, both read here and nowhere else:
//
//   HIVE_CARDBOARD_BLACKLIST   what the box refuses. An entry is a block id, or "@mod" for every block
//                              of a mod.
//   HIVE_CARDBOARD_WHITELIST   block ids the box takes all the same, though a "@mod" entry covers them.
//
// They are put on Mekanism's own block tag, mekanism:cardboard_blacklist, which the box checks before it
// picks anything up, beside what Mekanism and other mods list there themselves (71 blocks in the pack's
// dump: Mekanism's own pipes and larger machines, beds, doors, the trial spawner). Mekanism's general.toml
// has a list of mods too (cardboard_box.modBlacklist: waystones and hyperbox as it ships); the pack does
// not use it, so the whole rule is in this file.
//
// Left alone on purpose: minecraft:spawner. Apothic Spawners already lets silk touch move one.
const HIVE_CARDBOARD_BLACKLIST = [
  // Ours: the HiveMind and its components, the team chest, the energized machines (one a team, at home
  // only), and the peripherals that know who placed them.
  '@hivecraft',
  // Force fields: one projector a team, and its run time is kept on the block.
  '@mffs',
  // Colony huts belong to the colony they were placed in; racks hold its stock.
  '@minecolonies',
  // A grave holds a dead player's items for that player.
  '@tombstone',
  // Teleport stones (Mekanism's own config says so too).
  '@waystones',
  // Counted against a team's limit where a player places them.
  'computercraft:computer_normal',
  'computercraft:computer_advanced',
  'computercraft:turtle_normal',
  'computercraft:turtle_advanced',
  'advancedperipherals:geo_scanner',
  'advancedperipherals:environment_detector',
  // Bound to the player who placed it.
  'advancedperipherals:inventory_manager',
  // Found in the world, and meant to be fought where they are.
  'apotheosis:boss_spawner',
  'minecraft:trial_spawner',
  'minecraft:vault',
]

const HIVE_CARDBOARD_WHITELIST = [
  // Plain storage and glass of ours: nothing is counted, owned or held to a place.
  'hivecraft:small_crate',
  'hivecraft:crate',
  'hivecraft:reinforced_glass',
]

const $HiveCardboardRegistries = Java.loadClass('net.minecraft.core.registries.BuiltInRegistries')

// Every block id the two lists come to, from the game's own registry: a mod that is not installed, or a
// block a mod update renamed, adds nothing and breaks nothing.
function hiveCardboardBlocked() {
  let whole = HIVE_CARDBOARD_BLACKLIST.filter(e => e.startsWith('@')).map(e => e.substring(1))
  let single = HIVE_CARDBOARD_BLACKLIST.filter(e => !e.startsWith('@'))
  let out = []
  $HiveCardboardRegistries.BLOCK.keySet().forEach(key => {
    let id = String(key)
    if (HIVE_CARDBOARD_WHITELIST.indexOf(id) >= 0) return
    if (single.indexOf(id) >= 0 || whole.indexOf(id.split(':')[0]) >= 0) out.push(id)
  })
  return out
}

ServerEvents.tags('block', event => {
  if (!Platform.isLoaded('mekanism')) return
  try {
    let blocked = hiveCardboardBlocked()
    if (blocked.length) event.add('mekanism:cardboard_blacklist', blocked)
    console.info(`[hive] cardboard box: ${blocked.length} blocks it may not pick up (${HIVE_CARDBOARD_BLACKLIST.length} blacklist entries, ${HIVE_CARDBOARD_WHITELIST.length} whitelisted)`)
  } catch (e) {
    console.error(`[hive] cardboard box: blacklist tag failed: ${e}`)
  }
})
