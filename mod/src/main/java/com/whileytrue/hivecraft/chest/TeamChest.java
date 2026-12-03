package com.whileytrue.hivecraft.chest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.world.Teams;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.wrapper.RangedWrapper;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The team chest: an ender chest for a team. A player places one and it becomes a chest of the team
 * the player is on at that moment ({@link Teams}); it stays that team's whoever the player joins
 * later. Every chest of a team opens the same store ({@link TeamChestStorage}), and only a member
 * of the team can open one. Anyone can break a chest, and breaking it spills nothing.
 *
 * <p>Only a player can place one: a chest a turtle or a machine placed would be no team's. A team
 * may be held to a number of chests ({@code chests_per_team}), and machines may be let put items
 * in, never take them out ({@code machines_can_fill}).
 */
public final class TeamChest {
    private TeamChest() {}

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HiveCraft.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, HiveCraft.ID);

    /** As hard to mine and to blow up as an ender chest. */
    public static final DeferredBlock<TeamChestBlock> BLOCK = BLOCKS.register("team_chest", () -> new TeamChestBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).instrument(NoteBlockInstrument.BASEDRUM).sound(SoundType.STONE)
                    .requiresCorrectToolForDrops().strength(22.5f, 600.0f).lightLevel(state -> 7).pushReaction(PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem("team_chest", BLOCK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TeamChestBlockEntity>> TYPE = TYPES.register("team_chest",
            () -> BlockEntityType.Builder.of(TeamChestBlockEntity::new, BLOCK.get()).build(null));

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TYPES.register(modBus);
        modBus.addListener((RegisterCapabilitiesEvent event) -> event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK, TYPE.get(), (chest, side) -> machineAccess(chest)));
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) event.accept(ITEM);
        });
        NeoForge.EVENT_BUS.addListener(TeamChest::placing);
    }

    /** A chest only a player can place, and only while the player's team has room for one more. */
    private static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!event.getPlacedBlock().is(BLOCK.get()) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof Player player) || player instanceof FakePlayer || !claim(level, event.getPos(), player)) {
            event.setCanceled(true);
        }
    }

    /**
     * Makes the chest at this place a chest of the player's team. False, with a line to the player,
     * when the team has as many chests as it may; a player in creative is not held to the number.
     */
    public static boolean claim(ServerLevel level, BlockPos pos, Player player) {
        MinecraftServer server = level.getServer();
        UUID team = Teams.of(player);
        TeamChestStorage storage = TeamChestStorage.get(server);
        TeamChestStorage.Stash stash = storage.stash(team);
        GlobalPos here = GlobalPos.of(level.dimension(), pos.immutable());
        int limit = HiveConfig.CHESTS_PER_TEAM.get();
        if (limit > 0 && !player.isCreative()) {
            stash.placed.removeIf(place -> !place.equals(here) && gone(server, place));
            if (stash.placed.size() >= limit && !stash.placed.contains(here)) {
                player.displayClientMessage(Component.translatable("hivecraft.team_chest.limit", limit), true);
                storage.setDirty();
                return false;
            }
        }
        stash.placed.add(here);
        storage.setDirty();
        if (level.getBlockEntity(pos) instanceof TeamChestBlockEntity chest) {
            chest.show(team, Teams.colour(team), Teams.name(server, team));
        }
        return true;
    }

    /** Whether this player may open the chest: only a member of the team it belongs to. */
    public static boolean mayOpen(Player player, TeamChestBlockEntity chest) {
        return chest.team() != null && chest.team().equals(Teams.of(player));
    }

    /** Opens the team's store to one of the team; anyone else is told whose chest it is. */
    static void open(ServerPlayer player, TeamChestBlockEntity chest) {
        MinecraftServer server = player.server;
        UUID team = chest.team();
        if (team == null) {
            player.displayClientMessage(Component.translatable("hivecraft.team_chest.nobodys"), true);
            return;
        }
        chest.show(team, Teams.colour(team), Teams.name(server, team)); // a team renamed or recoloured since
        if (!mayOpen(player, chest)) {
            player.displayClientMessage(chest.teamName().isEmpty()
                    ? Component.translatable("hivecraft.team_chest.not_yours")
                    : Component.translatable("hivecraft.team_chest.belongs_to", chest.teamName()), true);
            player.level().playSound(null, chest.getBlockPos(), SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 1.0f, 1.0f);
            return;
        }
        Container items = TeamChestStorage.get(server).stash(team).items;
        int rows = HiveConfig.CHEST_ROWS.get();
        Component title = chest.teamName().isEmpty()
                ? Component.translatable("block.hivecraft.team_chest")
                : Component.translatable("hivecraft.team_chest.title", chest.teamName());
        player.openMenu(new SimpleMenuProvider((id, inventory, opener) -> new ChestMenu(menuOf(rows), id, inventory, items, rows) {
            @Override
            public boolean stillValid(Player viewer) { // closes when the chest is broken or the player walks off
                return Container.stillValidBlockEntity(chest, viewer) && mayOpen(viewer, chest);
            }
        }, title));
        player.level().playSound(null, chest.getBlockPos(), SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, 0.5f, 1.1f);
    }

    /** A chest that is gone is no longer counted against its team. */
    static void removed(ServerLevel level, BlockPos pos, TeamChestBlockEntity chest) {
        if (chest.team() == null) return;
        TeamChestStorage storage = TeamChestStorage.get(level.getServer());
        if (storage.stash(chest.team()).placed.remove(GlobalPos.of(level.dimension(), pos.immutable()))) storage.setDirty();
    }

    /**
     * What a hopper, a pipe or a turtle is given of the chest: nothing, unless machines may fill
     * chests, and then a way in only. A machine cannot say whose it is, so none may take items out.
     */
    static IItemHandler machineAccess(TeamChestBlockEntity chest) {
        if (!(chest.getLevel() instanceof ServerLevel level) || chest.team() == null) return null;
        if (!HiveConfig.MACHINES_FILL_CHESTS.get()) return null;
        Container items = TeamChestStorage.get(level.getServer()).stash(chest.team()).items;
        return new RangedWrapper(new InvWrapper(items), 0, HiveConfig.CHEST_ROWS.get() * 9) {
            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return ItemStack.EMPTY;
            }
        };
    }

    /** Whether the chest written down at this place is known to be gone. */
    private static boolean gone(MinecraftServer server, GlobalPos pos) {
        ServerLevel level = server.getLevel(pos.dimension());
        if (level == null) return true;
        return level.isLoaded(pos.pos()) && !level.getBlockState(pos.pos()).is(BLOCK.get());
    }

    private static MenuType<ChestMenu> menuOf(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            case 6 -> MenuType.GENERIC_9x6;
            default -> MenuType.GENERIC_9x3;
        };
    }
}
