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
 * A team's hive and its land. A HiveMind that is placed and confirmed becomes its team's hive, and the hive
 * has land: the square of chunks a new colony would have, {@code land_chunks} chunks each way from the
 * hive's own (the mod's settings file; 4, MineColonies' own initialColonySize in the pack). The team is the
 * one the player who confirmed the HiveMind is on. A team has one hive: while it stands the team can
 * confirm no other, and it is not broken ({@link #breaking}) or moved, but by an enemy in a deathmatch.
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
    private final Map<UUID, Set<String>> made = new HashMap<>(); // the HiveMind components each team has been seen to have made (HiveMind.COMPONENTS)

    public static HiveLands get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(HiveLands::new, HiveLands::load), NAME);
    }

    /** Chunks each way from the hive's own that are its land. */
    public static int reach() {
        return HiveConfig.HIVE_LAND_CHUNKS.get();
    }

    /** Why a player may not found a hive with the HiveMind they clicked; {@link #NONE} when they may. */
    public enum Refusal {
        NONE(""), NO_TEAM("hivecraft.hive.no_team"), NOT_ALLOWED("hivecraft.hive.not_allowed"), HAS_ONE("hivecraft.hive.second");

        /** The line the player is shown. */
        public final String message;

        Refusal(String message) {
            this.message = message;
        }
    }

    /**
     * Whether a player may found their team's hive: they are on one of the game's teams, it may have a hive
     * (the setup's {@code hive}; the team of the defeated may not), and it has none standing. One to a team.
     */
    public static Refusal refusal(MinecraftServer server, Player player) {
        Teams.Team team = Teams.byId(Teams.of(player));
        if (team == null) return Refusal.NO_TEAM;
        if (team.number() == Teams.DEFEATED || !team.hive()) return Refusal.NOT_ALLOWED;
        GlobalPos had = get(server).hives.get(team.id());
        return had != null && stands(server, had) ? Refusal.HAS_ONE : Refusal.NONE;
    }

    /** A player has confirmed a HiveMind: it is their team's hive from now on, with land. False: it is not ({@link #refusal}). */
    public static boolean found(ServerLevel level, BlockPos pos, Player player) {
        if (refusal(level.getServer(), player) != Refusal.NONE) return false;
        HiveLands lands = get(level.getServer());
        lands.hives.put(Teams.of(player), GlobalPos.of(level.dimension(), pos.immutable()));
        lands.setDirty();
        player.displayClientMessage(Component.translatable("hivecraft.hive.founded", reach() * 2 + 1), false);
        return true;
    }

    /** The team whose hive the HiveMind at this place is, or null: it is nobody's (a world with no teams has none). */
    public static UUID owner(ServerLevel level, BlockPos pos) {
        if (Teams.all().isEmpty()) return null;
        return get(level.getServer()).teamOfHive(GlobalPos.of(level.dimension(), pos));
    }

    /**
     * A team's hive is not broken: not by a player of any team, its own included, nor by a turtle or a
     * machine that breaks as a player would. A player in creative (the host, tidying up) breaks it as any
     * block. But in a deathmatch an enemy breaks it ({@link #enemyMayBreak}), and everyone is told.
     */
    public static void breaking(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getState().getBlock() instanceof HiveMindBlock)) return;
        UUID owner = owner(level, event.getPos());
        if (owner == null || event.getPlayer().isCreative()) return;
        if (enemyMayBreak(level, event.getPos(), event.getPlayer())) {
            MinecraftServer server = level.getServer();
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.hive.destroyed",
                    Teams.name(server, owner), Teams.name(server, Teams.of(event.getPlayer())), event.getPlayer().getDisplayName()), false);
            BlockPos at = event.getPos().immutable();
            server.tell(new net.minecraft.server.TickTask(server.getTickCount() + 1, () -> fallen(level, at, owner))); // once it is really gone
            return;
        }
        event.setCanceled(true);
        event.getPlayer().displayClientMessage(Component.translatable("hivecraft.hive.unbreakable"), true);
    }

    /** A team whose hive an enemy has broken is defeated, and has no hive or land. Nothing, if the block still stands. */
    public static void fallen(ServerLevel level, BlockPos pos, UUID owner) {
        if (level.getBlockState(pos).getBlock() instanceof HiveMindBlock) return;
        get(level.getServer()).setHive(owner, null);
        Teams.Team team = Teams.byId(owner);
        if (team != null) Teams.defeat(level.getServer(), team.number());
    }

    /** Ticks of mining it takes an enemy to break a hive: two minutes. */
    public static final int ENEMY_BREAK_TICKS = 2400;
    private static String readSetup = ""; // the setup deathmatch was last read from, and what it said
    private static boolean readDeathmatch;

    /** Whether deathmatch is one of the world's ways to win ({@code win_conditions.conditions} in its setup). */
    public static boolean deathmatch(MinecraftServer server) {
        String setup = com.whileytrue.hivecraft.world.HiveWorldData.get(server).setup();
        if (!setup.equals(readSetup)) {
            boolean found = false;
            try {
                for (com.google.gson.JsonElement way : com.google.gson.JsonParser.parseString(setup).getAsJsonObject()
                        .getAsJsonObject("win_conditions").getAsJsonArray("conditions")) {
                    if ("deathmatch".equals(way.getAsString())) found = true;
                }
            } catch (RuntimeException e) {
                // no setup, or one with no ways to win
            }
            readSetup = setup;
            readDeathmatch = found;
        }
        return readDeathmatch;
    }

    /** Whether a tool is a diamond pickaxe or better: a pickaxe that mines obsidian. */
    public static boolean diamondPickaxe(net.minecraft.world.item.ItemStack tool) {
        return tool.is(net.minecraft.tags.ItemTags.PICKAXES) && tool.isCorrectToolForDrops(net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState());
    }

    /**
     * Whether this player may break the hive here as its enemy (decided 2026-12-11): the game is a deathmatch,
     * they are on another of the game's teams than the hive's, one not allied with it and not the team of the
     * defeated, and they hold a diamond pickaxe. It then takes {@link #ENEMY_BREAK_TICKS} of mining, the
     * HiveMind is destroyed, not dropped, and its team is defeated ({@link #fallen}).
     */
    public static boolean enemyMayBreak(ServerLevel level, BlockPos pos, Player player) {
        UUID owner = owner(level, pos);
        if (owner == null || !deathmatch(level.getServer())) return false;
        Teams.Team mine = Teams.byId(Teams.of(player)), theirs = Teams.byId(owner);
        if (mine == null || mine.number() == Teams.DEFEATED || mine.id().equals(owner)) return false;
        if (theirs != null && com.whileytrue.hivecraft.world.TeamAlliances.get(level.getServer()).allied(mine.number(), theirs.number())) return false;
        return diamondPickaxe(player.getMainHandItem());
    }

    /** A team's hive that is broken drops no HiveMind: it is destroyed. What was in its slots spills. */
    public static void drops(net.neoforged.neoforge.event.level.BlockDropsEvent event) {
        if (!(event.getState().getBlock() instanceof HiveMindBlock) || owner(event.getLevel(), event.getPos()) == null) return;
        event.getDrops().removeIf(drop -> drop.getItem().is(HiveMind.ITEM.get()));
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

    /** The team whose hive land a place is on, or null: it is on none. */
    public UUID landAt(ResourceKey<Level> dimension, BlockPos pos) {
        for (UUID team : this.hives.keySet()) {
            if (this.hiveLand(team, dimension, pos)) return team;
        }
        return null;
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

    /**
     * The HiveMind components a team has made, of {@link HiveMind#COMPONENTS}: all four once it has a hive.
     * Until then, those one of its players has crafted (crafted: a component is made by a player's hand at a
     * crafting table and no other way, HandCraftedRecipe), or the team has been seen to hold (seen:
     * TeamReport looks in its team chest and its players' pockets, which finds one handed over by another
     * team or given by the host); once made, a component stays made, whatever becomes of it.
     */
    public Set<String> componentsOf(UUID team) {
        if (this.hives.containsKey(team)) return Set.of(HiveMind.COMPONENTS);
        return Set.copyOf(this.made.getOrDefault(team, Set.of()));
    }

    /** A team has this stack: if it is a HiveMind component, or a HiveMind (which took all four), that is made. */
    public void seen(UUID team, net.minecraft.world.item.ItemStack stack) {
        if (stack.isEmpty()) return;
        if (stack.is(HiveMind.ITEM.get())) {
            for (String component : HiveMind.COMPONENTS) this.make(team, component);
            return;
        }
        HiveMind.COMPONENT_ITEMS.forEach((component, item) -> {
            if (stack.is(item.get())) this.make(team, component);
        });
    }

    private void make(UUID team, String component) {
        if (this.made.computeIfAbsent(team, id -> new java.util.TreeSet<>()).add(component)) this.setDirty();
    }

    /** A player has crafted something by hand: a HiveMind component is their team's, made. */
    public static void crafted(net.neoforged.neoforge.event.entity.player.PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) || Teams.all().isEmpty()) return;
        UUID team = Teams.of(player);
        if (team != null) get(player.server).seen(team, event.getCrafting());
    }

    public static HiveLands load(CompoundTag tag, HolderLookup.Provider registries) {
        HiveLands lands = new HiveLands();
        for (Tag entry : tag.getList("components", Tag.TAG_COMPOUND)) {
            CompoundTag team = (CompoundTag) entry;
            if (!team.hasUUID("team")) continue;
            Set<String> made = new java.util.TreeSet<>();
            for (Tag name : team.getList("made", Tag.TAG_STRING)) {
                if (java.util.Arrays.asList(HiveMind.COMPONENTS).contains(name.getAsString())) made.add(name.getAsString());
            }
            lands.made.put(team.getUUID("team"), made);
        }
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
        ListTag components = new ListTag();
        this.made.forEach((team, made) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("team", team);
            ListTag names = new ListTag();
            made.forEach(name -> names.add(StringTag.valueOf(name)));
            entry.put("made", names);
            components.add(entry);
        });
        tag.put("components", components);
        return tag;
    }
}
