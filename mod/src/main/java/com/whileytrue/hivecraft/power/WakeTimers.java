package com.whileytrue.hivecraft.power;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Wake timers: a computer or turtle asks to be switched on again in so many seconds
 * ({@code hivecraft.wakeIn}, see {@link WakeApi}) and then shuts itself down. A computer that is
 * off draws nothing from its CC: Battery battery, so a turtle with no work sleeps instead of
 * standing there running flat.
 *
 * <p>One timer per computer id, kept with the world (overworld data, {@code hivecraft_wakes}) and
 * counted in game time, so it only runs while the world does and survives a restart. When it is
 * due the computer at the place it was asked from is switched on, if its chunk is loaded and it is
 * still that computer; an unloaded chunk is looked at again every second until it is. Switching on
 * goes through CC: Tweaked's own {@code turnOn}, so CC: Battery still refuses a computer with a
 * flat battery (and brings it back itself once it has power).
 */
public final class WakeTimers extends SavedData {
    public static final int TICKS_PER_SECOND = 20;
    public static final int MAX_SECONDS = 24 * 60 * 60;
    private static final String NAME = "hivecraft_wakes";

    private record Wake(ResourceKey<Level> dimension, BlockPos pos, long due) {}

    private final Map<Integer, Wake> wakes = new HashMap<>();

    private static WakeTimers of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(WakeTimers::new, WakeTimers::load), NAME);
    }

    private static long now(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    /** Switch computer `id`, standing at `pos`, on in `seconds` from now; a timer it already had is replaced. */
    public static void schedule(ServerLevel level, BlockPos pos, int id, int seconds) {
        WakeTimers timers = of(level.getServer());
        timers.wakes.put(id, new Wake(level.dimension(), pos.immutable(), now(level.getServer()) + (long) seconds * TICKS_PER_SECOND));
        timers.setDirty();
    }

    /** Seconds until computer `id` is switched on (0 = due, waiting for its chunk); empty when it has no timer. */
    public static OptionalLong due(MinecraftServer server, int id) {
        Wake wake = of(server).wakes.get(id);
        if (wake == null) return OptionalLong.empty();
        return OptionalLong.of(Math.max(0, (wake.due - now(server) + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND));
    }

    public static boolean cancel(MinecraftServer server, int id) {
        WakeTimers timers = of(server);
        if (timers.wakes.remove(id) == null) return false;
        timers.setDirty();
        return true;
    }

    /** Once a second: every timer that is due and whose chunk is loaded switches its computer on and is gone. */
    public static void tick(MinecraftServer server) {
        WakeTimers timers = of(server);
        if (timers.wakes.isEmpty()) return;
        long now = now(server);
        for (Map.Entry<Integer, Wake> entry : new ArrayList<>(timers.wakes.entrySet())) {
            Wake wake = entry.getValue();
            if (wake.due > now) continue;
            ServerLevel level = server.getLevel(wake.dimension);
            if (level != null) {
                if (!level.isLoaded(wake.pos)) continue;
                if (level.getBlockEntity(wake.pos) instanceof AbstractComputerBlockEntity computer && computer.getComputerID() == entry.getKey()) {
                    ServerComputer running = computer.createServerComputer();
                    if (!running.isOn()) running.turnOn();
                }
            }
            timers.wakes.remove(entry.getKey());
            timers.setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        wakes.forEach((id, wake) -> {
            CompoundTag one = new CompoundTag();
            one.putInt("id", id);
            one.putString("dimension", wake.dimension.location().toString());
            one.putLong("pos", wake.pos.asLong());
            one.putLong("due", wake.due);
            list.add(one);
        });
        tag.put("wakes", list);
        return tag;
    }

    private static WakeTimers load(CompoundTag tag, HolderLookup.Provider registries) {
        WakeTimers timers = new WakeTimers();
        for (Tag each : tag.getList("wakes", Tag.TAG_COMPOUND)) {
            CompoundTag one = (CompoundTag) each;
            ResourceLocation dimension = ResourceLocation.tryParse(one.getString("dimension"));
            if (dimension == null) continue;
            timers.wakes.put(one.getInt("id"), new Wake(ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(one.getLong("pos")), one.getLong("due")));
        }
        return timers;
    }
}
