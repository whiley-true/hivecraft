package com.whileytrue.hivecraft.energized;

import dan200.computercraft.api.detail.VanillaDetailRegistries;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/**
 * What a computer beside an energized block, or reaching it through a wired modem, can call.
 * Every kind has:
 *
 * <ul>
 * <li>{@code getEnergy()} and {@code getEnergyCapacity()}: FE in the buffer and what it holds.</li>
 * <li>{@code list()}: a table with {@code left}, {@code top} and {@code output} (on the brewing
 * stand {@code left1} to {@code left3}, {@code top}, {@code output1} to {@code output3} and
 * {@code fuel}), each
 * the item in that slot (name, count) or absent when the slot is empty.</li>
 * <li>{@code getItemDetail(slot)}: everything about the item in the slot of that name
 * (enchantments, damage, its name, a potion's contents), or nil.</li>
 * <li>{@code isReady()}: whether the block could do its work now (the table: at its highest
 * level); true, or false and what is in the way.</li>
 * </ul>
 *
 * The anvil and the table ({@link WithExperience}) also have {@code getExperience()} and
 * {@code getExperienceCapacity()}: millibuckets of liquid experience in the tank and what it
 * holds; and {@code getExperienceFluid()}: the fluid's id, nil for an empty tank.
 *
 * <p>A cost, wherever one is given, is a table: {@code levels} (what the work is worth),
 * {@code experience} (millibuckets), {@code energy} (FE) and {@code materials} (items taken from
 * the top slot). See {@link EnergizedWork} for how each is counted.
 *
 * <p>The anvil ({@link Anvil}, type {@code energized_anvil}) adds:
 * <ul>
 * <li>{@code getName()} and {@code setName(name)}: the name the next craft gives its result.</li>
 * <li>{@code getCraftCost()}: the cost of working the left item with the top one, with
 * {@code result} (the item it would make) and {@code affordable} (false with {@code problem}
 * when the block lacks something); nil and why when an anvil makes nothing of them.</li>
 * <li>{@code craft()}: does it. true and the cost with {@code result}, or false and why;
 * nothing moves on false.</li>
 * </ul>
 *
 * The table ({@link EnchantingTable}, type {@code energized_enchanting_table}) adds:
 * <ul>
 * <li>{@code getMaxLevel()}: the highest level it enchants at where it stands (8 bare, 30 with
 * fifteen bookshelves around it as a vanilla table has them).</li>
 * <li>{@code getEnchantCost([level])}: the cost of enchanting at that level (the highest by
 * default), with {@code affordable} and {@code problem} as above; nil and why for a level out of
 * range or an item that cannot be enchanted.</li>
 * <li>{@code enchant([level])}: does it. true and the cost with {@code result} (the enchanted
 * item, enchantments and all), or false and why; nothing moves on false.</li>
 * </ul>
 *
 * The brewing stand ({@link BrewingStand}, type {@code energized_brewing_stand}) adds:
 * <ul>
 * <li>{@code getFuel()}: brews the blaze powder now burning still pays for (0 to 20; at 0 the
 * next brew burns one from the {@code fuel} slot).</li>
 * <li>{@code getBrewCost()}: what brewing the left bottles with the top ingredient takes and
 * makes: {@code energy} (FE), {@code materials} (1: the ingredient used), {@code fuel} (blaze
 * powder it burns: 1 when the stand has no charge left, else 0), {@code results} (the
 * brewed bottles, a list in the order of the bottles they come from), {@code affordable} and
 * {@code problem} as above; nil and why when the ingredient does nothing to any bottle.</li>
 * <li>{@code brew()}: does it. true and {@code energy}, {@code materials}, {@code fuel} and {@code results},
 * or false and why; nothing moves on false.</li>
 * </ul>
 */
public abstract class EnergizedPeripheral implements IPeripheral {
    protected final EnergizedBlockEntity block;

    EnergizedPeripheral(EnergizedBlockEntity block) {
        this.block = block;
    }

    /** What is in the way of the block doing its work now, for {@code isReady}; null for nothing. */
    @Nullable
    protected abstract String problem();

    /** A cost as Lua gets it. */
    protected static Map<String, Object> table(EnergizedWork.Cost cost) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("levels", cost.levels());
        out.put("experience", cost.experience());
        out.put("energy", cost.energy());
        out.put("materials", cost.materials());
        return out;
    }

    /** A plan as a cost question gets it: the cost, whether the block can pay, and the result when it is known. */
    protected static Object[] quote(EnergizedWork.Plan plan) {
        if (plan.cost() == null) return new Object[] {null, plan.problem()};
        Map<String, Object> out = table(plan.cost());
        out.put("affordable", plan.ok());
        if (!plan.ok()) out.put("problem", plan.problem());
        if (plan.result() != null) out.put("result", VanillaDetailRegistries.ITEM_STACK.getDetails(plan.result()));
        return new Object[] {out};
    }

    /** A plan carried out, as craft and enchant give it. */
    protected static Object[] done(EnergizedWork.Plan plan) {
        if (!plan.ok()) return new Object[] {false, plan.problem()};
        Map<String, Object> out = table(plan.cost());
        out.put("result", VanillaDetailRegistries.ITEM_STACK.getDetails(plan.result()));
        return new Object[] {true, out};
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof EnergizedPeripheral that && that.block == block;
    }

    @Override
    public Object getTarget() {
        return block;
    }

    @LuaFunction(mainThread = true)
    public final int getEnergy() {
        return block.energy().getEnergyStored();
    }

    @LuaFunction(mainThread = true)
    public final int getEnergyCapacity() {
        return block.energy().getMaxEnergyStored();
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Map<String, ?>> list() {
        Map<String, Map<String, ?>> out = new LinkedHashMap<>();
        String[] names = block.slotNames();
        for (int slot = 0; slot < names.length; slot++) {
            ItemStack stack = block.slots().getStackInSlot(slot);
            if (!stack.isEmpty()) out.put(names[slot], VanillaDetailRegistries.ITEM_STACK.getBasicDetails(stack));
        }
        return out;
    }

    @LuaFunction(mainThread = true)
    @Nullable
    public final Map<String, ?> getItemDetail(String slot) throws LuaException {
        ItemStack stack = block.slots().getStackInSlot(index(slot));
        return stack.isEmpty() ? null : VanillaDetailRegistries.ITEM_STACK.getDetails(stack);
    }

    @LuaFunction(mainThread = true)
    public final Object[] isReady() {
        String problem = problem();
        return problem == null ? new Object[] {true} : new Object[] {false, problem};
    }

    private int index(String slot) throws LuaException {
        String[] names = block.slotNames();
        for (int at = 0; at < names.length; at++) {
            if (names[at].equals(slot)) return at;
        }
        throw new LuaException("Expected one of " + String.join(", ", names) + ", got " + slot);
    }

    /** The anvil and the table: they also hold liquid experience. */
    public abstract static class WithExperience extends EnergizedPeripheral {
        WithExperience(EnergizedBlockEntity block) {
            super(block);
        }

        @LuaFunction(mainThread = true)
        public final int getExperience() {
            return block.experience().getFluidAmount();
        }

        @LuaFunction(mainThread = true)
        public final int getExperienceCapacity() {
            return block.experience().getCapacity();
        }

        @LuaFunction(mainThread = true)
        @Nullable
        public final String getExperienceFluid() {
            return block.experience().isEmpty() ? null : BuiltInRegistries.FLUID.getKey(block.experience().getFluid().getFluid()).toString();
        }
    }

    public static final class BrewingStand extends EnergizedPeripheral {
        BrewingStand(EnergizedBlockEntity block) {
            super(block);
        }

        @Override
        public String getType() {
            return "energized_brewing_stand";
        }

        @Override
        @Nullable
        protected String problem() {
            return EnergizedWork.planBrew(block).problem();
        }

        private static Map<String, Object> table(EnergizedWork.Brew brew) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("energy", brew.energy());
            out.put("materials", 1);
            out.put("fuel", brew.powder());
            List<Map<String, ?>> results = new ArrayList<>();
            for (ItemStack result : brew.results()) results.add(VanillaDetailRegistries.ITEM_STACK.getDetails(result));
            out.put("results", results);
            return out;
        }

        /** Brews the blaze powder now burning still pays for. */
        @LuaFunction(mainThread = true)
        public final int getFuel() {
            return block.fuel();
        }

        /** What brewing the left bottles with the top ingredient would make and take; nil and why when it brews nothing. */
        @LuaFunction(mainThread = true)
        public final Object[] getBrewCost() {
            EnergizedWork.Brew brew = EnergizedWork.planBrew(block);
            if (!brew.possible()) return new Object[] {null, brew.problem()};
            Map<String, Object> out = table(brew);
            out.put("affordable", brew.ok());
            if (!brew.ok()) out.put("problem", brew.problem());
            return new Object[] {out};
        }

        /** Brews every left bottle the top ingredient does something to: true and what it took and made, or false and why. */
        @LuaFunction(mainThread = true)
        public final Object[] brew() {
            EnergizedWork.Brew brew = EnergizedWork.brew(block);
            return brew.ok() ? new Object[] {true, table(brew)} : new Object[] {false, brew.problem()};
        }
    }

    public static final class Anvil extends WithExperience {
        Anvil(EnergizedBlockEntity block) {
            super(block);
        }

        @Override
        public String getType() {
            return "energized_anvil";
        }

        @Override
        @Nullable
        protected String problem() {
            return EnergizedWork.planCraft(block).problem();
        }

        /** The name the next craft gives its result ("" for none). */
        @LuaFunction(mainThread = true)
        public final String getName() {
            return block.name();
        }

        /** Sets that name; "" or nothing clears it. The anvil keeps it until it is set again. */
        @LuaFunction(mainThread = true)
        public final void setName(java.util.Optional<String> name) throws LuaException {
            String given = name.orElse("");
            if (given.length() > EnergizedBlockEntity.MAX_NAME) throw new LuaException("A name is at most " + EnergizedBlockEntity.MAX_NAME + " characters, got " + given.length());
            block.setName(given);
        }

        /** What working the left item with the top one would make and take; nil and why when an anvil makes nothing of them. */
        @LuaFunction(mainThread = true)
        public final Object[] getCraftCost() {
            return quote(EnergizedWork.planCraft(block));
        }

        /** Works the left item with the top one: true and the cost with its result, or false and why. */
        @LuaFunction(mainThread = true)
        public final Object[] craft() {
            return done(EnergizedWork.craft(block));
        }
    }

    public static final class EnchantingTable extends WithExperience {
        EnchantingTable(EnergizedBlockEntity block) {
            super(block);
        }

        @Override
        public String getType() {
            return "energized_enchanting_table";
        }

        @Override
        @Nullable
        protected String problem() {
            return EnergizedWork.planEnchant(block, EnergizedWork.maxEnchantLevel(block)).problem();
        }

        /** The highest level this table enchants at where it stands. */
        @LuaFunction(mainThread = true)
        public final int getMaxLevel() {
            return EnergizedWork.maxEnchantLevel(block);
        }

        /** What enchanting at `level` (the highest by default) takes; nil and why when it cannot be done at all. */
        @LuaFunction(mainThread = true)
        public final Object[] getEnchantCost(java.util.Optional<Integer> level) {
            return quote(EnergizedWork.planEnchant(block, level.orElseGet(() -> EnergizedWork.maxEnchantLevel(block))));
        }

        /** Enchants the left item at `level` (the highest by default): true and the cost with its result, or false and why. */
        @LuaFunction(mainThread = true)
        public final Object[] enchant(java.util.Optional<Integer> level) {
            return done(EnergizedWork.enchant(block, level.orElseGet(() -> EnergizedWork.maxEnchantLevel(block))));
        }
    }
}
