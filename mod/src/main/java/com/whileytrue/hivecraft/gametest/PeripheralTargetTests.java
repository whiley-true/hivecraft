package com.whileytrue.hivecraft.gametest;



import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.compat.PeripheralTargets;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Nothing moves through a ComputerCraft network: the rule itself, and the patch that puts it into
 * Advanced Peripherals.
 *
 * <p>The patch can only be tried with Advanced Peripherals and CC: Tweaked in the game, which a
 * plain development run does not have. {@code gradlew runGameTestServer -PpackMods=<mods folder>}
 * adds them; without that the Advanced Peripherals test passes having checked nothing, and logs it.
 */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PeripheralTargetTests {
    private PeripheralTargetTests() {}

    private static final String NETWORK_NAME = "minecraft:chest_0";
    private static final BlockPos SPOT = new BlockPos(1, 1, 1);

    @GameTest(template = "empty")
    public static void onlySidesOfTheBlockAreTargets(GameTestHelper helper) {
        helper.assertTrue(PeripheralTargets.orRefuse("@top").equals("@top"), "a side passes the throwing check");
        helper.assertTrue(PeripheralTargets.orNothing("@left").equals("@left"), "a side passes the quiet check");
        helper.assertTrue(PeripheralTargets.orRefuse("@").equals("@"), "the player's inventory passes");
        helper.assertTrue(PeripheralTargets.orNothing(NETWORK_NAME).equals(PeripheralTargets.NOTHING),
                "a network name becomes a name nothing has");
        try {
            PeripheralTargets.orRefuse(NETWORK_NAME);
            helper.fail("a network name passed the throwing check");
        } catch (Exception refused) {
            helper.assertTrue(refused.getMessage().contains(NETWORK_NAME), "the error names the target");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void advancedPeripheralsCannotReachTheNetwork(GameTestHelper helper) throws Exception {
        boolean expected = Boolean.getBoolean("hivecraft.packMods");
        if (!ModList.get().isLoaded("advancedperipherals")) {
            helper.assertFalse(expected, "the run was given the pack's mods, but Advanced Peripherals is not loaded");
            HiveKit.LOG.warn("NOT CHECKED: Advanced Peripherals is not in this run, so its patch was not tried");
            helper.succeed();
            return;
        }
        helper.assertTrue(PeripheralTargets.patchApplied().orElse(false), "Advanced Peripherals carries the patch");

        // a real peripheral: the inventory manager of a block placed in the test
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("advancedperipherals", "inventory_manager"));
        helper.assertTrue(block != Blocks.AIR, "the inventory manager block exists");
        helper.setBlock(SPOT, block);
        BlockEntity entity = helper.getBlockEntity(SPOT);
        Class<?> peripheralType = Class.forName(
                "de.srendi.advancedperipherals.common.addons.computercraft.peripheral.InventoryManagerPeripheral");
        Object peripheral = peripheralType.getConstructor(entity.getClass()).newInstance(entity);

        // a computer that notes every name it is asked to find on its network, and finds nothing
        Class<?> accessType = Class.forName("dan200.computercraft.api.peripheral.IComputerAccess");
        List<String> lookedUp = new ArrayList<>();
        Object computer = Proxy.newProxyInstance(accessType.getClassLoader(), new Class<?>[] {accessType}, (self, method, args) -> {
            switch (method.getName()) {
                case "getAvailablePeripheral": lookedUp.add((String) args[0]); return null;
                case "hashCode": return System.identityHashCode(self);
                case "equals": return self == args[0];
                case "toString": return "test computer";
                default: throw new UnsupportedOperationException(method.getName());
            }
        });

        Class<?> base = Class.forName(PeripheralTargets.AP_BASE);
        for (String quiet : new String[] {"getItemHandlerOrNull", "getFluidHandlerOrNull"}) {
            Method lookup = base.getDeclaredMethod(quiet, accessType, String.class);
            lookup.setAccessible(true);
            lookedUp.clear();
            Object found = lookup.invoke(peripheral, computer, NETWORK_NAME);
            helper.assertTrue(found == null, quiet + " finds nothing behind a network name");
            helper.assertTrue(lookedUp.equals(List.of(PeripheralTargets.NOTHING)),
                    quiet + " asked the network for " + lookedUp + ", not for the name it was given");
        }
        for (String loud : new String[] {"getItemHandler", "getFluidHandler"}) {
            Method lookup = base.getDeclaredMethod(loud, accessType, String.class);
            lookup.setAccessible(true);
            lookedUp.clear();
            try {
                lookup.invoke(peripheral, computer, NETWORK_NAME);
                helper.fail(loud + " accepted a network name");
            } catch (InvocationTargetException thrown) {
                Throwable error = thrown.getCause();
                helper.assertTrue(error.getClass().getName().equals("dan200.computercraft.api.lua.LuaException"),
                        loud + " raises a Lua error, got " + error);
                helper.assertTrue(PeripheralTargets.refusal(NETWORK_NAME).equals(error.getMessage()),
                        loud + " says why: " + error.getMessage());
            }
            helper.assertTrue(lookedUp.isEmpty(), loud + " never asked the network");

            // a side of the block is still Advanced Peripherals' own business: whatever it answers
            // (nothing stands beside the block here), it is not this mod's refusal
            try {
                lookup.invoke(peripheral, computer, "@top");
            } catch (InvocationTargetException thrown) {
                String said = String.valueOf(thrown.getCause().getMessage());
                helper.assertFalse(said.contains("nothing moves through the network"), loud + " refused a side: " + said);
            }
            helper.assertTrue(lookedUp.isEmpty(), loud + " does not ask the network for a side");
        }
        HiveKit.LOG.info("CHECKED: Advanced Peripherals {} refuses network targets",
                ModList.get().getModContainerById("advancedperipherals").get().getModInfo().getVersion());
        helper.succeed();
    }
}
