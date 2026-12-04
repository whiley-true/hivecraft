package com.whileytrue.hivecraft.backpack;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.items.IItemHandler;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;

/**
 * What is inside the Sophisticated Backpacks a player has on them, worn or carried (the mod's own walk
 * over main inventory, armour, offhand and Curios). A backpack inside another backpack is not looked
 * into. Entered only when Sophisticated Backpacks is loaded; it needs nothing of CC: Tweaked.
 */
public final class BackpackContents {
    private BackpackContents() {
    }

    /** How many of an item are in the backpacks on a player. */
    public static int count(Player player, Item item) {
        int[] count = {0};
        PlayerInventoryProvider.get().runOnBackpacks(player, (stack, handlerName, identifier, slot) -> {
            IItemHandler items = BackpackWrapper.fromStack(stack).getInventoryHandler();
            for (int each = 0; each < items.getSlots(); each++) {
                if (items.getStackInSlot(each).is(item)) count[0] += items.getStackInSlot(each).getCount();
            }
            return false; // keep going
        });
        return count[0];
    }
}
