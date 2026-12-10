package com.whileytrue.hivecraft.world;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.hive.HiveGate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * What a team may have placed only so many of. Each such thing a player places is written down against
 * the player's team ({@link Teams#of}) by where it stands, and a team at its limit cannot place another
 * until one of its own is gone:
 *
 *   team chests              chests_per_team in the mod's settings file (0 = no limit)
 *   force field projectors   projectors_per_team in the mod's settings file (0 = no limit)
 *   Energized Enchanting Tables   enchanting_tables_per_team in the mod's settings file: one, unless changed
 *   Energized Brewing Stands      brewing_stands_per_team in the mod's settings file: one, unless changed
 *   computers                computers_per_team in the world's setup: ComputerCraft's computers
 *   turtles                  turtles_per_team in the setup
 *   geo scanners             geo_scanners_per_team in the setup (0 = no limit): Advanced Peripherals' block
 *   environment detectors    environment_detectors_per_team in the setup (0 = no limit): its block
 *
 * The setup's four can be changed by the host while the world runs (LiveSettings), and a world with no
 * setup has none of them. A limit made smaller takes nothing away: the team places no more until it is
 * under it.
 *
 * While a kind has a limit only a player can place one: a turtle or a machine placing it would place it
 * for no team. But for a computer or a turtle a machine places on a team's hive land, which is that
 * team's and counted against it (hive/HiveGate). A player in creative is not held to a limit, and what they place is not counted.
 *
 * A thing that is gone is struck off the next time its team places one of its kind, if its chunk is
 * loaded then; one in an unloaded chunk still counts. A turtle moves, so its place is moved with it
 * (mixin/TurtleMoveMixin tells {@link #moved}), and it stays its own team's when another team mines it and
 * puts it down (turtle/TurtleOwners, which also holds a team to its number of chunk-loading turtles). Not counted: a geo scanner or environment detector fitted
 * to a turtle or a pocket computer, which is no block.
 *
 * Kept in the world's data folder as hivecraft_team_limits.dat.
 */
public final class TeamLimits extends SavedData {
    private static final String NAME = "hivecraft_team_limits";

    /** A kind of thing a team may have only so many of. */
    public enum Kind {
        CHEST(server -> HiveConfig.CHESTS_PER_TEAM.get(), "hivecraft.team_chest.limit", "hivecraft:team_chest"),
        PROJECTOR(server -> HiveConfig.PROJECTORS_PER_TEAM.get(), "hivecraft.force_field.limit", "mffs:projector"),
        ENCHANTING_TABLE(server -> HiveConfig.ENCHANTING_TABLES_PER_TEAM.get(), "hivecraft.limit.enchanting_tables", "hivecraft:energized_enchanting_table"),
        BREWING_STAND(server -> HiveConfig.BREWING_STANDS_PER_TEAM.get(), "hivecraft.limit.brewing_stands", "hivecraft:energized_brewing_stand"),
        COMPUTER(server -> setting(server, SystemSettings.TEAM_COMPUTERS), "hivecraft.limit.computers",
                "computercraft:computer_normal", "computercraft:computer_advanced"),
        TURTLE(server -> setting(server, SystemSettings.TEAM_TURTLES), "hivecraft.limit.turtles",
                "computercraft:turtle_normal", "computercraft:turtle_advanced"),
        GEO_SCANNER(server -> setting(server, SystemSettings.TEAM_GEO), "hivecraft.limit.geo_scanners", "advancedperipherals:geo_scanner"),
        ENVIRONMENT_DETECTOR(server -> setting(server, SystemSettings.TEAM_ENVIRONMENT), "hivecraft.limit.environment_detectors",
                "advancedperipherals:environment_detector");

        private final ToIntFunction<MinecraftServer> limit;
        private final String refusal;
        private final Set<ResourceLocation> blocks = new HashSet<>();

        Kind(ToIntFunction<MinecraftServer> limit, String refusal, String... blocks) {
            this.limit = limit;
            this.refusal = refusal;
            for (String block : blocks) this.blocks.add(ResourceLocation.parse(block));
        }

        /** How many a team may have; 0 = any number. */
        public int limit(MinecraftServer server) {
            return this.limit.applyAsInt(server);
        }

        boolean is(BlockState state) {
            return this.blocks.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
        }

        /** The kind a block is, or null: most blocks are of none. */
        public static Kind of(BlockState state) {
            ResourceLocation block = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            for (Kind kind : values()) {
                if (kind.blocks.contains(block)) return kind;
            }
            return null;
        }
    }

    /** Whose a turtle that is placed is, where that is not simply the team of whoever placed it. */
    @FunctionalInterface
    public interface Owner {
        UUID of(ServerLevel level, BlockPos pos, Player placer);
    }

    /** Set by turtle/TurtleOwners where CC: Tweaked is installed: a turtle stays its team's whoever puts it down. */
    public static Owner turtleOwner = (level, pos, placer) -> Teams.of(placer);

    private final Map<UUID, Map<Kind, Set<GlobalPos>>> placed = new HashMap<>();

    public static TeamLimits get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(TeamLimits::new, TeamLimits::load), NAME);
    }

    /** A limit from the world's setup; a world with no setup has none. */
    private static int setting(MinecraftServer server, Num setting) {
        if (HiveWorldData.get(server).setup().isEmpty()) return 0;
        return Math.max(0, LiveSettings.values(server).getOrDefault(setting.id(), 0));
    }

    /**
     * Every limited thing but the team chest, which asks {@link #place} itself (TeamChest: a chest has
     * to be a team's whether or not there is a limit).
     */
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Kind kind = Kind.of(event.getPlacedBlock());
        if (kind == null || kind == Kind.CHEST || kind.limit(level.getServer()) <= 0) return;
        if (!(event.getEntity() instanceof Player player) || player instanceof FakePlayer) {
            // a machine places for no team, but for a computer or a turtle on a team's hive land, which is that
            // team's: hive/HiveGate has let it through and counted it already
            if (!HiveGate.gated(event.getPlacedBlock()) || get(level.getServer()).teamAt(GlobalPos.of(level.dimension(), event.getPos()), kind) == null) event.setCanceled(true);
        } else if (!place(level, event.getPos(), player, kind)) {
            event.setCanceled(true);
        }
    }

    /**
     * Writes down that this player's team has one of this kind here. False, with a line to the player,
     * when the team has as many as it may. A player in creative is always let, and what they place is
     * counted only where there is no limit to hold them to.
     */
    public static boolean place(ServerLevel level, BlockPos pos, Player player, Kind kind) {
        if (kind.limit(level.getServer()) > 0 && player.isCreative()) return true;
        return placeFor(level, pos, kind == Kind.TURTLE ? turtleOwner.of(level, pos, player) : Teams.of(player), kind, player);
    }

    /**
     * Writes down that this team has one of this kind here, whoever or whatever put it there. False, with
     * a line to the player if there is one, when the team has as many as it may.
     */
    public static boolean placeFor(ServerLevel level, BlockPos pos, UUID team, Kind kind, @javax.annotation.Nullable Player player) {
        MinecraftServer server = level.getServer();
        TeamLimits limits = get(server);
        GlobalPos here = GlobalPos.of(level.dimension(), pos.immutable());
        int limit = kind.limit(server);
        Set<GlobalPos> theirs = limits.of(team, kind);
        if (limit > 0) {
            if (theirs.removeIf(place -> !place.equals(here) && gone(server, place, kind))) limits.setDirty();
            if (theirs.size() >= limit && !theirs.contains(here)) {
                if (player != null) player.displayClientMessage(Component.translatable(kind.refusal, limit), true);
                return false;
            }
        }
        limits.clear(here, kind); // whatever stood here before, whoever's, is not here now
        theirs.add(here);
        limits.setDirty();
        return true;
    }

    /** A thing that is gone is no longer counted against its team. */
    public static void removed(MinecraftServer server, UUID team, Kind kind, GlobalPos where) {
        TeamLimits limits = get(server);
        if (limits.of(team, kind).remove(where)) limits.setDirty();
    }

    /** A counted thing that moved, as a turtle does, is counted where it is now. */
    public static void moved(MinecraftServer server, GlobalPos from, GlobalPos to) {
        TeamLimits limits = get(server);
        for (Map<Kind, Set<GlobalPos>> kinds : limits.placed.values()) {
            Set<GlobalPos> turtles = kinds.get(Kind.TURTLE);
            if (turtles != null && turtles.remove(from)) {
                turtles.add(to);
                limits.setDirty();
                return;
            }
        }
    }

    /** How many of a kind a team has written down against it, gone or not. */
    public int count(UUID team, Kind kind) {
        Map<Kind, Set<GlobalPos>> kinds = this.placed.get(team);
        return kinds == null || !kinds.containsKey(kind) ? 0 : kinds.get(kind).size();
    }

    /** Every team's things of a kind, by the team. */
    public Map<UUID, Set<GlobalPos>> all(Kind kind) {
        Map<UUID, Set<GlobalPos>> all = new HashMap<>();
        this.placed.forEach((team, kinds) -> {
            Set<GlobalPos> places = kinds.get(kind);
            if (places != null && !places.isEmpty()) all.put(team, Set.copyOf(places));
        });
        return all;
    }

    /** The team a thing of this kind at this place is written down against, or null. */
    public UUID teamAt(GlobalPos where, Kind kind) {
        for (Map.Entry<UUID, Map<Kind, Set<GlobalPos>>> team : this.placed.entrySet()) {
            Set<GlobalPos> places = team.getValue().get(kind);
            if (places != null && places.contains(where)) return team.getKey();
        }
        return null;
    }

    /** Strikes off everything written down against a team. */
    public void forget(UUID team) {
        if (this.placed.remove(team) != null) this.setDirty();
    }

    /** Where a team's things of a kind stand. */
    public Set<GlobalPos> places(UUID team, Kind kind) {
        return Set.copyOf(this.of(team, kind));
    }

    private Set<GlobalPos> of(UUID team, Kind kind) {
        return this.placed.computeIfAbsent(team, id -> new EnumMap<>(Kind.class)).computeIfAbsent(kind, each -> new HashSet<>());
    }

    private void clear(GlobalPos where, Kind kind) {
        for (Map<Kind, Set<GlobalPos>> kinds : this.placed.values()) {
            Set<GlobalPos> places = kinds.get(kind);
            if (places != null) places.remove(where);
        }
    }

    /** Whether the thing written down at this place is known to be gone. */
    private static boolean gone(MinecraftServer server, GlobalPos pos, Kind kind) {
        ServerLevel level = server.getLevel(pos.dimension());
        if (level == null) return true;
        return level.isLoaded(pos.pos()) && !kind.is(level.getBlockState(pos.pos()));
    }

    public static TeamLimits load(CompoundTag tag, HolderLookup.Provider registries) {
        TeamLimits limits = new TeamLimits();
        for (Tag entry : tag.getList("teams", Tag.TAG_COMPOUND)) {
            CompoundTag team = (CompoundTag) entry;
            if (!team.hasUUID("team")) continue;
            for (Kind kind : Kind.values()) {
                for (Tag item : team.getList(kind.name().toLowerCase(java.util.Locale.ROOT), Tag.TAG_COMPOUND)) {
                    CompoundTag place = (CompoundTag) item;
                    ResourceLocation dimension = ResourceLocation.tryParse(place.getString("dimension"));
                    if (dimension == null) continue;
                    ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimension);
                    limits.of(team.getUUID("team"), kind).add(GlobalPos.of(key, new BlockPos(place.getInt("x"), place.getInt("y"), place.getInt("z"))));
                }
            }
        }
        return limits;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag teams = new ListTag();
        this.placed.forEach((id, kinds) -> {
            CompoundTag team = new CompoundTag();
            team.putUUID("team", id);
            boolean any = false;
            for (Map.Entry<Kind, Set<GlobalPos>> entry : kinds.entrySet()) {
                if (entry.getValue().isEmpty()) continue;
                ListTag list = new ListTag();
                for (GlobalPos pos : List.copyOf(entry.getValue())) {
                    CompoundTag place = new CompoundTag();
                    place.putString("dimension", pos.dimension().location().toString());
                    place.putInt("x", pos.pos().getX());
                    place.putInt("y", pos.pos().getY());
                    place.putInt("z", pos.pos().getZ());
                    list.add(place);
                }
                team.put(entry.getKey().name().toLowerCase(java.util.Locale.ROOT), list);
                any = true;
            }
            if (any) teams.add(team);
        });
        tag.put("teams", teams);
        return tag;
    }
}
