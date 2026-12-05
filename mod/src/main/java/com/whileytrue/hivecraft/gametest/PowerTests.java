package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.power.WakeTimers;
import com.whileytrue.hivecraft.turtle.Batteries;
import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The wake timer: a turtle that is off is switched on when its timer is due, and not before. And
 * the Turtle Dock: a turtle that stands on it flat is switched on once the dock has charged it.
 */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PowerTests {
    private PowerTests() {}

    private static AbstractComputerBlockEntity turtle(GameTestHelper helper, BlockPos where) {
        return turtle(helper, where, 100_000);
    }

    private static AbstractComputerBlockEntity turtle(GameTestHelper helper, BlockPos where, int energy) {
        helper.setBlock(where, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:turtle_advanced")));
        AbstractComputerBlockEntity turtle = helper.getBlockEntity(where);
        if (ModList.get().isLoaded(Batteries.MOD_ID)) {
            // CC: Battery lets no computer start without power
            ItemStack battery = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("cc_battery:battery_diamond")));
            Batteries.setEnergy(battery, energy);
            Batteries.install(turtle, battery);
        }
        return turtle;
    }

    private static boolean isOn(AbstractComputerBlockEntity turtle) {
        ServerComputer computer = turtle.getServerComputer();
        return computer != null && computer.isOn();
    }

    /** A computer starts on CC: Tweaked's own thread, in its own time: the test server's ticks do not wait for it, so this does. */
    private static boolean comesUp(ServerComputer computer) {
        try {
            for (int i = 0; i < 200 && !computer.isOn(); i++) Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return computer.isOn();
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void aSleepingTurtleIsWokenWhenItsTimerIsDue(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        AbstractComputerBlockEntity early = turtle(helper, new BlockPos(1, 1, 1));
        AbstractComputerBlockEntity late = turtle(helper, new BlockPos(1, 1, 2));
        ServerComputer earlyComputer = early.createServerComputer();
        ServerComputer lateComputer = late.createServerComputer();
        helper.assertFalse(earlyComputer.isOn() || lateComputer.isOn(), "a turtle just placed is off");

        WakeTimers.schedule(helper.getLevel(), early.getBlockPos(), early.getComputerID(), 2);
        WakeTimers.schedule(helper.getLevel(), late.getBlockPos(), late.getComputerID(), 3600);
        helper.assertTrue(WakeTimers.due(server, early.getComputerID()).orElse(-1) == 2, "the timer says 2 seconds: " + WakeTimers.due(server, early.getComputerID()));
        helper.assertTrue(WakeTimers.due(server, 987_654).isEmpty(), "a computer that never asked has none");

        helper.runAfterDelay(20, () -> helper.assertFalse(earlyComputer.isOn(), "still off a second in"));
        helper.succeedWhen(() -> {
            helper.assertTrue(WakeTimers.due(server, early.getComputerID()).isEmpty(), "its timer is gone once the two seconds are over");
            helper.assertTrue(comesUp(earlyComputer), "and the turtle is on");
            helper.assertFalse(lateComputer.isOn(), "the turtle with an hour to go is still off");
            helper.assertTrue(WakeTimers.cancel(server, late.getComputerID()), "its timer can be cancelled");
            helper.assertFalse(WakeTimers.cancel(server, late.getComputerID()), "once");
            earlyComputer.shutdown();
            HiveKit.LOG.info("CHECKED: a wake timer switches a sleeping turtle on when it is due");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void aFlatTurtleOnADockComesOnWhenTheDockChargesIt(GameTestHelper helper) {
        if (!ModList.get().isLoaded(Batteries.MOD_ID)) {
            helper.succeed();
            return;
        }
        Block dock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("cc_battery:turtle_dock"));
        BlockPos flatDock = new BlockPos(1, 1, 1);
        BlockPos asleepDock = new BlockPos(3, 1, 1);
        helper.setBlock(flatDock, dock);
        helper.setBlock(asleepDock, dock);
        // one that never ran and has an empty battery, one that is off with charge left: asleep
        AbstractComputerBlockEntity flat = turtle(helper, flatDock.above(), 0);
        AbstractComputerBlockEntity asleep = turtle(helper, asleepDock.above(), 100_000);
        ServerComputer asleepComputer = asleep.createServerComputer();

        helper.runAfterDelay(20, () -> {
            helper.assertFalse(isOn(flat), "a flat turtle on a dock without power stays off");
            IEnergyStorage power = helper.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, helper.absolutePos(flatDock), null);
            helper.assertTrue(power != null && power.receiveEnergy(500, false) > 0, "the dock passes power on to the turtle's battery");
            helper.assertTrue(Batteries.energy(Batteries.installed(flat)) > 0, "which has charge now");
        });
        helper.runAfterDelay(25, () -> helper.succeedWhen(() -> {
            helper.assertTrue(flat.getServerComputer() != null, "the dock has started the turtle it charged");
            helper.assertTrue(comesUp(flat.getServerComputer()), "and the turtle is on");
            helper.assertFalse(asleepComputer.isOn(), "the turtle that was off with charge left is still off");
            flat.getServerComputer().shutdown();
            HiveKit.LOG.info("CHECKED: a flat turtle on a dock is switched on when the dock charges it");
        }));
    }
}
