package com.whileytrue.hivecraft.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.world.Afk;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.HostSettings;
import com.whileytrue.hivecraft.world.SetupSync;
import com.whileytrue.hivecraft.world.Teams;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for who is away from their keyboard (world/Afk), and what a world whose setup has AFK starves
 * off spares them (mod 2.74.0): {@code gradlew runGameTestServer} in mod/. A mock player is not ticked by
 * the server, so the test looks at one itself, as the server does at the start and the end of each of a
 * player's ticks. Not covered, for want of a real player: hunger's own damage being turned away
 * (WorldRules.starving asks Afk.spared, which is), and a click or a line of chat reaching Afk.active.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class AfkTests {
    /** One look at a player: a tick of theirs in which nothing happens to them. */
    private static void look(Player player) {
        Afk.before(player);
        Afk.after(player);
    }

    /** Looks at a player who does nothing more, from the moment they last did something, until they are
     *  away. Whether they were, within the time and no sooner. */
    private static boolean idleUntilAway(Player player) {
        int limit = Afk.ticks(player.getServer());
        Afk.active(player);
        for (int tick = 1; tick < limit; tick++) {
            look(player);
            if (Afk.away(player)) return false; // too soon
        }
        look(player);
        return Afk.away(player);
    }

    /** A tick that would have taken food and saturation from the player: what they have left after it. */
    private static int hungryTick(Player player, int foodAfter) {
        Afk.before(player);
        player.getFoodData().setFoodLevel(foodAfter);
        player.getFoodData().setSaturation(0);
        Afk.after(player);
        return player.getFoodData().getFoodLevel();
    }

    @GameTest(template = "empty", batch = "afk")
    public static void thoseAwayAreSparedHunger(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            JsonObject setup = JsonParser.parseString("{\"world\": {\"starving_to_death\": true}}").getAsJsonObject();
            data.setSetup("");
            helper.assertTrue(SetupSync.take(server, data, setup, "afk-one") && !data.afkStarves(), "a setup that says nothing of it, as one from before the setting, has AFK starves off");
            helper.assertTrue(data.afkSeconds() == 90 && Afk.ticks(server) == 1800, "and a player is away after a minute and a half, where the setup says nothing of that either");

            FoodData food = player.getFoodData();
            food.setFoodLevel(10);
            food.setSaturation(2.0F);
            look(player); // the first look at them: they have only just come
            helper.assertTrue(!Afk.away(player) && hungryTick(player, 9) == 9, "a player who has only just stopped is not away, and gets hungry as ever");
            food.setFoodLevel(10);
            food.setSaturation(2.0F);
            helper.assertTrue(idleUntilAway(player), "a player who neither moves nor turns is away once the time is up, and not before");
            helper.assertTrue(Afk.spared(player), "and is spared hunger, in a world where the away do not starve");
            food.addExhaustion(3.5F);
            helper.assertTrue(hungryTick(player, 7) == 10 && food.getSaturationLevel() == 2.0F && food.getExhaustionLevel() == 0.0F,
                    "what a tick takes of their food and saturation is given back, and they tire no further");

            player.setYRot(player.getYRot() + 10.0F);
            Afk.before(player);
            Afk.after(player);
            helper.assertTrue(!Afk.away(player) && !Afk.spared(player), "turning their head brings them back");
            helper.assertTrue(hungryTick(player, 8) == 8, "and they get hungry again");
            food.setSaturation(2.0F);

            helper.assertTrue(idleUntilAway(player), "left alone they are away again");
            player.setPos(player.getX() + 0.5, player.getY(), player.getZ());
            look(player);
            helper.assertTrue(!Afk.away(player), "a step brings them back");
            helper.assertTrue(idleUntilAway(player), "and away again");
            Afk.active(player);
            helper.assertTrue(!Afk.away(player) && !Afk.spared(player), "and so does using something");

            helper.assertTrue(idleUntilAway(player) && Afk.spared(player), "away once more");
            setup.getAsJsonObject("world").addProperty("afk_starves", true);
            helper.assertTrue(SetupSync.take(server, data, setup, "afk-one") && data.afkStarves(), "the host turns AFK starves on: the world takes it as it takes starving to death");
            helper.assertTrue(Afk.away(player) && !Afk.spared(player) && hungryTick(player, 5) == 5, "and a player who is away gets hungry like everyone else");
            helper.assertTrue(data.save(new CompoundTag(), server.registryAccess()).getBoolean("afkStarves"), "it is kept with the world");
            setup.getAsJsonObject("world").addProperty("afk_starves", false);
            helper.assertTrue(SetupSync.take(server, data, setup, "afk-one") && !data.afkStarves() && Afk.spared(player) && hungryTick(player, 3) == 5,
                    "turned off again, the away are spared from then on");

            // the Global AFK Detection Time is the setup's, and a changed one is the running world's at once
            JsonObject mod = new JsonObject();
            mod.addProperty("afk_seconds", 20);
            setup.add("hivecraft", mod);
            helper.assertTrue(SetupSync.take(server, data, setup, "afk-one") && data.afkSeconds() == 20 && Afk.ticks(server) == 400, "the host sets the time in the app, and the world takes it as it takes AFK starves");
            helper.assertTrue(idleUntilAway(player), "a player is then away after that long, and no sooner");
            helper.assertTrue(data.save(new CompoundTag(), server.registryAccess()).getInt("afkSeconds") == 20, "it is kept with the world");
            mod.addProperty("afk_seconds", 5);
            helper.assertTrue(HostSettings.afkSeconds(setup) == 10 && HostSettings.afkSeconds(new JsonObject()) == 90, "a time below the least is the least, and none is a minute and a half");
            setup.remove("hivecraft");
            helper.assertTrue(SetupSync.take(server, data, setup, "afk-one") && data.afkSeconds() == 90, "and a setup without it puts the world back on a minute and a half");
        } finally {
            Afk.forget(player);
            data.setSetup(before);
            Teams.started(server);
        }
        helper.succeed();
    }
}
