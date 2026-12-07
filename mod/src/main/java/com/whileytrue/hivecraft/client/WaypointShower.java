package com.whileytrue.hivecraft.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.net.WaypointsPayload;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * Shows a player the waypoints set for them in the app, in their own JourneyMap. The server says which
 * (WaypointsPayload: all of them, each time they change); they are put in JourneyMap's own store as this
 * mod's waypoints (its mod id on each), in place of the ones it was told before, and are not written to
 * JourneyMap's files: the server says them again each time the player joins.
 *
 * JourneyMap empties its store and reads its own files again when it starts mapping a world, which on a
 * slow join comes after the server has said them, and the server says them once. So what it said is kept
 * while in its world, and every two seconds the store is looked at: if it has not as many of this mod's
 * as were put there, they are put back.
 *
 * Since mod 2.74.0 each has the icon the app gave it (pin, house, mine, skull, star, flag, portal, chest):
 * a picture of this mod's own (textures/waypoint, drawn by tools/waypoint_icons.py), which JourneyMap is
 * handed by name. A death the player is shown comes as one more waypoint, with the skull. A waypoint the
 * player has hidden in the app is not among those the server says, so it is in neither map nor the world.
 * The app's categories are not made JourneyMap groups: a group only shows in JourneyMap's waypoint manager,
 * which this game has switched off, and JourneyMap writes its groups to the player's files.
 *
 * The server also says which waystones the player has hidden in the app. The Waystones mod puts a waypoint
 * of its own in JourneyMap for each waystone a player has found, with the waystone's id in the waypoint's
 * own data; those of the hidden waystones are switched off here (JourneyMap draws no waypoint that is
 * off, on a map or in the world), and switched on again when no longer hidden. Looked at every two
 * seconds as well, since Waystones makes them when it likes.
 *
 * A player makes no waypoint in JourneyMap in this game (mixin/JourneyMapStateMixin switches them off);
 * the JourneyMapShown mixins let these be drawn all the same.
 *
 * JourneyMap is asked by name (its api.v2 waypoint factory, and the store behind its own API, which takes a
 * waypoint from a mod that is no JourneyMap plugin): it is not compiled against, and without it nothing is
 * shown. Written against JourneyMap 6.0.0-beta.50.
 */
public final class WaypointShower {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean failed; // JourneyMap could not be asked: said once

    private WaypointShower() {
    }

    private static final int LOOK_EVERY = 40; // ticks between looks at whether JourneyMap still has them
    private static final int MOST_PUT_BACK = 10; // times in a row they are put back before it is left: something else keeps taking them
    private static String last; // what the server last said, while in its world
    private static int expected; // how many of them were put in JourneyMap
    private static int putBack;
    private static int ticks;
    private static final String WAYSTONES = "waystones"; // the mod id on the waypoints Waystones makes
    private static Set<String> hiddenStones = Set.of(); // the ids of the waystones the player has hidden in the app
    private static final Set<String> switchedOff = new HashSet<>(); // the JourneyMap ids of the waypoints switched off here
    private static boolean stonesFailed;

    public static void tick(ClientTickEvent.Post event) {
        WaypointsPayload told = WaypointsPayload.take();
        if (Minecraft.getInstance().getConnection() == null) {
            last = null; // out of the world: the server says them again on joining
            hiddenStones = Set.of();
            switchedOff.clear();
            return;
        }
        if (!ModList.get().isLoaded("journeymap")) return;
        if (told != null) {
            last = told.json();
            putBack = 0;
            show(last, false);
        } else if (last != null && ++ticks % LOOK_EVERY == 0) {
            if (!failed && putBack < MOST_PUT_BACK && held() != expected) {
                // JourneyMap empties its store and reads its files again when it starts mapping a world, which
                // can be after the server has said them: they are put back
                putBack++;
                show(last, true);
            } else {
                hideStones();
            }
        }
    }

    /** How many of this mod's waypoints JourneyMap's store has; -1 if it could not be asked. */
    private static int held() {
        try {
            Class<?> plain = Class.forName("journeymap.api.v2.common.waypoint.Waypoint");
            Object store = Class.forName("journeymap.common.waypoint.WaypointStore").getMethod("getInstance").invoke(null);
            int count = 0;
            for (Object each : new ArrayList<>((Collection<?>) store.getClass().getMethod("getAll").invoke(store))) {
                if (HiveCraft.ID.equals(plain.getMethod("getModId").invoke(each))) count++;
            }
            return count;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return -1;
        }
    }

    private static void show(String json, boolean again) {
        try {
            Class<?> kind = Class.forName("journeymap.client.waypoint.ClientWaypointImpl");
            Class<?> plain = Class.forName("journeymap.api.v2.common.waypoint.Waypoint");
            Object store = Class.forName("journeymap.common.waypoint.WaypointStore").getMethod("getInstance").invoke(null);
            Method create = Class.forName("journeymap.api.v2.common.waypoint.WaypointFactory")
                    .getMethod("createClientWaypoint", String.class, BlockPos.class, String.class, ResourceKey.class, boolean.class);
            Method save = store.getClass().getMethod("save", kind, boolean.class);
            Method remove = store.getClass().getMethod("remove", kind, boolean.class);
            // those told before go: every waypoint in the store that is this mod's
            for (Object old : new ArrayList<>((Collection<?>) store.getClass().getMethod("getAll").invoke(store))) {
                if (HiveCraft.ID.equals(plain.getMethod("getModId").invoke(old))) remove.invoke(store, old, false);
            }
            int shown = 0;
            JsonElement said = JsonParser.parseString(json);
            Set<String> stones = new HashSet<>();
            if (said.isJsonObject() && said.getAsJsonObject().has("waystones_hidden")) {
                for (JsonElement id : said.getAsJsonObject().getAsJsonArray("waystones_hidden")) stones.add(id.getAsString());
            }
            hiddenStones = stones;
            for (JsonElement each : said.isJsonObject() ? said.getAsJsonObject().getAsJsonArray("waypoints") : said.getAsJsonArray()) { // a bare list before mod 2.74.0
                JsonObject waypoint = each.getAsJsonObject();
                ResourceLocation dimension = ResourceLocation.tryParse(waypoint.get("dimension").getAsString());
                if (dimension == null) continue;
                BlockPos pos = new BlockPos(waypoint.get("x").getAsInt(), waypoint.get("y").getAsInt(), waypoint.get("z").getAsInt());
                Object made = create.invoke(null, HiveCraft.ID, pos, waypoint.get("name").getAsString(), ResourceKey.create(Registries.DIMENSION, dimension), false);
                if (!kind.isInstance(made)) made = kind.getConstructor(plain).newInstance(made);
                plain.getMethod("setColor", int.class).invoke(made, waypoint.get("rgb").getAsInt());
                icon(plain, made, waypoint);
                kind.getMethod("setDirty", boolean.class).invoke(made, true); // the store keeps only what has changed
                save.invoke(store, made, false);
                shown++;
            }
            expected = shown;
            hideStones();
            LOGGER.info(again ? "HiveCraft: JourneyMap had lost the app's waypoints: {} put back" : "HiveCraft: showing {} waypoints from the app in JourneyMap", shown);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!failed) LOGGER.warn("HiveCraft could not put the app's waypoints in JourneyMap, so none are shown", e);
            failed = true;
        }
    }

    /** The picture of an icon the app names: this mod's own, where JourneyMap finds a texture. */
    public static ResourceLocation iconTexture(String icon) {
        return ResourceLocation.fromNamespaceAndPath(HiveCraft.ID, "textures/waypoint/" + icon + ".png");
    }

    /** Gives a waypoint its icon. One JourneyMap will not take is left with JourneyMap's own, and said once. */
    private static void icon(Class<?> plain, Object made, JsonObject waypoint) {
        if (iconsFailed || !waypoint.has("icon")) return;
        try {
            String icon = waypoint.get("icon").getAsString();
            if (!icon.matches("[a-z]{1,16}")) return;
            plain.getMethod("setIconResourceLoctaion", ResourceLocation.class).invoke(made, iconTexture(icon)); // JourneyMap's own spelling
            plain.getMethod("setIconTextureSize", int.class, int.class).invoke(made, 16, 16);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            iconsFailed = true;
            LOGGER.warn("HiveCraft could not give the app's waypoints their icons in JourneyMap, so they have JourneyMap's own", e);
        }
    }

    private static boolean iconsFailed;

    /** Whether a waypoint of Waystones' is that of one of these waystones: its own data names the waystone's id. */
    public static boolean ofHidden(String customData, Set<String> hidden) {
        if (customData == null || customData.isEmpty()) return false;
        for (String id : hidden) {
            if (!id.isEmpty() && customData.contains(id)) return true;
        }
        return false;
    }

    /** Switches off the waypoints Waystones made for the waystones the player has hidden, and back on those
     *  switched off here whose waystone is hidden no longer. One the player's JourneyMap had off already is left. */
    private static void hideStones() {
        if (stonesFailed || hiddenStones.isEmpty() && switchedOff.isEmpty()) return;
        try {
            Class<?> kind = Class.forName("journeymap.client.waypoint.ClientWaypointImpl");
            Class<?> plain = Class.forName("journeymap.api.v2.common.waypoint.Waypoint");
            Object store = Class.forName("journeymap.common.waypoint.WaypointStore").getMethod("getInstance").invoke(null);
            Method save = store.getClass().getMethod("save", kind, boolean.class);
            for (Object each : new ArrayList<>((Collection<?>) store.getClass().getMethod("getAll").invoke(store))) {
                if (!WAYSTONES.equals(plain.getMethod("getModId").invoke(each))) continue;
                String id = (String) plain.getMethod("getGuid").invoke(each);
                boolean hide = ofHidden((String) plain.getMethod("getCustomData").invoke(each), hiddenStones);
                boolean on = (boolean) plain.getMethod("isEnabled").invoke(each);
                if (hide && on) switchedOff.add(id);
                else if (hide || !switchedOff.remove(id) || on) continue; // nothing to change
                plain.getMethod("setEnabled", boolean.class).invoke(each, !hide);
                kind.getMethod("setDirty", boolean.class).invoke(each, true);
                save.invoke(store, each, false);
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            stonesFailed = true;
            LOGGER.warn("HiveCraft could not switch the hidden waystones' waypoints off in JourneyMap, so they stay shown", e);
        }
    }
}
