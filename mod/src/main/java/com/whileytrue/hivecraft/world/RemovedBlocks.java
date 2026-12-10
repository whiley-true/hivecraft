package com.whileytrue.hivecraft.world;

import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.capabilities.EntityCapability;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Blocks and items of other mods that the pack takes out of play. Their recipes go and they are hidden from JEI in the
 * pack's hive_setup.js; here one that still turns up (creative mode, /give, a world from before) cannot be
 * placed or used, by a player or a machine placing for one.
 *
 * <p>{@code computercraft:lectern}: CC: Tweaked turns a vanilla lectern into its own when a player uses a
 * pocket computer or a printout on it (CommonHooks.onUseBlock, on CC's own right-click listener). That
 * click is refused here, before CC sees it, so the lectern stays vanilla's and still takes books.
 *
 * <p>{@code computercraft:computer_command}: an operator's computer that runs game commands. It has no
 * recipe; it cannot be placed.
 *
 * <p>{@code advancedperipherals:me_bridge}: a bridge to Applied Energistics, which is not in the pack (its
 * recipe needs AE2, and the pack's peripherals.toml switches it off); it cannot be placed.
 *
 * <p>Mekanism's QIO storage network (hive_setup.js header point 21): its five blocks cannot be placed and
 * the portable QIO dashboard does not open. The drives are only of use in a drive array, so they need
 * nothing here.
 *
 * <p>Mekanism's creative bin, chemical tank, energy cube and fluid tank (endless items, chemicals, power and
 * fluid), and Create's creative motor, crate and fluid tank (endless rotation, items and fluid): hidden and
 * without a recipe already (hive_setup.js, HIVE_CREATIVE_ITEMS); here they cannot be placed.
 *
 * <p>Refined Storage's wireless access and autocrafting monitors (hive_setup.js header point 22: players reach
 * storage and order crafts through the app): the autocrafting monitor and the wireless transmitter, in every
 * colour, cannot be placed, and the wireless grid, wireless autocrafting monitor and Quartz Arsenal's wireless
 * crafting grid (creative ones too) do not open from the hand. A player's own craft orders from a grid are
 * refused in mixin/RsGridAutocraftingMixin, and the autocrafting upgrade fits nowhere and does nothing where it
 * was fitted before, in mixin/RsRemovedUpgradesMixin. Every creative block of Refined Storage and its add-ons
 * (the controller in every colour, the storage, fluid and chemical storage blocks, the portable grid) cannot
 * be placed either, and their creative items (those, the disks, the range upgrade) are taken out with the rest.
 *
 * <p>Create's creative blaze cake and handheld worldshaper and Railcraft's creative locomotive (items without a
 * block) are taken out too: not used, on a block or in the air, and a creative locomotive never joins a world.
 *
 * <p>What teleports from the hand (decided 2026-12-10; pack/unlock_gates.xlsx, Teleporting): Waystones' scrolls
 * and warp stone, Corail Tombstone's teleport tablets (the grave key stays), MineColonies' two teleport scrolls,
 * and Mekanism's portable teleporter and the Meka-Tool's teleportation unit. And of Waystones' blocks the
 * sharestones, portstones and warp plates, in every colour, with the shards and dust they are made with: none is
 * placed, and all are taken out with the rest. The waystones themselves are held to rules of their own in
 * compat/WaystoneRules.
 *
 * <p>Taken out entirely: every one of these items that turns up is deleted, so none is kept, worn or passed on.
 * A player's inventory, the stack on their cursor, the container they have open (a chest, a backpack, a
 * machine's upgrade slots) and their Curios slots (where a wireless grid would be worn and opened by key) are
 * cleared of them each tick, and one dropped or thrown never lands as an item. Curios is reached through its
 * item handler capability by name, so the mod needs no Curios to build and nothing happens without it.
 */
public final class RemovedBlocks {
    private RemovedBlocks() {}

    private static final Set<ResourceLocation> UNPLACEABLE = Set.of(
            ResourceLocation.parse("computercraft:computer_command"),
            ResourceLocation.parse("advancedperipherals:me_bridge"),
            ResourceLocation.parse("mekanism:qio_drive_array"),
            ResourceLocation.parse("mekanism:qio_dashboard"),
            ResourceLocation.parse("mekanism:qio_importer"),
            ResourceLocation.parse("mekanism:qio_exporter"),
            ResourceLocation.parse("mekanism:qio_redstone_adapter"),
            ResourceLocation.parse("mekanism:creative_bin"),
            ResourceLocation.parse("mekanism:creative_chemical_tank"),
            ResourceLocation.parse("mekanism:creative_energy_cube"),
            ResourceLocation.parse("mekanism:creative_fluid_tank"),
            ResourceLocation.parse("create:creative_motor"),
            ResourceLocation.parse("create:creative_crate"),
            ResourceLocation.parse("create:creative_fluid_tank"));
    /** Held items that do not open: the portable QIO dashboard, and Refined Storage's wireless grids and monitors. */
    private static final Set<ResourceLocation> UNUSABLE = Set.of(
            ResourceLocation.parse("mekanism:portable_qio_dashboard"),
            ResourceLocation.parse("refinedstorage:wireless_grid"),
            ResourceLocation.parse("refinedstorage:creative_wireless_grid"),
            ResourceLocation.parse("refinedstorage:wireless_autocrafting_monitor"),
            ResourceLocation.parse("refinedstorage:creative_wireless_autocrafting_monitor"),
            ResourceLocation.parse("refinedstorage_quartz_arsenal:wireless_crafting_grid"),
            ResourceLocation.parse("refinedstorage_quartz_arsenal:creative_wireless_crafting_grid"));
    /** Items with no block that are taken out entirely: Create's creative blaze cake (a blaze burner at full heat
     *  for ever) and handheld worldshaper (builds and clears without cost), and Railcraft's creative locomotive
     *  (runs without fuel). */
    private static final Set<ResourceLocation> ITEMS = Set.of(
            ResourceLocation.parse("create:creative_blaze_cake"),
            ResourceLocation.parse("create:handheld_worldshaper"),
            ResourceLocation.parse("railcraft:creative_locomotive"));
    /** What teleports from the hand, and what a teleport block of Waystones that is out is made of or with (decided
     *  2026-12-10: every teleport starts at a block a player walked to). */
    private static final Set<ResourceLocation> TELEPORTS = Set.of(
            ResourceLocation.parse("waystones:warp_scroll"), ResourceLocation.parse("waystones:return_scroll"),
            ResourceLocation.parse("waystones:bound_scroll"), ResourceLocation.parse("waystones:blank_scroll"),
            ResourceLocation.parse("waystones:warp_stone"), ResourceLocation.parse("waystones:warp_dust"),
            ResourceLocation.parse("waystones:attuned_shard"), ResourceLocation.parse("waystones:crumbling_attuned_shard"),
            ResourceLocation.parse("waystones:dormant_shard"), ResourceLocation.parse("waystones:deepslate_shard"),
            ResourceLocation.parse("tombstone:tablet_of_recall"), ResourceLocation.parse("tombstone:tablet_of_home"),
            ResourceLocation.parse("tombstone:tablet_of_assistance"), ResourceLocation.parse("tombstone:tablet_of_cupidity"),
            ResourceLocation.parse("tombstone:lost_tablet"), // not the strange tablet: the tablet of guard, which stays, is made of it
            ResourceLocation.parse("minecolonies:scroll_tp"), ResourceLocation.parse("minecolonies:scroll_area_tp"),
            ResourceLocation.parse("mekanism:portable_teleporter"), ResourceLocation.parse("mekanism:module_teleportation_unit"));
    /** Entities that never join a world: the creative locomotive once set on a rail. */
    private static final Set<ResourceLocation> ENTITIES = Set.of(ResourceLocation.parse("railcraft:creative_locomotive"));
    private static final ResourceLocation AUTOCRAFTING_UPGRADE = ResourceLocation.parse("refinedstorage:autocrafting_upgrade");
    private static final Component REMOVED = Component.literal("That has been taken out of this game.");
    /** Curios' own capability (CuriosCapability.ITEM_HANDLER): asking for it by the same name and type gives the same one. */
    private static final EntityCapability<IItemHandler, Void> CURIOS =
            EntityCapability.createVoid(ResourceLocation.fromNamespaceAndPath("curios", "item_handler"), IItemHandler.class);

    public static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RemovedBlocks::noComputerOnLectern);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RemovedBlocks::noPlacing);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RemovedBlocks::noUsing);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RemovedBlocks::noUsingOnBlocks);
        NeoForge.EVENT_BUS.addListener(RemovedBlocks::purgeEachTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, RemovedBlocks::noDroppedItems);
    }

    /** No CC: Tweaked item goes on a lectern. A vanilla lectern takes none of them anyway, so nothing else is lost. */
    static void noComputerOnLectern(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().getBlockState(event.getPos()).is(Blocks.LECTERN)) return;
        if (!"computercraft".equals(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()).getNamespace())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (!event.getLevel().isClientSide()) {
            event.getEntity().displayClientMessage(Component.literal("Computer items can't be put on a lectern."), true);
        }
    }

    /** Whether a block is one that cannot be placed: those listed, Refined Storage's autocrafting monitor and
     *  wireless transmitter in each of their sixteen colours, and every creative block of Refined Storage and
     *  its add-ons. */
    public static boolean unplaceable(ResourceLocation id) {
        if (UNPLACEABLE.contains(id) || refinedStorageCreative(id)) return true;
        if ("waystones".equals(id.getNamespace())) { // sharestones and portstones in every colour, and the warp plate
            return id.getPath().endsWith("sharestone") || id.getPath().endsWith("portstone") || id.getPath().equals("warp_plate");
        }
        return "refinedstorage".equals(id.getNamespace())
                && (id.getPath().endsWith("autocrafting_monitor") || id.getPath().endsWith("wireless_transmitter"));
    }

    /** Refined Storage's creative items and blocks, and its add-ons' (Mekanism integration, Quartz Arsenal): the
     *  controller in every colour, the storage and fluid storage blocks and disks, the chemical storage block and
     *  disk, the portable grid, the range upgrade, the wireless grids and monitor. Endless storage, power or reach. */
    public static boolean refinedStorageCreative(ResourceLocation id) {
        return id.getNamespace().startsWith("refinedstorage") && id.getPath().contains("creative_");
    }

    /** Whether an item is taken out entirely: a removed block's item, a held item that does not open, the
     *  autocrafting upgrade, or a creative item of Refined Storage or its add-ons. */
    public static boolean removed(ResourceLocation itemId) {
        return unplaceable(itemId) || UNUSABLE.contains(itemId) || ITEMS.contains(itemId) || TELEPORTS.contains(itemId) || AUTOCRAFTING_UPGRADE.equals(itemId);
    }

    public static boolean removed(ItemStack stack) {
        return !stack.isEmpty() && removed(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** For mixin/RsRemovedUpgradesMixin: whether an upgrade (an Item there) is taken out: the autocrafting
     *  upgrade or the creative range upgrade. */
    public static boolean isRemovedUpgrade(Object upgrade) {
        return upgrade instanceof Item item && removed(BuiltInRegistries.ITEM.getKey(item));
    }

    static void purgeEachTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) return;
        if (purge(player) > 0) player.displayClientMessage(REMOVED, true);
    }

    /** Deletes every removed item a player holds, wears, carries on the cursor or has in the container they have
     *  open; how many stacks went. */
    public static int purge(Player player) {
        int gone = 0;
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (removed(inventory.getItem(i))) {
                inventory.setItem(i, ItemStack.EMPTY);
                gone++;
            }
        }
        if (removed(player.containerMenu.getCarried())) {
            player.containerMenu.setCarried(ItemStack.EMPTY);
            gone++;
        }
        for (Slot slot : player.containerMenu.slots) {
            if (slot.container == inventory || !removed(slot.getItem())) continue;
            try {
                slot.set(ItemStack.EMPTY);
                gone++;
            } catch (RuntimeException e) {
                // a slot that takes no setting (a view onto something else) is left as it is
            }
        }
        IItemHandler curios = player.getCapability(CURIOS);
        if (curios != null) gone += purge(curios);
        return gone;
    }

    /** Deletes every removed item in an item handler (Curios' slots); how many stacks went. */
    public static int purge(IItemHandler handler) {
        int gone = 0;
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack stack = handler.getStackInSlot(i);
            if (removed(stack) && !handler.extractItem(i, stack.getCount(), false).isEmpty()) gone++;
        }
        return gone;
    }

    /** A removed item is not used on a block either (a locomotive set on a rail, a blaze cake fed to a burner),
     *  in the tick before it is deleted. */
    static void noUsingOnBlocks(PlayerInteractEvent.RightClickBlock event) {
        if (!removed(event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (!event.getLevel().isClientSide()) event.getEntity().displayClientMessage(REMOVED, true);
    }

    public static boolean removedEntity(ResourceLocation entityId) {
        return ENTITIES.contains(entityId);
    }

    /** A removed item never lands in the world (dropped, thrown, spilled from a broken container or a death), and a
     *  removed entity never joins it: a creative locomotive set down before is gone when its chunk loads. */
    static void noDroppedItems(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && removed(item.getItem())) event.setCanceled(true);
        else if (removedEntity(BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()))) event.setCanceled(true);
    }

    static void noPlacing(BlockEvent.EntityPlaceEvent event) {
        if (!unplaceable(BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock()))) return;
        event.setCanceled(true);
        if (event.getEntity() instanceof Player player && !event.getLevel().isClientSide()) player.displayClientMessage(REMOVED, true);
    }

    static void noUsing(PlayerInteractEvent.RightClickItem event) {
        if (!removed(event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (!event.getLevel().isClientSide()) event.getEntity().displayClientMessage(REMOVED, true);
    }
}
