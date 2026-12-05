package com.whileytrue.hivecraft.backpack;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * What a computer calls on a Backpack Manager (peripheral type {@code backpack_manager}). It
 * serves the player its memory card is bound to, and of that player's backpacks only the ones
 * carrying a Backpack Link upgrade, while they have them on (worn or carried). Slots count from 1.
 * A player has one linked backpack: when several on them carry a link, the active one is worn
 * before carried, then in the lowest slot, and the others are ignored. It is looked up anew on
 * every call, so a link moved to another backpack is followed at once.
 *
 * <ul>
 * <li>{@code getOwner()}: the card's player as a uuid string, nil without a bound card.</li>
 * <li>{@code listBackpacks()}: the linked backpacks on the owner, the active one first: {uuid,
 * name, displayName, slot, worn, size, active, ignored} each. nil and a reason when the owner
 * cannot be reached.</li>
 * <li>{@code list([uuid])}: what the active one holds, {[slot] = {name, count, displayName}}. A
 * uuid, when given, must be the active one's: an ignored backpack answers nil and says so.</li>
 * <li>{@code sides()}: the manager's sides that have an inventory next to them (up, down, north,
 * south, east, west).</li>
 * <li>{@code importItem(side, [filter], [uuid])}: from the inventory on that side into the
 * backpack; filter {name, count, toSlot}, all optional (count 64). Returns how many moved.</li>
 * <li>{@code exportItem(side, [filter], [uuid])}: from the backpack into that inventory; filter
 * {name, count, fromSlot}. Returns how many moved.</li>
 * </ul>
 *
 * A side is one of the manager's own six ({@code "up"}, {@code "@up"}, {@code "top"} and so on):
 * like every transfer in the pack it reaches the block next to it and nothing further. A call that
 * cannot be done answers nil and the reason; only a malformed argument is an error.
 */
public final class BackpackManagerPeripheral implements IPeripheral {
    private final BackpackManagerBlockEntity manager;

    BackpackManagerPeripheral(BackpackManagerBlockEntity manager) {
        this.manager = manager;
    }

    @Override
    public String getType() {
        return "backpack_manager";
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof BackpackManagerPeripheral that && that.manager == manager;
    }

    @Override
    public Object getTarget() {
        return manager;
    }

    @LuaFunction(mainThread = true)
    public final Object[] getOwner() {
        UUID owner = manager.owner();
        return new Object[]{owner == null ? null : owner.toString()};
    }

    @LuaFunction(mainThread = true)
    public final Object[] listBackpacks() {
        Found found = find(Optional.empty(), false);
        if (found.problem != null) return refuse(found.problem);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Backpacks.Linked each : found.all) out.add(each.describe());
        return new Object[]{out};
    }

    @LuaFunction(mainThread = true)
    public final Object[] list(Optional<String> uuid) {
        Found found = find(uuid, true);
        if (found.problem != null) return refuse(found.problem);
        IItemHandler contents = found.one.contents();
        Map<Integer, Map<String, Object>> out = new LinkedHashMap<>();
        for (int i = 0; i < contents.getSlots(); i++) {
            ItemStack stack = contents.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            row.put("count", stack.getCount());
            row.put("displayName", stack.getHoverName().getString());
            out.put(i + 1, row);
        }
        return new Object[]{out};
    }

    @LuaFunction(mainThread = true)
    public final List<String> sides() {
        List<String> out = new ArrayList<>();
        for (Direction side : Direction.values()) {
            if (neighbour(side) != null) out.add(side.getName());
        }
        return out;
    }

    @LuaFunction(mainThread = true)
    public final Object[] importItem(String side, Optional<Map<?, ?>> filter, Optional<String> uuid) throws LuaException {
        return move(side, filter, uuid, true);
    }

    @LuaFunction(mainThread = true)
    public final Object[] exportItem(String side, Optional<Map<?, ?>> filter, Optional<String> uuid) throws LuaException {
        return move(side, filter, uuid, false);
    }

    private Object[] move(String sideName, Optional<Map<?, ?>> filter, Optional<String> uuid, boolean in) throws LuaException {
        Direction side = side(sideName);
        Map<?, ?> wanted = filter.orElse(Map.of());
        String name = wanted.get("name") instanceof String given && !given.isEmpty() ? given : null;
        int count = number(wanted, "count", 64);
        int slot = number(wanted, in ? "toSlot" : "fromSlot", 0);
        if (count < 1) throw new LuaException("count must be 1 or more");

        IItemHandler outside = neighbour(side);
        if (outside == null) return refuse("No inventory on the manager's " + side.getName() + " side");
        Found found = find(uuid, true);
        if (found.problem != null) return refuse(found.problem);
        // a named slot is that very slot; without one the backpack sorts it out through the door pipes use
        IItemHandler door = slot != 0 ? found.one.slots() : found.one.door();
        if (slot != 0 && (slot < 1 || slot > door.getSlots())) return refuse("The backpack has no slot " + slot + " (it has " + door.getSlots() + ")");

        int moved = in ? transfer(outside, door, name, count, -1, slot - 1) : transfer(door, outside, name, count, slot - 1, -1);
        return new Object[]{moved};
    }

    /**
     * Moves up to `count` items named `name` (any item when null) from one handler to the other,
     * only out of `fromSlot` and only into `toSlot` when those are 0 or more. Nothing leaves that
     * the other side would not take. Returns how many moved.
     */
    static int transfer(IItemHandler from, IItemHandler to, @Nullable String name, int count, int fromSlot, int toSlot) {
        int moved = 0;
        int first = fromSlot >= 0 ? fromSlot : 0;
        int last = fromSlot >= 0 ? fromSlot : from.getSlots() - 1;
        for (int i = first; i <= last && moved < count; i++) {
            ItemStack there = from.getStackInSlot(i);
            if (there.isEmpty() || (name != null && !name.equals(BuiltInRegistries.ITEM.getKey(there.getItem()).toString()))) continue;
            ItemStack offered = from.extractItem(i, count - moved, true);
            if (offered.isEmpty()) continue;
            int fits = offered.getCount() - insert(to, offered, toSlot, true).getCount();
            if (fits <= 0) continue;
            ItemStack taken = from.extractItem(i, fits, false);
            ItemStack rest = insert(to, taken, toSlot, false);
            moved += taken.getCount() - rest.getCount();
            if (!rest.isEmpty()) {
                // the other side took less than it said it would: what is left goes back where it came from
                rest = from.insertItem(i, rest, false);
                if (!rest.isEmpty()) ItemHandlerHelper.insertItemStacked(from, rest, false);
                break;
            }
        }
        return moved;
    }

    private static ItemStack insert(IItemHandler to, ItemStack stack, int slot, boolean simulate) {
        return slot >= 0 ? to.insertItem(slot, stack, simulate) : ItemHandlerHelper.insertItemStacked(to, stack, simulate);
    }

    private static int number(Map<?, ?> table, String key, int otherwise) throws LuaException {
        Object value = table.get(key);
        if (value == null) return otherwise;
        if (value instanceof Number n && n.doubleValue() == Math.floor(n.doubleValue())) return n.intValue();
        throw new LuaException(key + " must be a whole number");
    }

    private static Direction side(String name) throws LuaException {
        String plain = name.startsWith("@") ? name.substring(1) : name;
        switch (plain.toLowerCase(Locale.ROOT)) {
            case "top": return Direction.UP;
            case "bottom": return Direction.DOWN;
            default:
                Direction side = Direction.byName(plain.toLowerCase(Locale.ROOT));
                if (side == null) throw new LuaException("Expected up, down, north, south, east or west, got " + name);
                return side;
        }
    }

    @Nullable
    private IItemHandler neighbour(Direction side) {
        Level level = manager.getLevel();
        if (level == null) return null;
        BlockPos next = manager.getBlockPos().relative(side);
        return level.getCapability(Capabilities.ItemHandler.BLOCK, next, side.getOpposite());
    }

    private static Object[] refuse(String why) {
        return new Object[]{null, why};
    }

    /** The owner's linked backpacks, and the one asked for; `problem` says why not. */
    private record Found(List<Backpacks.Linked> all, @Nullable Backpacks.Linked one, @Nullable String problem) {}

    private Found find(Optional<String> uuid, boolean one) {
        if (!BackpackItems.loaded()) return new Found(List.of(), null, "Sophisticated Backpacks is not installed");
        if (manager.card().isEmpty()) return new Found(List.of(), null, "No memory card in the manager");
        if (manager.owner() == null) return new Found(List.of(), null, "The memory card is not bound to a player");
        ServerPlayer player = manager.ownerPlayer();
        if (player == null) return new Found(List.of(), null, "The owner is not in the world");
        List<Backpacks.Linked> all = Backpacks.linked(player);
        if (!one) return new Found(all, null, null);
        if (all.isEmpty()) return new Found(all, null, "The owner has no backpack with a Backpack Link on them");
        Backpacks.Linked active = all.get(0); // a player has one linked backpack: the first of Backpacks.linked
        if (uuid.isPresent() && !uuid.get().isEmpty()) {
            if (active.uuid().toString().equalsIgnoreCase(uuid.get())) return new Found(all, active, null);
            for (Backpacks.Linked each : all) {
                if (each.uuid().toString().equalsIgnoreCase(uuid.get())) return new Found(all, null, "Backpack " + uuid.get() + " is ignored: the owner has " + all.size()
                        + " linked backpacks on them and only " + active.uuid() + " (" + active.slot() + ") is used");
            }
            return new Found(all, null, "The owner has no backpack " + uuid.get() + " with a Backpack Link on them");
        }
        return new Found(all, active, null);
    }
}
