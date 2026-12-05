package com.whileytrue.hivecraft.world;

import com.whileytrue.hivecraft.backpack.BackpackContents;
import com.whileytrue.hivecraft.chest.TeamChestStorage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * How many pocket computers a team may hold at once, all its players together
 * ({@code pocket_computers_per_team} in the setup's team limits; 0, "unlimited" or a world with no setup is
 * no limit). The host can change it while the world runs (LiveSettings). A pocket computer is no block, so
 * it is not counted where it stands, as a computer or a turtle is (TeamLimits), but where it is held, as
 * the Potion of Trespass is (potion/TrespassLimit, which this follows).
 *
 * What a team holds is what its players have on them (inventory, the stack on the cursor, and inside the
 * Sophisticated Backpacks they wear or carry) and what is in its team chest. A player who is offline
 * holds what they had when they left. One in any other chest or on the ground is nobody's.
 *
 * A player whose team is at its limit cannot pick one up. However else one reaches a team (crafted, taken
 * from a chest), the team is looked at every second and what its players carry over the limit is dropped
 * at their feet: so a team at its limit can craft one, and cannot keep it. A team is one of the game's
 * teams: a player on none is held to nothing.
 *
 * What the offline players held is kept in the world's data folder as hivecraft_pockets.dat.
 */
public final class PocketLimit {
    private static final int LOOK_EVERY = 20;
    private static final List<ResourceLocation> IDS = List.of(ResourceLocation.parse("computercraft:pocket_computer_normal"),
            ResourceLocation.parse("computercraft:pocket_computer_advanced"));

    private PocketLimit() {
    }

    /** The most a team may hold; 0 = any number. */
    public static int limit(MinecraftServer server) {
        if (HiveWorldData.get(server).setup().isEmpty()) return 0;
        return Math.max(0, LiveSettings.values(server).getOrDefault(SystemSettings.TEAM_POCKETS.id(), 0));
    }

    public static boolean is(ItemStack stack) {
        return !stack.isEmpty() && IDS.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static List<Item> items() {
        List<Item> items = new ArrayList<>();
        for (ResourceLocation id : IDS) BuiltInRegistries.ITEM.getOptional(id).ifPresent(items::add);
        return items;
    }

    /** How many pocket computers a player has on them. */
    public static int carried(Player player) {
        int count = 0;
        for (Item item : items()) {
            count += player.getInventory().countItem(item);
            if (ModList.get().isLoaded("sophisticatedbackpacks")) count += BackpackContents.count(player, item);
        }
        ItemStack onCursor = player.containerMenu.getCarried();
        if (is(onCursor)) count += onCursor.getCount();
        return count;
    }

    private static List<ServerPlayer> online(MinecraftServer server, Teams.Team team) {
        List<ServerPlayer> online = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (Teams.byId(Teams.of(player)) == team) online.add(player);
        }
        return online;
    }

    /** How many a team holds besides what these players have on them: its chest, and its players who are not among them. */
    public static int heldElsewhere(MinecraftServer server, Teams.Team team, List<? extends Player> present) {
        int count = 0;
        for (Item item : items()) count += TeamChestStorage.get(server).stash(team.id()).items.countItem(item);
        Remembered remembered = Remembered.get(server);
        for (TeamRoster.Member member : TeamRoster.get(server).members(team.number())) {
            if (present.stream().noneMatch(player -> player.getUUID().equals(member.id()))) count += remembered.held.getOrDefault(member.id(), 0);
        }
        return count;
    }

    /** How many pocket computers a team holds. */
    public static int held(MinecraftServer server, Teams.Team team) {
        List<ServerPlayer> online = online(server, team);
        int count = heldElsewhere(server, team, online);
        for (ServerPlayer player : online) count += carried(player);
        return count;
    }

    /** A player whose team would be over its limit with what lies there does not pick it up. */
    public static void pickingUp(ItemEntityPickupEvent.Pre event) {
        ItemStack stack = event.getItemEntity().getItem();
        if (!is(stack) || !(event.getPlayer() instanceof ServerPlayer player)) return;
        int limit = limit(player.server);
        Teams.Team team = Teams.byId(Teams.of(player));
        if (limit <= 0 || team == null || held(player.server, team) + stack.getCount() <= limit) return;
        event.setCanPickup(TriState.FALSE);
        player.displayClientMessage(Component.translatable("hivecraft.limit.pockets.full", limit), true);
    }

    /** Takes out of these players' inventories, and off their cursors, what their team holds over the limit,
     *  the last player's first, and gives back what was taken, each stack with the player it was taken from. */
    public static Map<ItemStack, Player> takeExcess(List<? extends Player> players, int elsewhere, int most) {
        Map<ItemStack, Player> taken = new HashMap<>();
        int over = elsewhere - most;
        for (Player player : players) over += carried(player);
        for (int each = players.size() - 1; each >= 0 && over > 0; each--) {
            ItemStack onCursor = players.get(each).containerMenu.getCarried();
            if (is(onCursor)) {
                ItemStack out = onCursor.split(Math.min(over, onCursor.getCount()));
                over -= out.getCount();
                taken.put(out, players.get(each));
            }
            Inventory inventory = players.get(each).getInventory();
            for (int slot = inventory.getContainerSize() - 1; slot >= 0 && over > 0; slot--) {
                ItemStack stack = inventory.getItem(slot);
                if (!is(stack)) continue;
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
        if (server.getTickCount() % LOOK_EVERY != 0 || Teams.all().isEmpty()) return;
        int limit = limit(server);
        if (limit <= 0) return;
        for (Teams.Team team : Teams.all()) {
            List<ServerPlayer> online = online(server, team);
            if (online.isEmpty()) continue;
            takeExcess(online, heldElsewhere(server, team, online), limit).forEach((stack, player) -> {
                player.drop(stack, false);
                player.displayClientMessage(Component.translatable("hivecraft.limit.pockets.dropped", limit), true);
            });
        }
    }

    /** A player who leaves holds what they had on them, until they are back. */
    public static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !Teams.all().isEmpty()) Remembered.get(player.server).set(player.getUUID(), carried(player));
    }

    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !Teams.all().isEmpty()) Remembered.get(player.server).set(player.getUUID(), 0);
    }

    /** What each offline player had on them when they left. */
    public static final class Remembered extends SavedData {
        private static final String NAME = "hivecraft_pockets";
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
