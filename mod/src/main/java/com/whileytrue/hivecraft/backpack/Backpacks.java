package com.whileytrue.hivecraft.backpack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.items.IItemHandler;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedcore.init.ModCoreDataComponents;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;

/**
 * Sophisticated Backpacks' side of the Backpack Manager: the backpacks a player has on them
 * (worn or carried, by the mod's own walk over main inventory, armour, offhand and Curios) that
 * carry a {@link BackpackLinkItem}. Entered only when the mod is loaded. A backpack inside
 * another backpack or inside a chest is not on the player and is not found.
 *
 * <p>A player has one linked backpack: of the backpacks on them that carry the link, the first
 * of {@link #linked} (worn before carried, then the lowest slot) is the active one and the rest
 * are ignored. Nothing is remembered between calls, so a link moved into another backpack is
 * followed at once. A backpack seen carrying the link is marked for good ({@link #mark}): it has
 * its storage uuid, and {@link #WAS_LINKED} in its custom data says it once carried a link.
 */
public final class Backpacks {
    private Backpacks() {}

    static final String MOD_ID = "sophisticatedbackpacks";
    /** The key in a backpack stack's {@code minecraft:custom_data} that says it has carried a Backpack Link. Never taken off again. */
    public static final String WAS_LINKED = "hivecraft:was_linked";

    /** What {@link #mark} found and did: carries the link now, has ever carried it, and whether the stack was changed by the call. */
    public record Mark(boolean linked, boolean wasLinked, boolean changed) {}

    /** One linked backpack on a player: where it sits and the two views of what it holds. `active` is the one the manager works; the others are ignored. */
    record Linked(UUID uuid, ItemStack stack, IBackpackWrapper wrapper, String slot, boolean worn, int slotIndex, boolean active) {
        /** What is in it, slot by slot. */
        IItemHandler contents() {
            return wrapper.getInventoryHandler();
        }

        /** The way in and out that pipes use: it keeps to the backpack's own upgrades (filters, voiding, stacking) and picks the slot itself. */
        IItemHandler door() {
            return wrapper.getInventoryForInputOutput();
        }

        /**
         * The backpack's slots taken literally: Sophisticated Backpacks' own insertItem(slot)
         * treats the slot as a hint and fills an earlier one, so this goes through
         * insertItemOnlyToSlot.
         */
        IItemHandler slots() {
            InventoryHandler inventory = wrapper.getInventoryHandler();
            return new IItemHandler() {
                @Override public int getSlots() { return inventory.getSlots(); }
                @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot); }
                @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return inventory.insertItemOnlyToSlot(slot, stack, simulate); }
                @Override public ItemStack extractItem(int slot, int amount, boolean simulate) { return inventory.extractItem(slot, amount, simulate); }
                @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
                @Override public boolean isItemValid(int slot, ItemStack stack) { return inventory.isItemValid(slot, stack); }
            };
        }

        Map<String, Object> describe() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("uuid", uuid.toString());
            out.put("name", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            out.put("displayName", stack.getHoverName().getString());
            out.put("slot", slot);
            out.put("worn", worn);
            out.put("size", contents().getSlots());
            out.put("active", active);
            out.put("ignored", !active);
            return out;
        }
    }

    static Item link() {
        return new BackpackLinkItem();
    }

    public static boolean hasLink(IBackpackWrapper wrapper) {
        IItemHandler upgrades = wrapper.getUpgradeHandler();
        for (int i = 0; i < upgrades.getSlots(); i++) {
            if (upgrades.getStackInSlot(i).getItem() instanceof BackpackLinkItem) return true;
        }
        return false;
    }

    /** Whether the backpack stack has ever been seen carrying a Backpack Link. */
    public static boolean wasLinked(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains(WAS_LINKED);
    }

    /**
     * Makes a backpack that carries the link unique for good: it gets a storage uuid if it has none
     * (through Sophisticated Backpacks' own setContentsUuid, which writes the component on the
     * stack) and {@link #WAS_LINKED} in its custom data. Both stay when the link is taken out.
     * `stack` must be the very stack that is held (in the player's inventory, the block entity or
     * the backpack's slot): the components are written on it. A caller whose stack is kept
     * elsewhere than in an entity's own inventory saves it when `changed` is true.
     */
    public static Mark mark(ItemStack stack, IBackpackWrapper wrapper) {
        boolean linked = hasLink(wrapper);
        boolean was = wasLinked(stack);
        if (!linked) return new Mark(false, was, false);
        boolean changed = false;
        if (stack.get(ModCoreDataComponents.STORAGE_UUID.get()) == null) {
            // Sophisticated Backpacks keeps upgrades by storage uuid, so a backpack with a link in it
            // has one already; this is for the day that stops being so
            UUID fresh = UUID.randomUUID();
            wrapper.setContentsUuid(fresh);
            if (stack.get(ModCoreDataComponents.STORAGE_UUID.get()) == null) stack.set(ModCoreDataComponents.STORAGE_UUID.get(), fresh);
            changed = true;
        }
        if (!was) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(WAS_LINKED, true));
            changed = true;
        }
        return new Mark(true, true, changed);
    }

    /**
     * Every backpack on the player that carries the link, the active one first: worn (a Curios or
     * armour slot) before carried, then the lowest slot, then the order the mod walks them. Walked
     * anew on every call. Each one found is marked ({@link #mark}).
     */
    static List<Linked> linked(ServerPlayer player) {
        List<Linked> found = new ArrayList<>();
        PlayerInventoryProvider.get().runOnBackpacks(player, (stack, handlerName, identifier, slot) -> {
            IBackpackWrapper wrapper = BackpackWrapper.fromStack(stack);
            if (!mark(stack, wrapper).linked()) return false;
            Optional<UUID> id = wrapper.getContentsUuid();
            if (id.isEmpty()) return false;
            boolean vanilla = PlayerInventoryProvider.MAIN_INVENTORY.equals(handlerName) || PlayerInventoryProvider.ARMOR_INVENTORY.equals(handlerName) || PlayerInventoryProvider.OFFHAND_INVENTORY.equals(handlerName);
            boolean worn = !PlayerInventoryProvider.MAIN_INVENTORY.equals(handlerName) && !PlayerInventoryProvider.OFFHAND_INVENTORY.equals(handlerName);
            String where = vanilla ? handlerName + "/" + (slot + 1) : handlerName + ":" + identifier + "/" + (slot + 1);
            UUID uuid = id.get();
            if (found.stream().noneMatch(each -> each.uuid.equals(uuid))) found.add(new Linked(uuid, stack, wrapper, where, worn, slot, false));
            return false; // keep going
        });
        found.sort(Comparator.comparing((Linked each) -> !each.worn).thenComparingInt(Linked::slotIndex)); // stable: ties stay in walk order
        List<Linked> out = new ArrayList<>(found.size());
        for (int i = 0; i < found.size(); i++) {
            Linked each = found.get(i);
            out.add(new Linked(each.uuid, each.stack, each.wrapper, each.slot, each.worn, each.slotIndex, i == 0));
        }
        return out;
    }

    /** The uuid of the player's active linked backpack: the one a Backpack Manager works. Empty when they have none on them. */
    public static Optional<UUID> active(ServerPlayer player) {
        List<Linked> all = linked(player);
        return all.isEmpty() ? Optional.empty() : Optional.of(all.get(0).uuid());
    }

    /** Whether the stack is a Backpack Link (for callers that must not name the class). */
    static boolean isLink(ItemStack stack) {
        return BackpackGear.LINK != null && stack.is(BackpackGear.LINK.get());
    }
}
