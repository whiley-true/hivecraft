package com.whileytrue.hivecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.chest.TeamChestStorage;
import com.whileytrue.hivecraft.hive.HiveLands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

/**
 * What each team has, as the app is told it with every heartbeat ("holdings", AppLink): for each team but
 * the defeated, its number and
 *
 *   hive    founded (whether the team has woken a HiveMind of its own, HiveLands) and modules (the ids of
 *           the modules fitted to it, as HiveModule names them: "rc", "gps")
 *   chest   rows (how many rows of nine a team chest shows, the mod's chest rows setting) and slots: for
 *           each slot of those rows that holds something, slot (from 0), item (its id:
 *           "minecraft:iron_ingot"), name (as the game shows it) and count
 *
 * The app shows a team's only to that team's players and to the host: that is the app's to see to.
 */
public final class TeamReport {
    private static final int ROW = 9;

    private TeamReport() {
    }

    public static JsonArray holdings(MinecraftServer server) {
        JsonArray list = new JsonArray();
        TeamChestStorage chests = TeamChestStorage.get(server);
        HiveLands lands = HiveLands.get(server);
        int rows = HiveConfig.CHEST_ROWS.get();
        for (Teams.Team team : Teams.all()) {
            if (team.number() == Teams.DEFEATED) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("team", team.number());

            JsonObject hive = new JsonObject();
            hive.addProperty("founded", lands.hiveOf(team.id()) != null);
            JsonArray modules = new JsonArray();
            lands.modulesOf(server, team.id()).forEach(module -> modules.add(module.id()));
            hive.add("modules", modules);
            entry.add("hive", hive);

            JsonObject chest = new JsonObject();
            chest.addProperty("rows", rows);
            JsonArray slots = new JsonArray();
            SimpleContainer items = chests.stash(team.id()).items;
            for (int slot = 0; slot < Math.min(rows * ROW, items.getContainerSize()); slot++) {
                ItemStack stack = items.getItem(slot);
                if (stack.isEmpty()) continue;
                JsonObject held = new JsonObject();
                held.addProperty("slot", slot);
                held.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                held.addProperty("name", stack.getHoverName().getString());
                held.addProperty("count", stack.getCount());
                slots.add(held);
            }
            chest.add("slots", slots);
            entry.add("chest", chest);
            list.add(entry);
        }
        return list;
    }
}
