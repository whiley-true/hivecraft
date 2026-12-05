package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.compat.ForceFieldLimits;
import com.whileytrue.hivecraft.compat.ForceFields;
import dev.su5ed.mffs.api.ForceFieldBlock;
import dev.su5ed.mffs.blockentity.ProjectorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Game tests for the force fields: {@code gradlew runGameTestServer} in mod/. Each builds a real
 * MFFS projector with a cube field seven blocks across and a villager inside it.
 *
 * <p>The reach tests put a mob outside and give it the villager as its target, then write to the
 * log how close the mob got to the field and what its hits cost: read the lines that start with
 * {@code [reach]}. The others check that a breached projector and one out of run time stay off
 * and come back by themselves.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class ForceFieldTests {
    private static final Logger LOG = LoggerFactory.getLogger("hivecraft/gametest");
    private static final BlockPos PROJECTOR = new BlockPos(7, 4, 8);
    private static final BlockPos WALL = new BlockPos(7, 2, 5); // a field block of the wall the mob comes to
    /** MFFS works a field out on another thread, and the test server runs ticks as fast as it can: wait long. */
    private static final int LONG = 40000;
    private static final int WATCH = 300;   // ticks a mob is watched for

    @GameTest(template = "empty", timeoutTicks = LONG, batch = "reach_husk")
    public static void huskReach(GameTestHelper helper) { reach(helper, EntityType.HUSK); }

    @GameTest(template = "empty", timeoutTicks = LONG, batch = "reach_spider")
    public static void spiderReach(GameTestHelper helper) { reach(helper, EntityType.SPIDER); }

    @GameTest(template = "empty", timeoutTicks = LONG, batch = "reach_vindicator")
    public static void vindicatorReach(GameTestHelper helper) { reach(helper, EntityType.VINDICATOR); }

    @GameTest(template = "empty", timeoutTicks = LONG, batch = "reach_skeleton")
    public static void skeletonReach(GameTestHelper helper) { reach(helper, EntityType.SKELETON); }

    @GameTest(template = "empty", timeoutTicks = LONG, batch = "reach_creeper")
    public static void creeperReach(GameTestHelper helper) { reach(helper, EntityType.CREEPER); }

    private static void reach(GameTestHelper helper, EntityType<? extends Mob> type) {
        ProjectorBlockEntity projector = build(helper);
        Villager villager = helper.spawnWithNoFreeWill(EntityType.VILLAGER, new BlockPos(7, 2, 9));
        helper.setDayTime(18000);
        int[] inReach = {0};
        int[] fortronAtStart = {0};
        Mob[] held = {null};
        helper.onEachTick(() -> {
            Mob mob = held[0];
            if (mob == null || !mob.isAlive()) return;
            mob.setTarget(villager);
            if (ForceFields.fieldBetween(helper.getLevel(), mob, villager, 3.0) != null) inReach[0]++;
        });
        helper.startSequence()
                .thenWaitUntil(() -> requireField(helper))
                .thenExecute(() -> {
                    fortronAtStart[0] = projector.fortronStorage.getStoredFortron();
                    held[0] = helper.spawn(type, new BlockPos(7, 2, 1));
                    held[0].setPersistenceRequired();
                })
                .thenIdle(WATCH)
                .thenExecute(() -> {
                    Mob mob = held[0];
                    int upkeep = projector.getFortronCost() * WATCH;
                    int taken = fortronAtStart[0] - projector.fortronStorage.getStoredFortron() - upkeep;
                    String where = "dead";
                    if (mob.isAlive()) {
                        BlockHitResult hit = ForceFields.fieldBetween(helper.getLevel(), mob, villager, 64.0);
                        where = hit == null ? "no field on the line to its target"
                                : String.format("%.2f blocks from the field", hit.getLocation().distanceTo(mob.getEyePosition()));
                    }
                    LOG.info("[reach] {}: {}; within 3 blocks for {} of {} ticks; hits took {} Fortron (upkeep {} a tick); field stands: {}",
                            BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath(), where, inReach[0], WATCH, taken, projector.getFortronCost(), isField(helper));
                })
                .thenSucceed();
    }

    /** An explosion that costs more than the projector holds switches it off, and it cannot be switched back on. */
    @GameTest(template = "empty", timeoutTicks = LONG, batch = "breach")
    public static void breachHoldsTheProjectorOff(GameTestHelper helper) {
        ProjectorBlockEntity projector = build(helper);
        helper.startSequence()
                .thenWaitUntil(() -> requireField(helper))
                .thenExecute(() -> {
                    projector.fortronStorage.setStoredFortron(2000);
                    BlockPos at = helper.absolutePos(new BlockPos(7, 2, 3));
                    helper.getLevel().explode(null, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 3.0f, Level.ExplosionInteraction.NONE);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    if (projector.isActive()) helper.fail("the projector is still active after the breach");
                    if (isField(helper)) helper.fail("the field still stands after the breach");
                    double lock = ForceFieldLimits.lockTime(projector);
                    if (lock < 100 || lock > 120) helper.fail("lock time after a breach is " + lock + " s, not just under 120");
                    projector.fortronStorage.setStoredFortron(400000);
                    projector.setActive(true);
                })
                .thenIdle(600)
                .thenExecute(() -> {
                    if (projector.isActive()) helper.fail("a breached projector could be switched back on");
                    if (isField(helper)) helper.fail("the field came back during the breach time");
                    LOG.info("[breach] projector off with Fortron back and the switch on; lock time left {} s", ForceFieldLimits.lockTime(projector));
                })
                .thenWaitUntil(() -> requireField(helper)) // and back by itself once the two minutes are over
                .thenExecute(() -> LOG.info("[breach] field back after the breach time"))
                .thenSucceed();
    }

    /** A projector out of run time goes off, stays off while it recharges, and comes back by itself after. */
    @GameTest(template = "empty", timeoutTicks = LONG, batch = "run_time")
    public static void runTimeRunsOut(GameTestHelper helper) {
        int max = HiveConfig.MAX_RUN_SECONDS.get();
        int recharge = HiveConfig.RECHARGE_SECONDS.get();
        Runnable restore = () -> {
            HiveConfig.MAX_RUN_SECONDS.set(max);
            HiveConfig.RECHARGE_SECONDS.set(recharge);
        };
        ProjectorBlockEntity projector = build(helper);
        helper.startSequence()
                .thenWaitUntil(() -> requireField(helper))
                .thenExecute(() -> {
                    HiveConfig.MAX_RUN_SECONDS.set(6);   // 120 ticks on, some of them used already
                    HiveConfig.RECHARGE_SECONDS.set(30); // 600 ticks off
                })
                .thenIdle(140)
                .thenExecute(() -> {
                    double lock = ForceFieldLimits.lockTime(projector);
                    LOG.info("[run time] out of run time: active={} field={} lock time {} s, run time left {} s",
                            projector.isActive(), isField(helper), lock, ForceFieldLimits.runTimeLeft(projector));
                    if (projector.isActive() || isField(helper) || lock <= 0 || lock > 30) {
                        restore.run();
                        helper.fail("out of run time, but active=" + projector.isActive() + " field=" + isField(helper) + " lock=" + lock);
                    }
                    projector.setActive(true); // the switch does nothing while it recharges
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    if (projector.isActive() || isField(helper)) {
                        restore.run();
                        helper.fail("a recharging projector could be switched back on");
                    }
                })
                .thenWaitUntil(() -> requireField(helper)) // back by itself once the run time is all back
                .thenExecute(() -> {
                    LOG.info("[run time] field back after recharging; run time left {} s", ForceFieldLimits.runTimeLeft(projector));
                    restore.run();
                })
                .thenSucceed();
    }

    /** A team's second projector cannot be placed; once the first is gone, another can. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "team_limit")
    public static void oneProjectorPerTeam(GameTestHelper helper) {
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 15; z++) helper.setBlock(x, 1, z, Blocks.STONE);
        }
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack projectors = new ItemStack(BuiltInRegistries.ITEM.get(mffs("projector")), 8);
        player.setItemInHand(InteractionHand.MAIN_HAND, projectors); // placing reads the stack from the hand
        BlockPos first = new BlockPos(3, 2, 3);
        BlockPos second = new BlockPos(10, 2, 10);
        helper.placeAt(player, projectors, first.below(), Direction.UP);
        if (!isProjector(helper, first)) helper.fail("the team's first projector was not placed");
        helper.placeAt(player, projectors, second.below(), Direction.UP);
        if (isProjector(helper, second)) helper.fail("the team's second projector was placed");
        helper.setBlock(first, Blocks.AIR);
        helper.placeAt(player, projectors, second.below(), Direction.UP);
        if (!isProjector(helper, second)) helper.fail("no projector could be placed after the first was gone");
        LOG.info("[team limit] second projector refused, and allowed once the first was gone; {} left in hand", projectors.getCount());
        helper.succeed();
    }

    private static boolean isProjector(GameTestHelper helper, BlockPos pos) {
        return mffs("projector").equals(BuiltInRegistries.BLOCK.getKey(helper.getBlockState(pos).getBlock()));
    }

    /** A stone floor, and a projector above it switched on with a cube mode, three scale modules and Fortron. */
    private static ProjectorBlockEntity build(GameTestHelper helper) {
        for (int x = 0; x < 15; x++) {
            for (int z = 0; z < 15; z++) helper.setBlock(x, 1, z, Blocks.STONE);
        }
        helper.setBlock(PROJECTOR, BuiltInRegistries.BLOCK.get(mffs("projector")));
        ProjectorBlockEntity projector = helper.getBlockEntity(PROJECTOR);
        projector.projectorModeSlot.setItem(new ItemStack(BuiltInRegistries.ITEM.get(mffs("cube_mode"))));
        projector.upgradeSlots.get(0).setItem(new ItemStack(BuiltInRegistries.ITEM.get(mffs("scale_module")), 3));
        projector.fortronStorage.setStoredFortron(400000);
        projector.setActive(true);
        return projector;
    }

    private static boolean isField(GameTestHelper helper) {
        return helper.getBlockState(WALL).getBlock() instanceof ForceFieldBlock;
    }

    private static void requireField(GameTestHelper helper) {
        if (!isField(helper)) helper.fail("no field block at " + WALL + ": found " + helper.getBlockState(WALL));
    }

    private static ResourceLocation mffs(String path) {
        return ResourceLocation.fromNamespaceAndPath(ForceFields.MFFS, path);
    }
}
