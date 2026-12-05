package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.chest.TeamChest;
import com.whileytrue.hivecraft.chest.TeamChestBlockEntity;
import com.whileytrue.hivecraft.chest.TeamChestStorage;
import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.Teams;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Game tests for the team chest: {@code gradlew runGameTestServer} in mod/. The test server has no
 * FTB Teams, so every mock player is a team of one, and two of them are two teams.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class TeamChestTests {
    private static final BlockPos FIRST = new BlockPos(2, 2, 2);
    private static final BlockPos SECOND = new BlockPos(5, 2, 2);

    /** A placed chest is its placer's team's; two chests of a team are one store; another team is kept out. */
    @GameTest(template = "empty", batch = "team_chest")
    public static void aTeamsChestsShareOneStore(GameTestHelper helper) {
        Player owner = helper.makeMockPlayer(GameType.SURVIVAL);
        Player enemy = helper.makeMockPlayer(GameType.SURVIVAL);
        TeamChestBlockEntity first = place(helper, owner, FIRST);
        TeamChestBlockEntity second = place(helper, owner, SECOND);
        helper.assertTrue(Teams.of(owner).equals(first.team()), "a chest is the team's of the player who placed it");
        helper.assertTrue(first.colour() == Teams.colour(first.team()), "and carries that team's colour");
        helper.assertTrue(TeamChest.mayOpen(owner, first) && TeamChest.mayOpen(owner, second), "the team opens its own chests");
        helper.assertFalse(TeamChest.mayOpen(enemy, first), "another team does not");

        TeamChestStorage storage = TeamChestStorage.get(helper.getLevel().getServer());
        SimpleContainer items = storage.stash(first.team()).items;
        helper.assertTrue(items == storage.stash(second.team()).items, "both chests open the same store");
        items.setItem(0, new ItemStack(Items.DIAMOND, 5));
        helper.assertTrue(storage.stash(Teams.of(enemy)).items.isEmpty(), "another team's store is its own");

        helper.setBlock(FIRST, Blocks.AIR);
        helper.assertTrue(items.getItem(0).is(Items.DIAMOND) && items.getItem(0).getCount() == 5, "breaking a chest spills nothing");
        helper.assertTrue(helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "nothing lies on the ground");
        items.clearContent();
        helper.setBlock(SECOND, Blocks.AIR);
        helper.succeed();
    }

    /** With a limit of one, a second chest is refused until the first is gone. */
    @GameTest(template = "empty", batch = "team_chest_limit")
    public static void aTeamIsHeldToItsNumberOfChests(GameTestHelper helper) {
        int before = HiveConfig.CHESTS_PER_TEAM.get();
        HiveConfig.CHESTS_PER_TEAM.set(1);
        try {
            Player owner = helper.makeMockPlayer(GameType.SURVIVAL);
            place(helper, owner, FIRST);
            ItemStack chests = new ItemStack(TeamChest.ITEM.get(), 2);
            owner.setItemInHand(InteractionHand.MAIN_HAND, chests);
            helper.placeAt(owner, chests, SECOND.below(), Direction.UP);
            helper.assertBlockNotPresent(TeamChest.BLOCK.get(), SECOND);
            helper.setBlock(FIRST, Blocks.AIR);
            helper.placeAt(owner, chests, SECOND.below(), Direction.UP);
            helper.assertBlockPresent(TeamChest.BLOCK.get(), SECOND);
            helper.setBlock(SECOND, Blocks.AIR);
        } finally {
            HiveConfig.CHESTS_PER_TEAM.set(before);
        }
        helper.succeed();
    }

    /** Machines get nothing of a chest unless they may fill them, and then they can put in and never take out. */
    @GameTest(template = "empty", batch = "team_chest_machines")
    public static void machinesMayFillAndNeverEmpty(GameTestHelper helper) {
        boolean before = HiveConfig.MACHINES_FILL_CHESTS.get();
        try {
            Player owner = helper.makeMockPlayer(GameType.SURVIVAL);
            TeamChestBlockEntity chest = place(helper, owner, FIRST);
            ServerLevel level = helper.getLevel();
            BlockPos at = helper.absolutePos(FIRST);
            HiveConfig.MACHINES_FILL_CHESTS.set(false);
            helper.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, at, Direction.UP) == null, "off: a hopper finds no chest");
            HiveConfig.MACHINES_FILL_CHESTS.set(true);
            level.invalidateCapabilities(at);
            IItemHandler way = level.getCapability(Capabilities.ItemHandler.BLOCK, at, Direction.UP);
            helper.assertTrue(way != null && way.getSlots() == HiveConfig.CHEST_ROWS.get() * 9, "on: it finds the rows a chest shows");
            helper.assertTrue(way.insertItem(0, new ItemStack(Items.COBBLESTONE, 8), false).isEmpty(), "and can put items in");
            SimpleContainer items = TeamChestStorage.get(level.getServer()).stash(chest.team()).items;
            helper.assertTrue(items.getItem(0).getCount() == 8, "which go to the team's store");
            helper.assertTrue(way.extractItem(0, 8, false).isEmpty() && items.getItem(0).getCount() == 8, "but it cannot take any out");
            items.clearContent();
            helper.setBlock(FIRST, Blocks.AIR);
        } finally {
            HiveConfig.MACHINES_FILL_CHESTS.set(before);
        }
        helper.succeed();
    }

    /** What a team keeps, and where its chests stand, come back from the world's data as they went in. */
    @GameTest(template = "empty", batch = "team_chest_saved")
    public static void theStoreIsKeptWithTheWorld(GameTestHelper helper) {
        Player owner = helper.makeMockPlayer(GameType.SURVIVAL);
        TeamChestBlockEntity chest = place(helper, owner, FIRST);
        ServerLevel level = helper.getLevel();
        TeamChestStorage storage = TeamChestStorage.get(level.getServer());
        storage.stash(chest.team()).items.setItem(40, new ItemStack(Items.EMERALD, 3));
        helper.assertTrue(storage.isDirty(), "a changed store is marked to be saved");

        CompoundTag saved = storage.save(new CompoundTag(), level.registryAccess());
        TeamChestStorage again = TeamChestStorage.load(saved, level.registryAccess());
        ItemStack back = again.stash(chest.team()).items.getItem(40);
        helper.assertTrue(back.is(Items.EMERALD) && back.getCount() == 3, "the items come back in their slots");
        TeamLimits limits = TeamLimits.get(level.getServer());
        TeamLimits limitsAgain = TeamLimits.load(limits.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertTrue(limits.count(chest.team(), TeamLimits.Kind.CHEST) == 1
                && limitsAgain.places(chest.team(), TeamLimits.Kind.CHEST).equals(limits.places(chest.team(), TeamLimits.Kind.CHEST)), "and so do the chests' places");

        CompoundTag told = chest.getUpdateTag(level.registryAccess());
        helper.assertTrue(told.getInt("colour") == chest.colour() && told.hasUUID("team"), "a client is told the chest's team and colour");
        storage.stash(chest.team()).items.clearContent();
        helper.setBlock(FIRST, Blocks.AIR);
        helper.succeed();
    }

    /** Places a team chest as the player would, on the floor under {@code at}, and returns it. */
    private static TeamChestBlockEntity place(GameTestHelper helper, Player player, BlockPos at) {
        ItemStack chests = new ItemStack(TeamChest.ITEM.get());
        player.setItemInHand(InteractionHand.MAIN_HAND, chests);
        helper.placeAt(player, chests, at.below(), Direction.UP);
        helper.assertBlockPresent(TeamChest.BLOCK.get(), at);
        TeamChestBlockEntity chest = helper.getBlockEntity(at);
        helper.assertTrue(chest.team() != null, "a placed chest has a team");
        return chest;
    }
}
