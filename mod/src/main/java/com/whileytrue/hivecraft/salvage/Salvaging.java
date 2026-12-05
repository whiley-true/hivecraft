package com.whileytrue.hivecraft.salvage;

import dan200.computercraft.api.ComputerCraftAPI;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingMenu;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Apotheosis' salvaging table, made to work with pipes and computers.
 *
 * <p>As Apotheosis has it the table keeps nothing on the left: the twelve slots there belong to the
 * screen of whoever has it open, and an item a pipe puts in is salvaged on the spot (at the best
 * yield there is) without ever being seen in them. Here the table keeps those twelve slots itself.
 * A pipe can put an item in one only when the item can be salvaged, and one item a slot as in the
 * screen; it stays there until the button in the screen or a computer's {@code salvageGrid} turns
 * it into what a player would have got; and a pipe takes only what is on the right. Every side of
 * the block is the same: in goes to the grid, out comes from the output.
 *
 * <p>Redstone works the button too: a signal arriving salvages the grid once, so a pulse is one
 * salvage, and a signal that stays salvages again every second ({@link #REDSTONE_TICKS}) for as
 * long as it is there, which also picks up an item that had to wait for room on the right.
 *
 * <p>The one place besides the three {@code Salvaging*Mixin}s and {@link SalvagingPeripheral} that
 * touches Apotheosis' and Placebo's classes, so the mod still loads without them. Written against
 * Apotheosis 8.3.6 and Placebo 9.8.1.
 */
public final class Salvaging {
    private Salvaging() {}

    public static final String MOD_ID = "apotheosis";
    public static final String TABLE = "dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableTile";
    public static final String MENU = "dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingMenu";
    public static final String BLOCK = "dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableBlock";
    /** Where the grid is kept in the block's data, beside Apotheosis' own {@code output}. */
    public static final String GRID_TAG = "hivecraft_grid";
    public static final int GRID_SLOTS = 12;
    public static final String POWERED_TAG = "hivecraft_powered";
    /** How often a table with a redstone signal that stays on salvages its grid. */
    public static final int REDSTONE_TICKS = 20;

    /** The grid of one table: one item a slot, and the block is saved when it changes. */
    public static InternalItemHandler newGrid(BlockEntity table) {
        return new InternalItemHandler(GRID_SLOTS) {
            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }

            @Override
            protected void onContentsChanged(int slot) {
                table.setChanged();
            }
        };
    }

    /** Called once at start, when Apotheosis is there: computers get {@link SalvagingPeripheral}'s methods on a table. */
    public static void registerPeripheral() {
        ComputerCraftAPI.registerGenericSource(new SalvagingPeripheral());
    }

    public static boolean canSalvage(Level level, ItemStack stack) {
        return level != null && !stack.isEmpty() && !SalvagingMenu.findMatch(level, stack).isEmpty();
    }

    /** What a salvage did: how many items of the grid it turned into output, and how many it had to leave. */
    public record Result(int salvaged, int waiting) {}

    /**
     * Salvages every item in the grid, as the button in the screen does, but an item whose output
     * does not all fit on the right stays where it is (the button hands the rest to the player; a
     * computer has no one to hand it to).
     */
    public static Result salvageGrid(BlockEntity table) {
        Level level = table.getLevel();
        if (level == null || level.isClientSide || !(table instanceof GridTable grids)) return new Result(0, 0);
        InternalItemHandler grid = grids.hivecraft$grid();
        InternalItemHandler output = grids.hivecraft$output();
        int salvaged = 0;
        int waiting = 0;
        for (int slot = 0; slot < grid.getSlots(); slot++) {
            ItemStack stack = grid.getStackInSlot(slot);
            if (stack.isEmpty()) continue;
            if (!canSalvage(level, stack)) {
                waiting++;
                continue;
            }
            List<ItemStack> made = SalvagingMenu.salvageItem(level, stack);
            if (!fits(output, made)) {
                waiting++;
                continue;
            }
            grid.setStackInSlot(slot, ItemStack.EMPTY);
            for (ItemStack one : made) putIn(output, one);
            salvaged++;
        }
        if (salvaged > 0) table.setChanged();
        return new Result(salvaged, waiting);
    }

    /**
     * The table's redstone signal may have changed (a neighbour changed, or the table was just
     * placed): one that has arrived salvages the grid now and starts the once-a-second look.
     */
    public static void redstoneChanged(Level level, BlockPos pos, Block block) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof GridTable table)) return;
        boolean powered = level.hasNeighborSignal(pos);
        if (powered == table.hivecraft$powered()) return;
        table.hivecraft$powered(powered);
        if (powered) {
            salvageGrid((BlockEntity) table);
            level.scheduleTick(pos, block, REDSTONE_TICKS);
        }
    }

    /** The once-a-second look of a table whose signal stayed on; it ends when the signal has gone. */
    public static void redstoneTick(ServerLevel level, BlockPos pos, Block block) {
        if (!level.hasNeighborSignal(pos) || !(level.getBlockEntity(pos) instanceof GridTable table)) return;
        salvageGrid((BlockEntity) table);
        level.scheduleTick(pos, block, REDSTONE_TICKS);
    }

    private static ItemStack putIn(IItemHandler into, ItemStack stack) {
        ItemStack left = stack.copy();
        for (int slot = 0; slot < into.getSlots() && !left.isEmpty(); slot++) left = into.insertItem(slot, left, false);
        return left;
    }

    /** Whether all of `stacks` go into `output` together: tried on a copy, since each takes room from the next. */
    private static boolean fits(IItemHandler output, List<ItemStack> stacks) {
        ItemStackHandler copy = new ItemStackHandler(output.getSlots());
        for (int slot = 0; slot < output.getSlots(); slot++) copy.setStackInSlot(slot, output.getStackInSlot(slot).copy());
        for (ItemStack stack : stacks) {
            if (!putIn(copy, stack).isEmpty()) return false;
        }
        return true;
    }

    /** A table that is broken drops its grid; Apotheosis drops the output. */
    public static void dropGrid(Level level, BlockPos pos, GridTable table) {
        InternalItemHandler grid = table.hivecraft$grid();
        for (int slot = 0; slot < grid.getSlots(); slot++) {
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, grid.getStackInSlot(slot));
        }
    }

    /**
     * What pipes, hoppers and a computer's {@code list()} see of a table: slots 1 to 12 are the
     * grid (in only, and only what can be salvaged), 13 to 18 the output (out only).
     */
    public static final class Handler implements IItemHandler {
        private final BlockEntity tile;
        private final GridTable table;

        public Handler(BlockEntity tile, GridTable table) {
            this.tile = tile;
            this.table = table;
        }

        @Override
        public int getSlots() {
            return GRID_SLOTS + table.hivecraft$output().getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot < GRID_SLOTS ? table.hivecraft$grid().getStackInSlot(slot) : table.hivecraft$output().getStackInSlot(slot - GRID_SLOTS);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot >= GRID_SLOTS || !canSalvage(tile.getLevel(), stack)) return stack;
            return table.hivecraft$grid().insertItem(slot, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot < GRID_SLOTS ? ItemStack.EMPTY : table.hivecraft$output().extractItem(slot - GRID_SLOTS, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot < GRID_SLOTS ? 1 : table.hivecraft$output().getSlotLimit(slot - GRID_SLOTS);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < GRID_SLOTS && canSalvage(tile.getLevel(), stack);
        }
    }
}
