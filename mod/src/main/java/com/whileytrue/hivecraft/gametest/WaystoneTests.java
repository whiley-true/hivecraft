package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.compat.WaystoneRules;
import com.whileytrue.hivecraft.world.RemovedBlocks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the wild waystones' rules and what teleports from the hand being out of the game:
 * {@code gradlew runGameTestServer} in mod/, which has Waystones itself.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class WaystoneTests {
    private static final BlockPos PLACE = new BlockPos(2, 2, 2);

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState with(BlockState state, String name, String value) {
        for (Property property : state.getProperties()) {
            if (property.getName().equals(name)) return state.setValue(property, (Comparable) property.getValue(value).orElseThrow());
        }
        throw new IllegalArgumentException(name);
    }

    /** Stands a two-block stone of this kind and origin at PLACE. */
    private static void stand(GameTestHelper helper, Block stone, String origin) {
        BlockState lower = with(with(stone.defaultBlockState(), "origin", origin), "half", "lower");
        helper.getLevel().setBlock(helper.absolutePos(PLACE), lower, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.getLevel().setBlock(helper.absolutePos(PLACE.above()), with(lower, "half", "upper"), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static void clear(GameTestHelper helper) {
        helper.getLevel().setBlock(helper.absolutePos(PLACE.above()), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.getLevel().setBlock(helper.absolutePos(PLACE), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.killAllEntities();
    }

    /** The fragment is a block of the game, three make a waystone by hand alone, and what teleports from the hand is taken out. */
    @GameTest(template = "empty", batch = "waystones")
    public static void theFragmentIsThereAndCarriedTeleportsAreOut(GameTestHelper helper) {
        helper.assertTrue(block("hivecraft:waystone_fragment") == WaystoneRules.FRAGMENT.get(), "the Waystone Fragment is registered");
        helper.setBlock(PLACE, WaystoneRules.FRAGMENT.get());
        helper.assertBlockPresent(WaystoneRules.FRAGMENT.get(), PLACE);
        helper.setBlock(PLACE, Blocks.AIR);
        for (String out : List.of("waystones:warp_scroll", "waystones:return_scroll", "waystones:bound_scroll", "waystones:blank_scroll", "waystones:warp_stone",
                "waystones:warp_plate", "waystones:attuned_shard", "waystones:warp_dust", "waystones:sharestone", "waystones:red_sharestone", "waystones:portstone",
                "waystones:blue_portstone", "tombstone:tablet_of_recall", "tombstone:tablet_of_home", "tombstone:lost_tablet", "minecolonies:scroll_tp",
                "minecolonies:scroll_area_tp", "mekanism:portable_teleporter", "mekanism:module_teleportation_unit",
                "tombstone:tablet_of_guard", "tombstone:strange_tablet", "tombstone:voodoo_poppet", "tombstone:receptacle_of_soul", "tombstone:scroll_of_preservation",
                "tombstone:book_of_repairing", "tombstone:strange_scroll", "apotheosis:reforging_table", "apotheosis:augmenting_table", "apothic_enchanting:library",
                "apothic_enchanting:ender_library", "tombstone:dust_of_vanishing", "tombstone:smoke_ball", "tombstone:seeker_rod", "tombstone:gemstone_of_prayer",
                "tombstone:ankh_of_prayer", "tombstone:bone_scepter", "tombstone:lollipop", "tombstone:dark_marble", "tombstone:white_marble_stairs",
                "tombstone:grave_plate", "tombstone:decorative_tombstone", "tombstone:decorative_grave_cross", "tombstone:grave_dust", "tombstone:essence_of_undeath",
                "tombstone:thornveil", "tombstone:abandoned_grave", "apotheosis:gem", "apotheosis:gem_dust", "apotheosis:gem_fused_slate", "apotheosis:gem_cutting_table",
                "apotheosis:sigil_of_socketing", "apotheosis:sigil_of_unnaming")) {
            helper.assertTrue(RemovedBlocks.removed(ResourceLocation.parse(out)), out + " is out of the game");
        }
        for (String kept : List.of("waystones:waystone", "waystones:mossy_waystone", "waystones:sandy_waystone", "tombstone:grave_key", "tombstone:tombstone", "tombstone:grave_cross", "tombstone:subaraki_grave",
                "tombstone:flying_carpet", "tombstone:advancement_3",
                "apotheosis:salvaging_table", "apotheosis:common_material", "apotheosis:iron_upgrade_smithing_template", "mekanism:teleporter", "mekanism:teleportation_core", "hivecraft:waystone_fragment")) {
            helper.assertFalse(RemovedBlocks.removed(ResourceLocation.parse(kept)), kept + " stays");
        }
        helper.assertTrue(RemovedBlocks.unplaceable(ResourceLocation.parse("waystones:lime_sharestone")) && RemovedBlocks.unplaceable(ResourceLocation.parse("waystones:warp_plate"))
                && !RemovedBlocks.unplaceable(ResourceLocation.parse("waystones:waystone")), "sharestones, portstones and warp plates are not placed");
        helper.assertTrue(RemovedBlocks.unplaceable(ResourceLocation.parse("apotheosis:gem_cutting_table")) && RemovedBlocks.unplaceable(ResourceLocation.parse("tombstone:thornveil"))
                && !RemovedBlocks.unplaceable(ResourceLocation.parse("apotheosis:salvaging_table")) && !RemovedBlocks.unplaceable(ResourceLocation.parse("tombstone:abandoned_grave"))
                && !RemovedBlocks.unplaceable(ResourceLocation.parse("tombstone:grave_simple")), "the gem cutting table is not placed; the salvaging table and a player's graves are");
        if (ModList.get().isLoaded(WaystoneRules.WAYSTONES)) {
            var recipe = helper.getLevel().getServer().getRecipeManager().byKey(ResourceLocation.parse("hivecraft:waystone_from_fragments"));
            helper.assertTrue(recipe.isPresent() && recipe.get().value() instanceof com.whileytrue.hivecraft.hive.HandCraftedRecipe made
                    && made.getResultItem(helper.getLevel().registryAccess()).is(block("waystones:waystone").asItem()), "three fragments make a waystone, by hand alone");
        }
        helper.succeed();
    }

    /** A village stone is made mossy or leaves a fragment, the same for the same seed; a wild stone is slow to mine and drops fragments, or a new stone under silk touch. */
    @GameTest(template = "empty", batch = "waystones")
    public static void wildStonesAreThinnedAndMinedForFragments(GameTestHelper helper) {
        int kept = 0;
        for (int x = 0; x < 2000; x++) {
            BlockPos pos = new BlockPos(x * 37, 64, x * -11);
            boolean keep = WaystoneRules.kept(1234L, 0, pos, 50);
            helper.assertTrue(keep == WaystoneRules.kept(1234L, 0, pos, 50), "a stone's fate is the same every time it is asked");
            if (keep) kept++;
        }
        helper.assertTrue(kept > 850 && kept < 1150, "about half are kept at 50 in a hundred: " + kept);
        helper.assertTrue(WaystoneRules.kept(7L, 0, PLACE, 100) && !WaystoneRules.kept(7L, 0, PLACE, 0), "all at 100, none at 0");
        helper.assertTrue(WaystoneRules.percent("{\"world\": {\"village_waystones_kept\": 25}}") == 25 && WaystoneRules.percent("{\"world\": {\"village_waystones_kept\": 0}}") == 0,
                "the share kept is the setup's");
        helper.assertTrue(WaystoneRules.percent("") == HiveConfig.VILLAGE_WAYSTONES_KEPT.get() && WaystoneRules.percent("{\"world\": {}}") == HiveConfig.VILLAGE_WAYSTONES_KEPT.get(),
                "and the settings file's where a world's setup does not say");
        helper.assertTrue(WaystoneRules.FRAGMENT.get().defaultBlockState().getShape(helper.getLevel(), helper.absolutePos(PLACE)).max(net.minecraft.core.Direction.Axis.Y) < 1.0,
                "a fragment is smaller than a block");
        float speed = WaystoneRules.speed(5.0f, true, 30);
        helper.assertTrue(Math.abs(speed / 5.0f / 30 * 600 - 1) < 0.001 && Math.abs(WaystoneRules.speed(5.0f, false, 30) / 5.0f / 100 * 600 - 1) < 0.001,
                "600 ticks of mining break the stone, with the right tool or without");
        if (!ModList.get().isLoaded(WaystoneRules.WAYSTONES)) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(PLACE);
        Block plain = block("waystones:waystone"), mossy = block("waystones:mossy_waystone");
        try {
            // thinning
            stand(helper, plain, "player");
            helper.assertFalse(WaystoneRules.village(level.getBlockState(at)), "a stone a player placed is no village stone");
            WaystoneRules.thin(level, at, false);
            helper.assertTrue(level.getBlockState(at).is(plain), "and is left alone");
            clear(helper);
            stand(helper, plain, "village");
            helper.assertTrue(WaystoneRules.village(level.getBlockState(at)) && !WaystoneRules.village(level.getBlockState(at.above())), "a village stone is known by its lower half");
            WaystoneRules.thin(level, at, false);
            helper.assertTrue(level.getBlockState(at).is(WaystoneRules.FRAGMENT.get()) && level.getBlockState(at.above()).isAir(), "one that is not kept leaves a single fragment where it stood");
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "and drops nothing");
            clear(helper);
            stand(helper, plain, "village");
            WaystoneRules.thin(level, at, true);
            helper.assertTrue(level.getBlockState(at).is(mossy) && level.getBlockState(at.above()).is(mossy), "one that is kept is made mossy, both halves");
            helper.assertTrue(WaystoneRules.wild(level.getBlockState(at)) && helper.getEntities(EntityType.ITEM).isEmpty(), "and is a wild stone from then");

            // mining
            Player player = helper.makeMockPlayer(GameType.SURVIVAL);
            BlockState stone = level.getBlockState(at);
            float hardness = stone.getDestroySpeed(level, at);
            ItemStack iron = new ItemStack(Items.IRON_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, iron);
            helper.assertFalse(iron.isCorrectToolForDrops(stone), "an iron pickaxe is not the tool for a wild stone");
            Block.dropResources(stone, level, at, level.getBlockEntity(at), player, iron);
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "and gets nothing from it");
            int seconds = HiveConfig.WILD_WAYSTONE_SECONDS.get();
            helper.assertTrue(Math.abs(stone.getDestroyProgress(player, level, at) * seconds * 20 - 1) < 0.01, "and takes its " + seconds + " seconds all the same");
            ItemStack pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
            player.setItemInHand(InteractionHand.MAIN_HAND, pickaxe);
            helper.assertTrue(pickaxe.isCorrectToolForDrops(stone), "a diamond pickaxe is the right tool");
            helper.assertTrue(Math.abs(stone.getDestroyProgress(player, level, at) * seconds * 20 - 1) < 0.01, "and takes as long: " + stone.getDestroyProgress(player, level, at));
            helper.assertTrue(NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(player, block("waystones:waystone").defaultBlockState(), 8.0f, at)).getNewSpeed() == 8.0f && hardness > 0,
                    "a team's own stone is mined as it always was");

            Block.dropResources(stone, level, at, level.getBlockEntity(at), player, pickaxe);
            List<ItemEntity> dropped = helper.getEntities(EntityType.ITEM);
            helper.assertTrue(dropped.size() == 1 && dropped.get(0).getItem().is(WaystoneRules.FRAGMENT_ITEM.get()) && dropped.get(0).getItem().getCount() == WaystoneRules.FRAGMENTS,
                    "mined, it drops two fragments and no stone");
            helper.killAllEntities();
            ItemStack silk = new ItemStack(Items.DIAMOND_PICKAXE);
            silk.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
            if (level.getBlockEntity(at) instanceof net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase entity) entity.setSilkTouched(true); // as Waystones marks it
            Block.dropResources(stone, level, at, level.getBlockEntity(at), player, silk);
            dropped = helper.getEntities(EntityType.ITEM);
            helper.assertTrue(dropped.size() == 1 && dropped.get(0).getItem().is(mossy.asItem()) && dropped.get(0).getItem().getCount() == 1, "silk touch takes it whole");
            helper.assertTrue(dropped.get(0).getItem().getComponentsPatch().isEmpty(), "as a stone that carries nothing of where it stood");
            helper.assertFalse(level.getBlockEntity(at) instanceof net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase entity && entity.isSilkTouched(),
                    "and Waystones is told it was broken, so nobody who knew it can warp to it");
        } finally {
            clear(helper);
        }
        helper.succeed();
    }
}
