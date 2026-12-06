package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * What happens to a player the first time they are in the game on a team: where they are put, and what
 * they are given. Both come from the world's setup, and each player gets both once, whichever team they
 * are on then; a spectator, and a player waiting for a team, gets neither until they play.
 *
 * Where ("spawning" in the setup's world):
 *
 *   teams    each team has a zone of its own. The zones' middles stand evenly round the world's spawn, each
 *            team_spawn_distance blocks from the next (two teams: either side of spawn; one team: at
 *            spawn). A player is put on dry ground near their team's middle, and comes back to life there
 *            until they sleep in a bed. The team of the defeated has no zone.
 *   shared   everyone at the world's spawn, as the game does it: nothing is done here.
 *   random   every player somewhere of their own, no farther from spawn than the setup's
 *            random_spawn_distance (RANDOM_REACH blocks where it does not say), and they come back to life
 *            there.
 *
 * What ("player_starting_resources"): the standard kit is a backpack (Sophisticated Backpacks' plain one,
 * where that mod is installed), 3 iron ingots, a stone pickaxe, a stone sword, a selfie camera (camera/Cameras), and a few each, at random,
 * of torches, planks, logs, apples and bread. Minimal gives nothing. The generous and quickstart kits are
 * not written yet: they give the standard one.
 *
 * A world with no setup, or no teams, is left alone. Who has had theirs, and where each team's zone and
 * each player's own place are, is kept in the world's data folder as hivecraft_first_start.dat.
 */
public final class FirstStart extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NAME = "hivecraft_first_start";
    private static final int LOOK_EVERY = 20;
    /** How far from spawn a player may be put where every player starts at random, in a setup that does not say. */
    public static final int RANDOM_REACH = 1500;
    private static final int SEARCH = 48; // blocks around a middle that are tried for dry ground
    private static final ResourceLocation BACKPACK = ResourceLocation.parse("sophisticatedbackpacks:backpack");

    private final Set<UUID> started = new HashSet<>();
    private final Map<Integer, BlockPos> zones = new HashMap<>(); // a team's number, and the middle of its zone
    private final Map<UUID, BlockPos> places = new HashMap<>(); // where a player was put

    public static FirstStart get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(FirstStart::new, FirstStart::load), NAME);
    }

    /** Every second: a player who is on a team, and has not had their start, has it. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % LOOK_EVERY != 0 || Teams.all().isEmpty()) return;
        FirstStart data = get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (data.started.contains(player.getUUID()) || player.isSpectator()) continue;
            Teams.Team team = Teams.byId(Teams.of(player));
            if (team == null || team.number() == Teams.DEFEATED) continue;
            begin(server, data, player, team);
        }
    }

    /** Gives one player their start: their place, then their kit. */
    public static void begin(MinecraftServer server, FirstStart data, ServerPlayer player, Teams.Team team) {
        data.started.add(player.getUUID());
        data.setDirty();
        JsonObject world = world(HiveWorldData.get(server).setup());
        try {
            BlockPos place = data.placeFor(server, world, player, team);
            if (place != null) {
                ServerLevel overworld = server.overworld();
                player.teleportTo(overworld, place.getX() + 0.5, place.getY(), place.getZ() + 0.5, player.getYRot(), player.getXRot());
                player.setRespawnPosition(Level.OVERWORLD, place, 0, true, false);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not put {} at their start, so they start at the world's spawn", player.getGameProfile().getName(), e);
        }
        for (ItemStack stack : kit(text(world, "player_starting_resources", "standard"), player.getRandom())) {
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
    }

    /** Whether this player has had their start. */
    public boolean started(UUID player) {
        return this.started.contains(player);
    }

    /** Where a player is put, or null: at the world's spawn, where the game puts them anyway. */
    BlockPos placeFor(MinecraftServer server, JsonObject world, ServerPlayer player, Teams.Team team) {
        String spawning = text(world, "spawning", "shared");
        ServerLevel level = server.overworld();
        BlockPos spawn = level.getSharedSpawnPos();
        BlockPos middle;
        if (spawning.equals("teams")) {
            List<Teams.Team> playing = new ArrayList<>();
            for (Teams.Team each : Teams.all()) if (each.number() != Teams.DEFEATED) playing.add(each);
            middle = this.zones.computeIfAbsent(team.number(), number -> zone(spawn, playing.indexOf(team), playing.size(), number(world, "team_spawn_distance", 2000)));
        } else if (spawning.equals("random")) {
            RandomSource random = player.getRandom();
            middle = randomPlace(spawn, random, randomReach(world));
        } else {
            return null;
        }
        BlockPos place = ground(level, middle);
        this.places.put(player.getUUID(), place);
        this.setDirty();
        return place;
    }

    /** How far from spawn a setup lets a player be put at random. */
    public static int randomReach(JsonObject world) {
        return Math.max(1, number(world, "random_spawn_distance", RANDOM_REACH));
    }

    /** A place at random no farther than `reach` blocks from spawn, as likely anywhere in that circle as anywhere else. */
    public static BlockPos randomPlace(BlockPos spawn, RandomSource random, int reach) {
        double angle = random.nextDouble() * Math.PI * 2, far = Math.sqrt(random.nextDouble()) * reach;
        return spawn.offset((int) Math.round(Math.cos(angle) * far), 0, (int) Math.round(Math.sin(angle) * far));
    }

    /** Where the world is made before play starts (Pregeneration): the middle of each team's zone where teams
     *  have zones, which are settled here if they were not yet; the world's spawn otherwise. */
    public static List<BlockPos> centres(MinecraftServer server) {
        JsonObject world = world(HiveWorldData.get(server).setup());
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        if (!text(world, "spawning", "shared").equals("teams")) return List.of(spawn);
        FirstStart data = get(server);
        List<Teams.Team> playing = new ArrayList<>();
        for (Teams.Team each : Teams.all()) if (each.number() != Teams.DEFEATED) playing.add(each);
        List<BlockPos> centres = new ArrayList<>();
        for (Teams.Team team : playing) {
            centres.add(data.zones.computeIfAbsent(team.number(), number -> zone(spawn, playing.indexOf(team), playing.size(), number(world, "team_spawn_distance", 2000))));
        }
        data.setDirty();
        return centres.isEmpty() ? List.of(spawn) : centres;
    }

    /** The middle of a team's zone: the teams stand evenly on a ring round spawn, each `apart` blocks from the next. */
    public static BlockPos zone(BlockPos spawn, int index, int teams, int apart) {
        if (teams <= 1 || index < 0) return spawn;
        double ring = apart / (2 * Math.sin(Math.PI / teams));
        double angle = Math.PI * 2 * index / teams;
        return spawn.offset((int) Math.round(Math.cos(angle) * ring), 0, (int) Math.round(Math.sin(angle) * ring));
    }

    /** Forgets where the teams' zones are: they are settled again the next time one is asked for. */
    public void forgetZones() {
        this.zones.clear();
        this.setDirty();
    }

    /** The middle of a team's zone, where it has one yet. */
    public BlockPos zoneOf(int team) {
        return this.zones.get(team);
    }

    /** Dry ground to stand on at, or near, a place: the nearest of the spots tried that is no liquid and has air above. */
    static BlockPos ground(ServerLevel level, BlockPos middle) {
        BlockPos fallback = null;
        for (int ring = 0; ring <= SEARCH; ring += 8) {
            for (int dx = -ring; dx <= ring; dx += 8) {
                for (int dz = -ring; dz <= ring; dz += 8) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    BlockPos top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, middle.offset(dx, 0, dz));
                    if (fallback == null) fallback = top;
                    BlockState under = level.getBlockState(top.below());
                    if (under.getFluidState().isEmpty() && !under.isAir() && level.getBlockState(top).getFluidState().isEmpty()) return top;
                }
            }
        }
        return fallback;
    }

    /** The kit of this name. */
    public static List<ItemStack> kit(String name, RandomSource random) {
        List<ItemStack> kit = new ArrayList<>();
        if (name.equals("minimal")) return kit;
        BuiltInRegistries.ITEM.getOptional(BACKPACK).ifPresent(backpack -> kit.add(new ItemStack(backpack)));
        kit.add(new ItemStack(Items.IRON_INGOT, 3));
        kit.add(new ItemStack(Items.STONE_PICKAXE));
        kit.add(new ItemStack(Items.STONE_SWORD));
        kit.add(new ItemStack(com.whileytrue.hivecraft.camera.Cameras.SELFIE_CAMERA.get()));
        some(kit, random, Items.TORCH, 4, 8);
        some(kit, random, Items.OAK_PLANKS, 4, 12);
        some(kit, random, Items.OAK_LOG, 2, 6);
        some(kit, random, Items.APPLE, 1, 4);
        some(kit, random, Items.BREAD, 1, 4);
        return kit;
    }

    private static void some(List<ItemStack> kit, RandomSource random, Item item, int least, int most) {
        kit.add(new ItemStack(item, least + random.nextInt(most - least + 1)));
    }

    private static JsonObject world(String setup) {
        try {
            JsonObject world = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("world");
            return world == null ? new JsonObject() : world;
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    private static String text(JsonObject from, String name, String fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static int number(JsonObject from, String name, int fallback) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber() ? value.getAsInt() : fallback;
    }

    public static FirstStart load(CompoundTag tag, HolderLookup.Provider registries) {
        FirstStart data = new FirstStart();
        for (Tag entry : tag.getList("started", Tag.TAG_INT_ARRAY)) data.started.add(NbtUtils.loadUUID(entry));
        for (Tag entry : tag.getList("zones", Tag.TAG_COMPOUND)) {
            CompoundTag zone = (CompoundTag) entry;
            data.zones.put(zone.getInt("team"), new BlockPos(zone.getInt("x"), zone.getInt("y"), zone.getInt("z")));
        }
        for (Tag entry : tag.getList("places", Tag.TAG_COMPOUND)) {
            CompoundTag place = (CompoundTag) entry;
            if (place.hasUUID("player")) data.places.put(place.getUUID("player"), new BlockPos(place.getInt("x"), place.getInt("y"), place.getInt("z")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag started = new ListTag();
        this.started.forEach(id -> started.add(NbtUtils.createUUID(id)));
        tag.put("started", started);
        ListTag zones = new ListTag();
        this.zones.forEach((team, pos) -> {
            CompoundTag zone = new CompoundTag();
            zone.putInt("team", team);
            zone.putInt("x", pos.getX());
            zone.putInt("y", pos.getY());
            zone.putInt("z", pos.getZ());
            zones.add(zone);
        });
        tag.put("zones", zones);
        ListTag places = new ListTag();
        this.places.forEach((player, pos) -> {
            CompoundTag place = new CompoundTag();
            place.putUUID("player", player);
            place.putInt("x", pos.getX());
            place.putInt("y", pos.getY());
            place.putInt("z", pos.getZ());
            places.add(place);
        });
        tag.put("places", places);
        return tag;
    }
}
