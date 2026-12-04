package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.salvage.GridTable;
import com.whileytrue.hivecraft.salvage.Salvaging;
import com.whileytrue.hivecraft.salvage.SalvagingPeripheral;
import dan200.computercraft.api.peripheral.IDynamicPeripheral;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.impl.Peripherals;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingMenu;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableTile;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** Apotheosis' salvaging table with a grid of its own: what pipes may do, what a computer is told, and the screen. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SalvagingTests {
    private SalvagingTests() {}

    private static int count(Map<Integer, Map<String, ?>> listed, String name) {
        int total = 0;
        for (Map<String, ?> one : listed.values()) {
            if (name.equals(one.get("name"))) total += ((Number) one.get("count")).intValue();
        }
        return total;
    }

    @GameTest(template = "empty")
    public static void aSalvagingTableKeepsItsGridForPipesAndComputers(GameTestHelper helper) {
        if (!ModList.get().isLoaded(Salvaging.MOD_ID)) {
            helper.succeed();
            return;
        }
        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("apotheosis:salvaging_table")));
        SalvagingTableTile table = helper.getBlockEntity(at);
        helper.assertTrue(table instanceof GridTable, "the table has a grid of its own");
        IItemHandler top = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(at), Direction.UP);
        IItemHandler bottom = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(at), Direction.DOWN);
        helper.assertTrue(top != null && top.getSlots() == 18, "twelve grid slots and six of output");

        // in: only what can be salvaged, one a slot, only into the grid
        helper.assertTrue(ItemHandlerHelper.insertItem(top, new ItemStack(Items.DIRT, 4), false).getCount() == 4, "dirt cannot be salvaged, so a pipe cannot put it in");
        helper.assertFalse(top.isItemValid(0, new ItemStack(Items.DIRT)), "nor is it valid for the grid");
        helper.assertTrue(top.insertItem(0, new ItemStack(Items.IRON_CHESTPLATE), false).isEmpty(), "an iron chestplate goes into the grid");
        helper.assertTrue(top.insertItem(0, new ItemStack(Items.IRON_CHESTPLATE), false).getCount() == 1, "a slot of the grid takes one item");
        helper.assertTrue(top.insertItem(12, new ItemStack(Items.IRON_CHESTPLATE), false).getCount() == 1, "nothing is put into the output");
        helper.assertTrue(ItemHandlerHelper.insertItem(top, new ItemStack(Items.IRON_CHESTPLATE), false).isEmpty(), "a second one finds the next slot");
        helper.assertTrue(top.getStackInSlot(0).is(Items.IRON_CHESTPLATE) && top.getStackInSlot(1).is(Items.IRON_CHESTPLATE), "and both are there to see");
        helper.assertTrue(top.extractItem(0, 1, false).isEmpty(), "a pipe cannot take from the grid");
        helper.assertTrue(table.saveWithoutMetadata(helper.getLevel().registryAccess()).contains(Salvaging.GRID_TAG), "the grid is saved with the block");

        // the screen shows the same grid, and closing it leaves the items where they are
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        SalvagingMenu menu = new SalvagingMenu(0, player.getInventory(), helper.absolutePos(at));
        helper.assertTrue(menu.getSlot(0).getItem().is(Items.IRON_CHESTPLATE), "the screen's first slot is the grid's first slot");
        menu.removed(player);
        helper.assertTrue(top.getStackInSlot(0).is(Items.IRON_CHESTPLATE), "closing the screen leaves the grid alone");
        helper.assertFalse(player.getInventory().contains(new ItemStack(Items.IRON_CHESTPLATE)), "and hands nothing back");

        // a wired modem on the table gives a computer the inventory methods and ours
        IPeripheral seen = Peripherals.getGenericPeripheral(helper.getLevel(), helper.absolutePos(at), Direction.NORTH, table);
        helper.assertTrue(seen instanceof IDynamicPeripheral, "the table is a peripheral: " + seen);
        List<String> methods = List.of(((IDynamicPeripheral) seen).getMethodNames());
        helper.assertTrue(methods.containsAll(List.of("salvageGrid", "listGrid", "listOutput", "list", "getItemDetail")), "its methods: " + methods);
        helper.assertTrue(seen.getAdditionalTypes().contains("salvaging_table"), "its types: " + seen.getType() + " " + seen.getAdditionalTypes());

        // a computer: read the left, salvage, read the right
        helper.assertTrue(count(SalvagingPeripheral.listGrid(table), "minecraft:iron_chestplate") == 2, "listGrid: " + SalvagingPeripheral.listGrid(table));
        helper.assertTrue(SalvagingPeripheral.listOutput(table).isEmpty(), "nothing salvaged yet");
        Map<String, Object> did = SalvagingPeripheral.salvageGrid(table);
        helper.assertTrue(did.get("salvaged").equals(2) && did.get("waiting").equals(0), "salvageGrid: " + did);
        helper.assertTrue(SalvagingPeripheral.listGrid(table).isEmpty(), "the grid is empty after it");
        int ingots = count(SalvagingPeripheral.listOutput(table), "minecraft:iron_ingot");
        helper.assertTrue(ingots >= 2 && ingots <= 6, "two chestplates make 2 to 6 ingots: " + SalvagingPeripheral.listOutput(table));

        // out: a pipe on any side takes the output
        int taken = 0;
        for (int slot = 0; slot < bottom.getSlots(); slot++) taken += bottom.extractItem(slot, 64, false).getCount();
        helper.assertTrue(taken == ingots, "a pipe takes all " + ingots + " ingots out: " + taken);
        helper.assertTrue(SalvagingPeripheral.listOutput(table).isEmpty(), "and the output is empty again");

        // no room on the right: the item waits in the grid
        GridTable grids = (GridTable) table;
        for (int slot = 0; slot < 6; slot++) grids.hivecraft$output().setStackInSlot(slot, new ItemStack(Items.COBBLESTONE, 64));
        helper.assertTrue(ItemHandlerHelper.insertItem(top, new ItemStack(Items.IRON_CHESTPLATE), false).isEmpty(), "a full output does not stop the grid filling");
        did = SalvagingPeripheral.salvageGrid(table);
        helper.assertTrue(did.get("salvaged").equals(0) && did.get("waiting").equals(1), "nothing is salvaged into a full output: " + did);
        helper.assertTrue(count(SalvagingPeripheral.listGrid(table), "minecraft:iron_chestplate") == 1, "and the chestplate is still in the grid");

        HiveKit.LOG.info("CHECKED: a salvaging table keeps its grid, takes only what it can salvage, salvages for a computer and gives its output to pipes");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void redstoneSalvagesTheGrid(GameTestHelper helper) {
        if (!ModList.get().isLoaded(Salvaging.MOD_ID)) {
            helper.succeed();
            return;
        }
        BlockPos at = new BlockPos(1, 1, 1);
        BlockPos beside = new BlockPos(2, 1, 1);
        helper.setBlock(at, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("apotheosis:salvaging_table")));
        SalvagingTableTile table = helper.getBlockEntity(at);
        IItemHandler slots = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(at), Direction.UP);
        ItemStack chestplate = new ItemStack(Items.IRON_CHESTPLATE);

        helper.assertTrue(slots.insertItem(0, chestplate.copy(), false).isEmpty(), "a chestplate in the grid");
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(count(SalvagingPeripheral.listGrid(table), "minecraft:iron_chestplate") == 1, "without redstone it waits");
            // a signal arriving is the pulse: one salvage, at once
            helper.setBlock(beside, net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK);
            helper.assertTrue(SalvagingPeripheral.listGrid(table).isEmpty(), "a redstone signal arriving salvages the grid");
            helper.assertTrue(count(SalvagingPeripheral.listOutput(table), "minecraft:iron_ingot") >= 1, "into the output");
            // and while it stays, what comes in later is salvaged without anything else happening
            helper.assertTrue(slots.insertItem(0, chestplate.copy(), false).isEmpty(), "a second chestplate while the signal is on");
        });
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(SalvagingPeripheral.listGrid(table).isEmpty(), "a signal that stays salvages every second");
            helper.setBlock(beside, net.minecraft.world.level.block.Blocks.AIR);
            helper.assertTrue(slots.insertItem(0, chestplate.copy(), false).isEmpty(), "a third chestplate with the signal gone");
        });
        helper.runAfterDelay(100, () -> {
            helper.assertTrue(count(SalvagingPeripheral.listGrid(table), "minecraft:iron_chestplate") == 1, "with the signal gone it waits again");
            HiveKit.LOG.info("CHECKED: a redstone pulse salvages a table's grid once and a signal that stays salvages every second");
            helper.succeed();
        });
    }
}
