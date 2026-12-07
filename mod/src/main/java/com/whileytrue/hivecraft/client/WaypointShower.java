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

    public static void tick(ClientTickEvent.Post event) {
        WaypointsPayload told = WaypointsPayload.take();
        if (Minecraft.getInstance().getConnection() == null) {
            last = null; // out of the world: the server says them again on joining
            return;
        }
        if (!ModList.get().isLoaded("journeymap")) return;
        if (told != null) {
            last = told.json();
            putBack = 0;
            show(last, false);
        } else if (last != null && !failed && ++ticks % LOOK_EVERY == 0 && putBack < MOST_PUT_BACK && held() != expected) {
            // JourneyMap empties its store and reads its files again when it starts mapping a world, which
            // can be after the server has said them: they are put back
            putBack++;
            show(last, true);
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
            for (JsonElement each : JsonParser.parseString(json).getAsJsonArray()) {
                JsonObject waypoint = each.getAsJsonObject();
                ResourceLocation dimension = ResourceLocation.tryParse(waypoint.get("dimension").getAsString());
                if (dimension == null) continue;
                BlockPos pos = new BlockPos(waypoint.get("x").getAsInt(), waypoint.get("y").getAsInt(), waypoint.get("z").getAsInt());
                Object made = create.invoke(null, HiveCraft.ID, pos, waypoint.get("name").getAsString(), ResourceKey.create(Registries.DIMENSION, dimension), false);
                if (!kind.isInstance(made)) made = kind.getConstructor(plain).newInstance(made);
                plain.getMethod("setColor", int.class).invoke(made, waypoint.get("rgb").getAsInt());
                kind.getMethod("setDirty", boolean.class).invoke(made, true); // the store keeps only what has changed
                save.invoke(store, made, false);
                shown++;
            }
            expected = shown;
            LOGGER.info(again ? "HiveCraft: JourneyMap had lost the app's waypoints: {} put back" : "HiveCraft: showing {} waypoints from the app in JourneyMap", shown);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!failed) LOGGER.warn("HiveCraft could not put the app's waypoints in JourneyMap, so none are shown", e);
            failed = true;
        }
    }
}
