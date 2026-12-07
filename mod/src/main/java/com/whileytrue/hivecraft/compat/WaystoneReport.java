package com.whileytrue.hivecraft.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

/**
 * The world's waystones (the Waystones mod), as the app is told them for its Map page ("waystones" in a
 * heartbeat, AppLink; since mod 2.74.0): every waystone that is global or that a player has found, each with
 *
 *   id (the waystone's own), name, dimension ("minecraft:overworld"), x, y, z, global (whether it is a
 *   global waystone, which every player has) and known_by (the Minecraft names of the players who have
 *   found it)
 *
 * 500 at most, the global ones first. Waystones only says what a player has found while that player is in
 * the game, so who has found which is kept here, in the world's hivecraft_waystones.dat: brought in step
 * with each player while they are online, and left as it was for those who are not.
 *
 * Waystones is asked by name (its API class), not compiled against: nothing here loads a class of it until
 * it is asked, WorldStart asks only where the mod is installed, and one that answers otherwise than
 * expected is said once and then told as no waystones at all. Written against Waystones 21.1.19.
 */
public final class WaystoneReport {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String API = "net.blay09.mods.waystones.api.WaystonesAPI";
    private static final String WAYSTONE = "net.blay09.mods.waystones.api.Waystone";
    private static final String PLAIN = "waystones:waystone"; // the kind players find and name: not sharestones, warp plates or portstones
    public static final int MOST = 500;
    private static boolean failed;

    private WaystoneReport() {
    }

    /** One waystone as Waystones has it. */
    public record Stone(String id, String name, String dimension, int x, int y, int z, boolean global) {
    }

    /** Who has found which waystone: the players' names by the waystone's id. */
    public static final class Known extends SavedData {
        private static final String NAME = "hivecraft_waystones";
        private final Map<String, Set<String>> known = new HashMap<>();

        public static Known get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Known::new, Known::load), NAME);
        }

        /** A player who is online has found these waystones, and no others. */
        public void seen(String player, Set<String> found) {
            for (String id : found) {
                if (this.known.computeIfAbsent(id, key -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)).add(player)) this.setDirty();
            }
            this.known.forEach((id, players) -> {
                if (!found.contains(id) && players.remove(player)) this.setDirty();
            });
        }

        /** Forgets the waystones that are no more. */
        public void keepOnly(Set<String> ids) {
            if (this.known.keySet().retainAll(ids)) this.setDirty();
        }

        public Set<String> of(String id) {
            return this.known.getOrDefault(id, Set.of());
        }

        public static Known load(CompoundTag tag, HolderLookup.Provider registries) {
            Known known = new Known();
            for (String id : tag.getAllKeys()) {
                Set<String> players = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
                for (Tag name : tag.getList(id, Tag.TAG_STRING)) players.add(name.getAsString());
                if (!players.isEmpty()) known.known.put(id, players);
            }
            return known;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            this.known.forEach((id, players) -> {
                if (players.isEmpty()) return;
                ListTag names = new ListTag();
                players.forEach(name -> names.add(StringTag.valueOf(name)));
                tag.put(id, names);
            });
            return tag;
        }
    }

    /** What the app is told: called with every heartbeat. An empty list where Waystones could not be asked. */
    public static JsonArray report(MinecraftServer server) {
        if (failed) return new JsonArray();
        try {
            Class<?> api = Class.forName(API);
            Class<?> waystone = Class.forName(WAYSTONE);
            List<Stone> stones = new ArrayList<>();
            try (Stream<?> all = (Stream<?>) api.getMethod("getAllWaystones", MinecraftServer.class).invoke(null, server)) {
                for (Object each : all.toList()) {
                    Stone stone = stone(waystone, each);
                    if (stone != null) stones.add(stone);
                }
            }
            Known known = Known.get(server);
            Method activated = api.getMethod("getActivatedWaystones", Player.class);
            Method uid = waystone.getMethod("getWaystoneUid");
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Set<String> found = new HashSet<>();
                for (Object each : (Collection<?>) activated.invoke(null, player)) found.add(uid.invoke(each).toString());
                known.seen(player.getGameProfile().getName(), found);
            }
            Set<String> ids = new HashSet<>();
            stones.forEach(stone -> ids.add(stone.id()));
            known.keepOnly(ids);
            return told(stones, known);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            failed = true;
            LOGGER.warn("HiveCraft could not ask Waystones for the world's waystones, so the app is told of none", e);
            return new JsonArray();
        }
    }

    /** A waystone as Waystones has it, or null for one that is no plain waystone or is not in the world any more. */
    private static Stone stone(Class<?> waystone, Object each) throws ReflectiveOperationException {
        if (!(boolean) waystone.getMethod("isValid").invoke(each) || !PLAIN.equals(String.valueOf(waystone.getMethod("getWaystoneType").invoke(each)))) return null;
        BlockPos pos = (BlockPos) waystone.getMethod("getPos").invoke(each);
        ResourceKey<?> dimension = (ResourceKey<?>) waystone.getMethod("getDimension").invoke(each);
        Component name = (Component) waystone.getMethod("getName").invoke(each);
        boolean global = "GLOBAL".equals(String.valueOf(waystone.getMethod("getVisibility").invoke(each)));
        return new Stone(waystone.getMethod("getWaystoneUid").invoke(each).toString(), name == null ? "" : name.getString(), dimension.location().toString(),
                pos.getX(), pos.getY(), pos.getZ(), global);
    }

    /** The waystones as the app is told them: those that are global or found by anyone, the global ones first, then by name; MOST at most. */
    public static JsonArray told(List<Stone> stones, Known known) {
        List<Stone> listed = new ArrayList<>();
        for (Stone stone : stones) {
            if (stone.global() || !known.of(stone.id()).isEmpty()) listed.add(stone);
        }
        listed.sort(Comparator.comparing((Stone stone) -> !stone.global()).thenComparing(stone -> stone.name().toLowerCase(Locale.ROOT)).thenComparing(Stone::id));
        JsonArray told = new JsonArray();
        for (Stone stone : listed) {
            if (told.size() == MOST) break;
            JsonObject one = new JsonObject();
            one.addProperty("id", stone.id());
            one.addProperty("name", stone.name().length() > 200 ? stone.name().substring(0, 200) : stone.name());
            one.addProperty("dimension", stone.dimension());
            one.addProperty("x", stone.x());
            one.addProperty("y", stone.y());
            one.addProperty("z", stone.z());
            one.addProperty("global", stone.global());
            JsonArray players = new JsonArray();
            known.of(stone.id()).forEach(players::add);
            one.add("known_by", players);
            told.add(one);
        }
        return told;
    }
}
