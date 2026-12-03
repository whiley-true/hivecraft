package com.whileytrue.hivecraft.chest;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What every team keeps in its team chests, and where its chests stand. A team has one store,
 * whichever of its chests is opened; the chests themselves hold nothing, so breaking one spills
 * nothing. Kept in the world's data folder as hivecraft_team_chests.dat.
 *
 * <p>A store always has {@link #SLOTS} slots; how many of them a chest shows is the {@code rows}
 * setting, so a smaller setting hides the last rows and loses nothing.
 */
public final class TeamChestStorage extends SavedData {
    private static final String NAME = "hivecraft_team_chests";
    public static final int SLOTS = 54;

    /** One team's items, and the places its chests were put. */
    public final class Stash {
        public final SimpleContainer items = new SimpleContainer(SLOTS);
        public final Set<GlobalPos> placed = new HashSet<>();

        private Stash() {
            this.items.addListener(changed -> setDirty());
        }
    }

    private final Map<UUID, Stash> teams = new HashMap<>();

    public static TeamChestStorage get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(TeamChestStorage::new, TeamChestStorage::load), NAME);
    }

    public Stash stash(UUID team) {
        return this.teams.computeIfAbsent(team, id -> new Stash());
    }

    public static TeamChestStorage load(CompoundTag tag, HolderLookup.Provider registries) {
        TeamChestStorage storage = new TeamChestStorage();
        for (Tag entry : tag.getList("teams", Tag.TAG_COMPOUND)) {
            CompoundTag team = (CompoundTag) entry;
            if (!team.hasUUID("team")) continue;
            Stash stash = storage.stash(team.getUUID("team"));
            ContainerHelper.loadAllItems(team, stash.items.getItems(), registries);
            for (Tag item : team.getList("chests", Tag.TAG_COMPOUND)) {
                CompoundTag place = (CompoundTag) item;
                ResourceLocation dimension = ResourceLocation.tryParse(place.getString("dimension"));
                if (dimension == null) continue;
                ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimension);
                stash.placed.add(GlobalPos.of(key, new BlockPos(place.getInt("x"), place.getInt("y"), place.getInt("z"))));
            }
        }
        return storage;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag teams = new ListTag();
        this.teams.forEach((id, stash) -> {
            if (stash.items.isEmpty() && stash.placed.isEmpty()) return;
            CompoundTag team = new CompoundTag();
            team.putUUID("team", id);
            ContainerHelper.saveAllItems(team, stash.items.getItems(), registries);
            ListTag list = new ListTag();
            for (GlobalPos pos : stash.placed) {
                CompoundTag place = new CompoundTag();
                place.putString("dimension", pos.dimension().location().toString());
                place.putInt("x", pos.pos().getX());
                place.putInt("y", pos.pos().getY());
                place.putInt("z", pos.pos().getZ());
                list.add(place);
            }
            team.put("chests", list);
            teams.add(team);
        });
        tag.put("teams", teams);
        return tag;
    }
}
