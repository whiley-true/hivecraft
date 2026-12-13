package com.whileytrue.hivecraft.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.world.HiveWorldData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.whileytrue.hivecraft.HiveCraft;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.SplittableRandom;
import net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The pack's rules for Waystones' stones (decided 2026-12-10; pack/unlock_gates.xlsx, Teleporting). Every
 * teleport starts at a block a player walked to. The wild stones are the early network, and they are what a
 * team's own stones are made of:
 *
 * <ul>
 * <li><b>The Waystone Fragment</b> ({@code hivecraft:waystone_fragment}), a block of ours. Three make a
 *     waystone, by a player's hand alone, and the pack takes every recipe of Waystones' own away
 *     (hive_setup.js), so nothing else makes one.</li>
 * <li><b>A wild stone</b> is a mossy one ({@code waystones:mossy_waystone}; the pack's config has every
 *     stone the world generates mossy, and only in the overworld). It is mined with a diamond pickaxe
 *     (the {@code needs_diamond_tool} tag; anything less breaks it for nothing) and takes {@code wild_mining_seconds} whatever is in the hand,
 *     30 unless changed. Mined, it drops {@link #FRAGMENTS} fragments and no stone. Silk touch takes it
 *     whole, as a new stone: Waystones would keep such a stone's name and who had activated it, so it is
 *     told the stone was broken, and the item carries nothing.</li>
 * <li><b>Village stones are thinned</b> as their chunks generate: each is kept with a chance of the setup's
 *     {@code world.village_waystones_kept} in a hundred (the settings file's {@code village_stones_kept} where a
 *     world has no setup; half either way unless changed), worked out from the world's seed and where the stone
 *     stands, so a seed always gives the same villages their stones. One that is kept is made mossy, as
 *     every wild stone is; one that is not leaves a single Waystone Fragment where it stood. Only chunks
 *     generated with the mod: no pass is made over a world already made.</li>
 * </ul>
 *
 * The fragment is always in the game; the rest only with Waystones installed. Both numbers are under
 * {@code [waystones]} in the mod's settings file. What a warp costs, and that none crosses dimensions, is
 * Waystones' own config (pack/config/waystones-common.toml); the scrolls, the warp stone, sharestones,
 * portstones and warp plates are out of the game in world/RemovedBlocks.
 */
public final class WaystoneRules {
    private WaystoneRules() {}

    public static final String WAYSTONES = "waystones";
    public static final ResourceLocation WILD = ResourceLocation.parse("waystones:mossy_waystone");
    /** What a mined wild stone drops. */
    public static final int FRAGMENTS = 2;

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HiveCraft.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    /** A chipped piece of a waystone: its broken foot, smaller than a block as a waystone is. */
    private static final VoxelShape FRAGMENT_SHAPE = Shapes.or(Block.box(2, 0, 3, 14, 5, 13), Block.box(3, 5, 4, 12, 9, 12), Block.box(5, 9, 5, 10, 12, 10));
    public static final DeferredBlock<Block> FRAGMENT = BLOCKS.register("waystone_fragment", () -> new Block(BlockBehaviour.Properties.of()
            .mapColor(MapColor.STONE).instrument(NoteBlockInstrument.BASEDRUM).sound(SoundType.STONE).requiresCorrectToolForDrops().strength(3.0f, 6.0f).noOcclusion()) {
        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FRAGMENT_SHAPE;
        }
    });
    public static final DeferredItem<BlockItem> FRAGMENT_ITEM = ITEMS.registerSimpleBlockItem("waystone_fragment", FRAGMENT);

    private static final Queue<GlobalPos> FOUND = new ArrayDeque<>(); // village stones in chunks just generated, to thin on the next tick

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        if (!ModList.get().isLoaded(WAYSTONES)) return;
        NeoForge.EVENT_BUS.addListener(WaystoneRules::mining);
        NeoForge.EVENT_BUS.addListener(WaystoneRules::drops);
        NeoForge.EVENT_BUS.addListener(WaystoneRules::generated);
        NeoForge.EVENT_BUS.addListener(WaystoneRules::tick);
    }

    /** Whether a block is a wild stone: a mossy waystone, either half. */
    public static boolean wild(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(WILD);
    }

    /** Whether a block is the lower half of a stone a village was generated with. */
    public static boolean village(BlockState state) {
        return WAYSTONES.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())
                && "village".equals(value(state, "origin")) && "lower".equals(value(state, "half"));
    }

    /** A wild stone takes its seconds to mine, with the right pickaxe (which alone gets its drops) or without. */
    static void mining(PlayerEvent.BreakSpeed event) {
        if (!wild(event.getState()) || event.getEntity().isCreative()) return;
        float hardness = event.getState().getDestroySpeed(event.getEntity().level(), event.getPosition().orElse(BlockPos.ZERO));
        if (hardness <= 0) return;
        event.setNewSpeed(speed(hardness, event.getEntity().hasCorrectToolForDrops(event.getState()), HiveConfig.WILD_WAYSTONE_SECONDS.get()));
    }

    /** The mining speed at which a block of this hardness takes this many seconds: the game takes 1/30 of speed over hardness a tick with the right tool, 1/100 without. */
    public static float speed(float hardness, boolean rightTool, int seconds) {
        return hardness * (rightTool ? 30 : 100) / (seconds * 20.0f);
    }

    /** A wild stone mined with a diamond pickaxe drops fragments, and with anything less nothing; silk touch takes it whole, as a stone that was never anywhere. */
    static void drops(BlockDropsEvent event) {
        if (!wild(event.getState())) return;
        if (!event.getTool().isCorrectToolForDrops(event.getState())) { // Waystones' stones drop to a bare hand: a wild one does not
            event.getDrops().removeIf(drop -> BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).equals(WILD));
            return;
        }
        boolean silk = event.getTool().getEnchantmentLevel(event.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH)) > 0;
        for (ItemEntity drop : event.getDrops()) {
            if (!BuiltInRegistries.ITEM.getKey(drop.getItem().getItem()).equals(WILD)) continue;
            drop.setItem(silk ? new ItemStack(drop.getItem().getItem()) : new ItemStack(FRAGMENT_ITEM.get(), FRAGMENTS));
        }
        if (silk) Link.broken(event.getLevel(), event.getPos());
    }

    /** A chunk has just been generated: its village stones are thinned on the next tick, once it is in the world. */
    static void generated(ChunkEvent.Load event) {
        if (!event.isNewChunk() || !(event.getLevel() instanceof ServerLevel level)) return;
        for (BlockPos pos : event.getChunk().getBlockEntitiesPos()) {
            if (village(event.getChunk().getBlockState(pos))) FOUND.add(GlobalPos.of(level.dimension(), pos.immutable()));
        }
    }

    static void tick(ServerTickEvent.Post event) {
        for (GlobalPos found = FOUND.poll(); found != null; found = FOUND.poll()) {
            ServerLevel level = event.getServer().getLevel(found.dimension());
            if (level == null || !level.isLoaded(found.pos())) continue;
            thin(level, found.pos(), kept(level.getSeed(), found.dimension().location().hashCode(), found.pos(), percent(HiveWorldData.get(event.getServer()).setup())));
        }
    }

    /** How many village stones in a hundred a world keeps: its setup's {@code world.village_waystones_kept}, and the settings file's number for a world whose setup does not say. */
    public static int percent(String setup) {
        try {
            JsonElement kept = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("world").get("village_waystones_kept");
            if (kept != null && kept.isJsonPrimitive() && kept.getAsJsonPrimitive().isNumber()) return Math.max(0, Math.min(100, kept.getAsInt()));
        } catch (RuntimeException e) {
            // no setup, or one that does not say
        }
        return HiveConfig.VILLAGE_WAYSTONES_KEPT.get();
    }

    /** Whether the village stone at this place is kept: the same answer for the same world, every time. */
    public static boolean kept(long seed, int dimension, BlockPos pos, int percent) {
        return new SplittableRandom(seed ^ pos.asLong() * 0x9E3779B97F4A7C15L ^ dimension).nextInt(100) < percent;
    }

    /** Makes a village stone a wild, mossy one, or takes it away and leaves a fragment where it stood. */
    public static void thin(ServerLevel level, BlockPos pos, boolean keep) {
        BlockState lower = level.getBlockState(pos);
        if (!village(lower)) return;
        BlockState upper = level.getBlockState(pos.above());
        boolean tall = upper.is(lower.getBlock());
        int quietly = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE; // neither half is to answer the other's going
        if (keep) {
            Block wild = BuiltInRegistries.BLOCK.get(WILD);
            if (wild == Blocks.AIR || lower.is(wild)) return;
            level.setBlock(pos, copy(lower, wild.defaultBlockState()), quietly);
            if (tall) level.setBlock(pos.above(), copy(upper, wild.defaultBlockState()), quietly);
        } else {
            if (tall) level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), quietly);
            level.setBlock(pos, FRAGMENT.get().defaultBlockState(), quietly);
        }
    }

    private static String value(BlockState state, String name) {
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals(name)) return name(state, property);
        }
        return "";
    }

    private static <T extends Comparable<T>> String name(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static BlockState copy(BlockState from, BlockState to) {
        for (Property<?> property : from.getProperties()) {
            if (to.hasProperty(property)) to = set(from, to, property);
        }
        return to;
    }

    private static <T extends Comparable<T>> BlockState set(BlockState from, BlockState to, Property<T> property) {
        return to.setValue(property, from.getValue(property));
    }

    /** What reaches into Waystones itself: only loaded where Waystones is. */
    private static final class Link {
        /**
         * Waystones marks both halves of a stone broken with silk touch, and then keeps the stone (its name
         * and who had activated it) for when the item is placed. Unmarked, it is forgotten as any broken stone.
         */
        static void broken(Level level, BlockPos pos) {
            for (BlockPos half : new BlockPos[] {pos, pos.above(), pos.below()}) {
                if (level.getBlockEntity(half) instanceof WaystoneBlockEntityBase stone) stone.setSilkTouched(false);
            }
        }
    }
}
