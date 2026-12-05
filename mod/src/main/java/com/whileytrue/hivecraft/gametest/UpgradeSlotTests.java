package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import dan200.computercraft.api.turtle.TurtleSide;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The upgrade slot of a turtle's screen, clicked with a whole stack of an upgrade item. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class UpgradeSlotTests {
    private UpgradeSlotTests() {}

    /** CC: Tweaked 1.121.0 threw "must be of size 1" here, which closed the game. */
    @GameTest(template = "empty")
    public static void aStackOfModemsOnTheUpgradeSlotTakesOne(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        Container upgrades = new SimpleContainer(2);
        Slot slot = (Slot) Class.forName("dan200.computercraft.shared.turtle.inventory.UpgradeSlot")
                .getConstructor(Container.class, HolderLookup.Provider.class, TurtleSide.class, int.class, int.class, int.class)
                .newInstance(upgrades, registries, TurtleSide.LEFT, 0, 0, 0);

        Item modem = BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:wireless_modem_advanced"));
        helper.assertTrue(modem != Items.AIR, "the ender modem is an item of this pack");

        helper.assertTrue(slot.mayPlace(new ItemStack(modem, 1)), "one ender modem fits the slot");
        ItemStack cursor = new ItemStack(modem, 8);
        helper.assertTrue(slot.mayPlace(cursor), "so does a stack of eight, without a crash");
        helper.assertFalse(slot.mayPlace(new ItemStack(Items.DIRT, 8)), "a stack of dirt is still no upgrade");

        ItemStack left = slot.safeInsert(cursor, 1);
        helper.assertTrue(left.getCount() == 7 && slot.getItem().getCount() == 1, "a right click puts one in and leaves seven: " + left + " / " + slot.getItem());
        ItemStack again = slot.safeInsert(left);
        helper.assertTrue(again.getCount() == 7, "a full slot takes no more: " + again);
        HiveKit.LOG.info("CHECKED: a stack of modems on the upgrade slot takes one");
        helper.succeed();
    }
}
