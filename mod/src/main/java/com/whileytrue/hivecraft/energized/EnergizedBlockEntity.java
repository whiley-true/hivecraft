package com.whileytrue.hivecraft.energized;

import com.whileytrue.hivecraft.HiveKit;
import dan200.computercraft.api.peripheral.IPeripheral;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * What an Energized Anvil, Energized Enchanting Table or Energized Brewing Stand holds: its slots,
 * an FE buffer and, on the first two, a tank of liquid experience; on the anvil also the name its
 * next craft will give.
 *
 * <p>The slots, as a computer names them, and the side a pipe reaches each by (left and right as
 * you look at the block's front):
 *
 * <ul>
 * <li>{@code left}, from the left side, in only, one item: on the anvil the tool or armour to work
 * on (anything that takes damage), on the table the item to enchant (a book, or anything a table
 * can enchant that is not enchanted yet).</li>
 * <li>{@code top}, from above, in only: on the anvil the book or material to add, on the table
 * lapis lazuli.</li>
 * <li>{@code output}, from the right side, out only: the result.</li>
 * </ul>
 *
 * The brewing stand has the same three sides and eight slots, as a vanilla stand has three
 * bottles to an ingredient and burns blaze powder: {@code left1} to {@code left3}, one bottle each
 * (whatever a brewing stand takes as a bottle: a water bottle, a potion), {@code top} for the
 * ingredient, {@code output1} to {@code output3} for what was brewed, and {@code fuel}, blaze
 * powder, in only, from the back. A powder is burnt when a brew finds the stand without charge
 * and pays for {@link #BREWS_PER_POWDER} brews, as in a vanilla stand.
 *
 * <p>The front, the bottom and (but for the brewing stand's fuel) the back reach no slot. FE comes in on any side and leaves only as the price
 * of work ({@link EnergizedWork}).
 *
 * <p>Enchanting and anvil work cost experience, and a block has no levels of its own, so both
 * blocks hold it as a fluid: any fluid in the {@code c:experience} tag (Mob Grinding Utils' fluid
 * XP, which an absorption hopper makes from orbs), piped in on any side and, like the FE, spent
 * only on work. A tank holds one kind of it at a time. Brewing costs no experience, so the
 * brewing stand's tank is closed: a pipe finds no tank there.
 */
public final class EnergizedBlockEntity extends BlockEntity {
    public static final int LEFT = 0;
    public static final int TOP = 1;
    public static final int OUTPUT = 2;
    /** The brewing stand's slots: three bottles, the ingredient, three brewed bottles, blaze powder. */
    public static final int BOTTLES = 3;
    public static final int INGREDIENT = 3;
    public static final int FIRST_RESULT = 4;
    public static final int FUEL = 7;
    /** Brews one blaze powder pays for, as in a vanilla brewing stand. */
    public static final int BREWS_PER_POWDER = 20;
    private static final String[] NAMES = {"left", "top", "output"};
    private static final String[] BREWING_NAMES = {"left1", "left2", "left3", "top", "output1", "output2", "output3", "fuel"};
    public static final int CAPACITY = 100_000;
    public static final int MAX_RECEIVE = 1_000;
    /**
     * Millibuckets of liquid experience the tank holds: 256 buckets, 12800 points at 20 mB a point,
     * enough for anvil work of up to 69 levels (an anvil here can price past vanilla's 39: the pack
     * lifts that cap).
     */
    public static final int XP_CAPACITY = 256_000;
    /** As long as a name a vanilla anvil lets a player type. */
    public static final int MAX_NAME = 50;

    private final boolean brewing;
    private final ItemStackHandler slots;
    private final Buffer energy = new Buffer();

    /** The FE buffer: pipes only fill it, the block's own work spends it. */
    private final class Buffer extends EnergyStorage {
        Buffer() {
            super(CAPACITY, MAX_RECEIVE, 0);
        }

        void spend(int amount) {
            energy = Math.max(0, energy - amount);
            setChanged();
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int taken = super.receiveEnergy(toReceive, simulate);
            if (taken > 0 && !simulate) setChanged();
            return taken;
        }
    }
    private final FluidTank experience = new FluidTank(XP_CAPACITY, fluid -> fluid.is(Tags.Fluids.EXPERIENCE)) {
        @Override
        protected void onContentsChanged() {
            setChanged();
        }
    };
    /** The tank as a pipe sees it: it fills, it does not drain. */
    private final IFluidHandler experienceIn = new IFluidHandler() {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return experience.getFluid();
        }

        @Override
        public int getTankCapacity(int tank) {
            return XP_CAPACITY;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack fluid) {
            return experience.isFluidValid(fluid);
        }

        @Override
        public int fill(FluidStack fluid, FluidAction action) {
            return experience.fill(fluid, action);
        }

        @Override
        public FluidStack drain(FluidStack fluid, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return FluidStack.EMPTY;
        }
    };
    private final IItemHandler everySlot;
    private final IItemHandler leftSide;
    private final IItemHandler topSide;
    private final IItemHandler rightSide;
    @Nullable private final IItemHandler backSide;
    private int fuel;
    private String name = "";
    @Nullable private EnergizedPeripheral peripheral;

    public EnergizedBlockEntity(BlockPos pos, BlockState state) {
        super(HiveKit.ENERGIZED_ENTITY.get(), pos, state);
        brewing = state.is(HiveKit.ENERGIZED_BREWING_STAND.get());
        slots = new ItemStackHandler(brewing ? BREWING_NAMES.length : NAMES.length) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return accepts(slot, stack);
            }

            @Override
            public int getSlotLimit(int slot) {
                return (brewing ? slot < BOTTLES : slot == LEFT) ? 1 : super.getSlotLimit(slot);
            }

            @Override
            protected void onContentsChanged(int slot) {
                setChanged();
            }
        };
        everySlot = brewing ? new SideSlots(0, 1, 2, 3, 4, 5, 6, FUEL) : new SideSlots(LEFT, TOP, OUTPUT);
        backSide = brewing ? new SideSlots(FUEL) : null;
        leftSide = brewing ? new SideSlots(0, 1, 2) : new SideSlots(LEFT);
        topSide = brewing ? new SideSlots(INGREDIENT) : new SideSlots(TOP);
        rightSide = brewing ? new SideSlots(4, 5, 6) : new SideSlots(OUTPUT);
    }

    public boolean isAnvil() {
        return getBlockState().is(HiveKit.ENERGIZED_ANVIL.get());
    }

    public boolean isBrewingStand() {
        return brewing;
    }

    /** The slots as a computer names them, in their order: three, or the brewing stand's eight. */
    public String[] slotNames() {
        return brewing ? BREWING_NAMES : NAMES;
    }

    /** Whether a slot is one the work fills and pipes empty. */
    public boolean isOutput(int slot) {
        return brewing ? slot >= FIRST_RESULT && slot < FUEL : slot == OUTPUT;
    }

    /** Brews the blaze powder burning in the brewing stand still pays for. */
    public int fuel() {
        return fuel;
    }

    public void setFuel(int fuel) {
        this.fuel = fuel;
        setChanged();
    }

    /** All the slots, without the rules of the sides: for the block itself and its peripheral. */
    public ItemStackHandler slots() {
        return slots;
    }

    public IEnergyStorage energy() {
        return energy;
    }

    /** Takes FE out for work done (see {@link EnergizedWork}). */
    public void spendEnergy(int amount) {
        energy.spend(amount);
    }

    /** The tank of liquid experience itself: for the block and its peripheral. */
    public FluidTank experience() {
        return experience;
    }

    /** The tank for pipes: in only, and none on the brewing stand. */
    @Nullable
    public IFluidHandler experienceIn() {
        return brewing ? null : experienceIn;
    }

    public IPeripheral peripheral() {
        if (peripheral == null) {
            peripheral = brewing ? new EnergizedPeripheral.BrewingStand(this) : isAnvil() ? new EnergizedPeripheral.Anvil(this) : new EnergizedPeripheral.EnchantingTable(this);
        }
        return peripheral;
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        setChanged();
    }

    /** What may go into a slot; nothing goes into the output from outside. */
    public boolean accepts(int slot, ItemStack stack) {
        if (stack.isEmpty() || isOutput(slot)) return false;
        if (brewing) {
            if (level == null) return false;
            if (slot == FUEL) return stack.is(Items.BLAZE_POWDER);
            return slot == INGREDIENT ? level.potionBrewing().isIngredient(stack) : level.potionBrewing().isInput(stack);
        }
        if (isAnvil()) return slot == TOP || slot == LEFT && stack.isDamageableItem();
        // a book is enchantable only one at a time, so the question is asked of one
        return slot == LEFT && stack.copyWithCount(1).isEnchantable() || slot == TOP && stack.is(Tags.Items.GEMS_LAPIS);
    }

    /** The slots a pipe on `side` reaches (see the class comment); null for none, every slot for no side at all. */
    @Nullable
    public IItemHandler slotsFrom(@Nullable Direction side) {
        if (side == null) return everySlot;
        if (side == Direction.UP) return topSide;
        Direction facing = getBlockState().getValue(EnergizedBlock.FACING);
        if (side == facing.getClockWise()) return leftSide;
        if (side == facing.getCounterClockWise()) return rightSide;
        return side == facing.getOpposite() ? backSide : null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("slots", slots.serializeNBT(registries));
        tag.putInt("energy", energy.getEnergyStored());
        tag.put("experience", experience.writeToNBT(registries, new CompoundTag()));
        if (!name.isEmpty()) tag.putString("name", name);
        if (fuel > 0) tag.putInt("fuel", fuel);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("slots")) slots.deserializeNBT(registries, tag.getCompound("slots"));
        energy.deserializeNBT(registries, net.minecraft.nbt.IntTag.valueOf(Math.max(0, Math.min(CAPACITY, tag.getInt("energy")))));
        experience.readFromNBT(registries, tag.getCompound("experience"));
        name = tag.getString("name");
        fuel = tag.getInt("fuel");
    }

    /** Some of the slots as a pipe sees them: it puts into the inputs and takes from the output, never the other way. */
    private final class SideSlots implements IItemHandler {
        private final int[] of;

        SideSlots(int... of) {
            this.of = of;
        }

        @Override
        public int getSlots() {
            return of.length;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slots.getStackInSlot(of[slot]);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return isOutput(of[slot]) ? stack : slots.insertItem(of[slot], stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return isOutput(of[slot]) ? slots.extractItem(of[slot], amount, simulate) : ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return slots.getSlotLimit(of[slot]);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return accepts(of[slot], stack);
        }
    }
}
