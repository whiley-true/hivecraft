package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

/**
 * What each player in the game has done, as the app is told it with every heartbeat ("stats", AppLink): the
 * app keeps the last it heard of each player, adds them up by team for the scores, and shows the bests on
 * its Events page. For each player who is online (since mod 2.50.0):
 *
 *   id, name       the player's Minecraft id and name
 *   xp             the experience points they hold now: their levels and the part of the next, in points.
 *                  It falls when they spend levels or die
 *   xp_earned      the experience they have picked up that counts for their team's score: not what a
 *                  spawner's mobs dropped (Earned; since mod 2.51.0). It only goes up
 *   mob_kills      the mobs they have killed that count: not a spawner's (Earned; the game's own count of
 *                  every mob before mod 2.51.0)
 *   player_kills, deaths   the game's own counts for the player in this world (its statistics)
 *   life_ticks     ticks they have played since they last died
 *   place          where they stand: for the app's record of the game (GameRecord; since mod 2.70.0)
 *   more           the game's own statistics for them (GameRecord.more), once a minute and not with every
 *                  heartbeat: they are long, and change slowly
 */
public final class PlayerStats {
    private static final int MORE_EVERY = 12; // heartbeats between sendings of a player's own statistics: a minute
    private static int said;

    private PlayerStats() {
    }

    static JsonArray of(MinecraftServer server) {
        JsonArray list = new JsonArray();
        boolean more = said++ % MORE_EVERY == 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            JsonObject one = new JsonObject();
            one.addProperty("id", player.getUUID().toString());
            one.addProperty("name", player.getGameProfile().getName());
            one.addProperty("xp", points(player.experienceLevel, player.experienceProgress));
            one.addProperty("xp_earned", Earned.experience(player));
            one.addProperty("mob_kills", Earned.kills(player));
            one.addProperty("player_kills", counted(player, Stats.PLAYER_KILLS));
            one.addProperty("deaths", counted(player, Stats.DEATHS));
            one.addProperty("life_ticks", counted(player, Stats.TIME_SINCE_DEATH));
            one.add("place", GameRecord.place(player));
            if (more) one.add("more", GameRecord.more(player));
            list.add(one);
        }
        return list;
    }

    private static int counted(ServerPlayer player, ResourceLocation what) {
        return Math.max(0, player.getStats().getValue(Stats.CUSTOM.get(what)));
    }

    /** The experience points of someone at this level and this far (0 to 1) into the next, by the game's own sums. */
    public static int points(int level, float progress) {
        int next = level >= 30 ? 112 + (level - 30) * 9 : level >= 15 ? 37 + (level - 15) * 5 : 7 + level * 2;
        return Math.max(0, held(Math.max(0, level)) + Math.round(Math.max(0, Math.min(1, progress)) * next));
    }

    /** The points it takes to reach a level from none. */
    private static int held(int level) {
        if (level <= 16) return level * level + 6 * level;
        if (level <= 31) return (int) (2.5 * level * level - 40.5 * level + 360);
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }
}
