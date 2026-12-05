package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.world.Earned;
import com.whileytrue.hivecraft.world.GameEvents;
import com.whileytrue.hivecraft.world.PlayerStats;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for what mod 2.50.0 tells the app for its scores and its Events page: a player's experience in
 * points (PlayerStats.points), what a player has earned and which mobs are a spawner's (Earned, mod 2.51.0),
 * and the events that wait for a heartbeat (GameEvents). Not covered: a spawner making a mob, an orb being
 * picked up and a kill being counted, which need a spawner's own time and a player's own game; a real
 * player dying, killing a boss or going through a portal, the game's own counts of kills and deaths, and
 * Enhanced Celestials being asked for its lunar event: each needs a player's own game or the other mod's
 * night. Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class EventTests {
    @GameTest(template = "empty", batch = "events")
    public static void experienceIsCountedInPointsAsTheGameCountsIt(GameTestHelper helper) {
        helper.assertTrue(PlayerStats.points(0, 0) == 0 && PlayerStats.points(1, 0) == 7 && PlayerStats.points(16, 0) == 352, "the first sixteen levels");
        helper.assertTrue(PlayerStats.points(30, 0) == 1395 && PlayerStats.points(31, 0) == 1507 && PlayerStats.points(32, 0) == 1628, "and the levels after: " + PlayerStats.points(30, 0));
        helper.assertTrue(PlayerStats.points(0, 0.5F) == 4 && PlayerStats.points(30, 0.5F) == 1451, "and part of the next level");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "events")
    public static void whatAPlayerEarnsIsKeptAndASpawnersMobIsKnown(GameTestHelper helper) {
        var player = FakePlayerFactory.getMinecraft(helper.getLevel());
        int experience = Earned.experience(player);
        int kills = Earned.kills(player);
        Earned.earn(player, 12, 1);
        Earned.earn(player, 30, 2);
        helper.assertTrue(Earned.experience(player) == experience + 42 && Earned.kills(player) == kills + 3, "what is earned adds up and is kept on the player");
        Zombie zombie = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(zombie != null && !Earned.ofSpawner(zombie), "a mob that came by itself counts");
        Earned.mark(zombie);
        helper.assertTrue(Earned.ofSpawner(zombie), "and one marked as a spawner's does not");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "events")
    public static void anEventWaitsUntilTheAppHasTakenIt(GameTestHelper helper) {
        GameEvents.stopped();
        GameEvents.note("death", "Alex fell from a high place", "Alex", null);
        GameEvents.note("travel", "Reds reached the Nether: Alex was the first of them through", "Alex", "travel:the_nether:1");
        List<JsonObject> waiting = GameEvents.waiting();
        helper.assertTrue(waiting.size() == 2 && waiting.get(0).get("kind").getAsString().equals("death") && !waiting.get(0).has("once"), "both wait, the older first");
        helper.assertTrue(waiting.get(1).get("once").getAsString().equals("travel:the_nether:1") && !waiting.get(0).get("id").equals(waiting.get(1).get("id")), "each with an id of its own");
        helper.assertTrue(GameEvents.waiting().size() == 2, "a heartbeat that is not answered leaves them waiting");
        GameEvents.taken(List.of(waiting.get(0)));
        helper.assertTrue(GameEvents.waiting().size() == 1 && GameEvents.waiting().get(0) == waiting.get(1), "and one that is answered takes what it carried");
        for (int count = 0; count < 300; count++) GameEvents.note("death", "again", "Alex", null);
        helper.assertTrue(GameEvents.waiting().size() == 50, "fifty go with a heartbeat");
        helper.assertTrue(GameEvents.words("super_blood_moon").equals("A Super Blood Moon rises"), "a lunar event's line");
        GameEvents.stopped();
        helper.assertTrue(GameEvents.waiting().isEmpty(), "none are kept for the next world");
        helper.succeed();
    }
}
