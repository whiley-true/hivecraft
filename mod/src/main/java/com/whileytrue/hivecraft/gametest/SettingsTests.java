package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.LiveSettings;
import com.whileytrue.hivecraft.world.SystemSettings;
import com.whileytrue.hivecraft.world.WorldRules;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for changing the System settings of a running world (LiveSettings), through the console's
 * commands: {@code gradlew runGameTestServer} in mod/. The HiveCraft Settings screen asks for the same
 * changes by the same code; the screen itself and its packets are not covered here.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class SettingsTests {
    @GameTest(template = "empty", batch = "settings")
    public static void hostChangesSettings(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CommandSourceStack console = server.createCommandSourceStack().withSuppressedOutput();

        run(server, console, "hivecraft set view_distance 12");
        helper.assertTrue(value(server, SystemSettings.VIEW.id()) == 12, "the console sets the view distance");

        run(server, console, "hivecraft set simulation_distance 7");
        helper.assertTrue(value(server, SystemSettings.SIMULATION.id()) == 7, "the console sets the simulation distance");
        helper.assertTrue(WorldRules.simulationDistance() == 7, "the simulation distance set is the world's from then on");
        helper.assertTrue(HiveWorldData.get(server).simulationDistance() == 7, "and is kept in the world");

        run(server, console, "hivecraft set geo_scans_per_minute_per_team 120");
        run(server, console, "hivecraft set environment_scans_per_minute_per_team 30");
        helper.assertTrue(value(server, SystemSettings.GEO_SCANS.id()) == 120, "geo scans a minute are set");
        helper.assertTrue(value(server, SystemSettings.ENVIRONMENT_SCANS.id()) == 30, "environment scans a minute are set apart from them");
        JsonObject system = JsonParser.parseString(HiveWorldData.get(server).setup()).getAsJsonObject().getAsJsonObject("system");
        helper.assertTrue(system.getAsJsonObject("team_limits").get(SystemSettings.GEO_SCANS.id()).getAsInt() == 120, "a team limit is written inside team_limits");
        helper.assertTrue(system.get(SystemSettings.VIEW.id()).getAsInt() == 12, "the view distance is written into the setup");

        run(server, console, "hivecraft set geo_scanners_per_team 0");
        helper.assertTrue(value(server, SystemSettings.TEAM_GEO.id()) == 0, "a limit that can be lifted is set to no limit");

        run(server, console, "hivecraft set max_active_citizens 113");
        helper.assertTrue(value(server, SystemSettings.ACTIVE_CITIZENS.id()) == 125, "a value between two steps goes to the nearest");

        int hives = value(server, SystemSettings.HIVES.id());
        run(server, console, "hivecraft set max_hives " + (hives == 3 ? 4 : 3));
        helper.assertTrue(value(server, SystemSettings.HIVES.id()) == hives, "the number of hives cannot be changed once the game has started");
        int cooldown = value(server, SystemSettings.BLOCK_COOLDOWN.id());
        run(server, console, "hivecraft set block_scan_cooldown 5");
        helper.assertTrue(value(server, SystemSettings.BLOCK_COOLDOWN.id()) == cooldown, "nor can a scanner's cooldown");

        run(server, console, "hivecraft set view_distance 99");
        helper.assertTrue(value(server, SystemSettings.VIEW.id()) == 12, "a value out of range is refused");

        run(server, console.withPermission(2), "hivecraft set view_distance 8");
        helper.assertTrue(value(server, SystemSettings.VIEW.id()) == 12, "an operator below level 4 is not the host");

        helper.succeed();
    }

    private static void run(MinecraftServer server, CommandSourceStack source, String command) {
        server.getCommands().performPrefixedCommand(source, command);
    }

    private static int value(MinecraftServer server, String id) {
        return LiveSettings.values(server).get(id);
    }
}
