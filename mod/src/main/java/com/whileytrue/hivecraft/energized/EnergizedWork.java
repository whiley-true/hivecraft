package com.whileytrue.hivecraft.energized;

import com.whileytrue.hivecraft.HiveConfig;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * The work of the three energized blocks, and what it costs.
 *
 * <p><b>The anvil</b> does what an anvil does: the left item is repaired with material, merged
 * with another of its kind, given the enchantments of a book or renamed. Nothing of that is
 * written again here: a vanilla anvil screen is opened for a stand-in player, handed the two
 * items and the name, and asked for its result and its price in levels; a craft is then taken
 * out of that screen as a player would take it, so the top item is used up exactly as an anvil
 * uses it (so much repair material, or all of a book or second tool) and anything a mod changes
 * through NeoForge's anvil events holds here too, "too expensive" included.
 *
 * <p><b>The table</b> enchants the left item at a level the computer picks, 1 up to
 * {@link #maxEnchantLevel}: 8 with nothing around it, 30 with the fifteen bookshelves a vanilla
 * table wants, in the same places. The enchantments are drawn as a vanilla table draws them for
 * that level, a book keeping one of them, and put on the item the way the item itself says
 * (NeoForge's {@code applyEnchantments}, which turns a book into an enchanted book).
 *
 * <p><b>The price.</b> A player pays in levels; a block has none, so it pays in liquid experience
 * and FE, both by the levels the work is worth ({@link Cost}):
 * <ul>
 * <li>the anvil's price is the vanilla one in levels, paid as a player who had exactly that many
 * would: all the points from level 0 up to it;</li>
 * <li>enchanting at level L takes 1, 2 or 3 lapis and as many levels (L up to 10, 20, 30), paid
 * as a player standing at level L would: the points of the top 1, 2 or 3 levels below L;</li>
 * <li>a point of experience is {@code xp_mb_per_point} millibuckets (20, as Mob Grinding Utils
 * has it) and every level of the work's worth is {@code fe_per_level} FE (1000), both in
 * {@code config/hivecraft-common.toml}.</li>
 * </ul>
 *
 * <p><b>The brewing stand</b> brews what a brewing stand brews, by the world's own brewing rules
 * (vanilla's mixes and whatever recipes mods add to them): every bottle on the left that the top
 * ingredient does something to is brewed and moved to the output, one ingredient for up to three
 * bottles, at once. A bottle the ingredient does nothing to stays where it is. It costs no
 * experience: a brew is {@code fe_per_brew} FE (2000), however many bottles it fills, and blaze
 * powder as a vanilla stand burns it, one powder from the fuel slot for twenty brews. What an ingredient leaves behind (the bottle of dragon's breath) is thrown out on top
 * of the block, since no slot of it could be emptied by a pipe.
 */
public final class EnergizedWork {
    private EnergizedWork() {}

    public static final int MAX_LEVEL = 30;
    public static final int BARE_LEVEL = 8;
    /** The price at which a vanilla anvil refuses: "Too Expensive!". */
    private static final int TOO_EXPENSIVE = 40;
    private static final float FULL_POWER = 15.0F;

    /** What a piece of work takes: `levels` is its worth (what FE is counted by), the rest is what leaves the block. */
    public record Cost(int levels, int experience, int energy, int materials) {}

    /** A craft or an enchant that can be done (`cost` and what comes out), or why not. */
    public record Plan(@Nullable ItemStack result, @Nullable Cost cost, @Nullable String problem) {
        static Plan no(String problem) {
            return new Plan(null, null, problem);
        }

        public boolean ok() {
            return problem == null;
        }
    }

    /** Experience points a player needs to stand at `level` from nothing, by vanilla's three steps. */
    public static int pointsAt(int level) {
        if (level <= 16) return level * level + 6 * level;
        if (level <= 31) return (int) (2.5 * level * level - 40.5 * level + 360);
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }

    private static Cost cost(int levels, int points, int materials) {
        return new Cost(levels, points * HiveConfig.ENERGIZED_XP_MB_PER_POINT.get(), levels * HiveConfig.ENERGIZED_FE_PER_LEVEL.get(), materials);
    }

    /** The first thing in the way of paying `cost`, or null when the block has it all. */
    @Nullable
    private static String cannotPay(EnergizedBlockEntity block, Cost cost) {
        if (!block.slots().getStackInSlot(EnergizedBlockEntity.OUTPUT).isEmpty()) return "The output is not empty";
        if (block.experience().getFluidAmount() < cost.experience()) {
            return "Needs " + cost.experience() + " mB of liquid experience, has " + block.experience().getFluidAmount();
        }
        if (block.energy().getEnergyStored() < cost.energy()) return "Needs " + cost.energy() + " FE, has " + block.energy().getEnergyStored();
        return null;
    }

    private static void pay(EnergizedBlockEntity block, Cost cost) {
        block.experience().drain(cost.experience(), IFluidHandler.FluidAction.EXECUTE);
        block.spendEnergy(cost.energy());
    }

    // the anvil

    /** An anvil screen holding the block's two items and name, with what it would make. */
    private record AnvilJob(Plan plan, @Nullable AnvilMenu menu, @Nullable FakePlayer player) {}

    private static AnvilJob anvil(EnergizedBlockEntity block) {
        if (!(block.getLevel() instanceof ServerLevel level)) return new AnvilJob(Plan.no("Not in a world"), null, null);
        ItemStack left = block.slots().getStackInSlot(EnergizedBlockEntity.LEFT);
        ItemStack top = block.slots().getStackInSlot(EnergizedBlockEntity.TOP);
        if (left.isEmpty()) return new AnvilJob(Plan.no("Nothing on the left to work on"), null, null);

        FakePlayer nobody = FakePlayerFactory.getMinecraft(level);
        AnvilMenu anvil = new AnvilMenu(0, nobody.getInventory(), ContainerLevelAccess.create(level, block.getBlockPos()));
        anvil.getSlot(AnvilMenu.INPUT_SLOT).set(left.copy());
        anvil.getSlot(AnvilMenu.ADDITIONAL_SLOT).set(top.copy());
        // an anvil given no name takes a name away; no name here means the item keeps the one it has
        anvil.setItemName(block.name().isEmpty() ? left.getHoverName().getString() : block.name());
        ItemStack result = anvil.getSlot(AnvilMenu.RESULT_SLOT).getItem().copy();
        int levels = anvil.getCost();
        if (result.isEmpty() || levels <= 0) {
            String why = levels >= TOO_EXPENSIVE ? "Too expensive: " + levels + " levels, an anvil stops at " + (TOO_EXPENSIVE - 1)
                    : top.isEmpty() && block.name().isEmpty() ? "Nothing on top and no name set: nothing to do"
                    : "An anvil makes nothing of these";
            return new AnvilJob(Plan.no(why), null, null);
        }
        // as an anvil takes it: so many of a repair material, else the whole top stack (none when only renaming)
        int used = anvil.repairItemCountCost > 0 ? anvil.repairItemCountCost : top.getCount();
        Cost cost = cost(levels, pointsAt(levels), used);
        return new AnvilJob(new Plan(result, cost, cannotPay(block, cost)), anvil, nobody);
    }

    /** What the anvil would make of its two items and its name, and for how much; nothing changes. */
    public static Plan planCraft(EnergizedBlockEntity block) {
        return anvil(block).plan();
    }

    /** Does it: the price is paid, the result goes to the output, and the inputs are left as an anvil leaves them. */
    public static Plan craft(EnergizedBlockEntity block) {
        AnvilJob job = anvil(block);
        if (!job.plan().ok()) return job.plan();
        ItemStack result = job.plan().result();
        pay(block, job.plan().cost());
        job.menu().getSlot(AnvilMenu.RESULT_SLOT).onTake(job.player(), result.copy());
        block.slots().setStackInSlot(EnergizedBlockEntity.LEFT, job.menu().getSlot(AnvilMenu.INPUT_SLOT).getItem().copy());
        block.slots().setStackInSlot(EnergizedBlockEntity.TOP, job.menu().getSlot(AnvilMenu.ADDITIONAL_SLOT).getItem().copy());
        block.slots().setStackInSlot(EnergizedBlockEntity.OUTPUT, result);
        return job.plan();
    }

    // the enchanting table

    /** The highest level the table enchants at where it stands: 8 bare, 30 with fifteen bookshelves. */
    public static int maxEnchantLevel(EnergizedBlockEntity block) {
        if (block.getLevel() == null) return BARE_LEVEL;
        float power = 0;
        BlockPos pos = block.getBlockPos();
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (EnchantingTableBlock.isValidBookShelf(block.getLevel(), pos, offset)) {
                power += block.getLevel().getBlockState(pos.offset(offset)).getEnchantPowerBonus(block.getLevel(), pos.offset(offset));
            }
        }
        power = Math.max(0, Math.min(FULL_POWER, power));
        return BARE_LEVEL + (int) ((MAX_LEVEL - BARE_LEVEL) * power / FULL_POWER);
    }

    /** What enchanting at `level` takes; the plan has no result, which is drawn when it is done. */
    public static Plan planEnchant(EnergizedBlockEntity block, int level) {
        int max = maxEnchantLevel(block);
        if (level < 1 || level > max) return Plan.no("Level must be 1 to " + max + " here, got " + level);
        ItemStack left = block.slots().getStackInSlot(EnergizedBlockEntity.LEFT);
        if (left.isEmpty()) return Plan.no("Nothing on the left to enchant");
        if (!left.isEnchantable()) return Plan.no("That item cannot be enchanted (or is enchanted already)");
        int tier = (level + 9) / 10;
        Cost cost = cost(level, pointsAt(level) - pointsAt(level - tier), tier);
        int lapis = block.slots().getStackInSlot(EnergizedBlockEntity.TOP).getCount();
        if (lapis < tier) return new Plan(null, cost, "Needs " + tier + " lapis lazuli on top, has " + lapis);
        return new Plan(null, cost, cannotPay(block, cost));
    }

    /** Enchants the left item at `level`: it goes to the output enchanted, lapis and the price are spent. */
    public static Plan enchant(EnergizedBlockEntity block, int level) {
        Plan plan = planEnchant(block, level);
        if (!plan.ok()) return plan;
        ItemStack left = block.slots().getStackInSlot(EnergizedBlockEntity.LEFT);
        var random = block.getLevel().random;
        var enchantments = block.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getTag(EnchantmentTags.IN_ENCHANTING_TABLE);
        if (enchantments.isEmpty()) return new Plan(null, plan.cost(), "This world has no enchantments for a table");
        List<EnchantmentInstance> drawn = EnchantmentHelper.selectEnchantment(random, left, level, enchantments.get().stream());
        if (left.is(Items.BOOK) && drawn.size() > 1) drawn.remove(random.nextInt(drawn.size()));
        if (drawn.isEmpty()) return new Plan(null, plan.cost(), "No enchantment took at level " + level + "; nothing was spent");

        ItemStack result = left.getItem().applyEnchantments(left.copy(), drawn);
        ItemStack lapis = block.slots().getStackInSlot(EnergizedBlockEntity.TOP).copy();
        lapis.shrink(plan.cost().materials());
        pay(block, plan.cost());
        block.slots().setStackInSlot(EnergizedBlockEntity.LEFT, ItemStack.EMPTY);
        block.slots().setStackInSlot(EnergizedBlockEntity.TOP, lapis);
        block.slots().setStackInSlot(EnergizedBlockEntity.OUTPUT, result);
        return new Plan(result, plan.cost(), null);
    }

    // the brewing stand

    /**
     * A brew that can be done, or why not: `results` are the brewed bottles in the order of the
     * bottles they come from, `from` the left slots those are in, `energy` the FE it takes and
     * `powder` the blaze powder it burns (1 when the stand has no charge left, else 0).
     */
    public record Brew(List<ItemStack> results, List<Integer> from, int energy, int powder, @Nullable String problem) {
        static Brew no(String problem) {
            return new Brew(List.of(), List.of(), 0, 0, problem);
        }

        /** Whether there is anything to brew at all, paid for or not. */
        public boolean possible() {
            return !results.isEmpty();
        }

        public boolean ok() {
            return problem == null;
        }
    }

    /** What the stand would brew from its bottles and its ingredient, and for how much; nothing changes. */
    public static Brew planBrew(EnergizedBlockEntity block) {
        if (block.getLevel() == null) return Brew.no("Not in a world");
        PotionBrewing brewing = block.getLevel().potionBrewing();
        ItemStack ingredient = block.slots().getStackInSlot(EnergizedBlockEntity.INGREDIENT);
        if (ingredient.isEmpty()) return Brew.no("Nothing on top to brew with");
        List<ItemStack> results = new ArrayList<>();
        List<Integer> from = new ArrayList<>();
        boolean bottles = false;
        for (int slot = 0; slot < EnergizedBlockEntity.BOTTLES; slot++) {
            ItemStack bottle = block.slots().getStackInSlot(slot);
            if (bottle.isEmpty()) continue;
            bottles = true;
            if (!brewing.hasMix(bottle, ingredient)) continue;
            results.add(brewing.mix(ingredient, bottle.copy()));
            from.add(slot);
        }
        if (!bottles) return Brew.no("No bottles on the left to brew in");
        if (results.isEmpty()) return Brew.no("That ingredient does nothing to these bottles");
        int energy = HiveConfig.ENERGIZED_FE_PER_BREW.get();
        String problem = null;
        for (int slot = EnergizedBlockEntity.FIRST_RESULT; slot < EnergizedBlockEntity.FUEL; slot++) {
            if (!block.slots().getStackInSlot(slot).isEmpty()) problem = "The output is not empty";
        }
        int powder = block.fuel() > 0 ? 0 : 1;
        if (problem == null && powder > block.slots().getStackInSlot(EnergizedBlockEntity.FUEL).getCount()) problem = "Needs blaze powder for fuel (in from the back), has none";
        if (problem == null && block.energy().getEnergyStored() < energy) problem = "Needs " + energy + " FE, has " + block.energy().getEnergyStored();
        return new Brew(results, from, energy, powder, problem);
    }

    /** Does it: the FE is paid, a powder is burnt if the last one is spent, one ingredient is used, and the brewed bottles go from the left to the output. */
    public static Brew brew(EnergizedBlockEntity block) {
        Brew plan = planBrew(block);
        if (!plan.ok()) return plan;
        ItemStack ingredient = block.slots().getStackInSlot(EnergizedBlockEntity.INGREDIENT).copy();
        ItemStack left = ingredient.hasCraftingRemainingItem() ? ingredient.getCraftingRemainingItem() : ItemStack.EMPTY;
        ingredient.shrink(1);
        block.spendEnergy(plan.energy());
        if (plan.powder() > 0) {
            ItemStack powder = block.slots().getStackInSlot(EnergizedBlockEntity.FUEL).copy();
            powder.shrink(plan.powder());
            block.slots().setStackInSlot(EnergizedBlockEntity.FUEL, powder);
            block.setFuel(EnergizedBlockEntity.BREWS_PER_POWDER);
        }
        block.setFuel(block.fuel() - 1);
        block.slots().setStackInSlot(EnergizedBlockEntity.INGREDIENT, ingredient);
        for (int index = 0; index < plan.results().size(); index++) {
            block.slots().setStackInSlot(plan.from().get(index), ItemStack.EMPTY);
            block.slots().setStackInSlot(EnergizedBlockEntity.FIRST_RESULT + index, plan.results().get(index).copy());
        }
        if (!left.isEmpty()) Block.popResourceFromFace(block.getLevel(), block.getBlockPos(), net.minecraft.core.Direction.UP, left);
        // the sound of a brewing stand that has finished
        block.getLevel().levelEvent(1035, block.getBlockPos(), 0);
        return plan;
    }
}
