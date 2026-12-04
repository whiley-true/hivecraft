package com.whileytrue.hivecraft.turtle;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.TurtleAnimation;
import dan200.computercraft.api.turtle.TurtleSide;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * What a recharging turtle's program calls. {@code where} is {@code "front"} (the default),
 * {@code "up"}, {@code "down"} or {@code "self"}: the computer or turtle there, or this turtle.
 *
 * <ul>
 * <li>{@code getBattery([where])}: a table (name, tier, energy, capacity) for the battery in it,
 * nil when it has none; nil and a reason when nothing battery powered is there.</li>
 * <li>{@code swap([where], [slot])}: the battery in it and one battery of the slot (the selected
 * slot by default) change places. An empty slot just takes the battery out; a device without a
 * battery just gets one. true, or false and a reason; nothing moves on false.</li>
 * </ul>
 */
public final class RechargerPeripheral implements IPeripheral {
    private static final String ADVANCED_TURTLE = "computercraft:turtle_advanced";

    private final ITurtleAccess turtle;
    private final TurtleSide side;

    public RechargerPeripheral(ITurtleAccess turtle, TurtleSide side) {
        this.turtle = turtle;
        this.side = side;
    }

    @Override
    public String getType() {
        return "recharger";
    }

    @Override
    public boolean equals(IPeripheral other) {
        return other instanceof RechargerPeripheral that && that.turtle == turtle && that.side == side;
    }

    @LuaFunction(mainThread = true)
    public final Object[] getBattery(Optional<String> where) throws LuaException {
        BlockPos pos = target(turtle, where.orElse("front"));
        String refusal = refusal(turtle);
        if (refusal != null) return new Object[]{null, refusal};
        BlockEntity device = Batteries.deviceAt(turtle.getLevel(), pos);
        if (device == null) return new Object[]{null, NOTHING_THERE};
        ItemStack battery = Batteries.installed(device);
        Map<String, Object> described = Batteries.isBattery(battery) ? Batteries.describe(battery) : null;
        return new Object[]{described};
    }

    @LuaFunction(mainThread = true)
    public final Object[] swap(Optional<String> where, Optional<Integer> slot) throws LuaException {
        int size = turtle.getInventory().getContainerSize();
        int index = slot.map(given -> given - 1).orElse(turtle.getSelectedSlot());
        if (index < 0 || index >= size) throw new LuaException("Slot number " + (index + 1) + " out of range");
        String problem = swap(turtle, target(turtle, where.orElse("front")), index);
        if (problem != null) return new Object[]{false, problem};
        turtle.playAnimation(side == TurtleSide.LEFT ? TurtleAnimation.SWING_LEFT_TOOL : TurtleAnimation.SWING_RIGHT_TOOL);
        return new Object[]{true};
    }

    private static final String NOTHING_THERE = "No battery powered computer or turtle there";

    /** Where a `where` points, from the turtle; its own place for "self". */
    public static BlockPos target(ITurtleAccess turtle, String where) throws LuaException {
        BlockPos here = turtle.getPosition();
        return switch (where) {
            case "front" -> here.relative(turtle.getDirection());
            case "up", "top" -> here.above();
            case "down", "bottom" -> here.below();
            case "self" -> here;
            default -> throw new LuaException("Expected front, up, down or self, got " + where);
        };
    }

    /** The recipe only takes an advanced turtle; an upgrade moved to another kind does nothing. */
    private static String refusal(ITurtleAccess turtle) {
        var block = turtle.getLevel().getBlockState(turtle.getPosition()).getBlock();
        boolean advanced = ADVANCED_TURTLE.equals(BuiltInRegistries.BLOCK.getKey(block).toString());
        return advanced ? null : "The recharger only works on an advanced turtle";
    }

    /**
     * Changes the battery of the device at `pos` for one battery of the turtle's slot `index`
     * (0-based). Returns null when done, else why not; nothing has moved then.
     */
    public static String swap(ITurtleAccess turtle, BlockPos pos, int index) {
        String refusal = refusal(turtle);
        if (refusal != null) return refusal;
        BlockEntity device = Batteries.deviceAt(turtle.getLevel(), pos);
        if (device == null) return NOTHING_THERE;

        Container inventory = turtle.getInventory();
        ItemStack offered = inventory.getItem(index);
        if (!offered.isEmpty() && !Batteries.isBattery(offered)) return "Slot " + (index + 1) + " does not hold a battery";
        ItemStack installed = Batteries.installed(device);
        if (offered.isEmpty() && installed.isEmpty()) return "No battery to swap";

        // The battery coming out goes where the one going in was; from a stack of them, elsewhere.
        int into = index;
        if (!installed.isEmpty() && offered.getCount() > 1) {
            into = roomFor(inventory, installed, index);
            if (into < 0) return "No space for the battery taken out";
        }

        Batteries.install(device, offered.isEmpty() ? ItemStack.EMPTY : offered.copyWithCount(1));
        if (!offered.isEmpty()) {
            ItemStack left = offered.copy();
            left.shrink(1);
            inventory.setItem(index, left);
        }
        if (!installed.isEmpty()) {
            ItemStack there = inventory.getItem(into);
            if (there.isEmpty()) {
                inventory.setItem(into, installed);
            } else {
                ItemStack more = there.copy();
                more.grow(1);
                inventory.setItem(into, more);
            }
        }
        inventory.setChanged();
        return null;
    }

    /** A slot other than `avoid` that takes one more of `stack`: a matching stack first, then an empty slot; -1 for none. */
    private static int roomFor(Container inventory, ItemStack stack, int avoid) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack in = inventory.getItem(i);
            if (i != avoid && !in.isEmpty() && in.getCount() < in.getMaxStackSize() && ItemStack.isSameItemSameComponents(in, stack)) return i;
        }
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (i != avoid && inventory.getItem(i).isEmpty()) return i;
        }
        return -1;
    }
}
