package com.whileytrue.hivecraft.compat;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.lua.GenericSource;
import dan200.computercraft.api.lua.LuaFunction;
import dev.su5ed.mffs.blockentity.FortronBlockEntity;
import dev.su5ed.mffs.blockentity.ModularBlockEntity;
import dev.su5ed.mffs.blockentity.ProjectorBlockEntity;

/**
 * Modular Force Field System's machines as ComputerCraft peripherals. MFFS has none of its own, so
 * these methods are added through CC: Tweaked's generic peripherals: a computer beside a projector,
 * a Fortron capacitor or a coercion deriver, or a wired modem on one, sees it as
 * {@code mffs:projector}, {@code mffs:fortron_capacitor} or {@code mffs:coercion_deriver}.
 *
 * <p>Each method's first parameter is the block it is for; a method for a kind of machine is on
 * every machine of that kind. Compiled against CC: Tweaked 1.121.0 and MFFS 5.4.44, and only loaded
 * when both are installed.
 */
public final class ForceFieldPeripheral implements GenericSource {
    public static void register() {
        ComputerCraftAPI.registerGenericSource(new ForceFieldPeripheral());
    }

    @Override
    public String id() {
        return "hivecraft:force_field";
    }

    /**
     * Whether the machine is running: switched on here or in its screen, or held on by redstone. A
     * projector that is recharging or was breached is not, whatever was set.
     */
    @LuaFunction(mainThread = true)
    public final boolean isActive(FortronBlockEntity machine) {
        return machine.isActive();
    }

    /**
     * Switches the machine on or off, as the button in its screen does. A redstone signal holds a
     * machine on whatever is set here.
     */
    @LuaFunction(mainThread = true)
    public final void setActive(FortronBlockEntity machine, boolean active) {
        machine.setActive(active);
    }

    /** The Fortron the machine holds. */
    @LuaFunction(mainThread = true)
    public final int getFortron(FortronBlockEntity machine) {
        return machine.fortronStorage.getStoredFortron();
    }

    /** The most Fortron the machine can hold. */
    @LuaFunction(mainThread = true)
    public final int getFortronCapacity(FortronBlockEntity machine) {
        return machine.fortronStorage.getFortronCapacity();
    }

    /** The frequency the machine shares Fortron on. */
    @LuaFunction(mainThread = true)
    public final int getFrequency(FortronBlockEntity machine) {
        return machine.fortronStorage.getFrequency();
    }

    /** The Fortron the machine uses each tick while it runs (20 ticks to the second). */
    @LuaFunction(mainThread = true)
    public final int getFortronCost(ModularBlockEntity machine) {
        return machine.getFortronCost();
    }

    /** How many blocks the projector's field is made of, as last worked out. */
    @LuaFunction(mainThread = true)
    public final int getFieldSize(ProjectorBlockEntity projector) {
        return projector.getCalculatedFieldPositions().size();
    }

    /**
     * The seconds the projector may still be switched on before it must recharge; 0 while it
     * recharges, infinite when the pack sets no limit.
     */
    @LuaFunction(mainThread = true)
    public final double getRunTimeLeft(ProjectorBlockEntity projector) {
        return ForceFieldLimits.runTimeLeft(projector);
    }

    /**
     * The seconds until the projector can be switched on again, after using its whole run time or
     * after hits emptied it; 0 when it can be now.
     */
    @LuaFunction(mainThread = true)
    public final double getLockTime(ProjectorBlockEntity projector) {
        return ForceFieldLimits.lockTime(projector);
    }

    /**
     * The seconds the projector's field lasts on the Fortron the projector holds now, with nothing
     * coming in and nothing hitting the field.
     */
    @LuaFunction(mainThread = true)
    public final double getRunTime(ProjectorBlockEntity projector) {
        int cost = projector.getFortronCost();
        return cost <= 0 ? Double.POSITIVE_INFINITY : projector.fortronStorage.getStoredFortron() / (cost * 20.0);
    }
}
