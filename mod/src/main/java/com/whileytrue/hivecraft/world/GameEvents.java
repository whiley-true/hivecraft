package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

/**
 * What happens in the game that everyone may know, as the app is told it ("events" in a heartbeat, AppLink)
 * for the timeline on its Events page (since mod 2.50.0). The timeline says where nothing is; a death, a
 * boss killed and a journey are told with where they happened all the same ("place", since mod 2.70.0),
 * which the app keeps for its record of the game and shows nobody until the game has ended (GameRecord).
 * Each has an id of its own, a kind, the line to show, and where it is about one the player's name:
 *
 *   death   a player died: the game's own line for it ("Alex was slain by Zombie"), and where it was at
 *           another player's hands, by a blow or by what the game puts down to them, "killer": that
 *           player's name (since mod 2.74.0)
 *   boss    a player killed a boss (anything the pack tags c:bosses)
 *   travel  the first of a team to reach the Nether, and the End: said every time one of the team goes
 *           through, with "once" naming the team and the place, and the app keeps the first
 *   lunar   a lunar event of Enhanced Celestials began (a blood moon, a blue moon, a harvest moon and
 *           their greater kinds): looked for with every heartbeat, "once" naming it and the day, so one
 *           the game says again after a restart is still kept once
 *
 * An event waits here until a heartbeat carrying it is answered, the newest two hundred at most; the app
 * takes an id, and a "once", only the first time. What the app can see for itself in what a heartbeat says
 * of the teams (a hive founded, a module fitted, an alliance, a team out) it writes down without being told.
 */
public final class GameEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int KEPT = 200;
    private static final int AT_ONCE = 50;
    private static final Deque<JsonObject> WAITING = new ConcurrentLinkedDeque<>();
    private static String moonSaid = ""; // the lunar event last written down, and its day
    private static boolean moonless; // Enhanced Celestials could not be asked: it is not asked again

    private GameEvents() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(GameEvents::died);
        NeoForge.EVENT_BUS.addListener(GameEvents::travelled);
    }

    /** Writes an event down for the app. @param player whom it is about, or null; @param once what the app keeps only the first of, or null */
    public static void note(String kind, String text, String player, String once) {
        note(kind, text, player, once, null);
    }

    /** As note, with where it happened (GameRecord.place), or null. */
    public static JsonObject note(String kind, String text, String player, String once, JsonObject place) {
        JsonObject event = new JsonObject();
        if (place != null) event.add("place", place);
        event.addProperty("id", UUID.randomUUID().toString());
        event.addProperty("kind", kind);
        event.addProperty("text", text.length() > 300 ? text.substring(0, 300) : text);
        if (player != null) event.addProperty("player", player);
        if (once != null) event.addProperty("once", once);
        WAITING.addLast(event);
        while (WAITING.size() > KEPT) WAITING.pollFirst();
        return event;
    }

    /** Writes a player's death down for the app: the game's line for it, where, and who killed them where
     *  the game gives the kill to another player (killer). */
    public static JsonObject death(Player dead, String line) {
        JsonObject event = note("death", line, dead.getGameProfile().getName(), null, GameRecord.place(dead));
        String killer = killer(dead);
        if (killer != null) event.addProperty("killer", killer);
        return event;
    }

    /** The name of the player the game gives this death to: whoever struck the blow, or hurt them last
     *  before something else finished it. Null where it is no player's doing, or their own. */
    public static String killer(LivingEntity dead) {
        return dead.getKillCredit() instanceof Player killer && killer != dead ? killer.getGameProfile().getName() : null;
    }

    /** The oldest events the app has not taken yet, for a heartbeat to carry. */
    public static List<JsonObject> waiting() {
        List<JsonObject> some = new ArrayList<>();
        for (JsonObject event : WAITING) {
            if (some.size() == AT_ONCE) break;
            some.add(event);
        }
        return some;
    }

    /** A heartbeat carrying these was answered: the app has them. */
    public static void taken(List<JsonObject> events) {
        WAITING.removeAll(events);
    }

    public static void stopped() {
        WAITING.clear();
        GameRecord.stopped();
        moonSaid = "";
    }

    private static void died(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide()) return;
        GameRecord.died(dead, event.getSource().getEntity()); // a kill a player made, for the app's record
        if (dead instanceof ServerPlayer player) {
            String line = event.getSource().getLocalizedDeathMessage(player).getString();
            death(player, line);
            RecordTracker.died(player, event.getSource(), line); // and in detail, for the app's record
        } else if (dead.getType().is(Tags.EntityTypes.BOSSES) && event.getSource().getEntity() instanceof ServerPlayer killer) {
            String name = killer.getGameProfile().getName();
            note("boss", name + of(killer) + " slew " + dead.getType().getDescription().getString(), name, null, GameRecord.place(dead));
        }
    }

    private static void travelled(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        String place = event.getTo() == Level.NETHER ? "the Nether" : event.getTo() == Level.END ? "the End" : null;
        Teams.Team team = Teams.byId(Teams.of(player));
        if (place == null || team == null || team.number() == Teams.DEFEATED) return;
        String name = player.getGameProfile().getName();
        note("travel", team.name() + " reached " + place + ": " + name + " was the first of them through", name, "travel:" + event.getTo().location().getPath() + ":" + team.number(), GameRecord.place(player));
    }

    private static String of(ServerPlayer player) {
        Teams.Team team = Teams.byId(Teams.of(player));
        return team == null ? "" : " of " + team.name();
    }

    /** Looks for a lunar event that has begun: called with every heartbeat, and each is written down once. */
    static void lunar(MinecraftServer server) {
        String moon = moon(server);
        if (moon.isEmpty() || moon.equals("default")) return;
        String once = "lunar:" + moon + ":" + server.overworld().getDayTime() / 24000L;
        if (once.equals(moonSaid)) return;
        moonSaid = once;
        note("lunar", words(moon), null, once);
    }

    /** "blood_moon" as a line: "A Blood Moon rises". */
    public static String words(String moon) {
        StringBuilder name = new StringBuilder();
        for (String word : moon.split("_")) {
            if (word.isEmpty()) continue;
            name.append(name.isEmpty() ? "" : " ").append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return "A " + name + " rises";
    }

    /** The lunar event of the overworld now, as Enhanced Celestials names it ("blood_moon", "default" for none); "" where it cannot be told. */
    private static String moon(MinecraftServer server) {
        if (moonless || !ModList.get().isLoaded("enhancedcelestials")) return "";
        try {
            Class<?> celestials = Class.forName("dev.corgitaco.enhancedcelestials.EnhancedCelestials");
            Object found = celestials.getMethod("lunarForecastWorldData", Level.class).invoke(null, server.overworld());
            if (!(found instanceof Optional<?> data) || data.isEmpty()) return "";
            Object holder = data.get().getClass().getMethod("currentLunarEventHolder").invoke(data.get());
            if (holder instanceof Holder<?> held) return held.unwrapKey().map(key -> key.location().getPath()).orElse("");
            return "";
        } catch (ReflectiveOperationException | RuntimeException problem) {
            moonless = true;
            LOGGER.warn("HiveCraft: Enhanced Celestials could not be asked for its lunar event; none will be told to the app", problem);
            return "";
        }
    }
}
