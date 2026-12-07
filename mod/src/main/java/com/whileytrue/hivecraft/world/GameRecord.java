package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * What the game says for the app's record of it (the app's record.py; since mod 2.70.0): everything kept
 * for the wrap-up when the game is over, and shown to nobody before then, but to a host whose world's setup
 * lets them open it early.
 *
 *   places   where each online player stands, with what PlayerStats says of them in every heartbeat
 *            ("place"); the app keeps one every fifteen seconds. An event of GameEvents says where it
 *            happened in the same words, and so does a photo (camera/Photos)
 *   more     the game's own statistics for each online player, once a minute ("more" beside "place"):
 *            time played, damage dealt and taken, jumps, the distance gone by each way of going, the blocks
 *            broken by block, the items crafted, and what they killed and were killed by
 *   kills    every mob a player kills themself that a spawner did not make, and every player a player
 *            kills, with where ("kills" in a heartbeat): each waits here until a heartbeat carrying it is
 *            answered, the newest two thousand at most
 *
 *   moments  what else happens to a player (RecordTracker; since mod 2.71.0): a death in detail, the
 *            return to where they died, a near miss, and every first ("moments" in a heartbeat), each
 *            waiting as a kill does
 *
 * Since 2.71.0 a place says its biome too, and "more" what RecordTracker keeps (streaks, time away from the
 * keys, the furthest from home, jetpack flight, Nether journeys, near misses) and four more of the game's
 * own counts: blocks placed and food eaten, each by kind, tools broken, and potions drunk or thrown.
 *
 * And it is where the players hear that the host has opened the record early: the app's answer counts the
 * times ("record_views", AppLink), and each player is told in chat when that has gone up since they were
 * last told. The count a player has heard is kept on them, through death, so one who was offline is told
 * when they next join.
 */
public final class GameRecord {
    private static final int KEPT = 2000;
    private static final int AT_ONCE = 200;
    private static final int MOST_NAMED = 150; // of the blocks, items or mobs of one count: the most there are of
    private static final String HEARD = "hivecraft_record_views";
    private static final Deque<JsonObject> KILLS = new ConcurrentLinkedDeque<>();
    private static final Deque<JsonObject> MOMENTS = new ConcurrentLinkedDeque<>();
    /** The ways of going the game counts, as the app is told them. */
    private static final Map<String, ResourceLocation> WAYS = Map.ofEntries(
            Map.entry("walk", Stats.WALK_ONE_CM), Map.entry("sprint", Stats.SPRINT_ONE_CM), Map.entry("crouch", Stats.CROUCH_ONE_CM),
            Map.entry("swim", Stats.SWIM_ONE_CM), Map.entry("fly", Stats.FLY_ONE_CM), Map.entry("elytra", Stats.AVIATE_ONE_CM),
            Map.entry("boat", Stats.BOAT_ONE_CM), Map.entry("horse", Stats.HORSE_ONE_CM), Map.entry("minecart", Stats.MINECART_ONE_CM),
            Map.entry("climb", Stats.CLIMB_ONE_CM), Map.entry("fall", Stats.FALL_ONE_CM), Map.entry("under_water", Stats.WALK_UNDER_WATER_ONE_CM),
            Map.entry("on_water", Stats.WALK_ON_WATER_ONE_CM));

    private GameRecord() {
    }

    /** Where something is, as the app is told it: its dimension and the block it is in. */
    public static JsonObject place(Entity entity) {
        JsonObject place = new JsonObject();
        place.addProperty("dimension", entity.level().dimension().location().toString());
        place.addProperty("x", entity.getBlockX());
        place.addProperty("y", entity.getBlockY());
        place.addProperty("z", entity.getBlockZ());
        entity.level().getBiome(entity.blockPosition()).unwrapKey().ifPresent(biome -> place.addProperty("biome", biome.location().toString()));
        return place;
    }

    /** The game's own statistics for a player. */
    static JsonObject more(ServerPlayer player) {
        ServerStatsCounter stats = player.getStats();
        JsonObject more = new JsonObject();
        more.addProperty("play_ticks", stats.getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)));
        more.addProperty("damage_dealt", stats.getValue(Stats.CUSTOM.get(Stats.DAMAGE_DEALT)));
        more.addProperty("damage_taken", stats.getValue(Stats.CUSTOM.get(Stats.DAMAGE_TAKEN)));
        more.addProperty("jumps", stats.getValue(Stats.CUSTOM.get(Stats.JUMP)));
        JsonObject distance = new JsonObject();
        WAYS.forEach((way, stat) -> {
            int gone = stats.getValue(Stats.CUSTOM.get(stat));
            if (gone > 0) distance.addProperty(way, gone);
        });
        more.add("distance", distance);
        List<Map.Entry<String, Integer>> mined = new ArrayList<>(), crafted = new ArrayList<>(), killed = new ArrayList<>(), killedBy = new ArrayList<>();
        BuiltInRegistries.BLOCK.forEach(block -> count(mined, BuiltInRegistries.BLOCK.getKey(block), stats.getValue(Stats.BLOCK_MINED.get(block))));
        List<Map.Entry<String, Integer>> placed = new ArrayList<>(), eaten = new ArrayList<>(), broken = new ArrayList<>();
        int[] potions = {0};
        BuiltInRegistries.ITEM.forEach(item -> {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            count(crafted, id, stats.getValue(Stats.ITEM_CRAFTED.get(item)));
            count(broken, id, stats.getValue(Stats.ITEM_BROKEN.get(item)));
            int used = stats.getValue(Stats.ITEM_USED.get(item));
            if (used <= 0) return;
            if (item instanceof net.minecraft.world.item.BlockItem) count(placed, id, used);
            else if (item instanceof net.minecraft.world.item.PotionItem) potions[0] += used;
            else if (item.components().has(net.minecraft.core.component.DataComponents.FOOD)) count(eaten, id, used);
        });
        BuiltInRegistries.ENTITY_TYPE.forEach(type -> {
            count(killed, BuiltInRegistries.ENTITY_TYPE.getKey(type), stats.getValue(Stats.ENTITY_KILLED.get(type)));
            count(killedBy, BuiltInRegistries.ENTITY_TYPE.getKey(type), stats.getValue(Stats.ENTITY_KILLED_BY.get(type)));
        });
        more.addProperty("mined_total", total(mined));
        more.addProperty("crafted", total(crafted));
        more.add("mined", most(mined));
        more.add("crafted_items", most(crafted));
        more.add("killed", most(killed));
        more.add("killed_by", most(killedBy));
        more.addProperty("placed_total", total(placed));
        more.add("placed", most(placed));
        more.addProperty("eaten_total", total(eaten));
        more.add("eaten", most(eaten));
        more.addProperty("broken_total", total(broken));
        more.add("broken", most(broken));
        more.addProperty("potions", potions[0]);
        RecordTracker.into(more, player);
        return more;
    }

    private static void count(List<Map.Entry<String, Integer>> into, ResourceLocation id, int count) {
        if (count > 0) into.add(Map.entry(id.toString(), count));
    }

    private static int total(List<Map.Entry<String, Integer>> counts) {
        return (int) Math.min(Integer.MAX_VALUE, counts.stream().mapToLong(Map.Entry::getValue).sum());
    }

    /** The counts as the app is told them: the most there are of first, and no more than MOST_NAMED. */
    public static JsonObject most(List<Map.Entry<String, Integer>> counts) {
        JsonObject named = new JsonObject();
        counts.stream().sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .limit(MOST_NAMED).forEach(one -> named.addProperty(one.getKey(), one.getValue()));
        return named;
    }

    /** Something died (GameEvents hears of it): a kill a player made themself is written down for the app. */
    static void died(LivingEntity dead, Entity by) {
        if (!(by instanceof ServerPlayer killer) || killer instanceof FakePlayer || killer == dead) return;
        if (dead instanceof ServerPlayer victim) {
            kill(killer.getGameProfile().getName(), "minecraft:player", victim.getGameProfile().getName(), place(dead));
        } else if (dead instanceof Mob && !Earned.ofSpawner(dead)) {
            kill(killer.getGameProfile().getName(), BuiltInRegistries.ENTITY_TYPE.getKey(dead.getType()).toString(), null, place(dead));
        }
    }

    /** Writes a kill down for the app. @param victimPlayer who was killed, where it was a player; else null */
    public static void kill(String killer, String victim, String victimPlayer, JsonObject place) {
        JsonObject kill = place.deepCopy();
        kill.addProperty("id", UUID.randomUUID().toString());
        kill.addProperty("player", killer);
        kill.addProperty("victim", victim);
        if (victimPlayer != null) kill.addProperty("victim_player", victimPlayer);
        KILLS.addLast(kill);
        while (KILLS.size() > KEPT) KILLS.pollFirst();
    }

    /** The oldest kills the app has not taken yet, for a heartbeat to carry. */
    public static List<JsonObject> waiting() {
        List<JsonObject> some = new ArrayList<>();
        for (JsonObject kill : KILLS) {
            if (some.size() == AT_ONCE) break;
            some.add(kill);
        }
        return some;
    }

    /** A heartbeat carrying these was answered: the app has them. */
    public static void taken(List<JsonObject> kills) {
        KILLS.removeAll(kills);
    }

    /** Writes a moment down for the app (RecordTracker). @param id its own, or what it is the only one of; @param place where, or null */
    public static void moment(String id, String kind, String player, String text, JsonObject place, JsonObject data) {
        JsonObject moment = new JsonObject();
        moment.addProperty("id", id);
        moment.addProperty("kind", kind);
        moment.addProperty("player", player);
        moment.addProperty("text", text.length() > 300 ? text.substring(0, 300) : text);
        if (place != null) moment.add("place", place);
        moment.add("data", data);
        MOMENTS.addLast(moment);
        while (MOMENTS.size() > KEPT) MOMENTS.pollFirst();
    }

    /** The oldest moments the app has not taken yet, for a heartbeat to carry. */
    public static List<JsonObject> moments() {
        List<JsonObject> some = new ArrayList<>();
        for (JsonObject moment : MOMENTS) {
            if (some.size() == AT_ONCE) break;
            some.add(moment);
        }
        return some;
    }

    /** A heartbeat carrying these moments was answered: the app has them. */
    public static void momentsTaken(List<JsonObject> moments) {
        MOMENTS.removeAll(moments);
    }

    public static void stopped() {
        KILLS.clear();
        MOMENTS.clear();
    }

    /** How often the host has opened the record early, as an accepted heartbeat's answer says ("record_views");
     *  0 in an answer without it (an app from before it counted any), or one that cannot be read. */
    public static int views(String answer) {
        try {
            JsonObject said = JsonParser.parseString(answer).getAsJsonObject();
            return said.has("record_views") ? Math.max(0, said.get("record_views").getAsInt()) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Tells each online player that the host has opened the record, where it was opened since they were last told. */
    static void warn(MinecraftServer server, int views) {
        if (views <= 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            int opened = unheard(player, views);
            if (opened > 0) player.sendSystemMessage(Component.translatable(opened == 1 ? "hivecraft.record.opened" : "hivecraft.record.opened.times", opened).withStyle(ChatFormatting.GOLD));
        }
    }

    /** How many openings a player has not been told of, of this many in all; they have been told of all of them from now on. */
    public static int unheard(Player player, int views) {
        CompoundTag all = player.getPersistentData();
        CompoundTag kept = all.getCompound(Player.PERSISTED_NBT_TAG); // what a player keeps through death
        int heard = kept.getInt(HEARD);
        if (views <= heard) return 0;
        kept.putInt(HEARD, views);
        all.put(Player.PERSISTED_NBT_TAG, kept);
        return views - heard;
    }
}
