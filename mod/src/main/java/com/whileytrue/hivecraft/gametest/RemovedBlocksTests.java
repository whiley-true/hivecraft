package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.world.RemovedBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

/** world/RemovedBlocks: a removed block (the command computer here) cannot be placed; a pocket computer cannot go on a lectern. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RemovedBlocksTests {
    private RemovedBlocksTests() {}

    /**
     * The placing event the game fires once a player has put a block down, posted here as the game would.
     * Not placed through the item: CC: Tweaked already refuses a command computer to a test player who is
     * no operator, so that would pass without the rule. Mekanism is not in the test runs (its blocks need
     * a player profile the test server lacks), so the QIO blocks are tried only where it is; they take the
     * same path through the same rule.
     */
    @GameTest(template = "empty")
    public static void removedBlocksCannotBePlaced(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        String[] ids = ModList.get().isLoaded("mekanism")
                ? new String[] {"computercraft:computer_command", "advancedperipherals:me_bridge", "mekanism:qio_drive_array", "mekanism:qio_dashboard",
                        "mekanism:qio_importer", "mekanism:qio_exporter", "mekanism:qio_redstone_adapter"}
                : new String[] {"computercraft:computer_command", "advancedperipherals:me_bridge"};
        for (int i = 0; i < ids.length; i++) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(ids[i]));
            helper.assertFalse(block == Blocks.AIR, ids[i] + " is not registered");
            helper.assertTrue(placingRefused(helper, player, new BlockPos(i, 2, 0), block), ids[i] + " could be placed");
        }
        helper.assertFalse(placingRefused(helper, player, new BlockPos(0, 2, 2), Blocks.COBBLESTONE), "cobblestone was refused too");
        helper.succeed();
    }

    private static boolean placingRefused(GameTestHelper helper, Player player, BlockPos where, Block block) {
        BlockPos at = helper.absolutePos(where);
        BlockSnapshot before = BlockSnapshot.create(helper.getLevel().dimension(), helper.getLevel(), at);
        helper.setBlock(where, block);
        return NeoForge.EVENT_BUS.post(new BlockEvent.EntityPlaceEvent(before, Blocks.STONE.defaultBlockState(), player)).isCanceled();
    }

    /** Refined Storage is not in the test runs, so its ids are checked against the rule itself: every colour of the
     *  autocrafting monitor and wireless transmitter is refused, and the blocks the pack keeps are not. */
    @GameTest(template = "empty")
    public static void refinedStoragesWaysRoundTheAppCannotBePlaced(GameTestHelper helper) {
        for (String id : new String[] {"refinedstorage:autocrafting_monitor", "refinedstorage:red_autocrafting_monitor",
                "refinedstorage:wireless_transmitter", "refinedstorage:light_gray_wireless_transmitter", "mekanism:creative_bin",
                "refinedstorage:creative_controller", "refinedstorage:black_creative_controller",
                "refinedstorage:creative_storage_block", "refinedstorage:creative_fluid_storage_block",
                "refinedstorage:creative_portable_grid", "refinedstorage_mekanism_integration:creative_chemical_storage_block",
                "create:creative_motor", "create:creative_crate", "create:creative_fluid_tank"}) {
            helper.assertTrue(RemovedBlocks.unplaceable(ResourceLocation.parse(id)), id + " could be placed");
        }
        for (String id : new String[] {"refinedstorage:autocrafter", "refinedstorage:pattern_grid", "refinedstorage:grid",
                "refinedstorage:network_transmitter", "refinedstorage:network_receiver", "refinedstorage:autocrafter_manager",
                "refinedstorage:controller", "refinedstorage:red_controller", "refinedstorage:1k_storage_block",
                "refinedstorage:portable_grid", "refinedstorage_mekanism_integration:64b_chemical_storage_block",
                "mekanism:quantum_entangloporter"}) {
            helper.assertFalse(RemovedBlocks.unplaceable(ResourceLocation.parse(id)), id + " was refused");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPocketComputerDoesNotGoOnALectern(GameTestHelper helper) {
        BlockPos lectern = new BlockPos(1, 2, 1);
        helper.setBlock(lectern, Blocks.LECTERN);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:pocket_computer_normal"))));
        BlockPos at = helper.absolutePos(lectern);
        var event = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, at, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
        helper.assertTrue(event.isCanceled(), "using a pocket computer on a lectern was not refused");
        helper.assertBlockPresent(Blocks.LECTERN, lectern);
        helper.succeed();
    }

    /**
     * A removed item (the command computer here; Refined Storage is not in the test runs) is deleted from a
     * player's inventory, offhand and cursor and from an item handler such as Curios' slots, and never lands
     * as a dropped item; anything else is left. The autocrafting upgrade and creative controllers are checked
     * against the rule.
     */
    @GameTest(template = "empty")
    public static void removedItemsAreTakenOutEntirely(GameTestHelper helper) {
        ItemStack command = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:computer_command")));
        helper.assertFalse(command.isEmpty(), "computercraft:computer_command is not registered");
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.getInventory().setItem(0, command.copy());
        player.getInventory().setItem(1, new ItemStack(Blocks.COBBLESTONE, 5));
        player.setItemInHand(InteractionHand.OFF_HAND, command.copy());
        player.containerMenu.setCarried(command.copy());
        helper.assertTrue(RemovedBlocks.purge(player) == 3, "not every command computer was taken");
        helper.assertTrue(player.getInventory().getItem(0).isEmpty(), "the command computer stayed in the inventory");
        helper.assertTrue(player.getOffhandItem().isEmpty(), "the command computer stayed in the offhand");
        helper.assertTrue(player.containerMenu.getCarried().isEmpty(), "the command computer stayed on the cursor");
        helper.assertTrue(player.getInventory().getItem(1).getCount() == 5, "cobblestone was taken too");

        player.setItemInHand(InteractionHand.MAIN_HAND, command.copy());
        BlockPos floor = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.assertTrue(CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, floor,
                new BlockHitResult(Vec3.atCenterOf(floor), Direction.UP, floor, false)).isCanceled(), "a removed item was used on a block");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        ItemStackHandler worn = new ItemStackHandler(2);
        worn.setStackInSlot(0, command.copy());
        worn.setStackInSlot(1, new ItemStack(Blocks.COBBLESTONE));
        helper.assertTrue(RemovedBlocks.purge(worn) == 1 && worn.getStackInSlot(0).isEmpty() && !worn.getStackInSlot(1).isEmpty(),
                "an item handler was not cleared of the command computer alone");

        Vec3 at = Vec3.atCenterOf(helper.absolutePos(new BlockPos(1, 2, 1)));
        helper.assertFalse(helper.getLevel().addFreshEntity(new ItemEntity(helper.getLevel(), at.x, at.y, at.z, command.copy())),
                "a dropped command computer landed");
        helper.assertTrue(helper.getLevel().addFreshEntity(new ItemEntity(helper.getLevel(), at.x, at.y, at.z, new ItemStack(Blocks.COBBLESTONE))),
                "dropped cobblestone did not land");

        for (String id : new String[] {"refinedstorage:autocrafting_upgrade", "refinedstorage:creative_controller",
                "refinedstorage:lime_creative_controller", "refinedstorage:wireless_grid", "refinedstorage:creative_wireless_grid",
                "refinedstorage:creative_range_upgrade", "refinedstorage:creative_storage_disk", "refinedstorage:creative_fluid_storage_disk",
                "refinedstorage_mekanism_integration:creative_chemical_storage_disk",
                "refinedstorage_quartz_arsenal:creative_wireless_crafting_grid", "create:creative_blaze_cake",
                "create:handheld_worldshaper", "railcraft:creative_locomotive"}) {
            helper.assertTrue(RemovedBlocks.removed(ResourceLocation.parse(id)), id + " is not taken out");
        }
        for (String id : new String[] {"refinedstorage:speed_upgrade", "refinedstorage:range_upgrade", "refinedstorage:controller",
                "refinedstorage:grid", "refinedstorage:1k_storage_disk", "refinedstorage_mekanism_integration:64b_chemical_storage_disk",
                "create:fluid_tank", "create:item_vault", "create:blaze_cake", "railcraft:steam_locomotive"}) {
            helper.assertFalse(RemovedBlocks.removed(ResourceLocation.parse(id)), id + " is taken out");
        }
        helper.assertTrue(RemovedBlocks.removedEntity(ResourceLocation.parse("railcraft:creative_locomotive")), "a creative locomotive can join a world");
        helper.assertFalse(RemovedBlocks.removedEntity(ResourceLocation.parse("railcraft:steam_locomotive")), "a steam locomotive cannot join a world");
        helper.succeed();
    }
}
