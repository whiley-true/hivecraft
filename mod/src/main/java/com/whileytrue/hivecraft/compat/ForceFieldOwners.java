package com.whileytrue.hivecraft.compat;

import com.whileytrue.hivecraft.HiveConfig;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * How many projectors a team may have. Each projector a player places is written down against the
 * player's team, and a team at its limit ({@code projectors_per_team}) cannot place another until
 * one of its own is gone. Only a player can place a projector while there is a limit: a turtle or
 * a machine placing one would belong to no team.
 *
 * <p>A team is the player's FTB Teams team (its party, or the player's own team of one), reached by
 * name; without FTB Teams every player is a team. HiveCraft's own teams are not built yet: when
 * they are, {@link #teamOf} is the one place to change.
 *
 * <p>Kept in the world's data folder as hivecraft_force_fields.dat. A projector that is gone is
 * struck off the next time its team places one, if its chunk is loaded then; one in an unloaded
 * chunk still counts.
 */
public final class ForceFieldOwners extends SavedData {
    private static final String NAME = "hivecraft_force_fields";
    private static final ResourceLocation PROJECTOR = ResourceLocation.fromNamespaceAndPath(ForceFields.MFFS, "projector");

    private final Map<UUID, Set<GlobalPos>> placed = new HashMap<>();

    static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!isProjector(event.getPlacedBlock()) || !(event.getLevel() instanceof ServerLevel level)) return;
        int limit = HiveConfig.PROJECTORS_PER_TEAM.get();
        if (limit <= 0) return;
        if (!(event.getEntity() instanceof Player player) || player instanceof FakePlayer) {
            event.setCanceled(true);
            return;
        }
        if (player.isCreative()) return; // a host building in creative is not counted
        ForceFieldOwners owners = get(level.getServer());
        Set<GlobalPos> mine = owners.placed.computeIfAbsent(teamOf(player), team -> new HashSet<>());
        if (mine.removeIf(pos -> gone(level.getServer(), pos))) owners.setDirty();
        if (mine.size() >= limit) {
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("hivecraft.force_field.limit", limit), true);
            return;
        }
        mine.add(GlobalPos.of(level.dimension(), event.getPos().immutable()));
        owners.setDirty();
    }

    /** The team a player belongs to: the FTB Teams team, or the player alone. */
    public static UUID teamOf(Player player) {
        try {
            Object api = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null);
            Class<?> apiType = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API");
            if ((Boolean) apiType.getMethod("isManagerLoaded").invoke(api)) {
                Object manager = apiType.getMethod("getManager").invoke(api);
                Method find = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamForPlayerID", UUID.class);
                Optional<?> team = (Optional<?>) find.invoke(manager, player.getUUID());
                if (team.isPresent()) {
                    return (UUID) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getTeamId").invoke(team.get());
                }
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            // no FTB Teams, or a changed one: every player is a team
        }
        return player.getUUID();
    }

    private static boolean isProjector(BlockState state) {
        return PROJECTOR.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Whether the projector written down at this place is known to be gone. */
    private static boolean gone(MinecraftServer server, GlobalPos pos) {
        ServerLevel level = server.getLevel(pos.dimension());
        if (level == null) return true;
        return level.isLoaded(pos.pos()) && !isProjector(level.getBlockState(pos.pos()));
    }

    private static ForceFieldOwners get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(ForceFieldOwners::new, ForceFieldOwners::load), NAME);
    }

    private static ForceFieldOwners load(CompoundTag tag, HolderLookup.Provider registries) {
        ForceFieldOwners owners = new ForceFieldOwners();
        for (Tag entry : tag.getList("teams", Tag.TAG_COMPOUND)) {
            CompoundTag team = (CompoundTag) entry;
            Set<GlobalPos> places = new HashSet<>();
            for (Tag item : team.getList("projectors", Tag.TAG_COMPOUND)) {
                CompoundTag place = (CompoundTag) item;
                ResourceLocation dimension = ResourceLocation.tryParse(place.getString("dimension"));
                if (dimension == null) continue;
                ResourceKey<net.minecraft.world.level.Level> key = ResourceKey.create(Registries.DIMENSION, dimension);
                places.add(GlobalPos.of(key, new BlockPos(place.getInt("x"), place.getInt("y"), place.getInt("z"))));
            }
            if (!places.isEmpty()) owners.placed.put(team.getUUID("team"), places);
        }
        return owners;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag teams = new ListTag();
        this.placed.forEach((id, places) -> {
            if (places.isEmpty()) return;
            CompoundTag team = new CompoundTag();
            team.putUUID("team", id);
            ListTag list = new ListTag();
            for (GlobalPos pos : places) {
                CompoundTag place = new CompoundTag();
                place.putString("dimension", pos.dimension().location().toString());
                place.putInt("x", pos.pos().getX());
                place.putInt("y", pos.pos().getY());
                place.putInt("z", pos.pos().getZ());
                list.add(place);
            }
            team.put("projectors", list);
            teams.add(team);
        });
        tag.put("teams", teams);
        return tag;
    }
}
