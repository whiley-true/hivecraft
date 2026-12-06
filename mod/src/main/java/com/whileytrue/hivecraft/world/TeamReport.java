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
 *   hive    founded (whether the team has woken a HiveMind of its own, HiveLands), modules (the ids of
 *           the modules fitted to it, as HiveModule names them: "rc", "gps") and components (which of the
 *           HiveMind's four components the team has made: "power", "computer", "storage", "peripheral";
 *           HiveLands.componentsOf. A component in the team's chest, or in the pockets of one of its
 *           players who is online, is seen here and counts as made)
 *   chest   rows (how many rows of nine a team chest shows, the mod's chest rows setting) and slots: for
 *           each slot of those rows that holds something, slot (from 0), item (its id:
 *           "minecraft:iron_ingot"), name (as the game shows it) and count
 *
 *   limits  every kind of thing a team may have only so many of (TeamLimits.Kind), each with kind (its
 *           name in small letters: "computer", "enchanting_table"), count (how many the team has placed
 *           that are counted against it) and limit (how many it may have; 0 = any number); and after
 *           them the two things a team may hold only so many of, wherever its players carry them:
 *           "pocket_computer" (PocketLimit: how many of the team's players have theirs, of how many
 *           players; left out where there are none in the game) and "trespass_potion" (TrespassLimit)
 *
 * The app shows a team's only to that team's players and to the host: that is the app's to see to.
 */
public final class TeamReport {
    private static final int ROW = 9;

    private TeamReport() {
    }

    private static JsonObject held(String kind, int count, int limit) {
        JsonObject one = new JsonObject();
        one.addProperty("kind", kind);
        one.addProperty("count", count);
        one.addProperty("limit", Math.max(0, limit));
        return one;
    }

    public static JsonArray holdings(MinecraftServer server) {
        JsonArray list = new JsonArray();
        TeamChestStorage chests = TeamChestStorage.get(server);
        HiveLands lands = HiveLands.get(server);
        TeamLimits limits = TeamLimits.get(server);
        int rows = HiveConfig.CHEST_ROWS.get();
        for (Teams.Team team : Teams.all()) {
            if (team.number() == Teams.DEFEATED) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("team", team.number());

            // what the team holds now: a component made by a machine, not by hand, is seen here
            SimpleContainer chest = chests.stash(team.id()).items;
            for (int slot = 0; slot < chest.getContainerSize(); slot++) lands.seen(team.id(), chest.getItem(slot));
            for (net.minecraft.server.level.ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!team.id().equals(Teams.of(player))) continue;
                for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) lands.seen(team.id(), player.getInventory().getItem(slot));
            }

            JsonObject hive = new JsonObject();
            hive.addProperty("founded", lands.hiveOf(team.id()) != null);
            JsonArray components = new JsonArray();
            lands.componentsOf(team.id()).stream().sorted().forEach(components::add);
            hive.add("components", components);
            JsonArray modules = new JsonArray();
            lands.modulesOf(server, team.id()).forEach(module -> modules.add(module.id()));
            hive.add("modules", modules);
            entry.add("hive", hive);

            JsonObject chestSaid = new JsonObject();
            chestSaid.addProperty("rows", rows);
            JsonArray slots = new JsonArray();
            SimpleContainer items = chest;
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
            chestSaid.add("slots", slots);
            entry.add("chest", chestSaid);

            JsonArray limited = new JsonArray();
            for (TeamLimits.Kind kind : TeamLimits.Kind.values()) {
                JsonObject one = new JsonObject();
                one.addProperty("kind", kind.name().toLowerCase(java.util.Locale.ROOT));
                one.addProperty("count", limits.count(team.id(), kind));
                one.addProperty("limit", Math.max(0, kind.limit(server)));
                limited.add(one);
            }
            // and what a team may hold only so many of, wherever its players carry them (PocketLimit, TrespassLimit)
            if (PocketLimit.rule(server) == PocketLimit.Rule.ONE_EACH) { // one to a player: how many of the team's players have theirs
                java.util.List<java.util.UUID> players = TeamRoster.get(server).members(team.number()).stream().map(TeamRoster.Member::id).toList();
                if (!players.isEmpty()) limited.add(held("pocket_computer", PocketLimit.owned(server, players), players.size()));
            }
            limited.add(held("trespass_potion", com.whileytrue.hivecraft.potion.TrespassLimit.held(server, team), com.whileytrue.hivecraft.potion.TrespassLimit.limit()));
            entry.add("limits", limited);
            list.add(entry);
        }
        return list;
    }
}
