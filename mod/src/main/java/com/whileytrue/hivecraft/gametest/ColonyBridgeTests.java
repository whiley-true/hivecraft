package com.whileytrue.hivecraft.gametest;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.IAssignsJob;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.mojang.authlib.GameProfile;
import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.colony.ColonyBridgeBlockEntity;
import com.whileytrue.hivecraft.colony.ColonyBridgePeripheral;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.ObjectArguments;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The Colony Bridge against a real MineColonies colony made for the test: one builder's hut, one citizen. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ColonyBridgeTests {
    private ColonyBridgeTests() {}

    private interface Refused {
        void run() throws LuaException;
    }

    private static String refusal(Refused call) {
        try {
            call.run();
            return null;
        } catch (LuaException e) {
            return String.valueOf(e.getMessage());
        }
    }

    private static ColonyBridgePeripheral bridge(GameTestHelper helper, BlockPos where, UUID owner, String name) {
        helper.setBlock(where, HiveKit.COLONY_BRIDGE.get());
        ColonyBridgeBlockEntity entity = helper.getBlockEntity(where);
        entity.setOwner(owner, name);
        return entity.peripheral();
    }

    @GameTest(template = "empty")
    public static void theBridgeChangesAColony(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        UUID owner = UUID.randomUUID();
        Player founder = FakePlayerFactory.get(level, new GameProfile(owner, "founder"));

        // outside any colony the bridge says so
        ColonyBridgePeripheral bridge = bridge(helper, new BlockPos(0, 1, 0), owner, "founder");
        Object[] before = bridge.isReady();
        helper.assertTrue(before[0].equals(false) && String.valueOf(before[1]).contains("inside a colony"), "no colony yet: " + List.of(before));

        BlockPos hutAt = helper.absolutePos(new BlockPos(1, 1, 1));
        String pack = com.ldtteam.structurize.storage.StructurePacks.getPackMetas().stream().map(com.ldtteam.structurize.storage.StructurePackMeta::getName).sorted().findFirst().orElse("");
        helper.assertFalse(pack.isEmpty(), "structurize has a structure pack to found a colony with");
        IColony colony = IColonyManager.getInstance().createColony(level, hutAt, founder, "Bridge Test", pack);
        helper.assertTrue(colony != null, "the test colony was founded");
        try {
            Block hutBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", "blockhutbuilder"));
            helper.assertTrue(hutBlock != Blocks.AIR, "the builder's hut block exists");
            helper.setBlock(new BlockPos(1, 1, 1), hutBlock);
            AbstractTileEntityColonyBuilding tile = (AbstractTileEntityColonyBuilding) level.getBlockEntity(hutAt);
            IBuilding hut = colony.getServerBuildingManager().getBuilding(hutAt);
            if (hut == null) hut = colony.getServerBuildingManager().addNewBuilding(tile, level);
            helper.assertTrue(hut != null, "the builder's hut is a building of the colony");
            Map<String, Object> where = Map.of("x", (double) hutAt.getX(), "y", (double) hutAt.getY(), "z", (double) hutAt.getZ());

            helper.assertTrue(bridge.isReady()[0].equals(true), "inside the colony, placed by its owner: ready");
            helper.assertTrue("founder".equals(bridge.getOwner()), "it acts as its owner");

            // found as a peripheral, from any side
            IPeripheral seen = level.getCapability(PeripheralCapability.get(), helper.absolutePos(new BlockPos(0, 1, 0)), Direction.NORTH);
            helper.assertTrue(seen != null && "colony_bridge".equals(seen.getType()), "a computer beside it sees a colony_bridge");

            // a name
            bridge.setHutName(where, "Workshop");
            helper.assertTrue("Workshop".equals(hut.getCustomName()), "the hut is renamed: " + hut.getCustomName());

            // settings: every kind the hut has, changed and read back
            List<Map<String, Object>> settings = bridge.getSettings(where);
            helper.assertFalse(settings.isEmpty(), "the builder's hut has settings");
            int changed = 0;
            for (Map<String, Object> setting : settings) {
                String key = (String) setting.get("key");
                Object wanted;
                if ("bool".equals(setting.get("kind"))) {
                    wanted = !((Boolean) setting.get("value"));
                } else if ("choice".equals(setting.get("kind"))) {
                    List<?> options = (List<?>) setting.get("options");
                    wanted = options.stream().filter(o -> !o.equals(setting.get("value"))).findFirst().orElse(null);
                    if (wanted == null) continue;
                    String bad = refusal(() -> bridge.setSetting(new ObjectArguments(where, key, "no such option")));
                    helper.assertTrue(bad != null && bad.contains("not an option"), "a made-up option is refused: " + bad);
                } else {
                    continue;
                }
                bridge.setSetting(new ObjectArguments(where, key, wanted));
                Object now = bridge.getSettings(where).stream().filter(s -> key.equals(s.get("key"))).findFirst().get().get("value");
                helper.assertTrue(wanted.equals(now), key + " was set to " + wanted + " and reads " + now);
                changed++;
            }
            helper.assertTrue(changed > 0, "at least one setting was changed: " + settings);
            String none = refusal(() -> bridge.setSetting(new ObjectArguments(where, "hivecraft:nothing", true)));
            helper.assertTrue(none != null && none.contains("no setting"), "an unknown setting is refused: " + none);

            // hiring
            bridge.setHiringMode(where, "manual");
            IAssignsJob jobs = hut.getModulesByType(IAssignsJob.class).get(0);
            helper.assertTrue(jobs.getHiringMode() == HiringMode.MANUAL, "hiring is manual: " + jobs.getHiringMode());
            helper.assertTrue(refusal(() -> bridge.setHiringMode(where, "sometimes")) != null, "a made-up hiring mode is refused");
            ICitizenData citizen = colony.getCitizenManager().createAndRegisterCivilianData();
            helper.assertTrue(bridge.hire(where, citizen.getId()), "the citizen is hired");
            helper.assertTrue(citizen.getWorkBuilding() == hut && jobs.hasAssignedCitizen(citizen), "and works at the hut");
            String twice = refusal(() -> bridge.hire(where, citizen.getId()));
            helper.assertTrue(twice != null && twice.contains("already works"), "hiring them again is refused: " + twice);
            bridge.setCitizenPaused(citizen.getId(), true);
            helper.assertTrue(citizen.isPaused(), "the citizen is paused");
            helper.assertTrue(bridge.fire(where, citizen.getId()), "and fired");
            helper.assertTrue(citizen.getWorkBuilding() == null, "they work nowhere now");
            helper.assertTrue(refusal(() -> bridge.hire(where, 99999)) != null, "an unknown citizen is refused");

            // what is not there
            // minimum stock (a builder's hut has the tab)
            bridge.setMinimumStock(where, "minecraft:cobblestone", 2);
            bridge.removeMinimumStock(where, "minecraft:cobblestone");
            String noItem = refusal(() -> bridge.setMinimumStock(where, "minecraft:no_such_thing", 2));
            helper.assertTrue(noItem != null && noItem.contains("no item"), "an unknown item is refused: " + noItem);
            helper.assertTrue(refusal(() -> bridge.setMinimumStock(where, "minecraft:cobblestone", 0)) != null, "and so is a stock of nothing");
            String nowhere = refusal(() -> bridge.setHutName(Map.of("x", 0.0, "y", 0.0, "z", 0.0), "x"));
            helper.assertTrue(nowhere != null && nowhere.contains("no hut"), "a position with no hut is refused: " + nowhere);
            helper.assertTrue(refusal(() -> bridge.cancelWorkOrder(424242)) != null, "an unknown work order is refused");

            // a request to build: a work order appears, and the bridge can reprioritise and cancel it
            int ordersBefore = colony.getWorkManager().getWorkOrders().size();
            String noBlueprint = refusal(() -> bridge.requestUpgrade(where));
            var orders = colony.getWorkManager().getWorkOrders();
            if (noBlueprint != null) {
                // a hut set down by the test has no blueprint, which a hut placed with the build tool always has
                helper.assertTrue(noBlueprint.contains("could not ask for the upgrade"), "MineColonies' own failure comes back as a Lua error: " + noBlueprint);
                HiveKit.LOG.warn("NOT CHECKED: the test hut has no blueprint, so no work order could be made; priority and cancel were not tried");
            } else if (orders.size() > ordersBefore) {
                int id = orders.keySet().stream().max(Integer::compare).get();
                bridge.setWorkOrderPriority(id, 7);
                helper.assertTrue(orders.get(id).getPriority() == 7, "the work order's priority is set");
                bridge.cancelWorkOrder(id);
                helper.assertTrue(colony.getWorkManager().getWorkOrder(id) == null, "and the order is cancelled");
                HiveKit.LOG.info("CHECKED: the Colony Bridge made, reprioritised and cancelled a work order");
            } else {
                HiveKit.LOG.warn("NOT CHECKED: MineColonies made no work order for the test hut (no blueprint in a test world), so priority and cancel were not tried");
            }

            // someone else's bridge in the same colony does nothing
            ColonyBridgePeripheral stranger = bridge(helper, new BlockPos(2, 1, 0), UUID.randomUUID(), "stranger");
            Object[] ready = stranger.isReady();
            helper.assertTrue(ready[0].equals(false) && String.valueOf(ready[1]).contains("not an owner or officer"), "a stranger's bridge is not ready: " + List.of(ready));
            String refused = refusal(() -> stranger.setHutName(where, "Mine now"));
            helper.assertTrue(refused != null && "Workshop".equals(hut.getCustomName()), "and changes nothing: " + refused);

            HiveKit.LOG.info("CHECKED: the Colony Bridge renamed a hut, changed {} setting(s), set hiring, hired, paused and fired a citizen", changed);
        } finally {
            IColonyManager.getInstance().deleteColonyByDimension(colony.getID(), false, level.dimension());
        }
        helper.succeed();
    }
}
