package com.whileytrue.hivecraft.hive;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.colony.ColonyRules;
import com.whileytrue.hivecraft.world.Teams;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * A team's land. A HiveMind that is placed and woken becomes its team's hive, and the hive has land: the
 * square of chunks a new colony would have, {@code land_chunks} chunks each way from the hive's own (the
 * mod's settings file; 4, MineColonies' own initialColonySize in the pack). The team is the one the player
 * who woke the HiveMind is on. A team has one hive: a second HiveMind it wakes works, and has no land.
 *
 * A colony can only be founded on its team's hive land: a town hall is refused anywhere else, and a team
 * with no hive can place none. From then on the team's land is its colony's, borders and all, as the
 * colony grows (ColonyRules reads them from MineColonies).
 *
 * Some things can only stand on their team's land ({@link #HOME_ONLY}: the Energized Enchanting Table and
 * the Energized Brewing Stand): inside its colony once it has one, inside its hive land until then.
 *
 * All of this is for a world with teams (Teams): any other world is left alone. A hive that is gone (its
 * block broken, where that is possible) still holds its land until the team wakes another. Kept in the
 * world's data folder as hivecraft_hive_lands.dat.
 */
public final class HiveLands extends SavedData {
    private static final String NAME = "hivecraft_hive_lands";
    public static final ResourceLocation TOWN_HALL = ResourceLocation.parse("minecolonies:blockhuttownhall");
    /** What can only be placed on its team's land. */
    public static final Set<ResourceLocation> HOME_ONLY = Set.of(ResourceLocation.parse("hivecraft:energized_enchanting_table"),
            ResourceLocation.parse("hivecraft:energized_brewing_stand"));

    private final Map<UUID, GlobalPos> hives = new HashMap<>();
    private final Map<UUID, EnumSet<HiveModule>> fitted = new HashMap<>(); // the modules of each team's hive, as last seen

    public static HiveLands get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(HiveLands::new, HiveLands::load), NAME);
    }

    /** Chunks each way from the hive's own that are its land. */
    public static int reach() {
        return HiveConfig.HIVE_LAND_CHUNKS.get();
    }

    /** A player has woken a HiveMind: it becomes their team's hive, if the team has none standing. */
    public static void woken(ServerLevel level, BlockPos pos, Player player) {
        if (Teams.all().isEmpty()) return;
        Teams.Team team = Teams.byId(Teams.of(player));
        if (team == null || team.number() == Teams.DEFEATED) return;
        HiveLands lands = get(level.getServer());
        GlobalPos had = lands.hives.get(team.id());
        if (had != null && stands(level.getServer(), had)) {
            player.displayClientMessage(Component.translatable("hivecraft.hive.second"), false);
            return;
        }
        lands.hives.put(team.id(), GlobalPos.of(level.dimension(), pos.immutable()));
        lands.setDirty();
        player.displayClientMessage(Component.translatable("hivecraft.hive.founded", reach() * 2 + 1), false);
    }

    private static boolean stands(MinecraftServer server, GlobalPos hive) {
        ServerLevel level = server.getLevel(hive.dimension());
        if (level == null) return false;
        return !level.isLoaded(hive.pos()) || level.getBlockState(hive.pos()).getBlock() instanceof HiveMindBlock;
    }

    /** Where a team's hive is, or null: it has none. */
    public GlobalPos hiveOf(UUID team) {
        return this.hives.get(team);
    }

    /**
     * The modules fitted to a team's hive. Read from the HiveMind while its chunk is loaded, and kept, so
     * that they are known while it is not; none for a team with no hive.
     */
    public Set<HiveModule> modulesOf(MinecraftServer server, UUID team) {
        GlobalPos hive = this.hives.get(team);
        if (hive == null) return Set.of();
        ServerLevel level = server.getLevel(hive.dimension());
        if (level != null && level.isLoaded(hive.pos())) {
            EnumSet<HiveModule> now = EnumSet.noneOf(HiveModule.class);
            if (level.getBlockEntity(hive.pos()) instanceof HiveMindBlockEntity mind) now.addAll(mind.modules());
            if (!now.equals(this.fitted.get(team))) {
                this.fitted.put(team, now);
                this.setDirty();
            }
        }
        return this.fitted.getOrDefault(team, EnumSet.noneOf(HiveModule.class));
    }

    /** The team whose hive stands at this place, or null. */
    public UUID teamOfHive(GlobalPos hive) {
        for (Map.Entry<UUID, GlobalPos> each : this.hives.entrySet()) {
            if (each.getValue().equals(hive)) return each.getKey();
        }
        return null;
    }

    /** Sets a team's hive, or with null takes it away. */
    public void setHive(UUID team, GlobalPos hive) {
        if (hive == null) this.hives.remove(team);
        else this.hives.put(team, hive);
        this.setDirty();
    }

    /** Whether a place is on the land of a team's hive. */
    public boolean hiveLand(UUID team, ResourceKey<Level> dimension, BlockPos pos) {
        GlobalPos hive = this.hives.get(team);
        if (hive == null || !hive.dimension().equals(dimension)) return false;
        ChunkPos middle = new ChunkPos(hive.pos()), here = new ChunkPos(pos);
        return Math.abs(here.x - middle.x) <= reach() && Math.abs(here.z - middle.z) <= reach();
    }

    /** Whether a place is on a team's land: in the colony that stands there if it is the team's, on the
     *  team's hive land where no colony stands. */
    public static boolean home(ServerLevel level, BlockPos pos, UUID team) {
        if (ModList.get().isLoaded("minecolonies")) {
            Integer owner = ColonyRules.teamAt(level, pos);
            if (owner != null) {
                Teams.Team theirs = Teams.byId(team);
                return theirs != null && theirs.number() == owner;
            }
        }
        return get(level.getServer()).hiveLand(team, level.dimension(), pos);
    }

    /** A town hall goes on its team's hive land and nowhere else; the things that can only stand at home go there. */
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || Teams.all().isEmpty()) return;
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock());
        boolean townHall = block.equals(TOWN_HALL);
        if (!townHall && !HOME_ONLY.contains(block)) return;
        if (!(event.getEntity() instanceof Player player) || player instanceof FakePlayer) {
            event.setCanceled(true); // a turtle or a machine places for no team
            return;
        }
        if (player.isCreative()) return;
        UUID team = Teams.of(player);
        boolean allowed = townHall ? get(level.getServer()).hiveLand(team, level.dimension(), event.getPos()) : home(level, event.getPos(), team);
        if (allowed) return;
        event.setCanceled(true);
        String why = !townHall ? "hivecraft.hive.home_only" : get(level.getServer()).hiveOf(team) == null ? "hivecraft.hive.town_hall.no_hive" : "hivecraft.hive.town_hall.outside";
        player.displayClientMessage(Component.translatable(why, event.getPlacedBlock().getBlock().getName()), true);
    }

    public static HiveLands load(CompoundTag tag, HolderLookup.Provider registries) {
        HiveLands lands = new HiveLands();
        for (Tag entry : tag.getList("hives", Tag.TAG_COMPOUND)) {
            CompoundTag hive = (CompoundTag) entry;
            ResourceLocation dimension = ResourceLocation.tryParse(hive.getString("dimension"));
            if (!hive.hasUUID("team") || dimension == null) continue;
            lands.hives.put(hive.getUUID("team"), GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                    new BlockPos(hive.getInt("x"), hive.getInt("y"), hive.getInt("z"))));
            EnumSet<HiveModule> modules = EnumSet.noneOf(HiveModule.class);
            for (Tag name : hive.getList("modules", Tag.TAG_STRING)) {
                for (HiveModule module : HiveModule.values()) {
                    if (module.id().equals(name.getAsString())) modules.add(module);
                }
            }
            lands.fitted.put(hive.getUUID("team"), modules);
        }
        return lands;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag hives = new ListTag();
        this.hives.forEach((team, pos) -> {
            CompoundTag hive = new CompoundTag();
            hive.putUUID("team", team);
            hive.putString("dimension", pos.dimension().location().toString());
            hive.putInt("x", pos.pos().getX());
            hive.putInt("y", pos.pos().getY());
            hive.putInt("z", pos.pos().getZ());
            ListTag modules = new ListTag();
            this.fitted.getOrDefault(team, EnumSet.noneOf(HiveModule.class)).forEach(module -> modules.add(StringTag.valueOf(module.id())));
            hive.put("modules", modules);
            hives.add(hive);
        });
        tag.put("hives", hives);
        return tag;
    }
}
