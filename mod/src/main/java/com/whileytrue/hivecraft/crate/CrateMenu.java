package com.whileytrue.hivecraft.crate;

import com.whileytrue.hivecraft.HiveKit;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** A crate's screen: its square of slots, centred where a dispenser has its nine, over the player's inventory. */
public final class CrateMenu extends AbstractContainerMenu {
    private final int side;
    private final Container crate;

    /** The client's half of a screen the server opened. */
    public static CrateMenu small(int id, Inventory inventory) {
        return new CrateMenu(2, id, inventory, new SimpleContainer(4));
    }

    public static CrateMenu crate(int id, Inventory inventory) {
        return new CrateMenu(3, id, inventory, new SimpleContainer(9));
    }

    public CrateMenu(int side, int id, Inventory inventory, Container crate) {
        super((side == 2 ? HiveKit.SMALL_CRATE_MENU : HiveKit.CRATE_MENU).get(), id);
        checkContainerSize(crate, side * side);
        this.side = side;
        this.crate = crate;
        crate.startOpen(inventory.player);
        for (int row = 0; row < side; row++) {
            for (int col = 0; col < side; col++) addSlot(new Slot(crate, col + row * side, left(side) + col * 18, top(side) + row * 18));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 84 + row * 18));
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, 142));
    }

    public int side() {
        return side;
    }

    /** Where the first slot sits: a dispenser's first slot is at 62, 17 and a smaller square is centred in its place. */
    public static int left(int side) {
        return 62 + (3 - side) * 9;
    }

    public static int top(int side) {
        return 17 + (3 - side) * 9;
    }

    @Override
    public boolean stillValid(Player player) {
        return crate.stillValid(player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        int own = side * side;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (index < own) {
            if (!moveItemStackTo(stack, own, slots.size(), true)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 0, own, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        return before;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        crate.stopOpen(player);
    }
}
