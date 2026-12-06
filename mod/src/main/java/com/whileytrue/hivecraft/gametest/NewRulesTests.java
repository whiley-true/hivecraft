package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.colony.ColonyRules;
import com.whileytrue.hivecraft.compat.FtbClaims;
import com.whileytrue.hivecraft.hive.HiveLands;
import com.whileytrue.hivecraft.turtle.TurtleOwners;
import com.whileytrue.hivecraft.world.AppLink;
import com.whileytrue.hivecraft.world.FirstStart;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.PocketLimit;
import com.whileytrue.hivecraft.world.SetupRestart;
import com.whileytrue.hivecraft.world.SetupSync;
import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import java.util.List;
import java.util.Map;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the rules of mod 2.31.0: a setup changed in the app (SetupSync, AppLink), a player's first
 * start (FirstStart), hive land (HiveLands), the colony drain's rules (ColonyRules), claims
 * (FtbClaims), turtle owners and chunk-loading turtles (TurtleOwners), the pocket computer
 * limit (PocketLimit) and the one Energized Enchanting Table and Brewing Stand a team may have:
 * {@code gradlew runGameTestServer} in mod/. Not covered, for want of a colony and of real players in the
 * test world: a colony taken down off hive land, a player drained or kept out by standing in one (a mock
 * player cannot join this pack's test server), FTB
 * Chunks refusing a claim on its own screen, and a turtle taken from a crafting grid.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class NewRulesTests {
    private static final String SETUP = """
            {"system": {"active_chunks_per_team": 50, "team_limits": {"computers_per_team": 5, "turtles_per_team": 5,
                        "chunk_loading_turtles": true, "chunk_loading_turtles_per_team": 1}},
             "world": {"spawning": "teams", "team_spawn_distance": 1000, "player_starting_resources": "standard", "starving_to_death": true},
             "hivecraft": {"capturable_turtles": true, "colony": {"enemy_colony_entry": "drain", "colony_drain": 4, "colony_drain_kills": false}},
             "teams": {"claimed_chunks_per_team": 300, "teams": [
                {"team": 1, "name": "Reds", "colour": "red", "leader": "Red", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "leader": "random", "hive": true}]}}""";

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private static boolean place(GameTestHelper helper, Player player, Block block, BlockPos at) {
        ItemStack stack = new ItemStack(block);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        helper.placeAt(player, stack, at.below(), Direction.UP);
        return helper.getBlockState(at).is(block);
    }

    /** A world takes the app's setup when its stamp is new, and the heartbeat's answer says when it has been changed since. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void aWorldTakesTheAppsSetup(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        try {
            data.setSetup("");
            JsonObject setup = JsonParser.parseString(SETUP).getAsJsonObject();
            helper.assertFalse(SetupSync.take(server, data, setup, null), "a setup with no stamp is not taken");
            helper.assertTrue(SetupSync.take(server, data, setup, "stamp-one") && data.setupStamp().equals("stamp-one"), "a setup with a stamp the world has not is taken");
            helper.assertTrue(JsonParser.parseString(data.setup()).equals(setup) && data.starvingKills(), "and is the world's setup from then on");
            setup.getAsJsonObject("world").addProperty("starving_to_death", false);
            helper.assertFalse(SetupSync.take(server, data, JsonParser.parseString(SETUP).getAsJsonObject(), "stamp-one"), "the same setup again takes nothing");
            helper.assertTrue(SetupSync.take(server, data, setup, "stamp-two") && !data.starvingKills(), "a new stamp takes the changed setup, and its rules with it");
            setup.getAsJsonObject("system").addProperty("view_distance", 14);
            helper.assertTrue(SetupSync.take(server, data, setup, "stamp-two") && JsonParser.parseString(data.setup()).equals(setup),
                    "a setting changed in the app while the world was down is taken, though the stamp is the one the world has");
            helper.assertFalse(SetupSync.take(server, data, setup, "stamp-three"), "a new stamp on the setup the world has changes nothing");
            helper.assertTrue(data.setupStamp().equals("stamp-three"), "but its stamp is kept");

            helper.assertTrue(AppLink.frozen("{\"status\": \"ok\", \"frozen\": true}") && !AppLink.frozen("{\"status\": \"ok\", \"frozen\": false}") && !AppLink.frozen("{\"status\": \"ok\"}"),
                    "the app says when the host has the game frozen");
            helper.assertTrue(AppLink.restart("{\"status\": \"ok\", \"setup_current\": false, \"restart\": true}"), "the app says the world is to restart by itself");
            helper.assertFalse(AppLink.restart("{\"status\": \"ok\", \"setup_current\": false}") || AppLink.restart("not json"), "an app that does not say so leaves the world held");
            helper.assertTrue(SetupRestart.said(600) && SetupRestart.said(200) && SetupRestart.said(20) && !SetupRestart.said(400) && !SetupRestart.said(590), "the players are warned half a minute ahead, and again as it nears");
            helper.assertTrue(SetupRestart.once("stamp-one", "") && SetupRestart.once("stamp-two", "stamp-one") && !SetupRestart.once("stamp-one", "stamp-one"),
                    "a world restarts once for a setup: not again while it still runs the one it restarted for");
            helper.assertTrue(AppLink.setupCurrent("{\"status\": \"ok\", \"setup_current\": true}"), "the app says the setup is current");
            helper.assertFalse(AppLink.setupCurrent("{\"status\": \"ok\", \"setup_current\": false}"), "the app says the setup was changed");
            helper.assertTrue(AppLink.setupCurrent("{\"status\": \"ok\"}") && AppLink.setupCurrent("not json"), "an app that does not say holds nothing");
        } finally {
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** The team zones stand evenly round spawn, each as far from the next as the setup says, and the standard kit is what it should be. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void aFirstStartHasAPlaceAndAKit(GameTestHelper helper) {
        BlockPos spawn = new BlockPos(100, 64, -40);
        helper.assertTrue(FirstStart.zone(spawn, 0, 1, 2000).equals(spawn), "one team starts at spawn");
        for (int teams = 2; teams <= 5; teams++) {
            for (int index = 0; index < teams; index++) {
                BlockPos here = FirstStart.zone(spawn, index, teams, 2000), next = FirstStart.zone(spawn, (index + 1) % teams, teams, 2000);
                double apart = Math.sqrt(here.distSqr(next));
                helper.assertTrue(Math.abs(apart - 2000) < 3, teams + " teams: zone " + index + " is 2000 blocks from the next, not " + apart);
            }
        }
        List<ItemStack> kit = FirstStart.kit("standard", RandomSource.create(7));
        helper.assertTrue(count(kit, Items.IRON_INGOT) == 3 && count(kit, Items.STONE_PICKAXE) == 1 && count(kit, Items.STONE_SWORD) == 1, "the standard kit has 3 iron ingots, a stone pickaxe and a stone sword");
        for (Item some : List.of(Items.TORCH, Items.OAK_PLANKS, Items.OAK_LOG, Items.APPLE, Items.BREAD)) {
            helper.assertTrue(count(kit, some) >= 1 && count(kit, some) <= 12, "and a few of " + some);
        }
        if (ModList.get().isLoaded("sophisticatedbackpacks")) {
            helper.assertTrue(kit.stream().anyMatch(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals("sophisticatedbackpacks:backpack")), "and a backpack");
        }
        helper.assertTrue(FirstStart.kit("minimal", RandomSource.create(7)).isEmpty(), "the minimal kit is nothing");
        helper.succeed();
    }

    private static int count(List<ItemStack> kit, Item item) {
        return kit.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    /** A team's hive has land; what can only stand at home is placed there and nowhere else, one to a team; a town hall goes on hive land. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void aHiveHasLandAndSomeThingsOnlyStandOnIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        TeamLimits limits = TeamLimits.get(server);
        HiveLands lands = HiveLands.get(server);
        String before = data.setup();
        Player red = helper.makeMockPlayer(GameType.SURVIVAL);
        Player blue = helper.makeMockPlayer(GameType.SURVIVAL);
        Block table = block("hivecraft:energized_enchanting_table");
        try {
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            data.setSetup(SETUP);
            Teams.started(server);
            roster.put(red.getUUID(), "Red", 1);
            roster.put(blue.getUUID(), "Blue", 2);
            lands.setHive(Teams.id(1), null);
            lands.setHive(Teams.id(2), null);

            if (table != Blocks.AIR) helper.assertFalse(place(helper, red, table, new BlockPos(1, 2, 1)), "a team with no hive has no land to place an Energized Enchanting Table on");
            BlockPos hive = helper.absolutePos(new BlockPos(2, 2, 2));
            lands.setHive(Teams.id(1), GlobalPos.of(level.dimension(), hive));
            int reach = HiveLands.reach() * 16;
            helper.assertTrue(lands.hiveLand(Teams.id(1), level.dimension(), hive.offset(reach, 0, -reach)), "the land reaches " + HiveLands.reach() + " chunks each way");
            helper.assertFalse(lands.hiveLand(Teams.id(1), level.dimension(), hive.offset(reach + 16, 0, 0)), "and no further");
            helper.assertFalse(lands.hiveLand(Teams.id(2), level.dimension(), hive), "it is no other team's land");
            helper.assertTrue(HiveLands.home(level, hive.above(), Teams.id(1)) && !HiveLands.home(level, hive.above(), Teams.id(2)), "home is the team's own land");
            if (table != Blocks.AIR) {
                helper.assertTrue(place(helper, red, table, new BlockPos(1, 2, 1)), "on its hive land a team places its Energized Enchanting Table");
                helper.assertFalse(place(helper, red, table, new BlockPos(3, 2, 1)), "and no second one");
                helper.assertFalse(place(helper, blue, table, new BlockPos(3, 2, 1)), "another team cannot place one on land that is not its own");
            }
            Block townHall = block("minecolonies:blockhuttownhall");
            if (townHall != Blocks.AIR) {
                helper.assertFalse(place(helper, blue, townHall, new BlockPos(1, 2, 3)), "a team with no hive cannot place a town hall");
                helper.setBlock(new BlockPos(1, 2, 3), Blocks.AIR);
            }
            HiveLands again = HiveLands.load(lands.save(new net.minecraft.nbt.CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(GlobalPos.of(level.dimension(), hive).equals(again.hiveOf(Teams.id(1))) && again.hiveOf(Teams.id(2)) == null, "the hives come back from saving as they went in");
        } finally {
            for (int x = 1; x <= 3; x++) for (int z = 1; z <= 3; z++) helper.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
            lands.setHive(Teams.id(1), null);
            limits.forget(Teams.id(1));
            limits.forget(Teams.id(2));
            roster.remove(red.getUUID());
            roster.remove(blue.getUUID());
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** The setup's colony rules are read as the app writes them, and a drain that cannot kill stops at half a heart. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void theColonyDrainFollowsTheSetup(GameTestHelper helper) {
        if (!ModList.get().isLoaded("minecolonies")) {
            helper.succeed();
            return;
        }
        ColonyRules.Rules rules = ColonyRules.read(SETUP);
        helper.assertTrue(rules.entry() == ColonyRules.Entry.DRAIN && rules.drain() == 4 && !rules.kills(), "the setup's drain is read");
        ColonyRules.Rules plain = ColonyRules.read("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"drain\"}}}");
        helper.assertTrue(plain.drain() == 3 && plain.kills(), "a setup that does not say drains at 3, and kills");
        helper.assertTrue(ColonyRules.read("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"off\"}}}").entry() == ColonyRules.Entry.OFF, "not allowed is read");
        helper.assertTrue(ColonyRules.read("").entry() == ColonyRules.Entry.ON && ColonyRules.read("{}").entry() == ColonyRules.Entry.ON, "a world with no setup lets everyone in");

        helper.assertTrue(ColonyRules.healthTaken(rules, 20.0F) == 2.0F, "a drain of 4 takes a heart a second");
        helper.assertTrue(ColonyRules.healthTaken(rules, 1.5F) == 0.5F && ColonyRules.healthTaken(rules, 1.0F) == 0.0F, "a drain that cannot kill stops at half a heart");
        helper.assertTrue(ColonyRules.healthTaken(plain, 1.0F) == 1.5F, "one that can takes a player's last health");
        helper.succeed();
    }

    /** Only a team's leader may claim chunks and keep them loaded, and only so many. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void onlyALeaderClaimsAndOnlySoMuch(GameTestHelper helper) {
        if (!ModList.get().isLoaded(FtbClaims.FTB_CHUNKS)) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        String before = data.setup();
        Player leader = helper.makeMockPlayer(GameType.SURVIVAL);
        Player other = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            helper.assertTrue(FtbClaims.claims(server) == 300 && FtbClaims.loads(server) == 50, "the setup's claims and active chunks are the game's");
            roster.put(leader.getUUID(), "Lead", 2);
            roster.put(other.getUUID(), "Other", 2);
            roster.setLeader(2, leader.getUUID());
            helper.assertTrue(FtbClaims.refusal(leader, 0, false) == null && FtbClaims.refusal(leader, 49, true) == null, "a leader claims and loads");
            helper.assertTrue(FtbClaims.refusal(other, 0, false) != null && FtbClaims.refusal(other, 0, true) != null, "anyone else on the team does neither");
            helper.assertTrue(FtbClaims.refusal(leader, 300, false) != null, "a team with its 300 claims gets no more");
            helper.assertTrue(FtbClaims.refusal(leader, 50, true) != null, "nor a team with its 50 active chunks another");
        } finally {
            roster.remove(leader.getUUID());
            roster.remove(other.getUUID());
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    /** A turtle stays its team's whoever puts it down, until a hive captures it; a captured loader still counts for the team it was taken from. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void turtlesHaveOwnersAndLoadersANumber(GameTestHelper helper) {
        if (!ModList.get().isLoaded("computercraft")) {
            helper.succeed();
            return;
        }
        helper.assertTrue(TurtleOwners.allowedIn(SETUP) == 1, "the setup's number of chunk-loading turtles is read");
        helper.assertTrue(TurtleOwners.allowedIn(SETUP.replace("\"chunk_loading_turtles\": true", "\"chunk_loading_turtles\": false")) == 0, "chunk loading off is none at all");
        helper.assertTrue(TurtleOwners.allowedIn("") == TurtleOwners.NO_LIMIT, "a world with no setup has no number");
        TurtleOwners owners = new TurtleOwners();
        UUID reds = Teams.id(1), blues = Teams.id(2);
        helper.assertTrue(owners.owner(7, reds).equals(reds) && owners.owner(7, blues).equals(reds), "a turtle is the team's that first placed it, whoever places it next");
        helper.assertTrue(owners.capture(7, blues) && !owners.capture(7, blues), "a hive captures it, once");
        helper.assertTrue(blues.equals(owners.ownerOf(7)) && reds.equals(owners.firstOwnerOf(7)), "it is the captor's, and still counts as a loader for the team it was taken from");
        helper.assertFalse(owners.capture(-1, blues), "a turtle that was never placed has no id to capture");
        MinecraftServer server = helper.getLevel().getServer();
        TurtleOwners again = TurtleOwners.load(owners.save(new net.minecraft.nbt.CompoundTag(), server.registryAccess()), server.registryAccess());
        helper.assertTrue(blues.equals(again.ownerOf(7)) && reds.equals(again.firstOwnerOf(7)), "the owners come back from saving as they went in");
        helper.assertFalse(TurtleOwners.loader(new ItemStack(Items.STONE)), "a stone is no chunk-loading turtle");
        helper.succeed();
    }

    /** A player has one pocket computer: another is not theirs to craft or carry until it is destroyed. */
    @GameTest(template = "empty", batch = "new_rules")
    public static void aPlayerHasOnePocketComputer(GameTestHelper helper) {
        Item pocket = BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:pocket_computer_normal"));
        if (pocket == Items.AIR) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        Player first = helper.makeMockPlayer(GameType.SURVIVAL);
        Player second = helper.makeMockPlayer(GameType.SURVIVAL);
        PocketLimit.Owners owners = PocketLimit.Owners.get(server);
        try {
            data.setSetup("");
            helper.assertTrue(PocketLimit.rule(server) == PocketLimit.Rule.NONE, "a world with no setup has no rule on pocket computers");
            data.setSetup("{\"hivecraft\": {\"pocket_computers\": false}}");
            helper.assertTrue(PocketLimit.rule(server) == PocketLimit.Rule.OFF, "the setup can take them out of the game");
            helper.assertFalse(PocketLimit.mayCraft(first, new ItemStack(pocket)), "where there are none, none is crafted");
            first.getInventory().add(new ItemStack(pocket));
            helper.assertTrue(PocketLimit.look(first, PocketLimit.Rule.OFF) == 1 && first.getInventory().countItem(pocket) == 0, "and one carried is dropped");
            data.setSetup(SETUP);
            helper.assertTrue(PocketLimit.rule(server) == PocketLimit.Rule.ONE_EACH, "a setup that does not say has them, one a player");

            helper.assertTrue(PocketLimit.mayCraft(first, new ItemStack(pocket)), "a player with none may craft one");
            first.getInventory().add(new ItemStack(pocket));
            helper.assertTrue(PocketLimit.look(first, PocketLimit.Rule.ONE_EACH) == 0, "the first one a player carries is kept");
            ItemStack theirs = ItemStack.EMPTY;
            for (int slot = 0; slot < first.getInventory().getContainerSize(); slot++) {
                if (PocketLimit.is(first.getInventory().getItem(slot))) theirs = first.getInventory().getItem(slot);
            }
            helper.assertTrue(first.getUUID().equals(PocketLimit.ownerOf(theirs)) && owners.has(first.getUUID()), "and is theirs from then on");
            helper.assertFalse(PocketLimit.mayCraft(first, new ItemStack(pocket)), "a player who has theirs crafts no other");
            helper.assertTrue(PocketLimit.mayCraft(first, new ItemStack(Items.STONE)), "anything else is theirs to craft");
            first.getInventory().add(new ItemStack(pocket));
            helper.assertTrue(PocketLimit.look(first, PocketLimit.Rule.ONE_EACH) == 1 && first.getInventory().countItem(pocket) == 1, "a second is dropped");

            second.getInventory().add(theirs.copy());
            helper.assertTrue(PocketLimit.look(second, PocketLimit.Rule.ONE_EACH) == 1 && !owners.has(second.getUUID()), "another player's is not carried, and makes nobody an owner");
            helper.assertTrue(PocketLimit.mayCraft(second, new ItemStack(pocket)), "so that player may still craft their own");

            // burnt where it lies: gone, and its player may craft another (mixin/PocketDestroyedMixin)
            net.minecraft.world.entity.item.ItemEntity lying = new net.minecraft.world.entity.item.ItemEntity(helper.getLevel(),
                    helper.absolutePos(new BlockPos(1, 2, 1)).getX() + 0.5, helper.absolutePos(new BlockPos(1, 2, 1)).getY(), helper.absolutePos(new BlockPos(1, 2, 1)).getZ() + 0.5, theirs.copy());
            helper.getLevel().addFreshEntity(lying);
            lying.hurt(helper.getLevel().damageSources().lava(), 100);
            helper.assertTrue(lying.isRemoved() && !owners.has(first.getUUID()), "a pocket computer that burns frees its player");
            helper.assertTrue(PocketLimit.mayCraft(first, new ItemStack(pocket)), "who may craft another");

            // made and used up by a player's hand alone: a machine that asks the game finds no recipe (mixin/PocketByHandMixin)
            net.minecraft.world.item.crafting.RecipeManager recipes = server.getRecipeManager();
            ItemStack stone = new ItemStack(Items.STONE);
            net.minecraft.world.item.crafting.CraftingInput making = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(stone, stone, stone,
                    stone, new ItemStack(Items.GOLDEN_APPLE), stone, stone, new ItemStack(Items.GLASS_PANE), stone));
            net.minecraft.world.item.crafting.CraftingInput using = net.minecraft.world.item.crafting.CraftingInput.of(1, 2, List.of(
                    new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("computercraft:speaker"))), new ItemStack(pocket)));
            net.minecraft.world.item.crafting.CraftingInput planks = net.minecraft.world.item.crafting.CraftingInput.of(1, 1, List.of(new ItemStack(Items.OAK_LOG)));
            net.minecraft.server.level.ServerPlayer hand = new net.minecraft.server.level.ServerPlayer(server, helper.getLevel(),
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), "PocketHand"), net.minecraft.server.level.ClientInformation.createDefault());
            java.util.function.Function<net.minecraft.world.item.crafting.CraftingInput, Boolean> found = input ->
                    recipes.getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, helper.getLevel()).isPresent();
            helper.assertTrue(found.apply(planks), "a machine still finds every other recipe");
            helper.assertFalse(found.apply(making), "a machine finds no recipe that makes a pocket computer");
            helper.assertFalse(found.apply(using), "nor one that takes a pocket computer");
            helper.assertTrue(recipes.getRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, making, helper.getLevel()).isEmpty(), "however it asks");
            com.whileytrue.hivecraft.hive.HandCraft.begin(hand);
            boolean made = found.apply(making), used = found.apply(using);
            com.whileytrue.hivecraft.hive.HandCraft.end();
            helper.assertTrue(made && used, "a player's hand finds both");
            data.setSetup("");
            helper.assertTrue(found.apply(making), "and a world with no setup has no such rule");
            data.setSetup(SETUP);

            owners.set(first.getUUID(), true);
            PocketLimit.destroyed(server, new ItemStack(pocket));
            helper.assertTrue(owners.has(first.getUUID()), "one that is nobody's frees nobody");
            PocketLimit.Owners again = PocketLimit.Owners.load(owners.save(new net.minecraft.nbt.CompoundTag(), server.registryAccess()), server.registryAccess());
            helper.assertTrue(again.has(first.getUUID()) && !again.has(second.getUUID()), "the owners come back from saving as they went in");
        } finally {
            owners.set(first.getUUID(), false);
            owners.set(second.getUUID(), false);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }
}
