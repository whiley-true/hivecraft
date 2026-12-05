package com.whileytrue.hivecraft.salvage;

import dan200.computercraft.api.detail.VanillaDetailRegistries;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.GenericPeripheral;
import dan200.computercraft.api.peripheral.PeripheralType;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableTile;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * What a computer gets from a salvaging table behind a wired modem, on top of the inventory
 * methods CC: Tweaked gives any block with slots ({@code list()}, {@code size()},
 * {@code getItemDetail(slot)}: slots 1 to 12 are the grid, 13 to 18 the output). The peripheral
 * also has the type {@code salvaging_table}.
 *
 * <ul>
 * <li>{@code listGrid()}: the items waiting on the left, by slot (1 to 12), each a table (name,
 * count) as {@code list()} gives.</li>
 * <li>{@code salvageGrid()}: salvages them, as the button in the screen does. Returns a table:
 * {@code salvaged} (items turned into output) and {@code waiting} (items left in the grid because
 * their output had no room on the right).</li>
 * <li>{@code listOutput()}: what is on the right, by slot (1 to 6), until something takes it.</li>
 * </ul>
 */
public final class SalvagingPeripheral implements GenericPeripheral {
    @Override
    public String id() {
        return "hivecraft:salvaging_table";
    }

    @Override
    public PeripheralType getType() {
        return PeripheralType.ofAdditional("salvaging_table");
    }

    @LuaFunction(mainThread = true)
    public static Map<Integer, Map<String, ?>> listGrid(SalvagingTableTile table) {
        return table instanceof GridTable grids ? list(grids.hivecraft$grid()) : Map.of();
    }

    @LuaFunction(mainThread = true)
    public static Map<Integer, Map<String, ?>> listOutput(SalvagingTableTile table) {
        return table instanceof GridTable grids ? list(grids.hivecraft$output()) : Map.of();
    }

    @LuaFunction(mainThread = true)
    public static Map<String, Object> salvageGrid(SalvagingTableTile table) {
        Salvaging.Result result = Salvaging.salvageGrid(table);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("salvaged", result.salvaged());
        out.put("waiting", result.waiting());
        return out;
    }

    private static Map<Integer, Map<String, ?>> list(IItemHandler slots) {
        Map<Integer, Map<String, ?>> out = new LinkedHashMap<>();
        for (int slot = 0; slot < slots.getSlots(); slot++) {
            ItemStack stack = slots.getStackInSlot(slot);
            if (!stack.isEmpty()) out.put(slot + 1, VanillaDetailRegistries.ITEM_STACK.getBasicDetails(stack));
        }
        return out;
    }
}
