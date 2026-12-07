package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.net.MapTilePayload;
import com.whileytrue.hivecraft.world.AppLink;
import com.whileytrue.hivecraft.world.CommandVotes;
import com.whileytrue.hivecraft.world.FirstStart;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.HostCommands;
import com.whileytrue.hivecraft.world.MapPull;
import com.whileytrue.hivecraft.world.RaidRules;
import com.whileytrue.hivecraft.world.StopGuard;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import com.whileytrue.hivecraft.world.Whereabouts;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the rules of mods 2.33.0 and 2.34.0 (the setup's other raid settings and what it protects
 * from raiders, RaidRules; the host's own commands, HostCommands): the setup's raid rules written into Custom Raids' file
 * (RaidRules), votes on commands (CommandVotes), a player's map put together from its pieces and when the
 * maps are asked for (MapPull), who the app says will watch (AppLink.spectators), where the world is made
 * before play and how far a random start may be (FirstStart): {@code gradlew runGameTestServer} in mod/.
 * Not covered: Custom Raids reading the file again, a voted command being run, a player's game reading
 * JourneyMap's folder and the tile reaching the app, a watcher being put to watch as they join, and
 * Chunky making one zone after another: each needs the other mod, a player's own game, or the app.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class MoreRulesTests {
    private static final String SHIPPED = """
            {"raidTypes": [
              {"id": "shamble", "enabled": true, "minColonyRaidLevel": 1, "weight": 10, "allowDaySpawn": false, "spawnTimeMode": "night_only",
               "spawnEntries": [{"entityId": "minecraft:zombie", "minCount": 3, "maxCount": 5}],
               "waves": [{"id": "wave_1", "spawnEntries": [{"entityId": "minecraft:zombie", "minCount": 3, "maxCount": 5}]},
                         {"id": "wave_2", "spawnEntries": [{"entityId": "minecraft:zombie", "minCount": 3, "maxCount": 5}, {"entityId": "minecraft:husk", "minCount": 1, "maxCount": 2}]}]},
              {"id": "crawl", "enabled": true, "minColonyRaidLevel": 3, "weight": 7, "allowDaySpawn": false, "spawnTimeMode": "night_only",
               "spawnEntries": [{"entityId": "minecraft:spider", "minCount": 3, "maxCount": 5}],
               "waves": [{"id": "wave_1", "spawnEntries": [{"entityId": "minecraft:spider", "minCount": 3, "maxCount": 5}]}]},
              {"id": "volley", "enabled": true, "minColonyRaidLevel": 6, "weight": 8, "allowDaySpawn": false, "spawnTimeMode": "night_only",
               "spawnEntries": [{"entityId": "minecraft:skeleton", "minCount": 3, "maxCount": 4}],
               "waves": [{"id": "wave_1", "spawnEntries": [{"entityId": "minecraft:skeleton", "minCount": 3, "maxCount": 4}]}]}]}""";
    private static final String SETUP = """
            {"system": {"map_pull": "play", "map_pull_hours": 2},
             "world": {"commands": "player_vote", "command_vote_percent": 60, "spawning": "random", "random_spawn_distance": 400},
             "hivecraft": {"raids": {"raids": true, "raid_types": ["shamble", "crawl"], "raid_rules": {
                "shamble": {"mobs": ["minecraft:husk"], "min_colony_level": 4, "weight": 2, "by_day": true},
                "crawl": {"mobs": [], "min_colony_level": 3, "weight": 7, "by_day": false}}}},
             "teams": {"starting_players": ["Ann", "Bob"], "teams": [
                {"team": 1, "name": "Reds", "colour": "red", "leader": "random", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "leader": "random", "hive": true}]}}""";

    private static JsonObject raid(JsonObject file, String id) {
        for (var each : file.getAsJsonArray("raidTypes")) {
            if (each.getAsJsonObject().get("id").getAsString().equals(id)) return each.getAsJsonObject();
        }
        throw new IllegalStateException(id);
    }

    /** Custom Raids' file is written from the pack's as the setup has each raid. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theSetupsRaidRulesAreWrittenForCustomRaids(GameTestHelper helper) {
        JsonObject shipped = JsonParser.parseString(SHIPPED).getAsJsonObject();
        JsonObject written = RaidRules.apply(shipped, RaidRules.raidsOf(SETUP));
        JsonObject shamble = raid(written, "shamble"), crawl = raid(written, "crawl"), volley = raid(written, "volley");
        helper.assertTrue(shamble.get("enabled").getAsBoolean() && shamble.get("minColonyRaidLevel").getAsInt() == 4 && shamble.get("weight").getAsInt() == 2, "a raid that can come has its level and weight");
        helper.assertTrue(shamble.get("allowDaySpawn").getAsBoolean() && shamble.get("spawnTimeMode").getAsString().equals("both"), "and comes by day too");
        JsonArray waves = shamble.getAsJsonArray("waves");
        helper.assertTrue(waves.size() == 1 && waves.get(0).getAsJsonObject().get("id").getAsString().equals("wave_2"), "a wave left with no mob is dropped");
        helper.assertTrue(waves.get(0).getAsJsonObject().getAsJsonArray("spawnEntries").size() == 1 && shamble.getAsJsonArray("spawnEntries").toString().contains("husk"),
                "and only the mobs ticked are left, in the waves and in the raid's own list");
        helper.assertFalse(crawl.get("enabled").getAsBoolean(), "a raid left with no mob at all is switched off");
        helper.assertFalse(volley.get("enabled").getAsBoolean(), "and so is one the setup does not list");
        helper.assertTrue(raid(shipped, "shamble").getAsJsonArray("waves").size() == 2, "the pack's own file is not changed by it");

        JsonObject off = RaidRules.apply(shipped, JsonParser.parseString("{\"raids\": false}").getAsJsonObject());
        helper.assertTrue(off.getAsJsonArray("raidTypes").asList().stream().noneMatch(each -> each.getAsJsonObject().get("enabled").getAsBoolean()), "with raids off, every raid is");
        JsonObject old = RaidRules.apply(shipped, JsonParser.parseString("{\"raids\": true, \"raid_types\": [\"volley\"]}").getAsJsonObject());
        helper.assertTrue(raid(old, "volley").get("enabled").getAsBoolean() && !raid(old, "shamble").get("enabled").getAsBoolean() && raid(old, "volley").get("weight").getAsInt() == 8,
                "a setup with no rules only switches raids on and off");
        helper.assertTrue(RaidRules.raidsOf("") == null && RaidRules.raidsOf("{\"hivecraft\": {}}") == null, "a world whose setup says nothing of raids changes nothing");
        helper.succeed();
    }

    /** The setup's other raid settings are read, MineColonies' difficulty goes in step, and what the setup protects is spared. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theSetupsRaidSettingsAreReadAndItsBlocksSpared(GameTestHelper helper) {
        String setup = """
                {"hivecraft": {"raid_difficulty": 2.4, "raids": {"raids": true, "raid_nights_average": 20, "raid_nights_minimum": 12, "max_raiders": "unlimited",
                   "raiders_break_blocks": true, "raiders_break_doors": false, "raid_protected_mods": ["computercraft"], "raid_protected_blocks": ["minecraft:iron_door"]}}}""";
        RaidRules.Settings read = RaidRules.read(setup);
        helper.assertTrue(read.on() && read.difficulty() == 2.4 && read.average() == 20 && read.minimum() == 12 && read.maxRaiders() == 0, "the setup's raid settings are read, no limit as 0");
        helper.assertTrue(read.breakBlocks() && !read.breakDoors() && read.mods().equals(Set.of("computercraft")), "with what raiders break, and the mods they do not");
        helper.assertTrue(RaidRules.read("") == null && RaidRules.read("{\"hivecraft\": {}}") == null, "a setup that says nothing of raids sets nothing");
        RaidRules.Settings plain = RaidRules.read("{\"hivecraft\": {\"raids\": {\"raids\": true}}}");
        helper.assertTrue(plain.difficulty() == 1.5 && plain.average() == 14 && plain.minimum() == 10 && plain.breakBlocks() && plain.breakDoors(), "what a setup leaves out is as the pack has it");
        helper.assertTrue(RaidRules.coloniesDifficulty(1.5) == 5 && RaidRules.coloniesDifficulty(3) == 10 && RaidRules.coloniesDifficulty(0.5) == 2 && RaidRules.coloniesDifficulty(2.4) == 8,
                "MineColonies' difficulty goes in step: 1.5x is its 5, 3x its 10");
        try {
            RaidRules.set(null);
            helper.assertFalse(RaidRules.spared(net.minecraft.world.level.block.Blocks.IRON_DOOR.defaultBlockState()) || RaidRules.doorsHold(), "a world with no setup spares nothing");
            RaidRules.set(read);
            helper.assertTrue(RaidRules.spared(net.minecraft.world.level.block.Blocks.IRON_DOOR.defaultBlockState()), "a block the setup names is spared");
            helper.assertFalse(RaidRules.spared(net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState()), "and one it does not name is not");
            var computer = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("computercraft:computer_normal"));
            if (computer != net.minecraft.world.level.block.Blocks.AIR) helper.assertTrue(RaidRules.spared(computer.defaultBlockState()), "every block of a protected mod is spared");
            helper.assertTrue(RaidRules.doorsHold(), "with raiders breaking no doors, doors hold");
            RaidRules.set(plain);
            helper.assertFalse(RaidRules.doorsHold(), "and with them breaking doors, they do not");
        } finally {
            RaidRules.applyTo(helper.getLevel().getServer());
        }
        helper.succeed();
    }

    private static final String RAIDS_SETUP = """
            {"hivecraft": {"raid_difficulty": 2.4, "raids": {"raids": true, "raid_nights_average": 20, "raid_nights_minimum": 12, "max_raiders": 30,
               "raiders_break_blocks": false, "raiders_break_doors": false, "raid_protected_mods": [], "raid_protected_blocks": [],
               "raid_types": ["shamble"], "raid_rules": {"shamble": {"mobs": ["minecraft:husk"], "min_colony_level": 4, "weight": 2, "by_day": true}}}}}""";
    private static final String RAIDS_BACK = """
            {"hivecraft": {"raid_difficulty": 1.5, "raids": {"raids": true, "raid_nights_average": 14, "raid_nights_minimum": 10, "max_raiders": 80,
               "raiders_break_blocks": true, "raiders_break_doors": true}}}""";

    /** The setup's raid settings land in MineColonies' own settings, where its raids go by them. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theSetupsRaidSettingsLandInMineColonies(GameTestHelper helper) {
        if (!ModList.get().isLoaded("minecolonies")) {
            helper.succeed();
            return;
        }
        try {
            RaidRules.put(RAIDS_SETUP);
            helper.assertTrue(Integer.valueOf(8).equals(RaidRules.coloniesSetting("raidDifficulty")), "2.4x is MineColonies' difficulty 8, and it stands at " + RaidRules.coloniesSetting("raidDifficulty"));
            helper.assertTrue(Integer.valueOf(20).equals(RaidRules.coloniesSetting("averageNumberOfNightsBetweenRaids")) && Integer.valueOf(12).equals(RaidRules.coloniesSetting("minimumNumberOfNightsBetweenRaids")),
                    "the nights between raids are MineColonies'");
            helper.assertTrue(Integer.valueOf(30).equals(RaidRules.coloniesSetting("maxRaiders")), "and the most raiders");
            helper.assertTrue(Boolean.FALSE.equals(RaidRules.coloniesSetting("raidersbreakblocks")) && Boolean.FALSE.equals(RaidRules.coloniesSetting("raidersbreakdoors")), "raiders break neither blocks nor doors");
            helper.assertTrue(Boolean.TRUE.equals(RaidRules.coloniesSetting("enableColonyRaids")), "and raids are on");
            RaidRules.put(RAIDS_SETUP.replace("\"raids\": true", "\"raids\": false").replace("\"max_raiders\": 30", "\"max_raiders\": \"unlimited\""));
            helper.assertTrue(Boolean.FALSE.equals(RaidRules.coloniesSetting("enableColonyRaids")), "with raids off in the setup, MineColonies sends none");
            helper.assertTrue(Integer.valueOf(RaidRules.MOST_RAIDERS).equals(RaidRules.coloniesSetting("maxRaiders")), "and no limit is MineColonies' most");
        } finally {
            RaidRules.put(RAIDS_BACK);
            RaidRules.applyTo(helper.getLevel().getServer());
        }
        helper.assertTrue(Integer.valueOf(5).equals(RaidRules.coloniesSetting("raidDifficulty")) && Boolean.TRUE.equals(RaidRules.coloniesSetting("raidersbreakdoors")), "the settings are put back as the pack has them");
        helper.succeed();
    }

    /** With Custom Raids in the game: its own settings are set, its file of raids is written, and the raids it holds are the setup's. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theSetupsRaidsLandInCustomRaids(GameTestHelper helper) throws Exception {
        if (!ModList.get().isLoaded(RaidRules.MOD)) {
            helper.succeed(); // only where the pack's jar was found for the development runs (build.gradle)
            return;
        }
        java.nio.file.Path config = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        java.nio.file.Path file = config.resolve("mccustomraids-raids.json"), base = config.resolve("mccustomraids-raids.hivecraft-base.json");
        String fileBefore = java.nio.file.Files.readString(file);
        String baseBefore = java.nio.file.Files.isRegularFile(base) ? java.nio.file.Files.readString(base) : null;
        Class<?> manager = Class.forName("com.example.customraids.config.DynamicRaidTypeManager");
        try {
            java.nio.file.Files.writeString(file, SHIPPED); // the pack's file, as a server starts with it
            java.nio.file.Files.deleteIfExists(base);
            RaidRules.put(RAIDS_SETUP);
            helper.assertTrue(Double.valueOf(2.4).equals(RaidRules.customRaidsSetting("RAID_DIFFICULTY_MULTIPLIER")), "Custom Raids' raiders are 2.4 times as strong: " + RaidRules.customRaidsSetting("RAID_DIFFICULTY_MULTIPLIER"));
            helper.assertTrue(Boolean.TRUE.equals(RaidRules.customRaidsSetting("ENABLE_CUSTOM_RAIDS")), "and its raids are on");
            helper.assertTrue(JsonParser.parseString(java.nio.file.Files.readString(base)).equals(JsonParser.parseString(SHIPPED)), "the pack's file is kept beside the one written");
            Object shamble = manager.getMethod("getById", String.class).invoke(null, "shamble");
            Object crawl = manager.getMethod("getById", String.class).invoke(null, "crawl");
            Class<?> raid = shamble.getClass();
            helper.assertTrue(raid.getField("enabled").getBoolean(shamble) && raid.getField("weight").getInt(shamble) == 2 && raid.getField("minColonyRaidLevel").getInt(shamble) == 4,
                    "Custom Raids holds the raid as the setup has it: its weight and its colony raid level");
            helper.assertTrue(raid.getField("allowDaySpawn").getBoolean(shamble) && ((java.util.List<?>) raid.getField("waves").get(shamble)).size() == 1, "by day too, and with the one wave that still has a mob");
            helper.assertFalse(raid.getField("enabled").getBoolean(crawl), "and a raid the setup does not list is switched off in it");
            RaidRules.put(RAIDS_SETUP.replace("\"raids\": true", "\"raids\": false"));
            helper.assertTrue(Boolean.FALSE.equals(RaidRules.customRaidsSetting("ENABLE_CUSTOM_RAIDS")), "with raids off in the setup, Custom Raids sends none");
        } finally {
            RaidRules.put(RAIDS_BACK);
            java.nio.file.Files.writeString(file, fileBefore);
            if (baseBefore == null) java.nio.file.Files.deleteIfExists(base);
            else java.nio.file.Files.writeString(base, baseBefore);
            manager.getMethod("reload").invoke(null);
            RaidRules.applyTo(helper.getLevel().getServer());
        }
        helper.succeed();
    }

    /** A stuck MineColonies raider breaks the block in its way, and leaves a block the setup protects standing. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void aRaiderLeavesAProtectedBlockStanding(GameTestHelper helper) throws Exception {
        if (!ModList.get().isLoaded("minecolonies")) {
            helper.succeed();
            return;
        }
        // MineColonies' own way of breaking a block for a stuck raider, called as its pathing calls it
        Class<?> stuck = Class.forName("com.minecolonies.core.entity.pathfinding.navigation.PathingStuckHandler");
        Object handler = stuck.getMethod("createStuckHandler").invoke(null);
        java.lang.reflect.Method breaks = stuck.getDeclaredMethod("setAirIfPossible", net.minecraft.world.level.Level.class, BlockPos.class);
        breaks.setAccessible(true);
        BlockPos planks = new BlockPos(1, 2, 1), glass = new BlockPos(3, 2, 1);
        try {
            helper.setBlock(planks, net.minecraft.world.level.block.Blocks.OAK_PLANKS);
            helper.setBlock(glass, net.minecraft.world.level.block.Blocks.GLASS);
            RaidRules.set(new RaidRules.Settings(true, 1.5, 14, 10, 80, true, true, Set.of(), Set.of(net.minecraft.resources.ResourceLocation.parse("minecraft:glass"))));
            breaks.invoke(handler, helper.getLevel(), helper.absolutePos(planks));
            breaks.invoke(handler, helper.getLevel(), helper.absolutePos(glass));
            helper.assertTrue(helper.getBlockState(planks).isAir(), "a raider breaks a block nobody protects");
            helper.assertTrue(helper.getBlockState(glass).is(net.minecraft.world.level.block.Blocks.GLASS), "and leaves the block the setup protects standing");
            RaidRules.set(new RaidRules.Settings(true, 1.5, 14, 10, 80, true, true, Set.of("minecraft"), Set.of()));
            helper.setBlock(planks, net.minecraft.world.level.block.Blocks.OAK_PLANKS);
            breaks.invoke(handler, helper.getLevel(), helper.absolutePos(planks));
            helper.assertTrue(helper.getBlockState(planks).is(net.minecraft.world.level.block.Blocks.OAK_PLANKS), "nor any block of a mod the setup protects");
            RaidRules.set(null);
            breaks.invoke(handler, helper.getLevel(), helper.absolutePos(glass));
            helper.assertTrue(helper.getBlockState(glass).isAir(), "with nothing protected, the same block goes");
        } finally {
            helper.setBlock(planks, net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(glass, net.minecraft.world.level.block.Blocks.AIR);
            RaidRules.applyTo(helper.getLevel().getServer());
        }
        helper.succeed();
    }

    /** A zombie in a doorway sets about breaking the door, and does not begin on a door the setup protects. */
    @GameTest(template = "empty", batch = "more_rules", timeoutTicks = 200)
    public static void aZombieLeavesAProtectedDoorAlone(GameTestHelper helper) {
        BlockPos door = new BlockPos(2, 0, 2); // on the ground the test stands on
        helper.setBlock(door, net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
        helper.setBlock(door.above(), net.minecraft.world.level.block.Blocks.OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        // in the doorway itself: the game looks at the door a mob stands in when the door is not on the way it has planned
        net.minecraft.world.entity.monster.Zombie zombie = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.ZOMBIE, door);
        helper.runAfterDelay(20, () -> {
            try {
                // as the game finds a zombie at a door: on the ground, pushing against it, with somewhere to go beyond it
                net.minecraft.world.entity.ai.navigation.GroundPathNavigation navigation = (net.minecraft.world.entity.ai.navigation.GroundPathNavigation) zombie.getNavigation();
                navigation.setCanOpenDoors(true);
                BlockPos beyond = helper.absolutePos(new BlockPos(2, 0, 4));
                net.minecraft.world.level.pathfinder.Path path = navigation.createPath(beyond, 1);
                helper.assertTrue(path != null, "the zombie has a way to go");
                navigation.moveTo(path, 1.0);
                zombie.horizontalCollision = true;
                net.minecraft.world.entity.ai.goal.BreakDoorGoal goal = new net.minecraft.world.entity.ai.goal.BreakDoorGoal(zombie, difficulty -> true);
                RaidRules.set(null);
                helper.assertTrue(goal.canUse(), "a zombie in a doorway sets about breaking the door: it stands at " + zombie.blockPosition() + ", the door at " + helper.absolutePos(door));
                RaidRules.set(new RaidRules.Settings(true, 1.5, 14, 10, 80, true, true, Set.of(), Set.of(net.minecraft.resources.ResourceLocation.parse("minecraft:oak_door"))));
                helper.assertFalse(goal.canUse(), "and does not begin on a door the setup protects");
                RaidRules.set(new RaidRules.Settings(true, 1.5, 14, 10, 80, true, true, Set.of(), Set.of(net.minecraft.resources.ResourceLocation.parse("minecraft:iron_door"))));
                helper.assertTrue(goal.canUse(), "a door the setup does not name is broken as before");
            } finally {
                zombie.discard();
                helper.setBlock(door.above(), net.minecraft.world.level.block.Blocks.AIR);
                helper.setBlock(door, net.minecraft.world.level.block.Blocks.AIR);
                RaidRules.applyTo(helper.getLevel().getServer());
            }
            helper.succeed();
        });
    }

    /** The owner of their own game is an operator where the setup gives the host commands, and none where it does not. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theOwnerIsAnOperatorWhereTheHostHasCommands(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        com.mojang.authlib.GameProfile owner = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "TestOwner");
        try {
            HostCommands.set(null);
            HostCommands.standing(server, owner);
            helper.assertFalse(server.getPlayerList().isOp(owner), "a setup that does not say makes nobody an operator");
            HostCommands.set(true);
            HostCommands.standing(server, owner);
            helper.assertTrue(server.getPlayerList().isOp(owner), "with the host's commands on, the owner is an operator");
            helper.assertTrue(server.getProfilePermissions(owner) == HostCommands.HOST_LEVEL, "of the standing that has every command, not " + server.getProfilePermissions(owner));
            helper.assertTrue(server.createCommandSourceStack().withPermission(server.getProfilePermissions(owner)).hasPermission(4), "so the commands that ask the most of a player are theirs");
            HostCommands.set(false);
            HostCommands.standing(server, owner);
            helper.assertFalse(server.getPlayerList().isOp(owner), "with them off, the owner is none");
            helper.assertTrue(server.getProfilePermissions(owner) == 0, "and has an ordinary player's standing");
        } finally {
            server.getPlayerList().getOps().remove(owner);
            HostCommands.started(server);
        }
        helper.succeed();
    }

    /** A stopping server gives up on chunks that will not be let go once it has waited its limit, and not before. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void aStoppingServerDoesNotWaitForEver(GameTestHelper helper) {
        long limit = StopGuard.LIMIT_SECONDS * 1000L;
        helper.assertFalse(StopGuard.givenUp(), "a server that is running waits for nothing");
        helper.assertFalse(StopGuard.givenUp(0, 1_000_000), "nor does one that never began to stop");
        helper.assertFalse(StopGuard.givenUp(5_000, 5_000 + limit), "a stop is given its whole limit");
        helper.assertTrue(StopGuard.givenUp(5_000, 5_001 + limit), "and no longer");
        // the patch on the game's own chunk keeper is in place: its two methods are there to be patched, and are
        boolean patched = false;
        for (java.lang.reflect.Method method : net.minecraft.server.level.ChunkMap.class.getDeclaredMethods()) {
            if (method.getName().contains("hivecraft$noWorkLeftPastTheLimit")) patched = true;
        }
        helper.assertTrue(patched, "the game's chunk keeper carries the limit");
        helper.succeed();
    }

    /** With the host's commands off, a player's command that needs an operator's standing is stopped; HiveCraft's own and what anyone may run are not. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void theHostHasCommandsOnlyWhereTheSetupSaysSo(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.assertTrue(Boolean.TRUE.equals(HostCommands.read("{\"world\": {\"host_commands\": true}}")) && Boolean.FALSE.equals(HostCommands.read("{\"world\": {\"host_commands\": false}}")),
                "the setup's choice is read");
        helper.assertTrue(HostCommands.read("") == null && HostCommands.read("{\"world\": {}}") == null, "a setup that does not say leaves the game as it is");
        var dispatcher = server.getCommands().getDispatcher();
        var operator = server.createCommandSourceStack().withSuppressedOutput();
        helper.assertTrue(HostCommands.stops(dispatcher.parse("time set day", operator)), "a command that needs an operator is one the host goes without");
        helper.assertTrue(HostCommands.stops(dispatcher.parse("gamemode creative", operator)), "and so is another");
        helper.assertFalse(HostCommands.stops(dispatcher.parse("hivecraft app", operator)), "HiveCraft's own commands are the host's all the same");
        helper.assertFalse(HostCommands.stops(dispatcher.parse("hivecraft vote", operator)), "and so is the vote");
        helper.assertFalse(HostCommands.stops(dispatcher.parse("msg Steve hello", operator)), "what anyone may run is not stopped");
        helper.succeed();
    }

    /** A vote passes on the setup's share of those who have a vote, fails when it cannot be reached, and some commands are never voted on. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void playersVoteOnACommand(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        TeamRoster roster = TeamRoster.get(server);
        String before = data.setup();
        List<UUID> players = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        List<String> names = List.of("Ann", "Bob", "Cat", "Dan", "Eve");
        try {
            data.setSetup(SETUP);
            Teams.started(server);
            for (int each = 0; each < 5; each++) roster.put(players.get(each), names.get(each), each % 2 + 1);
            CommandVotes.Rules rules = CommandVotes.read(SETUP);
            helper.assertTrue(rules.mode() == CommandVotes.Mode.PLAYERS && rules.percent() == 60 && rules.starting().equals(Set.of("ann", "bob")), "the setup's vote is read");
            helper.assertTrue(CommandVotes.read("").mode() == CommandVotes.Mode.OFF, "a world with no setup has no votes");
            helper.assertTrue(CommandVotes.needed(5, 60) == 3 && CommandVotes.needed(5, 51) == 3 && CommandVotes.needed(4, 50) == 2 && CommandVotes.needed(1, 1) == 1 && CommandVotes.needed(0, 51) == 1,
                    "the yeses needed are the share of the voters, rounded up, and one at least");
            helper.assertTrue(CommandVotes.firstWord(" /minecraft:OP Steve").equals("op") && CommandVotes.firstWord("time set day").equals("time"), "a command is known by its first word");

            CommandVotes.set(rules);
            helper.assertTrue(CommandVotes.voters(server).containsAll(Set.of("ann", "bob", "cat", "dan", "eve")), "every player on a team has a vote");
            helper.assertTrue("hivecraft.vote.no_vote".equals(CommandVotes.call(server, "Stranger", "time set day")), "a player with no vote calls none");
            helper.assertTrue("hivecraft.vote.barred".equals(CommandVotes.call(server, "Ann", "/op Ann")) && "hivecraft.vote.barred".equals(CommandVotes.call(server, "Ann", "hivecraft pair X")),
                    "the host's commands are never voted on");
            helper.assertTrue(CommandVotes.call(server, "Ann", "/time set day") == null && "time set day".equals(CommandVotes.open()), "a vote is called");
            helper.assertTrue("hivecraft.vote.open_already".equals(CommandVotes.call(server, "Bob", "weather clear")), "one vote is open at a time");
            int voters = CommandVotes.voters(server).size();
            helper.assertTrue(CommandVotes.standing(server) == (CommandVotes.needed(voters, 60) <= 1 ? 1 : 0), "whoever called it has voted yes, and that is not enough");
            CommandVotes.answer(server, "Bob", true);
            CommandVotes.answer(server, "Bob", false);
            CommandVotes.answer(server, "Bob", true);
            helper.assertTrue("hivecraft.vote.no_vote".equals(CommandVotes.answer(server, "Stranger", true)), "a player with no vote answers none");
            if (voters == 5) {
                helper.assertTrue(CommandVotes.standing(server) == 0, "two yeses of five are not the three it needs");
                CommandVotes.answer(server, "Cat", true);
                helper.assertTrue(CommandVotes.standing(server) == 1, "the third yes passes it");
                CommandVotes.answer(server, "Cat", false);
                CommandVotes.answer(server, "Dan", false);
                helper.assertTrue(CommandVotes.standing(server) == 0, "an answer can be changed, and two noes still leave it open");
                CommandVotes.answer(server, "Eve", false);
                helper.assertTrue(CommandVotes.standing(server) == -1, "with three of five against, it cannot pass");
            }

            CommandVotes.set(new CommandVotes.Rules(CommandVotes.Mode.STARTING, 100, rules.starting()));
            helper.assertTrue(CommandVotes.voters(server).equals(Set.of("ann", "bob")), "under a vote of the starting players, only they have one");
            helper.assertTrue("hivecraft.vote.no_vote".equals(CommandVotes.call(server, "Cat", "time set day")) && CommandVotes.call(server, "Bob", "time set day") == null, "whoever joined later has none");
            helper.assertTrue(CommandVotes.standing(server) == 0, "and all of them must agree where the setup says so");
            CommandVotes.answer(server, "Ann", true);
            helper.assertTrue(CommandVotes.standing(server) == 1, "which they do");
            CommandVotes.set(new CommandVotes.Rules(CommandVotes.Mode.OFF, 51, Set.of()));
            helper.assertTrue("hivecraft.vote.off".equals(CommandVotes.call(server, "Ann", "time set day")), "with votes off, none is called");
        } finally {
            CommandVotes.set(null);
            players.forEach(roster::remove);
            data.setSetup(before);
            Teams.started(server);
            CommandVotes.started(server);
        }
        helper.succeed();
    }

    /** A tile comes back whole from its pieces; the maps are asked for when the setup's hours are up; and the app says who will watch. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void aPlayersMapIsPutTogetherAndAskedForInTime(GameTestHelper helper) {
        byte[] png = new byte[MapTilePayload.PIECE * 2 + 500];
        for (int each = 0; each < png.length; each++) png[each] = (byte) (each * 31);
        UUID player = UUID.randomUUID();
        MapTilePayload first = new MapTilePayload("overworld", "day", -3, 7, 0, 3, Arrays.copyOfRange(png, 0, MapTilePayload.PIECE));
        MapTilePayload second = new MapTilePayload("overworld", "day", -3, 7, 1, 3, Arrays.copyOfRange(png, MapTilePayload.PIECE, MapTilePayload.PIECE * 2));
        MapTilePayload third = new MapTilePayload("overworld", "day", -3, 7, 2, 3, Arrays.copyOfRange(png, MapTilePayload.PIECE * 2, png.length));
        helper.assertTrue(MapPull.add(player, first) == null && MapPull.add(player, second) == null, "a tile is not whole until its last piece");
        helper.assertTrue(Arrays.equals(MapPull.add(player, third), png), "and comes back as it was sent");
        helper.assertTrue(MapPull.add(player, third) == null, "a piece of a tile never begun is dropped");
        helper.assertTrue(MapPull.add(player, first) == null && MapPull.add(player, third) == null && MapPull.add(player, second) == null, "pieces out of order drop the tile");
        helper.assertTrue(MapPull.add(player, new MapTilePayload("Over World", "day", 0, 0, 0, 1, new byte[4])) == null, "a dimension that is no folder's name is dropped");
        helper.assertTrue(MapPull.add(player, new MapTilePayload("overworld", "day", 0, 0, 0, 500, new byte[4])) == null, "and a tile in more pieces than 2 MB makes");
        helper.assertTrue(MapPull.add(player, new MapTilePayload("overworld", "night", 0, 0, 0, 1, new byte[4])) == null, "and one of a kind that is neither the day map nor the topography map");
        helper.assertTrue(Arrays.equals(MapPull.add(player, new MapTilePayload("overworld", "topo", 0, 0, 0, 1, new byte[] {4, 5})), new byte[] {4, 5}), "a tile of the topography map is taken");        helper.assertTrue(Arrays.equals(MapPull.add(player, new MapTilePayload("overworld", "day", 0, 0, 0, 1, new byte[] {1, 2, 3})), new byte[] {1, 2, 3}), "a small tile is one piece");

        MapPull.Rules rules = MapPull.read(SETUP);
        helper.assertTrue(!rules.clock() && rules.hours() == 2, "the setup's hours of play are read");
        helper.assertTrue(MapPull.read(SETUP.replace("\"play\"", "\"real\"")).clock() && MapPull.read(SETUP.replace("\"play\"", "\"off\"")).hours() == 0 && MapPull.read("").hours() == 0,
                "and the clock's, and never");
        helper.assertTrue(MapPull.fetched("{\"system\": {\"map_pull\": \"on\"}}") && MapPull.fetched(SETUP) && !MapPull.fetched("{\"system\": {\"map_pull\": \"off\"}}")
                && !MapPull.fetched("{\"system\": {}}") && !MapPull.fetched(""), "the maps are fetched where the setup says so, in today's word or an older setup's, and not otherwise");
        helper.assertTrue(MapPull.read("{\"system\": {\"map_pull\": \"on\"}}").hours() == 0, "a setup of today names no hours: nobody is asked all at once");
        helper.assertTrue(!MapPull.due(rules, 0, 143_999) && MapPull.due(rules, 0, 144_000), "two hours of play are 144,000 ticks");
        helper.assertFalse(MapPull.due(rules, -1, 1_000_000), "nothing is due before there is a first time to count from");
        helper.assertTrue(MapPull.due(new MapPull.Rules(true, 1), 0, 3_600_000) && !MapPull.due(new MapPull.Rules(true, 1), 0, 3_599_999), "an hour by the clock is an hour");
        helper.assertTrue(!MapPull.first(0) && MapPull.first(1), "a new player's map is asked for the first time they are seen in the running game");
        UUID one = new UUID(0, 1), two = new UUID(0, 2), three = new UUID(0, 3);
        helper.assertTrue(MapPull.turn(List.of(two, one, three), null).equals(one) && MapPull.turn(List.of(two, one, three), one).equals(two) && MapPull.turn(List.of(two, one, three), three).equals(one),
                "a team's players are asked for their maps in turn, a minute each, and round again");
        helper.assertTrue(MapPull.turn(List.of(one, three), two).equals(three) && MapPull.turn(List.of(one), one).equals(one), "a player who left is passed over, and one alone is asked every time");
        HiveWorldData asked = HiveWorldData.get(helper.getLevel().getServer());
        helper.assertFalse(asked.mapAsked(player), "a player is asked for their whole map once");

        helper.assertTrue(AppLink.spectators("{\"status\": \"ok\", \"spectators\": [\"Steve\", \"alex\"]}").equals(Set.of("steve", "alex")), "the app's answer names who will watch");
        helper.assertTrue(AppLink.spectators("{\"status\": \"ok\"}").isEmpty() && AppLink.spectators("not json").isEmpty(), "an answer that names nobody puts nobody to watch");

        // whose maps the app's Map page asked for at once
        helper.assertTrue(AppLink.mapPulls("{\"status\": \"ok\", \"map_pull\": [\"alex\", \"Blaze\"]}").equals(Set.of("alex", "blaze")) && AppLink.mapPulls("{\"status\": \"ok\"}").isEmpty(),
                "the app's answer names whose maps it wants now, and an older app's names nobody");
        helper.assertTrue(MapPull.named(Set.of("alex", "blaze"), "Alex") && !MapPull.named(Set.of("alex", "blaze"), "Casey"), "a player is asked where the app named them, however their name is written");
        helper.assertTrue(MapPull.askNamed(helper.getLevel().getServer(), Set.of()) == 0, "and nobody is asked where it named none");

        // whose View Location window is open in the app, and what the app is told of where such a player is
        helper.assertTrue(AppLink.watching("{\"status\": \"ok\", \"watching\": [\"Steve\"]}").equals(Set.of("steve")), "the app's answer names whose place it wants");
        helper.assertTrue(AppLink.watching("{\"status\": \"ok\"}").isEmpty() && AppLink.watching("not json").isEmpty(), "an answer that names nobody asks for nobody's place");
        // the app's record of the game: how often the host opened it early, and a kill as the app is told it
        helper.assertTrue(com.whileytrue.hivecraft.world.GameRecord.views("{\"status\": \"ok\", \"record_views\": 3}") == 3 && com.whileytrue.hivecraft.world.GameRecord.views("{\"status\": \"ok\"}") == 0
                && com.whileytrue.hivecraft.world.GameRecord.views("not json") == 0, "the app's answer counts the times its record was opened early");
        com.google.gson.JsonObject somewhere = new com.google.gson.JsonObject();
        somewhere.addProperty("dimension", "minecraft:overworld");
        somewhere.addProperty("x", 1);
        somewhere.addProperty("y", 64);
        somewhere.addProperty("z", -2);
        com.whileytrue.hivecraft.world.GameRecord.stopped();
        com.whileytrue.hivecraft.world.GameRecord.kill("Alex", "minecraft:zombie", null, somewhere);
        java.util.List<com.google.gson.JsonObject> kills = com.whileytrue.hivecraft.world.GameRecord.waiting();
        helper.assertTrue(kills.size() == 1 && kills.get(0).get("player").getAsString().equals("Alex") && kills.get(0).get("victim").getAsString().equals("minecraft:zombie")
                && kills.get(0).get("z").getAsInt() == -2 && kills.get(0).has("id") && !kills.get(0).has("victim_player"), "a kill waits for the app with who, what and where");
        com.whileytrue.hivecraft.world.GameRecord.taken(kills);
        helper.assertTrue(com.whileytrue.hivecraft.world.GameRecord.waiting().isEmpty(), "and is let go once the app has it");
        // a moment waits the same way; a first is the only one of its kind; and who a photo shows
        com.whileytrue.hivecraft.world.GameRecord.moment("first:Alex:jetpack", "first", "Alex", "Alex took off with a jetpack for the first time", somewhere, new com.google.gson.JsonObject());
        java.util.List<com.google.gson.JsonObject> moments = com.whileytrue.hivecraft.world.GameRecord.moments();
        helper.assertTrue(moments.size() == 1 && moments.get(0).get("id").getAsString().equals("first:Alex:jetpack") && moments.get(0).get("kind").getAsString().equals("first")
                && moments.get(0).getAsJsonObject("place").get("y").getAsInt() == 64, "a moment waits for the app with what it is and where");
        com.whileytrue.hivecraft.world.GameRecord.momentsTaken(moments);
        helper.assertTrue(com.whileytrue.hivecraft.world.GameRecord.moments().isEmpty(), "and is let go once the app has it");
        net.minecraft.world.phys.Vec3 north = new net.minecraft.world.phys.Vec3(0, 0, -1);
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(1, 0, -10), false) && !com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(10, 0, -1), false)
                && !com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(0, 0, 10), false), "a photo shows who its player looks towards");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(1, 0, 10), true) && com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(2, 0, -2), true)
                && !com.whileytrue.hivecraft.camera.Photos.inFrame(north, new net.minecraft.world.phys.Vec3(0, 0, -10), true), "a selfie shows who is behind its player, or right beside them");
        helper.assertTrue(com.whileytrue.hivecraft.world.RecordTracker.jetpack("jetpack_armored") && com.whileytrue.hivecraft.world.RecordTracker.fitted("{\"mekanism:modules\":{\"mekanism:jetpack_unit\":{enabled:1b}}}")
                && !com.whileytrue.hivecraft.world.RecordTracker.fitted("{\"mekanism:modules\":{\"mekanism:energy_unit\":{}}}")
                && !com.whileytrue.hivecraft.world.RecordTracker.jetpack(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ELYTRA)), "a jetpack is told from what is not one");
        // a death at another player's hands names the killer; any other death names none
        net.minecraft.world.entity.player.Player slain = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        net.minecraft.world.entity.player.Player slayer = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        JsonObject fell = com.whileytrue.hivecraft.world.GameEvents.death(slain, "Alex fell from a high place");
        helper.assertTrue(fell.get("kind").getAsString().equals("death") && !fell.has("killer") && fell.has("place"), "a death that is no player's doing names no killer");
        slain.setLastHurtByPlayer(slayer);
        JsonObject killed = com.whileytrue.hivecraft.world.GameEvents.death(slain, "Alex was slain by Blaze");
        helper.assertTrue(killed.get("killer").getAsString().equals(slayer.getGameProfile().getName()) && killed.get("player").getAsString().equals(slain.getGameProfile().getName()),
                "a death the game gives to another player names them as the killer");
        slain.setLastHurtByPlayer(slain);
        helper.assertFalse(com.whileytrue.hivecraft.world.GameEvents.death(slain, "Alex blew up").has("killer"), "and nobody is their own killer");
        com.whileytrue.hivecraft.world.GameEvents.taken(com.whileytrue.hivecraft.world.GameEvents.waiting());
        net.minecraft.world.entity.player.Player looker = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        BlockPos stone = helper.absolutePos(new BlockPos(1, 2, 3));
        helper.getLevel().setBlockAndUpdate(stone, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        looker.setPos(stone.getX() + 0.5, stone.getY() + 3.0, stone.getZ() + 0.5);
        looker.setXRot(90.0F); // straight down, at the stone under them
        looker.setYRot(270.0F); // east, which the game counts as -90
        JsonObject place = Whereabouts.place(looker);
        helper.assertTrue(place.get("yaw").getAsDouble() == -90.0 && place.get("facing").getAsString().equals("east"), "with the way they face in degrees, from -180 to 180");
        helper.assertTrue(place.get("biome").getAsString().equals(helper.getLevel().getBiome(looker.blockPosition()).unwrapKey().orElseThrow().location().toString()),
                "and the biome they stand in, which the minimap no longer names");
        helper.assertTrue(place.get("x").getAsDouble() == stone.getX() + 0.5 && place.get("y").getAsDouble() == stone.getY() + 3.0 && place.get("dimension").getAsString().equals("minecraft:overworld"),
                "a watched player's place is where they stand");
        JsonObject target = place.getAsJsonObject("target");
        helper.assertTrue(target != null && target.get("x").getAsInt() == stone.getX() && target.get("y").getAsInt() == stone.getY() && target.get("z").getAsInt() == stone.getZ()
                && target.get("block").getAsString().equals("minecraft:stone"), "and the block they look at is told with it");
        // a held Nature's Compass: the app is told the biome it found, and nothing of one that has found none
        helper.assertTrue(place.get("compass") == null, "a player with no compass in hand has no found biome");
        JsonObject found = com.whileytrue.hivecraft.world.BiomeCompass.found(com.whileytrue.hivecraft.world.BiomeCompass.FOUND, 120, -340, "minecraft:cherry_grove");
        helper.assertTrue(found != null && found.get("x").getAsInt() == 120 && found.get("z").getAsInt() == -340 && found.get("biome").getAsString().equals("minecraft:cherry_grove"),
                "a compass that has found its biome says which and where");
        helper.assertTrue(com.whileytrue.hivecraft.world.BiomeCompass.found(1, 120, -340, "minecraft:cherry_grove") == null && com.whileytrue.hivecraft.world.BiomeCompass.found(null, null, null, null) == null,
                "one still searching, or never used, says nothing");
        helper.assertTrue(com.whileytrue.hivecraft.client.HiddenCoordinates.isNaturesCompassPosition("120, -340") && !com.whileytrue.hivecraft.client.HiddenCoordinates.isNaturesCompassPosition("1482")
                && !com.whileytrue.hivecraft.client.HiddenCoordinates.isNaturesCompassPosition("Cherry Grove"), "of the lines the compass writes on the screen, only the position is hidden");
        helper.succeed();
    }

    /** A random start is no farther from spawn than the setup says; the world is made round each team's zone, or round spawn. */
    @GameTest(template = "empty", batch = "more_rules")
    public static void startsAreWhereTheSetupPutsThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        try {
            JsonObject world = JsonParser.parseString(SETUP).getAsJsonObject().getAsJsonObject("world");
            helper.assertTrue(FirstStart.randomReach(world) == 400 && FirstStart.randomReach(new JsonObject()) == FirstStart.RANDOM_REACH, "the setup's distance is read, and 1,500 where it says none");
            RandomSource random = RandomSource.create(11);
            double farthest = 0;
            for (int each = 0; each < 500; each++) farthest = Math.max(farthest, Math.sqrt(FirstStart.randomPlace(spawn, random, 400).distSqr(spawn)));
            helper.assertTrue(farthest <= 401 && farthest > 300, "500 random starts are all within 400 blocks, and reach most of the way: " + farthest);

            data.setSetup(SETUP);
            Teams.started(server);
            helper.assertTrue(FirstStart.centres(server).equals(List.of(spawn)), "with random starts the world is made round spawn");
            data.setSetup(SETUP.replace("\"spawning\": \"random\"", "\"spawning\": \"teams\", \"team_spawn_distance\": 1000"));
            Teams.started(server);
            List<BlockPos> centres = FirstStart.centres(server);
            helper.assertTrue(centres.size() == 2 && Math.abs(Math.sqrt(centres.get(0).distSqr(centres.get(1))) - 1000) < 3, "with team zones it is made round each team's, here two 1,000 blocks apart");
            helper.assertTrue(centres.equals(FirstStart.centres(server)) && centres.get(0).equals(FirstStart.get(server).zoneOf(1)), "and those are the zones the teams' players are put in");
        } finally {
            FirstStart.get(server).forgetZones();
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "more_rules")
    public static void theGameHasNoAdvancementsToEarn(GameTestHelper helper) {
        java.util.Collection<net.minecraft.advancements.AdvancementHolder> all = helper.getLevel().getServer().getAdvancements().getAllAdvancements();
        long shown = all.stream().filter(one -> one.value().display().isPresent()).count();
        helper.assertTrue(shown == 0, "no advancement with anything to show is left: " + shown);
        helper.assertTrue(helper.getLevel().getServer().getAdvancements().get(net.minecraft.resources.ResourceLocation.withDefaultNamespace("story/mine_diamond")) == null, "Diamonds! is gone");
        helper.assertTrue(all.stream().anyMatch(one -> one.id().getPath().startsWith("recipes/")), "the unseen ones that unlock recipes are kept");

        java.util.Map<net.minecraft.resources.ResourceLocation, com.google.gson.JsonElement> read = new java.util.HashMap<>();
        read.put(net.minecraft.resources.ResourceLocation.parse("a:root"), JsonParser.parseString("{\"display\": {}}"));
        read.put(net.minecraft.resources.ResourceLocation.parse("a:unseen"), JsonParser.parseString("{\"parent\": \"a:root\"}"));
        read.put(net.minecraft.resources.ResourceLocation.parse("a:under"), JsonParser.parseString("{\"parent\": \"a:unseen\"}"));
        read.put(net.minecraft.resources.ResourceLocation.parse("a:recipe"), JsonParser.parseString("{\"display\": {}, \"rewards\": {\"recipes\": [\"a:thing\"]}}"));
        helper.assertTrue(com.whileytrue.hivecraft.world.NoAdvancements.strip(read) == 1 && read.size() == 3, "one with something to show goes, the unseen stay");
        helper.assertTrue(!read.get(net.minecraft.resources.ResourceLocation.parse("a:recipe")).getAsJsonObject().has("display"), "one that unlocks a recipe stays, with nothing to show");
        helper.assertTrue(!read.get(net.minecraft.resources.ResourceLocation.parse("a:unseen")).getAsJsonObject().has("parent")
                && read.get(net.minecraft.resources.ResourceLocation.parse("a:under")).getAsJsonObject().has("parent"), "an unseen one whose parent went stands alone; one whose parent stayed keeps it");
        helper.succeed();
    }
}
