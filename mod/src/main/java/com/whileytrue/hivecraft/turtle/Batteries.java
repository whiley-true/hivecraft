package com.whileytrue.hivecraft.turtle;

import com.damir00109.ccbattery.config.BatteryConfig;
import com.damir00109.ccbattery.energy.ComputerEnergyAttachments;
import com.damir00109.ccbattery.energy.ComputerPower;
import com.damir00109.ccbattery.energy.ComputerUps;
import com.damir00109.ccbattery.item.BatteryItem;
import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The one place that touches CC: Battery's classes, so the mod still loads without it. A computer
 * or turtle keeps its installed battery as an item (charge and all) in a data attachment, read and
 * written through {@code ComputerUps}: the same calls a player's sneak-right-click ends in.
 *
 * <p>Written against CC: Battery 1.2.0.
 */
public final class Batteries {
    private Batteries() {}

    public static final String MOD_ID = "cc_battery";
    /** CC: Battery's Turtle Dock, as {@code mixin/TurtleDockMixin} names it. */
    public static final String DOCK = "com.damir00109.ccbattery.block.TurtleDockBlockEntity";

    /** The computer or turtle at a place that runs on a battery, or null. */
    public static BlockEntity deviceAt(Level level, BlockPos pos) {
        return ComputerPower.findAt(level, pos);
    }

    /** A copy of the battery in a device; empty when it has none. */
    public static ItemStack installed(BlockEntity device) {
        return ComputerUps.getInstalledBattery((AbstractComputerBlockEntity) device);
    }

    /** Puts one battery in a device in place of whatever it had; an empty stack takes it out. */
    public static void install(BlockEntity device, ItemStack battery) {
        ComputerUps.setInstalledBattery((AbstractComputerBlockEntity) device, battery);
    }

    public static boolean isBattery(ItemStack stack) {
        return stack.getItem() instanceof BatteryItem;
    }

    public static int energy(ItemStack battery) {
        return BatteryItem.getEnergy(battery);
    }

    public static void setEnergy(ItemStack battery, int energy) {
        BatteryItem.setEnergy(battery, energy);
    }

    /**
     * Once a tick for every Turtle Dock: a turtle parked on it with a flat battery comes back on
     * when the dock has charged it again, however it came to be off.
     *
     * <p>CC: Battery only brings back a computer it saw run flat, or refused to start, and keeps
     * that in {@code resume_when_powered}. A turtle that was already off when its battery went in
     * flat, or that never ran, has no such mark and would sit on the dock charged and off. So a
     * flat turtle on a dock is given the mark here, and one that has the mark and charge is
     * switched on here too: CC: Battery's own switch-on never reaches a turtle that has not run yet.
     * It takes the mark off once the turtle is on. A turtle that shut itself down with charge left
     * (asleep on a wake timer) has no mark and stays asleep. CC: Battery's {@code autoReboot}
     * setting turns this off along with its own.
     */
    public static void wakeWhenCharged(Level level, BlockPos dock) {
        if (level.isClientSide || !BatteryConfig.requireEnergy() || !BatteryConfig.autoReboot()) return;
        if (!(level.getBlockEntity(dock.above()) instanceof AbstractComputerBlockEntity turtle) || !ComputerPower.isBatteryPoweredTurtle(turtle)) return;
        ItemStack battery = ComputerUps.getInstalledBattery(turtle);
        if (!isBattery(battery)) return;
        boolean marked = turtle.getData(ComputerEnergyAttachments.RESUME_WHEN_POWERED.get());
        if (BatteryItem.getEnergy(battery) <= 0) {
            if (!marked) turtle.setData(ComputerEnergyAttachments.RESUME_WHEN_POWERED.get(), true);
        } else if (marked) {
            ServerComputer computer = turtle.createServerComputer();
            if (!computer.isOn()) computer.turnOn();
        }
    }

    /** What Lua gets told about a battery: its item, tier, charge and size. */
    public static Map<String, Object> describe(ItemStack battery) {
        BatteryItem item = (BatteryItem) battery.getItem();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", BuiltInRegistries.ITEM.getKey(item).toString());
        out.put("tier", item.tier().id());
        out.put("energy", BatteryItem.getEnergy(battery));
        out.put("capacity", item.tier().capacity());
        return out;
    }
}
