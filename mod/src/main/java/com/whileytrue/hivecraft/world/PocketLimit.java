package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.item.ItemExpireEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Pocket computers: in the game or not ({@code hivecraft.pocket_computers} in the setup; a setup that does
 * not say has them), and where they are, one to a player. A world with no setup has no rule at all.
 *
 * A pocket computer is its player's own: the one who crafts it, or the first with none of their own to
 * carry one that is nobody's yet (one a machine crafted, or from before this rule). Whose it is is written
 * on the item (its custom data, {@link #OWNER}), and the players who have one are kept in the world's data
 * folder as hivecraft_pocket_owners.dat. While a player has one:
 *
 *   they can craft no other: it stays in the crafting grid's result slot (mixin/CraftedLoaderMixin).
 *       Fitting an upgrade to theirs, or making theirs advanced, is not another: the grid then holds a
 *       pocket computer already, and what comes out is the same player's
 *   they can carry no other: one that is nobody's or another player's is not picked up, and however else
 *       it reaches them (out of a chest, handed over) it is dropped at their feet within a second. A player
 *       with none of their own cannot carry another player's either
 *
 * A player may craft another once theirs is destroyed: burnt, blown up, fallen out of the world, left on
 * the ground until it is gone, or used up in a recipe (the API Module, smart glasses). One in a chest is
 * still theirs.
 *
 * A pocket computer is made, and used up, by a player's hand alone: a crafter block, a turtle, an
 * autocrafter or a mechanical crafter finds no recipe that makes one or takes one ({@link #byHandOnly},
 * mixin/PocketByHandMixin; as the HiveMind's components are, hive/HandCraft), nor does another mod's
 * crafting grid, though a player works it: it is a crafting table's, or the player's own four slots. So
 * none is made that is nobody's, and none goes without the game seeing whose it was. What the game still
 * cannot see go (a command clearing it) leaves the player with one on the books: the host frees them with
 * /hivecraft pocket release [player].
 *
 * Where pocket computers are not in the game, none can be crafted or picked up, and one a player carries
 * is dropped. A player in creative mode is held to nothing.
 */
public final class PocketLimit {
    /** The key in a pocket computer's custom data that holds the id of the player it is. */
    public static final String OWNER = "hivecraft_pocket_owner";
    private static final int LOOK_EVERY = 20;
    private static final int STAMP_WITHIN = 60; // ticks a crafted pocket computer has to turn up on its crafter
    private static final Set<ResourceLocation> IDS = Set.of(ResourceLocation.parse("computercraft:pocket_computer_normal"),
            ResourceLocation.parse("computercraft:pocket_computer_advanced"));

    /** What a world does with pocket computers. */
    public enum Rule { NONE, OFF, ONE_EACH }

    private record Awaited(UUID owner, int until) {
    }

    /** Whose the pocket computer a player has just crafted is, until it is seen on them and written on it. */
    private static final Map<UUID, Awaited> awaited = new HashMap<>();
    private static String readSetup = "";
    private static Rule read = Rule.NONE;

    private PocketLimit() {
    }

    public static Rule rule(MinecraftServer server) {
        String setup = HiveWorldData.get(server).setup();
        if (setup.equals(readSetup)) return read;
        Rule rule = Rule.NONE;
        if (!setup.isBlank()) {
            rule = Rule.ONE_EACH;
            try {
                JsonObject section = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("hivecraft");
                JsonElement on = section == null ? null : section.get("pocket_computers");
                if (on != null && on.isJsonPrimitive() && on.getAsJsonPrimitive().isBoolean() && !on.getAsBoolean()) rule = Rule.OFF;
            } catch (RuntimeException e) {
                rule = Rule.ONE_EACH;
            }
        }
        readSetup = setup;
        read = rule;
        return rule;
    }

    public static boolean is(ItemStack stack) {
        return !stack.isEmpty() && IDS.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** The player a pocket computer is, or null where it is nobody's yet. */
    public static UUID ownerOf(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(OWNER)) return null;
        CompoundTag tag = data.copyTag();
        return tag.hasUUID(OWNER) ? tag.getUUID(OWNER) : null;
    }

    public static void stamp(ItemStack stack, UUID owner) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putUUID(OWNER, owner));
    }

    /** Whether a recipe found for these ingredients is one only a player's hand may make, and no player's hand is
     *  making it (hive/HandCraft): one that makes a pocket computer, or takes one. Asked of every recipe the
     *  game finds (mixin/PocketByHandMixin). A player's own game is told nothing here: the server says. */
    public static boolean byHandOnly(net.minecraft.world.item.crafting.RecipeInput input, net.minecraft.world.item.crafting.RecipeHolder<?> recipe,
            net.minecraft.world.level.Level level) {
        MinecraftServer server = level.getServer();
        if (level.isClientSide || server == null || com.whileytrue.hivecraft.hive.HandCraft.byHand() || rule(server) == Rule.NONE) return false;
        if (is(recipe.value().getResultItem(level.registryAccess()))) return true;
        for (int slot = 0; slot < input.size(); slot++) {
            if (is(input.getItem(slot))) return true;
        }
        return false;
    }

    private static boolean held(Player player) {
        return !player.isCreative() && !player.isSpectator();
    }

    private static boolean inGrid(Player player) {
        for (Slot slot : player.containerMenu.slots) {
            if (slot.container instanceof CraftingContainer && is(slot.getItem())) return true;
        }
        return false;
    }

    /** Whether a player may take this from a crafting grid: not a pocket computer, for one who has theirs or where there are none. */
    public static boolean mayCraft(Player player, ItemStack result) {
        MinecraftServer server = player.getServer();
        if (server == null || !is(result) || !held(player)) return true;
        Rule rule = rule(server);
        if (rule == Rule.NONE) return true;
        if (rule == Rule.OFF) {
            player.displayClientMessage(Component.translatable("hivecraft.pocket.off"), true);
            return false;
        }
        if (inGrid(player) || !Owners.get(server).has(player.getUUID())) return true;
        player.displayClientMessage(Component.translatable("hivecraft.pocket.one"), true);
        return false;
    }

    /** A pocket computer crafted is its crafter's; one that went into something else is gone, and its player may craft another. */
    public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof net.neoforged.neoforge.common.util.FakePlayer || rule(player.server) != Rule.ONE_EACH) return;
        Container grid = event.getInventory();
        ItemStack used = ItemStack.EMPTY;
        for (int slot = 0; slot < grid.getContainerSize(); slot++) {
            if (is(grid.getItem(slot))) used = grid.getItem(slot);
        }
        if (!is(event.getCrafting())) {
            if (!used.isEmpty()) destroyed(player.server, used);
            return;
        }
        if (!held(player)) return;
        UUID owner = used.isEmpty() ? player.getUUID() : ownerOf(used);
        if (owner == null) return; // made from one that was nobody's: it is claimed when it is seen
        if (used.isEmpty()) Owners.get(player.server).set(owner, true);
        if (ownerOf(event.getCrafting()) == null) {
            stamp(event.getCrafting(), owner); // the stack in hand; a shift-click hands a spent copy, so it is looked for too
            awaited.put(player.getUUID(), new Awaited(owner, player.server.getTickCount() + STAMP_WITHIN));
        }
    }

    /** A pocket computer that is not this player's to carry is left where it lies. */
    public static void pickingUp(ItemEntityPickupEvent.Pre event) {
        ItemStack stack = event.getItemEntity().getItem();
        if (!is(stack) || !(event.getPlayer() instanceof ServerPlayer player) || !held(player)) return;
        String why = refuses(player, stack);
        if (why == null) return;
        event.setCanPickup(TriState.FALSE);
        player.displayClientMessage(Component.translatable(why), true);
    }

    /** Why a player may not carry this pocket computer, as a line to show, or null. */
    private static String refuses(ServerPlayer player, ItemStack stack) {
        Rule rule = rule(player.server);
        if (rule == Rule.NONE) return null;
        if (rule == Rule.OFF) return "hivecraft.pocket.off";
        UUID owner = ownerOf(stack);
        if (owner == null) return Owners.get(player.server).has(player.getUUID()) && !awaited.containsKey(player.getUUID()) ? "hivecraft.pocket.one" : null;
        return owner.equals(player.getUUID()) ? null : "hivecraft.pocket.not_yours";
    }

    /** Every second: each player's pocket computers are looked at. One that is nobody's becomes theirs if they
     *  have none; any they may not carry is dropped at their feet. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % LOOK_EVERY != 0) return;
        Rule rule = rule(server);
        if (rule == Rule.NONE) return;
        awaited.values().removeIf(one -> one.until() < server.getTickCount());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (held(player)) look(player, rule);
        }
    }

    /** Looks at what one player carries; how many pocket computers were dropped. */
    public static int look(Player player, Rule rule) {
        Owners owners = Owners.get(player.getServer());
        boolean[] mine = {false};
        int dropped = 0;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!is(stack) || keeps(player, owners, stack, rule, mine)) continue;
            inventory.setItem(slot, ItemStack.EMPTY);
            player.drop(stack, false);
            dropped++;
        }
        ItemStack onCursor = player.containerMenu.getCarried();
        if (is(onCursor) && !keeps(player, owners, onCursor, rule, mine)) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
            player.drop(onCursor, false);
            dropped++;
        }
        return dropped;
    }

    /** Whether a player goes on carrying this pocket computer, which is made theirs first where it can be. */
    private static boolean keeps(Player player, Owners owners, ItemStack stack, Rule rule, boolean[] mine) {
        if (rule == Rule.OFF) {
            player.displayClientMessage(Component.translatable("hivecraft.pocket.off"), true);
            return false;
        }
        UUID me = player.getUUID();
        UUID owner = ownerOf(stack);
        if (owner == null) {
            Awaited crafted = awaited.remove(me);
            if (crafted != null) {
                owner = crafted.owner();
            } else if (!owners.has(me)) {
                owner = me;
                player.displayClientMessage(Component.translatable("hivecraft.pocket.yours"), true);
            } else {
                player.displayClientMessage(Component.translatable("hivecraft.pocket.one"), true);
                return false;
            }
            stamp(stack, owner);
        }
        if (!owner.equals(me)) {
            player.displayClientMessage(Component.translatable("hivecraft.pocket.not_yours"), true);
            return false;
        }
        if (mine[0]) { // a second of their own: a copy
            player.displayClientMessage(Component.translatable("hivecraft.pocket.one"), true);
            return false;
        }
        mine[0] = true;
        owners.set(me, true); // one they carry is one they have, whatever the books said
        return true;
    }

    /** A pocket computer is gone for good: its player may craft another. */
    public static void destroyed(MinecraftServer server, ItemStack stack) {
        UUID owner = is(stack) ? ownerOf(stack) : null;
        if (owner == null || !Owners.get(server).has(owner)) return;
        Owners.get(server).set(owner, false);
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        if (player != null) player.displayClientMessage(Component.translatable("hivecraft.pocket.gone"), false);
    }

    /** Left on the ground until it is gone. */
    public static void expired(ItemExpireEvent event) {
        MinecraftServer server = event.getEntity().getServer();
        if (server != null) destroyed(server, event.getEntity().getItem());
    }

    /** Killed outright, or fallen out of the world. Burning and blowing up are seen by mixin/PocketDestroyedMixin. */
    public static void leaving(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof ItemEntity item) || item.getServer() == null) return;
        Entity.RemovalReason reason = item.getRemovalReason();
        boolean fell = reason == Entity.RemovalReason.DISCARDED && item.getY() < item.level().getMinBuildHeight() - 32;
        if (reason == Entity.RemovalReason.KILLED || fell) destroyed(item.getServer(), item.getItem());
    }

    /** How many of these players have a pocket computer. */
    public static int owned(MinecraftServer server, Iterable<UUID> players) {
        Owners owners = Owners.get(server);
        int count = 0;
        for (UUID player : players) {
            if (owners.has(player)) count++;
        }
        return count;
    }

    /** /hivecraft pocket release [player], for the host: a player whose pocket computer went unseen may craft another. */
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft").then(Commands.literal("pocket").requires(WorldStart::host)
                .then(Commands.literal("release").then(Commands.argument("player", StringArgumentType.word()).executes(context -> {
                    MinecraftServer server = context.getSource().getServer();
                    String name = StringArgumentType.getString(context, "player");
                    UUID id = null;
                    ServerPlayer online = server.getPlayerList().getPlayerByName(name);
                    if (online != null) id = online.getUUID();
                    TeamRoster.Member member = TeamRoster.get(server).named(name);
                    if (id == null && member != null) id = member.id();
                    if (id == null || !Owners.get(server).has(id)) {
                        context.getSource().sendFailure(Component.translatable("hivecraft.pocket.release.none", name));
                        return 0;
                    }
                    Owners.get(server).set(id, false);
                    context.getSource().sendSuccess(() -> Component.translatable("hivecraft.pocket.release.done", name), true);
                    return 1;
                })))));
    }

    /** The players who have a pocket computer. */
    public static final class Owners extends SavedData {
        private static final String NAME = "hivecraft_pocket_owners";
        private final Set<UUID> players = new HashSet<>();

        public static Owners get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Owners::new, Owners::load), NAME);
        }

        public boolean has(UUID player) {
            return this.players.contains(player);
        }

        public void set(UUID player, boolean has) {
            if (has ? this.players.add(player) : this.players.remove(player)) this.setDirty();
        }

        public static Owners load(CompoundTag tag, HolderLookup.Provider registries) {
            Owners owners = new Owners();
            for (Tag entry : tag.getList("players", Tag.TAG_INT_ARRAY)) owners.players.add(NbtUtils.loadUUID(entry));
            return owners;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag players = new ListTag();
            this.players.forEach(id -> players.add(NbtUtils.createUUID(id)));
            tag.put("players", players);
            return tag;
        }
    }
}
