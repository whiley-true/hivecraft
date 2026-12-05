package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.compat.ComputerLimits;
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
 * A computer's disk space follows its kind. The patch itself needs CC: Tweaked in the game:
 * {@code gradlew runGameTestServer -PpackMods=<mods folder>}; without it the last part is skipped
 * and the log says so.
 */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LimitTests {
    private LimitTests() {}

    @GameTest(template = "empty")
    public static void aComputersDiskSpaceFollowsItsKind(GameTestHelper helper) throws Exception {
        int normalWas = HiveConfig.COMPUTER_SPACE_NORMAL.get();
        int advancedWas = HiveConfig.COMPUTER_SPACE_ADVANCED.get();
        helper.assertTrue(normalWas == 500000 && advancedWas == 1000000, "the shipped limits: " + normalWas + ", " + advancedWas);
        try {
            HiveConfig.COMPUTER_SPACE_NORMAL.set(0);
            helper.assertTrue(ComputerLimits.forFamily("NORMAL", 1000000) == 1000000, "0 leaves CC: Tweaked's own limit");
            HiveConfig.COMPUTER_SPACE_NORMAL.set(400000);
            HiveConfig.COMPUTER_SPACE_ADVANCED.set(2000000);
            helper.assertTrue(ComputerLimits.forFamily("NORMAL", 1000000) == 400000, "a normal computer gets the smaller limit");
            helper.assertTrue(ComputerLimits.forFamily("ADVANCED", 1000000) == 2000000 && ComputerLimits.forFamily("COMMAND", 1000000) == 2000000, "an advanced one the larger");

            boolean expected = Boolean.getBoolean("hivecraft.packMods");
            if (!ModList.get().isLoaded("computercraft")) {
                helper.assertFalse(expected, "the run was given the pack's mods, but CC: Tweaked is not loaded");
                HiveKit.LOG.warn("NOT CHECKED: CC: Tweaked is not in this run, so its disk space patch was not tried");
                helper.succeed();
                return;
            }
            helper.assertTrue(ComputerLimits.patchApplied().orElse(false), "CC: Tweaked carries the patch");
            // real computers, one of each kind, and the disks CC: Tweaked makes for them
            long normal = capacity(helper, "computer_normal", new BlockPos(1, 1, 1));
            long advanced = capacity(helper, "computer_advanced", new BlockPos(1, 1, 0));
            long turtle = capacity(helper, "turtle_normal", new BlockPos(0, 1, 1));
            helper.assertTrue(normal == 400000, "a normal computer's disk: " + normal);
            helper.assertTrue(advanced == 2000000, "an advanced computer's disk: " + advanced);
            helper.assertTrue(turtle == 400000, "a normal turtle's disk: " + turtle);
            HiveKit.LOG.info("CHECKED: CC: Tweaked {} gives a normal computer {} bytes and an advanced one {}",
                    ModList.get().getModContainerById("computercraft").get().getModInfo().getVersion(), normal, advanced);
        } finally {
            HiveConfig.COMPUTER_SPACE_NORMAL.set(normalWas);
            HiveConfig.COMPUTER_SPACE_ADVANCED.set(advancedWas);
        }
        helper.succeed();
    }

    /** Places a ComputerCraft computer and returns the capacity of the disk CC: Tweaked gives it. */
    private static long capacity(GameTestHelper helper, String block, BlockPos where) throws Exception {
        Block computer = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("computercraft", block));
        helper.assertTrue(computer != Blocks.AIR, block + " exists");
        helper.setBlock(where, computer);
        BlockEntity entity = helper.getBlockEntity(where);
        Object server = entity.getClass().getMethod("createServerComputer").invoke(entity);
        Object mount = server.getClass().getMethod("createRootMount").invoke(server);
        // the mount's own class is not public; its interface is
        return (long) Class.forName("dan200.computercraft.api.filesystem.WritableMount").getMethod("getCapacity").invoke(mount);
    }
}
