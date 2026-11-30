// The block tag an analysing turtle hands to the Geo Scanner (tempTurtle/analyse):
// chunkAnalyze("#hivecraft:chunk_analysis") then counts, in one call, every ore in the chunk,
// the blocks that give away a spawner or an ancient city, and bedrock. Bedrock is the sentinel:
// every overworld and nether chunk has it, so an answer without it tells the turtle the tag is
// not loaded and it counts block by block instead (eight scanner calls a chunk).
// The list is the API's too: backend/app/services/chunk_analysis.py (FEATURES, SENTINEL). Keep them the same.
const HIVE_CHUNK_ANALYSIS = [
  '#c:ores',
  'minecraft:spawner',
  'minecraft:trial_spawner',
  'apotheosis:boss_spawner',
  'minecraft:reinforced_deepslate',
  'minecraft:deepslate_tiles',
  'minecraft:cracked_deepslate_tiles',
  'minecraft:sculk_shrieker',
  'minecraft:bedrock'
]

ServerEvents.tags('block', event => {
  event.add('hivecraft:chunk_analysis', HIVE_CHUNK_ANALYSIS.filter(id => id.startsWith('#') || Platform.isLoaded(id.split(':')[0])))
  console.info(`[hive] chunk analysis: block tag hivecraft:chunk_analysis (${HIVE_CHUNK_ANALYSIS.length} entries)`)
})
