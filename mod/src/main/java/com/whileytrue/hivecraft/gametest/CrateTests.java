package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.crate.CrateBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/** The crates: how much each holds, that pipes can reach it, that it keeps and drops what it holds. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CrateTests {
    private CrateTests() {}

    @GameTest(template = "empty")
    public static void aSmallCrateHoldsFourStacksAndACrateNine(GameTestHelper helper) {
        check(helper, new BlockPos(0, 1, 0), HiveKit.SMALL_CRATE.get(), 4, "small_crate");
        check(helper, new BlockPos(2, 1, 0), HiveKit.CRATE.get(), 9, "crate");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, BlockPos where, Block block, int slots, String id) {
        helper.setBlock(where, block);
        BlockPos at = helper.absolutePos(where);
        CrateBlockEntity crate = helper.getBlockEntity(where);
        helper.assertTrue(crate.getContainerSize() == slots, id + " has " + crate.getContainerSize() + " slots, wanted " + slots);

        // what a pipe or a turtle sees, from the side and from below
        for (Direction side : new Direction[] {Direction.NORTH, Direction.DOWN}) {
            IItemHandler handler = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, at, side);
            helper.assertTrue(handler != null && handler.getSlots() == slots, id + " offers its slots on " + side);
        }
        IItemHandler handler = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, at, Direction.UP);
        int refused = 0;
        for (int stack = 0; stack < slots + 2; stack++) {
            ItemStack left = new ItemStack(Items.CHARCOAL, 64);
            for (int slot = 0; slot < handler.getSlots() && !left.isEmpty(); slot++) left = handler.insertItem(slot, left, false);
            refused += left.getCount();
        }
        helper.assertTrue(refused == 128, id + " takes " + slots + " stacks and refuses the rest: refused " + refused);
        helper.assertTrue(helper.getLevel().getBlockState(at).getAnalogOutputSignal(helper.getLevel(), at) == 15, "a full " + id + " reads 15 on a comparator");

        // saved and read back
        CompoundTag saved = crate.saveWithoutMetadata(helper.getLevel().registryAccess());
        CrateBlockEntity again = new CrateBlockEntity(at, block.defaultBlockState());
        again.loadWithComponents(saved, helper.getLevel().registryAccess());
        helper.assertTrue(again.countItem(Items.CHARCOAL) == slots * 64, id + " keeps its items through a save: " + again.countItem(Items.CHARCOAL));

        // the recipe is there and makes this block
        var recipe = helper.getLevel().getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(HiveKit.MOD_ID, id));
        helper.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(helper.getLevel().registryAccess()).is(block.asItem()), id + " has its recipe");

        // broken, it spills what it held
        helper.setBlock(where, Blocks.AIR);
        int spilled = helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(1.5)).stream()
                .filter(e -> e.getItem().is(Items.CHARCOAL)).mapToInt(e -> e.getItem().getCount()).sum();
        helper.assertTrue(spilled == slots * 64, "a removed " + id + " drops its " + (slots * 64) + " charcoal: " + spilled);
        helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(3)).forEach(e -> e.discard());
        HiveKit.LOG.info("CHECKED: the {} holds {} stacks, is reachable by pipes, saves, drops its items and has a recipe", id, slots);
    }
}
