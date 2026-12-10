package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.chest.TeamChestStorage;
import com.whileytrue.hivecraft.potion.Trespass;
import com.whileytrue.hivecraft.potion.TrespassLimit;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import dan200.computercraft.shared.turtle.blocks.TurtleBlockEntity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for what a team may have only so many of (world/TeamLimits) and may hold only so many of
 * (potion/TrespassLimit): {@code gradlew runGameTestServer} in mod/, against the real CC: Tweaked, which
 * the development runs have. Mock players are not online, so the look every second, the pick-up rule and
 * what an offline player is remembered to hold on leaving are tried by their parts, not as a game plays
 * them. Geo scanners and environment detectors go by the same code as computers and are not placed here.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class TeamLimitTests {
    private static final String SETUP = """
            {"system": {"team_limits": {"computers_per_team": 5, "turtles_per_team": 5}},
             "hivecraft": {"colony": {"potion_of_trespass": true, "trespass_potions_per_team": 4}},
             "teams": {"teams": [
                {"team": 1, "name": "Reds", "colour": "red", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "hive": true}]}}""";

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    /** Places a block as the player would, on the floor under {@code at}; whether it stands there after. */
    private static boolean place(GameTestHelper helper, Player player, Block block, BlockPos at) {
        ItemStack stack = new ItemStack(block);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        helper.placeAt(player, stack, at.below(), Direction.UP);
        return helper.getBlockState(at).is(block);
    }

    /**
     * Computers, turtles and Refined Storage's controller wait for a founded hive: a team with none places
     * none and opens no pocket computer, a machine places one only on the land of a team with a hive, and a
     * computer of a team with no hive does not switch on.
     */
    @GameTest(template = "empty", batch = "team_limits")
    public static void computersWaitForAFoundedHive(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamLimits limits = TeamLimits.get(server);
        com.whileytrue.hivecraft.hive.HiveLands lands = com.whileytrue.hivecraft.hive.HiveLands.get(server);
        String before = data.setup();
        Block computer = block("computercraft:computer_normal");
        Block turtle = block("computercraft:turtle_normal");
        Player red = helper.makeMockPlayer(GameType.SURVIVAL);
        Player blue = helper.makeMockPlayer(GameType.SURVIVAL);
        Player builder = helper.makeMockPlayer(GameType.CREATIVE);
        Player machine = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        try {
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveGate.gated(ResourceLocation.parse("refinedstorage:controller"))
                    && com.whileytrue.hivecraft.hive.HiveGate.gated(ResourceLocation.parse("refinedstorage:light_blue_controller"))
                    && !com.whileytrue.hivecraft.hive.HiveGate.gated(ResourceLocation.parse("refinedstorage:creative_controller"))
                    && !com.whileytrue.hivecraft.hive.HiveGate.gated(ResourceLocation.parse("refinedstorage:grid")),
                    "Refined Storage's controller waits in every colour, and nothing else of it does");
            if (computer == Blocks.AIR) {
                helper.succeed();
                return;
            }
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            data.setSetup(SETUP);
            Teams.started(server);
            roster.put(red.getUUID(), "Red", 1);
            roster.put(blue.getUUID(), "Blue", 2);
            lands.setHive(Teams.id(1), null);
            lands.setHive(Teams.id(2), null);
            net.minecraft.world.item.ItemStack pocket = new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:pocket_computer_normal")));

            helper.assertFalse(place(helper, red, computer, new BlockPos(1, 2, 1)), "a team with no hive places no computer");
            helper.assertFalse(place(helper, red, turtle, new BlockPos(1, 2, 1)), "and no turtle");
            helper.assertTrue(place(helper, builder, computer, new BlockPos(1, 2, 1)), "a player in creative places one all the same");
            helper.assertFalse(place(helper, machine, computer, new BlockPos(3, 2, 1)), "a machine places none where no team has land");
            red.setItemInHand(InteractionHand.MAIN_HAND, pocket);
            helper.assertTrue(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem(red, InteractionHand.MAIN_HAND)).isCanceled(),
                    "a pocket computer does not open for a team with no hive");

            GlobalPos hive = GlobalPos.of(level.dimension(), helper.absolutePos(new BlockPos(2, 2, 2)));
            lands.setHive(Teams.id(1), hive);
            helper.assertTrue(place(helper, red, computer, new BlockPos(1, 2, 3)), "a team with a hive places its computers");
            helper.assertTrue(place(helper, red, turtle, new BlockPos(3, 2, 3)), "and its turtles");
            helper.assertFalse(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem(red, InteractionHand.MAIN_HAND)).isCanceled(),
                    "and opens its pocket computers");
            helper.assertFalse(place(helper, blue, computer, new BlockPos(2, 2, 3)), "another team with none still places nothing, on that land or off it");
            helper.assertTrue(place(helper, machine, computer, new BlockPos(3, 2, 1)), "a machine places one on the land of a team with a hive");
            GlobalPos placed = GlobalPos.of(level.dimension(), helper.absolutePos(new BlockPos(3, 2, 1)));
            helper.assertTrue(Teams.id(1).equals(limits.teamAt(placed, TeamLimits.Kind.COMPUTER)), "and it is counted against that team");
            helper.assertTrue(limits.count(Teams.id(1), TeamLimits.Kind.COMPUTER) == 2, "with the one its player placed");

            // one standing from before: written down against a team that has no hive
            BlockPos old = helper.absolutePos(new BlockPos(1, 2, 1));
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveGate.mayRun(level, old), "a computer that is nobody's is left alone");
            TeamLimits.placeFor(level, old, Teams.id(2), TeamLimits.Kind.COMPUTER, null);
            helper.assertFalse(com.whileytrue.hivecraft.hive.HiveGate.mayRun(level, old), "a computer of a team with no hive does not switch on");
            helper.assertTrue(java.util.Arrays.stream(dan200.computercraft.shared.computer.core.ServerComputer.class.getDeclaredMethods())
                    .anyMatch(method -> method.getName().contains("hivecraft$waitsForAHive")), "CC: Tweaked's own switch asks the gate");
            lands.setHive(Teams.id(2), GlobalPos.of(level.dimension(), old.offset(4000, 0, 0)));
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveGate.mayRun(level, old), "once its team founds, it does");
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveGate.mayRun(level, placed.pos()), "as one of a team with a hive always did");
        } finally {
            for (int x = 1; x <= 3; x++) for (int z = 1; z <= 3; z++) helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            lands.setHive(Teams.id(1), null);
            lands.setHive(Teams.id(2), null);
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            roster.remove(red.getUUID());
            roster.remove(blue.getUUID());
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** A team places as many computers as the setup lets it, and a turtle is counted where it has moved to. */
    @GameTest(template = "empty", batch = "team_limits")
    public static void aTeamIsHeldToItsNumberOfComputersAndTurtles(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamLimits limits = TeamLimits.get(server);
        String before = data.setup();
        Block computer = block("computercraft:computer_normal");
        Block turtle = block("computercraft:turtle_normal");
        Player red = helper.makeMockPlayer(GameType.SURVIVAL);
        Player alsoRed = helper.makeMockPlayer(GameType.SURVIVAL);
        Player blue = helper.makeMockPlayer(GameType.SURVIVAL);
        Player builder = helper.makeMockPlayer(GameType.CREATIVE);
        try {
            // the test world is kept from run to run, and what an earlier run left written down still counts
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            data.setSetup("");
            helper.assertTrue(TeamLimits.Kind.COMPUTER.limit(server) == 0, "a world with no setup has no limit on computers");
            data.setSetup(SETUP);
            Teams.started(server);
            helper.assertTrue(TeamLimits.Kind.COMPUTER.limit(server) == 5 && TeamLimits.Kind.TURTLE.limit(server) == 5, "the setup's limits are the game's");
            roster.put(red.getUUID(), "Red", 1);
            roster.put(alsoRed.getUUID(), "AlsoRed", 1);
            roster.put(blue.getUUID(), "Blue", 2);
            roster.put(builder.getUUID(), "Builder", 1);
            // both teams have founded: computers and turtles wait for a hive (hive/HiveGate), far off so that this is no hive land
            for (int number = 1; number <= 2; number++) com.whileytrue.hivecraft.hive.HiveLands.get(server).setHive(Teams.id(number), GlobalPos.of(level.dimension(), new BlockPos(900000 * number, 64, 900000)));

            for (int x = 1; x <= 5; x++) {
                helper.assertTrue(place(helper, x % 2 == 0 ? alsoRed : red, computer, new BlockPos(x, 2, 1)), "computer " + x + " of 5 is placed");
            }
            helper.assertTrue(limits.count(Teams.id(1), TeamLimits.Kind.COMPUTER) == 5, "all five are the team's, whichever of its players placed them");
            helper.assertFalse(place(helper, alsoRed, computer, new BlockPos(6, 2, 1)), "a sixth is refused");
            helper.assertTrue(place(helper, blue, computer, new BlockPos(6, 2, 1)), "another team places its own");
            helper.assertTrue(place(helper, builder, computer, new BlockPos(1, 2, 3)) && limits.count(Teams.id(1), TeamLimits.Kind.COMPUTER) == 5,
                    "a player in creative places past the limit, and is not counted");
            helper.setBlock(new BlockPos(3, 2, 1), Blocks.AIR);
            helper.assertTrue(place(helper, red, computer, new BlockPos(3, 2, 3)), "with one of its five gone, the team places another");
            helper.assertTrue(place(helper, red, turtle, new BlockPos(1, 2, 5)), "turtles are counted apart from computers");

            BlockPos from = helper.absolutePos(new BlockPos(1, 2, 5));
            BlockPos to = helper.absolutePos(new BlockPos(2, 2, 5));
            helper.assertTrue(limits.places(Teams.id(1), TeamLimits.Kind.TURTLE).equals(Set.of(GlobalPos.of(level.dimension(), from))), "a turtle is counted where it was placed");
            TurtleBlockEntity moving = (TurtleBlockEntity) level.getBlockEntity(from);
            helper.assertTrue(moving.getAccess().teleportTo(level, to), "the turtle moves");
            helper.assertTrue(limits.places(Teams.id(1), TeamLimits.Kind.TURTLE).equals(Set.of(GlobalPos.of(level.dimension(), to))), "and is counted where it stands now");

            TeamLimits again = TeamLimits.load(limits.save(new net.minecraft.nbt.CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.places(Teams.id(1), TeamLimits.Kind.COMPUTER).equals(limits.places(Teams.id(1), TeamLimits.Kind.COMPUTER))
                    && again.count(Teams.id(2), TeamLimits.Kind.COMPUTER) == 1 && again.count(Teams.id(1), TeamLimits.Kind.TURTLE) == 1, "the count comes back from saving as it went in");
        } finally {
            for (int number = 1; number <= 2; number++) com.whileytrue.hivecraft.hive.HiveLands.get(server).setHive(Teams.id(number), null);
            for (int x = 1; x <= 6; x++) {
                for (int z = 1; z <= 5; z += 2) helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            }
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            for (Player player : List.of(red, alsoRed, blue, builder)) roster.remove(player.getUUID());
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** A team holds as many Potions of Trespass as the setup lets it, counted across its players and its chest. */
    @GameTest(template = "empty", batch = "team_limits")
    public static void aTeamIsHeldToItsPotionsOfTrespass(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        String before = data.setup();
        Player first = helper.makeMockPlayer(GameType.SURVIVAL);
        Player second = helper.makeMockPlayer(GameType.SURVIVAL);
        UUID away = UUID.randomUUID();
        TrespassLimit.Remembered remembered = TrespassLimit.Remembered.get(server);
        SimpleContainer chest = TeamChestStorage.get(server).stash(Teams.id(1)).items;
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            TrespassLimit.started(server);
            helper.assertTrue(TrespassLimit.limit() == 4, "the setup's limit is the game's");
            roster.put(first.getUUID(), "First", 1);
            roster.put(second.getUUID(), "Second", 1);
            roster.put(away, "Away", 1);
            Teams.Team reds = Teams.byNumber(1);

            first.getInventory().add(new ItemStack(Trespass.ITEM.get(), 3));
            second.getInventory().add(new ItemStack(Trespass.ITEM.get(), 2));
            second.containerMenu.setCarried(new ItemStack(Trespass.ITEM.get(), 1));
            helper.assertTrue(TrespassLimit.carried(first) == 3 && TrespassLimit.carried(second) == 3, "a player holds what is in their inventory and on their cursor");
            chest.setItem(0, new ItemStack(Trespass.ITEM.get(), 1));
            helper.assertTrue(TrespassLimit.heldElsewhere(server, reds, List.of(first, second)) == 1, "the team chest's are the team's");
            remembered.set(away, 2);
            helper.assertTrue(TrespassLimit.heldElsewhere(server, reds, List.of(first, second)) == 3, "and so are those a player took offline");
            remembered.set(away, 0);

            Map<ItemStack, Player> taken = TrespassLimit.takeExcess(List.of(first, second), 1, 4);
            int out = taken.keySet().stream().mapToInt(ItemStack::getCount).sum();
            helper.assertTrue(out == 3 && taken.values().stream().allMatch(player -> player == second), "seven held with four allowed: three are taken, from the last player");
            helper.assertTrue(TrespassLimit.carried(first) == 3 && TrespassLimit.carried(second) == 0, "and the team is left with its four, the chest's among them");
            helper.assertTrue(TrespassLimit.takeExcess(List.of(first, second), 1, 4).isEmpty(), "a team at its limit loses nothing");

            data.setSetup(SETUP.replace("\"trespass_potions_per_team\": 4", "\"trespass_potions_per_team\": \"unlimited\""));
            TrespassLimit.started(server);
            helper.assertTrue(TrespassLimit.limit() == 0, "unlimited is no limit");
            data.setSetup(SETUP.replace("\"potion_of_trespass\": true", "\"potion_of_trespass\": false"));
            TrespassLimit.started(server);
            helper.assertTrue(TrespassLimit.limit() == 0, "nor is there one where the potion is off");
        } finally {
            chest.clearContent();
            remembered.set(away, 0);
            for (UUID player : List.of(first.getUUID(), second.getUUID(), away)) roster.remove(player);
            data.setSetup(before);
            Teams.started(server);
            TrespassLimit.started(server);
        }
        helper.succeed();
    }
}
