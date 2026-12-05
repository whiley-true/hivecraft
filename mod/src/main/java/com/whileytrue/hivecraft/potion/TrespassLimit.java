package com.whileytrue.hivecraft.potion;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.backpack.BackpackContents;
import com.whileytrue.hivecraft.chest.TeamChestStorage;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * How many Potions of Trespass a team may hold at once, all its players together
 * ({@code hivecraft.colony.trespass_potions_per_team} in the world's setup; "unlimited", or a world whose
 * setup has the potion off, is no limit). A team is one of the game's teams ({@link Teams}): a player on
 * none is held to nothing.
 *
 * What a team holds is what its players have on them (inventory, armour, offhand, the stack on the
 * cursor, and inside the Sophisticated Backpacks they wear or carry) and what is in its team chest. A
 * player who is offline holds what they had when they left. A potion in any other chest, in a machine or
 * on the ground is nobody's, and is not counted.
 *
 * A player whose team is at its limit cannot pick a potion up: it stays on the ground. However else one
 * reaches a team (crafted, taken from a chest, handed over by a pipe), the team is looked at every
 * second, and what its players carry over the limit is dropped at their feet. Only what is in a player's
 * own inventory is dropped: a backpack and the team chest are left as they are, so a team over its limit
 * through those alone stays over it, and picks up no more.
 *
 * What the offline players held is kept in the world's data folder as hivecraft_trespass.dat.
 */
public final class TrespassLimit {
    private static final int LOOK_EVERY = 20; // ticks between one look at what the teams hold and the next

    private static int limit; // 0 = none

    private TrespassLimit() {
    }

    public static void started(MinecraftServer server) {
        limit = limitIn(HiveWorldData.get(server).setup());
    }

    public static void stopped() {
        limit = 0;
    }

    /** The limit a setup sets; 0 where it sets none. */
    static int limitIn(String setup) {
        if (!Trespass.enabledIn(setup)) return 0;
        try {
            JsonObject root = JsonParser.parseString(setup).getAsJsonObject();
            JsonElement number = root.getAsJsonObject("hivecraft").getAsJsonObject("colony").get("trespass_potions_per_team");
            return number != null && number.isJsonPrimitive() && number.getAsJsonPrimitive().isNumber() ? Math.max(0, number.getAsInt()) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** The most a team may hold; 0 = any number. */
    public static int limit() {
        return limit;
    }

    /** The game's team this player is on, or null. */
    private static Teams.Team teamOf(Player player) {
        return Teams.byId(Teams.of(player));
    }

    /** How many potions a player has on them. */
    public static int carried(Player player) {
        int count = player.getInventory().countItem(Trespass.ITEM.get());
        ItemStack onCursor = player.containerMenu.getCarried();
        if (onCursor.is(Trespass.ITEM.get())) count += onCursor.getCount();
        if (ModList.get().isLoaded("sophisticatedbackpacks")) count += BackpackContents.count(player, Trespass.ITEM.get());
        return count;
    }

    /** How many potions a team holds besides what these players have on them: its chest, and its players who are not among them. */
    public static int heldElsewhere(MinecraftServer server, Teams.Team team, List<? extends Player> present) {
        int count = TeamChestStorage.get(server).stash(team.id()).items.countItem(Trespass.ITEM.get());
        Remembered remembered = Remembered.get(server);
        for (TeamRoster.Member member : TeamRoster.get(server).members(team.number())) {
            if (present.stream().noneMatch(player -> player.getUUID().equals(member.id()))) count += remembered.held.getOrDefault(member.id(), 0);
        }
        return count;
    }

    private static List<ServerPlayer> online(MinecraftServer server, Teams.Team team) {
        List<ServerPlayer> online = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (teamOf(player) == team) online.add(player);
        }
        return online;
    }

    /** How many potions a team holds. */
    public static int held(MinecraftServer server, Teams.Team team) {
        List<ServerPlayer> online = online(server, team);
        int count = heldElsewhere(server, team, online);
        for (ServerPlayer player : online) count += carried(player);
        return count;
    }

    /** A player whose team would be over its limit with what lies there does not pick it up. */
    public static void pickingUp(ItemEntityPickupEvent.Pre event) {
        ItemStack stack = event.getItemEntity().getItem();
        if (limit <= 0 || !stack.is(Trespass.ITEM.get()) || !(event.getPlayer() instanceof ServerPlayer player)) return;
        Teams.Team team = teamOf(player);
        if (team == null || held(player.server, team) + stack.getCount() <= limit) return;
        event.setCanPickup(TriState.FALSE);
        player.displayClientMessage(Component.translatable("hivecraft.trespass.full", limit), true);
    }

    /**
     * Takes out of these players' inventories, and off their cursors, what their team holds over the limit,
     * the last player's first, and gives back what was taken, each stack with the player it was taken from.
     */
    public static Map<ItemStack, Player> takeExcess(List<? extends Player> players, int elsewhere, int most) {
        Map<ItemStack, Player> taken = new HashMap<>();
        int over = elsewhere - most;
        for (Player player : players) over += carried(player);
        for (int each = players.size() - 1; each >= 0 && over > 0; each--) {
            ItemStack onCursor = players.get(each).containerMenu.getCarried();
            if (onCursor.is(Trespass.ITEM.get())) {
                ItemStack out = onCursor.split(Math.min(over, onCursor.getCount()));
                over -= out.getCount();
                taken.put(out, players.get(each));
            }
            Inventory inventory = players.get(each).getInventory();
            for (int slot = inventory.getContainerSize() - 1; slot >= 0 && over > 0; slot--) {
                ItemStack stack = inventory.getItem(slot);
                if (!stack.is(Trespass.ITEM.get())) continue;
                ItemStack out = inventory.removeItem(slot, Math.min(over, stack.getCount()));
                over -= out.getCount();
                taken.put(out, players.get(each));
            }
        }
        return taken;
    }

    /** Every second: a team that holds more than it may has the rest dropped at its players' feet. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (limit <= 0 || server.getTickCount() % LOOK_EVERY != 0) return;
        for (Teams.Team team : Teams.all()) {
            List<ServerPlayer> online = online(server, team);
            if (online.isEmpty()) continue;
            takeExcess(online, heldElsewhere(server, team, online), limit).forEach((stack, player) -> {
                player.drop(stack, false);
                player.displayClientMessage(Component.translatable("hivecraft.trespass.dropped", limit), true);
            });
        }
    }

    /** A player who leaves holds what they had on them, until they are back. */
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        if (limit <= 0 || !(event.getEntity() instanceof ServerPlayer player)) return;
        Remembered.get(player.server).set(player.getUUID(), carried(player));
    }

    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) Remembered.get(player.server).set(player.getUUID(), 0);
    }

    /** What each offline player had on them when they left. */
    public static final class Remembered extends SavedData {
        private static final String NAME = "hivecraft_trespass";
        private final Map<UUID, Integer> held = new HashMap<>();

        public static Remembered get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Remembered::new, Remembered::load), NAME);
        }

        public void set(UUID player, int count) {
            Integer before = count > 0 ? this.held.put(player, count) : this.held.remove(player);
            if (before == null ? count > 0 : before != count) this.setDirty();
        }

        public static Remembered load(CompoundTag tag, HolderLookup.Provider registries) {
            Remembered remembered = new Remembered();
            for (Tag entry : tag.getList("players", Tag.TAG_COMPOUND)) {
                CompoundTag player = (CompoundTag) entry;
                if (player.hasUUID("id")) remembered.held.put(player.getUUID("id"), player.getInt("held"));
            }
            return remembered;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag players = new ListTag();
            this.held.forEach((id, count) -> {
                CompoundTag player = new CompoundTag();
                player.putUUID("id", id);
                player.putInt("held", count);
                players.add(player);
            });
            tag.put("players", players);
            return tag;
        }
    }
}
