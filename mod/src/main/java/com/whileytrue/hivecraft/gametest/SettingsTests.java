package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.world.AppOrders;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.LiveSettings;
import com.whileytrue.hivecraft.world.SystemSettings;
import com.whileytrue.hivecraft.world.WorldRules;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for changing the System settings of a running world (LiveSettings), as the app's orders
 * change them (AppOrders: "setting"): {@code gradlew runGameTestServer} in mod/. Nothing in the game
 * changes one.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class SettingsTests {
    @GameTest(template = "empty", batch = "settings")
    public static void hostChangesSettings(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        set(server, "view_distance", 12);
        helper.assertTrue(value(server, SystemSettings.VIEW.id()) == 12, "the app sets the view distance");

        set(server, "simulation_distance", 7);
        helper.assertTrue(value(server, SystemSettings.SIMULATION.id()) == 7, "the app sets the simulation distance");
        helper.assertTrue(WorldRules.simulationDistance() == 7, "the simulation distance set is the world's from then on");
        helper.assertTrue(HiveWorldData.get(server).simulationDistance() == 7, "and is kept in the world");

        set(server, "geo_scans_per_minute_per_team", 120);
        set(server, "environment_scans_per_minute_per_team", 30);
        helper.assertTrue(value(server, SystemSettings.GEO_SCANS.id()) == 120, "geo scans a minute are set");
        helper.assertTrue(value(server, SystemSettings.ENVIRONMENT_SCANS.id()) == 30, "environment scans a minute are set apart from them");
        JsonObject system = JsonParser.parseString(HiveWorldData.get(server).setup()).getAsJsonObject().getAsJsonObject("system");
        helper.assertTrue(system.getAsJsonObject("team_limits").get(SystemSettings.GEO_SCANS.id()).getAsInt() == 120, "a team limit is written inside team_limits");
        helper.assertTrue(system.get(SystemSettings.VIEW.id()).getAsInt() == 12, "the view distance is written into the setup");

        set(server, "geo_scanners_per_team", 0);
        helper.assertTrue(value(server, SystemSettings.TEAM_GEO.id()) == 0, "a limit that can be lifted is set to no limit");

        set(server, "max_active_citizens", 113);
        helper.assertTrue(value(server, SystemSettings.ACTIVE_CITIZENS.id()) == 125, "a value between two steps goes to the nearest");

        int hives = value(server, SystemSettings.HIVES.id());
        set(server, "max_hives", hives == 3 ? 4 : 3);
        helper.assertTrue(value(server, SystemSettings.HIVES.id()) == hives, "the number of hives cannot be changed once the game has started");
        int cooldown = value(server, SystemSettings.BLOCK_COOLDOWN.id());
        set(server, "block_scan_cooldown", 5);
        helper.assertTrue(value(server, SystemSettings.BLOCK_COOLDOWN.id()) == cooldown, "nor can a scanner's cooldown");

        set(server, "view_distance", 99);
        helper.assertTrue(value(server, SystemSettings.VIEW.id()) == 12, "a value out of range is refused");

        helper.assertFalse(set(server, "view_distance", 99), "and the app is told so");
        helper.assertTrue(AppOrders.notice(server, "view_distance").getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents words
                && words.getKey().equals("hivecraft.setting.changed") && words.getArgs()[0] instanceof net.minecraft.network.chat.Component setting
                && setting.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents said
                && said.getKey().equals("hivecraft.set.view_distance") && said.getArgs()[0].equals("12"), "every player is told what the host changed, and what it is now");
        helper.assertFalse(set(server, "nonsense", 1), "as it is of a setting there is none of");
        helper.assertTrue(server.getCommands().getDispatcher().findNode(java.util.List.of("hivecraft", "set")) == null, "no command changes a setting: the app does");

        helper.succeed();
    }

    /** The host changes a setting in the app, which hands the game an order (AppOrders). Whether it was carried out. */
    private static boolean set(MinecraftServer server, String id, double value) {
        JsonObject order = new JsonObject();
        order.addProperty("id", 1);
        order.addProperty("kind", "setting");
        order.addProperty("setting", id);
        order.addProperty("value", value);
        return AppOrders.apply(server, order).ok();
    }

    private static int value(MinecraftServer server, String id) {
        return LiveSettings.values(server).get(id);
    }
}
