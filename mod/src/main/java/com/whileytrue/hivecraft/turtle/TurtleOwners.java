package com.whileytrue.hivecraft.turtle;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.hive.HiveLands;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.Teams;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.turtle.TurtleSide;
import dan200.computercraft.shared.ModRegistry;
import dan200.computercraft.shared.turtle.blocks.TurtleBlockEntity;
import dan200.computercraft.shared.turtle.items.TurtleItem;
import dan200.computercraft.shared.util.NonNegativeId;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Whose each turtle is, and how many of a team's turtles may load chunks. Only with CC: Tweaked installed,
 * and only in a world with teams.
 *
 * A turtle is known by its computer's id, which it keeps when it is mined and placed again. It is its
 * team's from the first time it is placed, by a player of that team, and stays that team's whoever mines
 * it and puts it down afterwards: it goes on counting against its own team's turtles (TeamLimits). To
 * capture one, a team puts the mined turtle into its hive, a HiveMind with an RC Module fitted: the turtle
 * is that team's from then on, where the setup lets turtles be captured ("capturable_turtles").
 *
 * A chunk-loading turtle is one fitted with Advanced Peripherals' chunk controller. A team may have
 * {@code chunk_loading_turtles_per_team} of them (the setup's team limits; none where
 * "chunk_loading_turtles" is off; a world with no setup is not held to a number). They are counted where
 * they stand, for the team each was first placed by: a captured chunk-loading turtle goes on counting for
 * the team it was taken from, so capturing one frees no room for another and takes none of the captor's.
 * A team at its number can make no more: one cannot be placed, taken from a crafting grid
 * (mixin/CraftedLoaderMixin), or made by a turtle fitting the controller to itself
 * (mixin/TurtleEquipCommandMixin).
 *
 * Kept in the world's data folder as hivecraft_turtle_owners.dat.
 */
public final class TurtleOwners extends SavedData {
    private static final String NAME = "hivecraft_turtle_owners";
    public static final ResourceLocation CHUNK_CONTROLLER = ResourceLocation.parse("advancedperipherals:chunk_controller");
    private static final int LOOK_EVERY = 100;
    /** No number is set: a world with no setup. */
    public static final int NO_LIMIT = -1;

    private final Map<Integer, UUID> owners = new HashMap<>(); // a turtle's computer id, and the team it is
    private final Map<Integer, UUID> first = new HashMap<>(); // and the team it was first placed by

    public static TurtleOwners get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(TurtleOwners::new, TurtleOwners::load), NAME);
    }

    /** Has TeamLimits count a placed turtle against the team it is, not the team of whoever put it down. */
    public static void register() {
        TeamLimits.turtleOwner = (level, pos, player) -> {
            int id = level.getBlockEntity(pos) instanceof TurtleBlockEntity turtle ? turtle.getComputerID() : -1;
            UUID placer = Teams.of(player);
            return id < 0 ? placer : get(level.getServer()).owner(id, placer);
        };
    }

    /** The team a turtle is, written down as this one where it was nobody's. */
    public UUID owner(int id, UUID otherwise) {
        UUID owner = this.owners.get(id);
        if (owner != null) return owner;
        this.owners.put(id, otherwise);
        this.first.putIfAbsent(id, otherwise);
        this.setDirty();
        return otherwise;
    }

    /** The team a turtle is, or null: it has never been placed by a team. */
    public UUID ownerOf(int id) {
        return this.owners.get(id);
    }

    /** The team a turtle was first placed by, or null. */
    public UUID firstOwnerOf(int id) {
        return this.first.get(id);
    }

    /** A team takes a turtle for its own. False where it was that team's already. */
    public boolean capture(int id, UUID team) {
        if (id < 0 || team.equals(this.owners.get(id))) return false;
        this.first.putIfAbsent(id, this.owners.getOrDefault(id, team));
        this.owners.put(id, team);
        this.setDirty();
        return true;
    }

    /** A turtle's computer id as its item carries it; -1 for a turtle that has never been placed, or no turtle. */
    public static int idOf(ItemStack stack) {
        if (!(stack.getItem() instanceof TurtleItem)) return -1;
        NonNegativeId id = stack.get(ModRegistry.DataComponents.COMPUTER_ID.get());
        return id == null ? -1 : id.id();
    }

    private static boolean controller(ITurtleUpgrade upgrade) {
        return upgrade != null && BuiltInRegistries.ITEM.getKey(upgrade.getCraftingItem().getItem()).equals(CHUNK_CONTROLLER);
    }

    public static boolean controller(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(CHUNK_CONTROLLER);
    }

    /** Whether a turtle, as an item, loads chunks. */
    public static boolean loader(ItemStack stack) {
        return stack.getItem() instanceof TurtleItem && (controller(TurtleItem.getUpgrade(stack, TurtleSide.LEFT)) || controller(TurtleItem.getUpgrade(stack, TurtleSide.RIGHT)));
    }

    /** Whether a turtle, where it stands, loads chunks. */
    public static boolean loader(TurtleBlockEntity turtle) {
        return controller(turtle.getUpgrade(TurtleSide.LEFT)) || controller(turtle.getUpgrade(TurtleSide.RIGHT));
    }

    /** How many chunk-loading turtles a team may have: 0 = none, NO_LIMIT = the world has no setup. */
    public static int allowed(MinecraftServer server) {
        return allowedIn(HiveWorldData.get(server).setup());
    }

    public static int allowedIn(String setup) {
        if (setup.isEmpty()) return NO_LIMIT;
        try {
            JsonObject limits = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("system").getAsJsonObject("team_limits");
            JsonElement on = limits.get("chunk_loading_turtles");
            if (on != null && on.isJsonPrimitive() && on.getAsJsonPrimitive().isBoolean() && !on.getAsBoolean()) return 0;
            JsonElement number = limits.get("chunk_loading_turtles_per_team");
            return number != null && number.isJsonPrimitive() && number.getAsJsonPrimitive().isNumber() ? Math.max(0, number.getAsInt()) : NO_LIMIT;
        } catch (RuntimeException e) {
            return NO_LIMIT;
        }
    }

    /** Whether the setup lets a team take another's turtle. A world with no setup lets it. */
    public static boolean capturable(MinecraftServer server) {
        try {
            JsonElement on = JsonParser.parseString(HiveWorldData.get(server).setup()).getAsJsonObject().getAsJsonObject("hivecraft").get("capturable_turtles");
            return on == null || !on.isJsonPrimitive() || on.getAsBoolean();
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** How many chunk-loading turtles stand in the world that count for a team, leaving out the one at `except`. */
    public static int loaders(MinecraftServer server, UUID team, GlobalPos except) {
        TurtleOwners owners = get(server);
        int count = 0;
        for (Map.Entry<UUID, Set<GlobalPos>> held : TeamLimits.get(server).all(TeamLimits.Kind.TURTLE).entrySet()) {
            for (GlobalPos place : held.getValue()) {
                if (place.equals(except)) continue;
                ServerLevel level = server.getLevel(place.dimension());
                if (level == null || !level.isLoaded(place.pos()) || !(level.getBlockEntity(place.pos()) instanceof TurtleBlockEntity turtle) || !loader(turtle)) continue;
                UUID counts = turtle.getComputerID() < 0 ? null : owners.first.get(turtle.getComputerID());
                if ((counts == null ? held.getKey() : counts).equals(team)) count++;
            }
        }
        return count;
    }

    /** Whether a team has as many chunk-loading turtles as it may, so that it can have no more. */
    public static boolean full(MinecraftServer server, UUID team, GlobalPos except) {
        int allowed = allowed(server);
        return allowed != NO_LIMIT && !Teams.all().isEmpty() && loaders(server, team, except) >= allowed;
    }

    /** A chunk-loading turtle is not placed for a team that has as many as it may. */
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || Teams.all().isEmpty()) return;
        if (!(level.getBlockEntity(event.getPos()) instanceof TurtleBlockEntity turtle) || !loader(turtle)) return;
        if (!(event.getEntity() instanceof Player player) || player instanceof FakePlayer || player.isCreative()) return;
        TurtleOwners owners = get(level.getServer());
        UUID counts = turtle.getComputerID() < 0 ? null : owners.first.get(turtle.getComputerID());
        if (counts == null) counts = Teams.of(player);
        if (!full(level.getServer(), counts, GlobalPos.of(level.dimension(), event.getPos()))) return;
        event.setCanceled(true);
        player.displayClientMessage(Component.translatable("hivecraft.limit.chunk_turtles", Math.max(0, allowed(level.getServer()))), true);
    }

    /** Whether a player may take this from a crafting grid: not a chunk-loading turtle, for a team with as many as it may. */
    public static boolean mayCraft(Player player, ItemStack result) {
        MinecraftServer server = player.getServer();
        if (server == null || player.isCreative() || Teams.all().isEmpty() || !loader(result)) return true;
        if (!full(server, Teams.of(player), null)) return true;
        player.displayClientMessage(Component.translatable("hivecraft.limit.chunk_turtles", Math.max(0, allowed(server))), true);
        return false;
    }

    /** Why a turtle may not fit what is in its selected slot to itself, or null: a chunk controller, for a team with as many loaders as it may. */
    public static String refusesEquip(ITurtleAccess turtle) {
        if (!(turtle.getLevel() instanceof ServerLevel level) || Teams.all().isEmpty()) return null;
        if (!controller(turtle.getInventory().getItem(turtle.getSelectedSlot()))) return null;
        GlobalPos here = GlobalPos.of(level.dimension(), turtle.getPosition());
        UUID team = TeamLimits.get(level.getServer()).teamAt(here, TeamLimits.Kind.TURTLE);
        if (level.getBlockEntity(turtle.getPosition()) instanceof TurtleBlockEntity block && block.getComputerID() >= 0) {
            UUID counts = get(level.getServer()).first.get(block.getComputerID());
            if (counts != null) team = counts;
        }
        return team != null && full(level.getServer(), team, here) ? "Your team has as many chunk-loading turtles as it may" : null;
    }

    /** A turtle was put into a hive: with an RC Module fitted, and where the setup lets turtles be captured, it is the hive's team's from now on. */
    public static void offered(ServerLevel level, BlockPos hive, boolean rcFitted, ItemStack stack) {
        int id = idOf(stack);
        if (id < 0 || !rcFitted || Teams.all().isEmpty() || !capturable(level.getServer())) return;
        UUID team = HiveLands.get(level.getServer()).teamOfHive(GlobalPos.of(level.dimension(), hive));
        if (team != null) get(level.getServer()).capture(id, team);
    }

    /** Every few seconds: a turtle that was placed before its computer had an id is written down as its team's. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % LOOK_EVERY != 0 || Teams.all().isEmpty()) return;
        TurtleOwners owners = get(server);
        TeamLimits.get(server).all(TeamLimits.Kind.TURTLE).forEach((team, places) -> {
            for (GlobalPos place : places) {
                ServerLevel level = server.getLevel(place.dimension());
                if (level != null && level.isLoaded(place.pos()) && level.getBlockEntity(place.pos()) instanceof TurtleBlockEntity turtle && turtle.getComputerID() >= 0) {
                    owners.owner(turtle.getComputerID(), team);
                }
            }
        });
    }

    public static TurtleOwners load(CompoundTag tag, HolderLookup.Provider registries) {
        TurtleOwners owners = new TurtleOwners();
        for (Tag entry : tag.getList("turtles", Tag.TAG_COMPOUND)) {
            CompoundTag turtle = (CompoundTag) entry;
            if (turtle.hasUUID("owner")) owners.owners.put(turtle.getInt("id"), turtle.getUUID("owner"));
            if (turtle.hasUUID("first")) owners.first.put(turtle.getInt("id"), turtle.getUUID("first"));
        }
        return owners;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag turtles = new ListTag();
        this.owners.forEach((id, owner) -> {
            CompoundTag turtle = new CompoundTag();
            turtle.putInt("id", id);
            turtle.putUUID("owner", owner);
            UUID first = this.first.get(id);
            if (first != null) turtle.putUUID("first", first);
            turtles.add(turtle);
        });
        tag.put("turtles", turtles);
        return tag;
    }
}
