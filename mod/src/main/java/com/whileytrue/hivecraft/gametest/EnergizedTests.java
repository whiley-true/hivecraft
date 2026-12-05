package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.energized.EnergizedBlock;
import com.whileytrue.hivecraft.energized.EnergizedBlockEntity;
import com.whileytrue.hivecraft.energized.EnergizedPeripheral;
import com.whileytrue.hivecraft.energized.EnergizedWork;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * The Energized Anvil, Energized Enchanting Table and Energized Brewing Stand: recipes, slots by
 * side, FE and liquid experience in, and the work they do for a computer (repair, rename, a book's
 * enchantments, enchanting at a level, brewing) with exactly its price taken, and every refusal
 * leaving things as they were.
 */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EnergizedTests {
    private EnergizedTests() {}

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    private static void recipe(GameTestHelper helper, String id, List<ItemStack> grid) {
        var made = helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, grid), helper.getLevel());
        helper.assertTrue(made.isPresent() && made.get().id().toString().equals(id), id + " is found: " + made.map(r -> r.id()));
    }

    /** One set down, with what reaches it from its left, top, right and front (as you look at its front), its FE and tank, and its peripheral. */
    private record Placed(EnergizedBlockEntity entity, IItemHandler left, IItemHandler top, IItemHandler right, IItemHandler front, IEnergyStorage power, IFluidHandler xp, IPeripheral peripheral) {}

    private static Placed place(GameTestHelper helper, BlockPos at, EnergizedBlock block) {
        helper.setBlock(at, block);
        BlockPos real = helper.absolutePos(at);
        EnergizedBlockEntity entity = helper.getBlockEntity(at);
        Direction facing = helper.getLevel().getBlockState(real).getValue(EnergizedBlock.FACING);
        var level = helper.getLevel();
        return new Placed(entity,
                level.getCapability(Capabilities.ItemHandler.BLOCK, real, facing.getClockWise()),
                level.getCapability(Capabilities.ItemHandler.BLOCK, real, Direction.UP),
                level.getCapability(Capabilities.ItemHandler.BLOCK, real, facing.getCounterClockWise()),
                level.getCapability(Capabilities.ItemHandler.BLOCK, real, facing),
                level.getCapability(Capabilities.EnergyStorage.BLOCK, real, Direction.DOWN),
                level.getCapability(Capabilities.FluidHandler.BLOCK, real, Direction.NORTH),
                level.getCapability(PeripheralCapability.get(), real, facing.getOpposite()));
    }

    /** Mob Grinding Utils' fluid XP, the pack's liquid experience; empty when that mod is not in the run. */
    private static Optional<Fluid> liquidXp() {
        return BuiltInRegistries.FLUID.getOptional(ResourceLocation.parse("mob_grinding_utils:fluid_xp"));
    }

    private static void fillXp(Placed placed, int mb) {
        placed.xp().fill(new FluidStack(liquidXp().orElseThrow(), mb), IFluidHandler.FluidAction.EXECUTE);
    }

    /** Gives `amount` FE, as a cable would: so much a go. */
    private static void fillPower(Placed placed, int amount) {
        while (amount > 0) {
            int took = placed.power().receiveEnergy(Math.min(amount, EnergizedBlockEntity.MAX_RECEIVE), false);
            if (took <= 0) return;
            amount -= took;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static int num(Map<String, Object> table, String key) {
        return ((Number) table.get(key)).intValue();
    }

    /** What a cost of `levels` levels and `points` points of experience should say, by the config. */
    private static boolean priced(Map<String, Object> cost, int levels, int points) {
        return num(cost, "levels") == levels && num(cost, "experience") == points * HiveConfig.ENERGIZED_XP_MB_PER_POINT.get()
                && num(cost, "energy") == levels * HiveConfig.ENERGIZED_FE_PER_LEVEL.get();
    }

    private static Holder<Enchantment> sharpness(GameTestHelper helper) {
        return helper.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
    }

    @GameTest(template = "empty")
    public static void theEnergizedAnvilHoldsItemsPowerAndAName(GameTestHelper helper) {
        if (ModList.get().isLoaded("advancedperipherals")) {
            recipe(helper, "hivecraft:energized_anvil", List.of(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.ANVIL), new ItemStack(Items.IRON_INGOT),
                    new ItemStack(Blocks.REDSTONE_BLOCK), item("advancedperipherals:peripheral_casing"), new ItemStack(Blocks.REDSTONE_BLOCK),
                    new ItemStack(Items.IRON_INGOT), item("computercraft:wired_modem"), new ItemStack(Items.IRON_INGOT)));
        } else {
            HiveKit.LOG.warn("NOT CHECKED: Advanced Peripherals is not in this run, so the Energized Anvil's recipe was not tried");
        }
        Placed anvil = place(helper, new BlockPos(1, 1, 1), HiveKit.ENERGIZED_ANVIL.get());
        helper.assertTrue(anvil.left() != null && anvil.top() != null && anvil.right() != null, "left, top and right each reach a slot");
        helper.assertTrue(anvil.front() == null, "the front reaches none");

        // left: the tool or armour, one of them; top: the book or material; right: out only
        helper.assertTrue(anvil.left().insertItem(0, new ItemStack(Items.DIRT), false).getCount() == 1, "dirt is no tool");
        helper.assertTrue(anvil.left().insertItem(0, new ItemStack(Items.IRON_PICKAXE), false).isEmpty(), "a pickaxe goes in on the left");
        helper.assertTrue(anvil.left().insertItem(0, new ItemStack(Items.IRON_PICKAXE), false).getCount() == 1, "one at a time");
        helper.assertTrue(anvil.left().extractItem(0, 1, false).isEmpty(), "a pipe does not take the tool back out");
        helper.assertTrue(anvil.top().insertItem(0, new ItemStack(Items.IRON_INGOT, 3), false).isEmpty(), "material goes in on top");
        helper.assertTrue(anvil.right().insertItem(0, new ItemStack(Items.IRON_INGOT), false).getCount() == 1, "nothing goes into the output");
        anvil.entity().slots().setStackInSlot(EnergizedBlockEntity.OUTPUT, new ItemStack(Items.DIAMOND_PICKAXE));
        helper.assertTrue(anvil.right().extractItem(0, 1, false).is(Items.DIAMOND_PICKAXE), "the output comes out on the right");

        helper.assertTrue(anvil.power() != null && anvil.power().receiveEnergy(5_000, false) == EnergizedBlockEntity.MAX_RECEIVE, "it takes FE, so much a go");
        helper.assertTrue(anvil.power().extractEnergy(100, false) == 0, "and gives none back");

        helper.assertTrue(anvil.peripheral() instanceof EnergizedPeripheral.Anvil, "the anvil is a peripheral: " + anvil.peripheral());
        EnergizedPeripheral.Anvil computer = (EnergizedPeripheral.Anvil) anvil.peripheral();
        helper.assertTrue(computer.getType().equals("energized_anvil"), "its type: " + computer.getType());
        helper.assertTrue(computer.getEnergy() == EnergizedBlockEntity.MAX_RECEIVE && computer.getEnergyCapacity() == EnergizedBlockEntity.CAPACITY, "it tells its FE: " + computer.getEnergy());
        var listed = computer.list();
        helper.assertTrue("minecraft:iron_pickaxe".equals(listed.get("left").get("name")) && Integer.valueOf(3).equals(listed.get("top").get("count")) && !listed.containsKey("output"), "list(): " + listed);
        try {
            helper.assertTrue(computer.getItemDetail("left") != null && computer.getItemDetail("output") == null, "getItemDetail by slot name");
        } catch (Exception e) {
            helper.fail("getItemDetail: " + e);
        }
        try {
            computer.setName(Optional.of("Old Faithful"));
        } catch (Exception e) {
            helper.fail("setName: " + e);
        }
        helper.assertTrue(computer.getName().equals("Old Faithful"), "it keeps a name: " + computer.getName());

        // an unworn pickaxe and iron: an anvil makes nothing of them, so there is no price and nothing moves
        Object[] crafted = computer.craft();
        helper.assertTrue(Boolean.FALSE.equals(crafted[0]) && String.valueOf(crafted[1]).contains("makes nothing"), "an unworn pickaxe and iron make nothing: " + Arrays.toString(crafted));
        helper.assertTrue(Boolean.FALSE.equals(computer.isReady()[0]) && computer.getCraftCost()[0] == null, "so it is not ready and has no price");
        helper.assertTrue(anvil.entity().slots().getStackInSlot(EnergizedBlockEntity.LEFT).is(Items.IRON_PICKAXE)
                && anvil.entity().slots().getStackInSlot(EnergizedBlockEntity.TOP).getCount() == 3, "and craft moved nothing");

        var saved = anvil.entity().saveWithoutMetadata(helper.getLevel().registryAccess());
        EnergizedBlockEntity again = new EnergizedBlockEntity(anvil.entity().getBlockPos(), anvil.entity().getBlockState());
        again.loadWithComponents(saved, helper.getLevel().registryAccess());
        helper.assertTrue(again.name().equals("Old Faithful") && again.energy().getEnergyStored() == EnergizedBlockEntity.MAX_RECEIVE
                && again.slots().getStackInSlot(EnergizedBlockEntity.TOP).getCount() == 3, "name, FE and items are kept with the block");
        HiveKit.LOG.info("CHECKED: the Energized Anvil takes a tool on the left and material on top, gives its output on the right, stores FE and a name");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theEnergizedAnvilRepairsRenamesAndAppliesBooks(GameTestHelper helper) {
        if (liquidXp().isEmpty()) {
            HiveKit.LOG.warn("NOT CHECKED: Mob Grinding Utils is not in this run, so the Energized Anvil had no experience to work with");
            helper.succeed();
            return;
        }
        Placed anvil = place(helper, new BlockPos(1, 1, 1), HiveKit.ENERGIZED_ANVIL.get());
        EnergizedPeripheral.Anvil computer = (EnergizedPeripheral.Anvil) anvil.peripheral();
        var slots = anvil.entity().slots();

        // a half-worn iron pickaxe and five iron ingots, and nothing to pay with
        ItemStack worn = new ItemStack(Items.IRON_PICKAXE);
        worn.setDamageValue(worn.getMaxDamage() / 2);
        helper.assertTrue(anvil.left().insertItem(0, worn, false).isEmpty(), "a worn pickaxe goes in on the left");
        helper.assertTrue(anvil.top().insertItem(0, new ItemStack(Items.IRON_INGOT, 5), false).isEmpty(), "five iron ingots go in on top");
        Map<String, Object> cost = map(computer.getCraftCost()[0]);
        int levels = num(cost, "levels");
        helper.assertTrue(levels >= 1 && num(cost, "materials") == 3, "a repair of half the pickaxe takes levels and three ingots: " + cost);
        helper.assertTrue(priced(cost, levels, EnergizedWork.pointsAt(levels)), "priced in experience and FE by its levels: " + cost);
        helper.assertTrue("minecraft:iron_pickaxe".equals(map(cost.get("result")).get("name")), "the cost says what it makes: " + cost.get("result"));
        helper.assertTrue(Boolean.FALSE.equals(cost.get("affordable")) && String.valueOf(cost.get("problem")).contains("liquid experience"), "an empty tank cannot pay: " + cost);
        Object[] refused = computer.craft();
        helper.assertTrue(Boolean.FALSE.equals(refused[0]) && slots.getStackInSlot(EnergizedBlockEntity.LEFT).is(Items.IRON_PICKAXE)
                && slots.getStackInSlot(EnergizedBlockEntity.TOP).getCount() == 5 && slots.getStackInSlot(EnergizedBlockEntity.OUTPUT).isEmpty(), "craft refuses and moves nothing: " + Arrays.toString(refused));
        fillXp(anvil, EnergizedBlockEntity.XP_CAPACITY);
        helper.assertTrue(String.valueOf(computer.craft()[1]).contains("FE"), "with experience but no FE it still cannot pay");

        // paid for, it is done: the pickaxe as new, two ingots left, exactly the price gone
        fillPower(anvil, 60_000);
        helper.assertTrue(Boolean.TRUE.equals(computer.isReady()[0]), "with experience and FE it is ready");
        int xpBefore = computer.getExperience();
        int feBefore = computer.getEnergy();
        Object[] done = computer.craft();
        helper.assertTrue(Boolean.TRUE.equals(done[0]), "craft: " + Arrays.toString(done));
        ItemStack repaired = slots.getStackInSlot(EnergizedBlockEntity.OUTPUT);
        helper.assertTrue(repaired.is(Items.IRON_PICKAXE) && repaired.getDamageValue() == 0, "the output is the pickaxe, repaired: " + repaired.getDamageValue());
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.LEFT).isEmpty() && slots.getStackInSlot(EnergizedBlockEntity.TOP).getCount() == 2, "the worn pickaxe and three ingots are used up");
        helper.assertTrue(xpBefore - computer.getExperience() == num(cost, "experience") && feBefore - computer.getEnergy() == num(cost, "energy"),
                "exactly the price is paid: " + (xpBefore - computer.getExperience()) + " mB, " + (feBefore - computer.getEnergy()) + " FE");

        // a name alone renames, and the next craft waits for the output to be taken
        slots.setStackInSlot(EnergizedBlockEntity.TOP, ItemStack.EMPTY);
        helper.assertTrue(anvil.left().insertItem(0, new ItemStack(Items.DIAMOND_SWORD), false).isEmpty(), "a sword goes in on the left");
        try {
            computer.setName(Optional.of("Old Faithful"));
        } catch (Exception e) {
            helper.fail("setName: " + e);
        }
        Object[] blocked = computer.craft();
        helper.assertTrue(Boolean.FALSE.equals(blocked[0]) && String.valueOf(blocked[1]).contains("output"), "a full output stops the next craft: " + Arrays.toString(blocked));
        helper.assertTrue(anvil.right().extractItem(0, 1, false).is(Items.IRON_PICKAXE), "the repaired pickaxe comes out on the right");
        Object[] renamed = computer.craft();
        helper.assertTrue(Boolean.TRUE.equals(renamed[0]) && "Old Faithful".equals(slots.getStackInSlot(EnergizedBlockEntity.OUTPUT).getHoverName().getString()), "a name alone renames: " + Arrays.toString(renamed));
        helper.assertTrue(num(map(renamed[1]), "materials") == 0, "and takes nothing from the top");
        anvil.right().extractItem(0, 1, false);

        // a book: its enchantment goes onto the sword, and the book is used up
        Holder<Enchantment> sharpness = sharpness(helper);
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        book.enchant(sharpness, 1);
        try {
            computer.setName(Optional.empty());
        } catch (Exception e) {
            helper.fail("setName: " + e);
        }
        helper.assertTrue(anvil.left().insertItem(0, new ItemStack(Items.IRON_SWORD), false).isEmpty(), "an iron sword goes in on the left");
        helper.assertTrue(anvil.top().insertItem(0, book, false).isEmpty(), "a Sharpness book goes in on top");
        Object[] applied = computer.craft();
        ItemStack sharpened = slots.getStackInSlot(EnergizedBlockEntity.OUTPUT);
        helper.assertTrue(Boolean.TRUE.equals(applied[0]) && EnchantmentHelper.getItemEnchantmentLevel(sharpness, sharpened) >= 1, "the sword gets Sharpness: " + Arrays.toString(applied));
        helper.assertTrue(sharpened.getHoverName().getString().equals(new ItemStack(Items.IRON_SWORD).getHoverName().getString()), "with no name set it keeps its own");
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.TOP).isEmpty(), "and the book is used up");
        anvil.right().extractItem(0, 1, false);

        // an anvil's "too expensive" holds: a worn sword already reworked many times
        ItemStack reworked = new ItemStack(Items.IRON_SWORD);
        reworked.setDamageValue(reworked.getMaxDamage() / 2);
        reworked.set(DataComponents.REPAIR_COST, 45);
        anvil.left().insertItem(0, reworked, false);
        anvil.top().insertItem(0, new ItemStack(Items.IRON_INGOT), false);
        Object[] dear = computer.getCraftCost();
        if (dear[0] == null) {
            helper.assertTrue(String.valueOf(dear[1]).contains("Too expensive"), "it is too expensive: " + Arrays.toString(dear));
            helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.LEFT).is(Items.IRON_SWORD), "and stays where it is");
        } else {
            // the pack lifts the cap: the tank holds enough for such work, and the anvil does it
            HiveKit.LOG.info("the pack lifts the anvil's level cap: a " + map(dear[0]).get("levels") + " level repair is priced");
            helper.assertTrue(Boolean.TRUE.equals(map(dear[0]).get("affordable")), "the tank and buffer hold enough for it: " + dear[0]);
            Object[] reworkedDone = computer.craft();
            helper.assertTrue(Boolean.TRUE.equals(reworkedDone[0]) && slots.getStackInSlot(EnergizedBlockEntity.OUTPUT).getDamageValue() < reworked.getDamageValue(), "and the anvil does it: " + Arrays.toString(reworkedDone));
        }
        HiveKit.LOG.info("CHECKED: the Energized Anvil repairs, renames and applies a book for its price in liquid experience and FE, and refuses what it cannot pay for");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theEnergizedEnchantingTableHoldsItemsAndPower(GameTestHelper helper) {
        if (ModList.get().isLoaded("advancedperipherals")) {
            recipe(helper, "hivecraft:energized_enchanting_table", List.of(new ItemStack(Items.DIAMOND), new ItemStack(Items.ENCHANTING_TABLE), new ItemStack(Items.DIAMOND),
                    new ItemStack(Blocks.REDSTONE_BLOCK), item("advancedperipherals:peripheral_casing"), new ItemStack(Blocks.REDSTONE_BLOCK),
                    new ItemStack(Items.OBSIDIAN), item("computercraft:wired_modem"), new ItemStack(Items.OBSIDIAN)));
        }
        Placed table = place(helper, new BlockPos(1, 1, 1), HiveKit.ENERGIZED_ENCHANTING_TABLE.get());
        helper.assertTrue(table.left().insertItem(0, new ItemStack(Items.DIRT), false).getCount() == 1, "dirt cannot be enchanted");
        helper.assertTrue(table.left().insertItem(0, new ItemStack(Items.BOOK, 4), false).getCount() == 3, "one book of four goes in on the left");
        helper.assertTrue(table.top().insertItem(0, new ItemStack(Items.IRON_INGOT), false).getCount() == 1, "only lapis goes in on top");
        helper.assertTrue(table.top().insertItem(0, new ItemStack(Items.LAPIS_LAZULI, 16), false).isEmpty(), "lapis does");
        helper.assertTrue(table.power().receiveEnergy(400, false) == 400, "it takes FE");

        helper.assertTrue(table.peripheral() instanceof EnergizedPeripheral.EnchantingTable, "the table is a peripheral: " + table.peripheral());
        EnergizedPeripheral.EnchantingTable computer = (EnergizedPeripheral.EnchantingTable) table.peripheral();
        helper.assertTrue(computer.getType().equals("energized_enchanting_table") && computer.getEnergy() == 400, "its type and FE");
        helper.assertTrue("minecraft:book".equals(computer.list().get("left").get("name")), "list(): " + computer.list());

        // experience comes in as a fluid: the pack's is Mob Grinding Utils' fluid XP
        helper.assertTrue(table.xp() != null && table.xp().fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE) == 0, "water is no experience");
        if (liquidXp().isPresent()) {
            helper.assertTrue(table.xp().fill(new FluidStack(liquidXp().get(), EnergizedBlockEntity.XP_CAPACITY + 1000), IFluidHandler.FluidAction.EXECUTE) == EnergizedBlockEntity.XP_CAPACITY, "fluid XP fills the tank and no further");
            helper.assertTrue(table.xp().drain(1000, IFluidHandler.FluidAction.EXECUTE).isEmpty(), "a pipe does not take it back out");
            helper.assertTrue(computer.getExperience() == EnergizedBlockEntity.XP_CAPACITY && "mob_grinding_utils:fluid_xp".equals(computer.getExperienceFluid()), "the computer is told: " + computer.getExperience() + " " + computer.getExperienceFluid());
            var saved = table.entity().saveWithoutMetadata(helper.getLevel().registryAccess());
            EnergizedBlockEntity again = new EnergizedBlockEntity(table.entity().getBlockPos(), table.entity().getBlockState());
            again.loadWithComponents(saved, helper.getLevel().registryAccess());
            helper.assertTrue(again.experience().getFluidAmount() == EnergizedBlockEntity.XP_CAPACITY, "the experience is kept with the block");
            Object[] enchanted = computer.enchant(Optional.empty());
            helper.assertTrue(Boolean.FALSE.equals(enchanted[0]) && String.valueOf(enchanted[1]).contains("FE"), "400 FE is not enough: " + Arrays.toString(enchanted));
            helper.assertTrue(computer.getExperience() == EnergizedBlockEntity.XP_CAPACITY && table.entity().slots().getStackInSlot(EnergizedBlockEntity.LEFT).is(Items.BOOK), "and nothing was spent or moved");
        } else {
            HiveKit.LOG.warn("NOT CHECKED: Mob Grinding Utils is not in this run, so no fluid XP was put in an energized block");
        }
        HiveKit.LOG.info("CHECKED: the Energized Enchanting Table takes an item on the left and lapis on top, stores FE and liquid experience and is a peripheral");
        helper.succeed();
    }

    @GameTest(template = "empty_wide")
    public static void theEnergizedEnchantingTableEnchantsByItsBookshelves(GameTestHelper helper) {
        if (liquidXp().isEmpty()) {
            HiveKit.LOG.warn("NOT CHECKED: Mob Grinding Utils is not in this run, so the Energized Enchanting Table had no experience to work with");
            helper.succeed();
            return;
        }
        BlockPos at = new BlockPos(2, 1, 2);
        Placed table = place(helper, at, HiveKit.ENERGIZED_ENCHANTING_TABLE.get());
        EnergizedPeripheral.EnchantingTable computer = (EnergizedPeripheral.EnchantingTable) table.peripheral();
        var slots = table.entity().slots();
        fillXp(table, EnergizedBlockEntity.XP_CAPACITY);
        fillPower(table, 50_000);

        // bare, it enchants up to level 8: a book at 8 is one lapis and one level's worth of points
        helper.assertTrue(computer.getMaxLevel() == EnergizedWork.BARE_LEVEL, "bare, it enchants up to level 8: " + computer.getMaxLevel());
        table.left().insertItem(0, new ItemStack(Items.BOOK), false);
        table.top().insertItem(0, new ItemStack(Items.LAPIS_LAZULI, 2), false);
        Map<String, Object> cost = map(computer.getEnchantCost(Optional.empty())[0]);
        helper.assertTrue(priced(cost, 8, EnergizedWork.pointsAt(8) - EnergizedWork.pointsAt(7)) && num(cost, "materials") == 1
                && Boolean.TRUE.equals(cost.get("affordable")), "level 8 costs: " + cost);
        Object[] outOfReach = computer.getEnchantCost(Optional.of(9));
        helper.assertTrue(outOfReach[0] == null && String.valueOf(outOfReach[1]).contains("1 to 8"), "level 9 is out of reach: " + Arrays.toString(outOfReach));
        int xpBefore = computer.getExperience();
        int feBefore = computer.getEnergy();
        Object[] done = computer.enchant(Optional.empty());
        ItemStack enchantedBook = slots.getStackInSlot(EnergizedBlockEntity.OUTPUT);
        helper.assertTrue(Boolean.TRUE.equals(done[0]) && enchantedBook.is(Items.ENCHANTED_BOOK)
                && !enchantedBook.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty(), "the book comes out enchanted: " + Arrays.toString(done));
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.LEFT).isEmpty() && slots.getStackInSlot(EnergizedBlockEntity.TOP).getCount() == 1, "the book and one lapis are used");
        helper.assertTrue(xpBefore - computer.getExperience() == num(cost, "experience") && feBefore - computer.getEnergy() == num(cost, "energy"), "exactly the price is paid");
        helper.assertTrue(table.right().extractItem(0, 1, false).is(Items.ENCHANTED_BOOK), "the enchanted book comes out on the right");

        // sixteen bookshelves round it, as a vanilla table has them: up to level 30, for three lapis
        for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (offset.getY() == 0) helper.setBlock(at.offset(offset), Blocks.BOOKSHELF);
        }
        helper.assertTrue(computer.getMaxLevel() == EnergizedWork.MAX_LEVEL, "with bookshelves round it, up to level 30: " + computer.getMaxLevel());
        table.left().insertItem(0, new ItemStack(Items.IRON_SWORD), false);
        Map<String, Object> dear = map(computer.getEnchantCost(Optional.of(30))[0]);
        helper.assertTrue(priced(dear, 30, EnergizedWork.pointsAt(30) - EnergizedWork.pointsAt(27)) && num(dear, "materials") == 3, "level 30 costs: " + dear);
        helper.assertTrue(Boolean.FALSE.equals(dear.get("affordable")) && String.valueOf(dear.get("problem")).contains("lapis"), "one lapis is not enough for it: " + dear);
        helper.assertTrue(Boolean.FALSE.equals(computer.enchant(Optional.of(30))[0]) && slots.getStackInSlot(EnergizedBlockEntity.LEFT).is(Items.IRON_SWORD), "so enchant refuses and moves nothing");
        table.top().insertItem(0, new ItemStack(Items.LAPIS_LAZULI, 2), false);
        xpBefore = computer.getExperience();
        feBefore = computer.getEnergy();
        Object[] sword = computer.enchant(Optional.of(30));
        ItemStack enchantedSword = slots.getStackInSlot(EnergizedBlockEntity.OUTPUT);
        helper.assertTrue(Boolean.TRUE.equals(sword[0]) && enchantedSword.is(Items.IRON_SWORD) && enchantedSword.isEnchanted(), "the sword comes out enchanted: " + Arrays.toString(sword));
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.TOP).isEmpty(), "and the three lapis are used");
        helper.assertTrue(xpBefore - computer.getExperience() == num(dear, "experience") && feBefore - computer.getEnergy() == num(dear, "energy"), "exactly the price is paid");

        // an enchanted sword cannot be enchanted again, so a pipe cannot put it back in
        ItemStack out = table.right().extractItem(0, 1, false);
        helper.assertTrue(table.left().insertItem(0, out, false).getCount() == 1, "an enchanted sword does not go back in");
        HiveKit.LOG.info("CHECKED: the Energized Enchanting Table enchants at a level its bookshelves allow, for lapis and its price in liquid experience and FE");
        helper.succeed();
    }

    private static ItemStack potion(Holder<Potion> of) {
        return PotionContents.createItemStack(Items.POTION, of);
    }

    private static boolean holds(ItemStack stack, net.minecraft.world.item.Item item, Holder<Potion> potion) {
        return stack.is(item) && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(potion);
    }

    @GameTest(template = "empty")
    public static void theEnergizedBrewingStandHoldsBottlesAnIngredientAndPower(GameTestHelper helper) {
        if (ModList.get().isLoaded("advancedperipherals")) {
            recipe(helper, "hivecraft:energized_brewing_stand", List.of(new ItemStack(Items.BLAZE_ROD), new ItemStack(Items.BREWING_STAND), new ItemStack(Items.BLAZE_ROD),
                    new ItemStack(Blocks.REDSTONE_BLOCK), item("advancedperipherals:peripheral_casing"), new ItemStack(Blocks.REDSTONE_BLOCK),
                    new ItemStack(Items.COBBLESTONE), item("computercraft:wired_modem"), new ItemStack(Items.COBBLESTONE)));
        } else {
            HiveKit.LOG.warn("NOT CHECKED: Advanced Peripherals is not in this run, so the Energized Brewing Stand's recipe was not tried");
        }
        Placed stand = place(helper, new BlockPos(1, 1, 1), HiveKit.ENERGIZED_BREWING_STAND.get());
        helper.assertTrue(stand.left() != null && stand.top() != null && stand.right() != null && stand.front() == null, "left, top and right each reach slots, the front none");
        IItemHandler back = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, stand.entity().getBlockPos(), stand.entity().getBlockState().getValue(EnergizedBlock.FACING).getOpposite());
        helper.assertTrue(back != null && back.getSlots() == 1, "the back reaches the fuel");
        helper.assertTrue(back.insertItem(0, new ItemStack(Items.COAL), false).getCount() == 1 && back.insertItem(0, new ItemStack(Items.BLAZE_POWDER, 5), false).isEmpty()
                && back.extractItem(0, 1, false).isEmpty(), "only blaze powder goes in at the back, and stays");
        helper.assertTrue(stand.left().getSlots() == 3 && stand.top().getSlots() == 1 && stand.right().getSlots() == 3, "three bottles, an ingredient, three outputs");
        helper.assertTrue(stand.xp() == null, "it has no tank: brewing costs no experience");

        // left: bottles, one a slot; top: what brews; right: out only
        helper.assertTrue(stand.left().insertItem(0, new ItemStack(Items.DIRT), false).getCount() == 1, "dirt is no bottle");
        helper.assertTrue(stand.left().insertItem(0, new ItemStack(Items.NETHER_WART), false).getCount() == 1, "nor is an ingredient");
        for (int slot = 0; slot < 3; slot++) {
            helper.assertTrue(stand.left().insertItem(slot, potion(Potions.WATER), false).isEmpty(), "a water bottle goes in on the left, slot " + slot);
        }
        helper.assertTrue(stand.left().extractItem(0, 1, false).isEmpty(), "a pipe does not take a bottle back out");
        helper.assertTrue(stand.top().insertItem(0, new ItemStack(Items.DIRT), false).getCount() == 1, "dirt brews nothing");
        helper.assertTrue(stand.top().insertItem(0, potion(Potions.WATER), false).getCount() == 1, "a bottle does not go on top");
        helper.assertTrue(stand.top().insertItem(0, new ItemStack(Items.NETHER_WART, 4), false).isEmpty(), "nether wart goes in on top");
        helper.assertTrue(stand.right().insertItem(0, potion(Potions.WATER), false).getCount() == 1, "nothing goes into the output");

        helper.assertTrue(stand.power() != null && stand.power().receiveEnergy(5_000, false) == EnergizedBlockEntity.MAX_RECEIVE, "it takes FE, so much a go");
        helper.assertTrue(stand.power().extractEnergy(100, false) == 0, "and gives none back");

        helper.assertTrue(stand.peripheral() instanceof EnergizedPeripheral.BrewingStand, "the stand is a peripheral: " + stand.peripheral());
        EnergizedPeripheral.BrewingStand computer = (EnergizedPeripheral.BrewingStand) stand.peripheral();
        helper.assertTrue(computer.getType().equals("energized_brewing_stand") && computer.getEnergy() == EnergizedBlockEntity.MAX_RECEIVE, "its type and FE");
        helper.assertTrue(Arrays.stream(computer.getClass().getMethods()).noneMatch(method -> method.getName().startsWith("getExperience")), "it has no experience to tell of");
        var listed = computer.list();
        helper.assertTrue("minecraft:potion".equals(listed.get("left1").get("name")) && listed.containsKey("left3") && Integer.valueOf(4).equals(listed.get("top").get("count"))
                && !listed.containsKey("output1") && Integer.valueOf(5).equals(listed.get("fuel").get("count")), "list(): " + listed);
        try {
            helper.assertTrue(computer.getItemDetail("left2") != null && computer.getItemDetail("output3") == null, "getItemDetail by slot name");
        } catch (Exception e) {
            helper.fail("getItemDetail: " + e);
        }
        try {
            computer.getItemDetail("left");
            helper.fail("left is no slot of a brewing stand");
        } catch (dan200.computercraft.api.lua.LuaException e) {
            helper.assertTrue(e.getMessage().contains("left1"), "an unknown slot name is refused with the names there are: " + e.getMessage());
        }

        var saved = stand.entity().saveWithoutMetadata(helper.getLevel().registryAccess());
        EnergizedBlockEntity again = new EnergizedBlockEntity(stand.entity().getBlockPos(), stand.entity().getBlockState());
        again.loadWithComponents(saved, helper.getLevel().registryAccess());
        helper.assertTrue(again.slots().getSlots() == 8 && again.slots().getStackInSlot(EnergizedBlockEntity.FUEL).getCount() == 5 && again.slots().getStackInSlot(EnergizedBlockEntity.INGREDIENT).getCount() == 4 && !again.slots().getStackInSlot(2).isEmpty()
                && again.energy().getEnergyStored() == EnergizedBlockEntity.MAX_RECEIVE, "bottles, ingredient, fuel and FE are kept with the block");
        HiveKit.LOG.info("CHECKED: the Energized Brewing Stand takes three bottles on the left, an ingredient on top and blaze powder at the back, gives on the right, stores FE and has no tank");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theEnergizedBrewingStandBrewsForAComputer(GameTestHelper helper) {
        BlockPos at = new BlockPos(1, 1, 1);
        Placed stand = place(helper, at, HiveKit.ENERGIZED_BREWING_STAND.get());
        EnergizedPeripheral.BrewingStand computer = (EnergizedPeripheral.BrewingStand) stand.peripheral();
        var slots = stand.entity().slots();
        int price = HiveConfig.ENERGIZED_FE_PER_BREW.get();

        // nothing in it, then bottles and an ingredient that does nothing to them
        helper.assertTrue(computer.getBrewCost()[0] == null && String.valueOf(computer.getBrewCost()[1]).contains("on top"), "nothing on top: " + Arrays.toString(computer.getBrewCost()));
        stand.top().insertItem(0, new ItemStack(Items.NETHER_WART, 2), false);
        helper.assertTrue(String.valueOf(computer.getBrewCost()[1]).contains("No bottles"), "no bottles: " + Arrays.toString(computer.getBrewCost()));
        stand.left().insertItem(0, potion(Potions.WATER), false);
        stand.left().insertItem(1, potion(Potions.WATER), false);
        stand.left().insertItem(2, potion(Potions.AWKWARD), false);

        // two water bottles and nether wart, the awkward potion left alone; no FE yet
        Map<String, Object> cost = map(computer.getBrewCost()[0]);
        helper.assertTrue(num(cost, "energy") == price && num(cost, "materials") == 1 && num(cost, "fuel") == 1 && ((List<?>) cost.get("results")).size() == 2, "a brew of two bottles costs: " + cost);
        helper.assertTrue(Boolean.FALSE.equals(cost.get("affordable")) && String.valueOf(cost.get("problem")).contains("blaze powder"), "with no blaze powder it cannot brew: " + cost);
        fillPower(stand, 3 * price);
        Object[] unfuelled = computer.brew();
        helper.assertTrue(Boolean.FALSE.equals(unfuelled[0]) && String.valueOf(unfuelled[1]).contains("blaze powder") && computer.getEnergy() == 3 * price
                && slots.getStackInSlot(EnergizedBlockEntity.INGREDIENT).getCount() == 2, "FE alone does not brew, and none is spent: " + Arrays.toString(unfuelled));
        stand.entity().spendEnergy(3 * price);
        slots.setStackInSlot(EnergizedBlockEntity.FUEL, new ItemStack(Items.BLAZE_POWDER, 2));
        cost = map(computer.getBrewCost()[0]);
        helper.assertTrue(Boolean.FALSE.equals(cost.get("affordable")) && String.valueOf(cost.get("problem")).contains("FE"), "with powder but no FE it cannot pay: " + cost);
        Object[] refused = computer.brew();
        helper.assertTrue(Boolean.FALSE.equals(refused[0]) && Boolean.FALSE.equals(computer.isReady()[0]) && holds(slots.getStackInSlot(0), Items.POTION, Potions.WATER)
                && slots.getStackInSlot(EnergizedBlockEntity.INGREDIENT).getCount() == 2 && slots.getStackInSlot(EnergizedBlockEntity.FIRST_RESULT).isEmpty(), "brew refuses and moves nothing: " + Arrays.toString(refused));
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.FUEL).getCount() == 2 && computer.getFuel() == 0, "and burns no powder");

        fillPower(stand, 3 * price);
        helper.assertTrue(Boolean.TRUE.equals(computer.isReady()[0]), "with FE it is ready");
        Object[] done = computer.brew();
        helper.assertTrue(Boolean.TRUE.equals(done[0]) && ((List<?>) map(done[1]).get("results")).size() == 2, "brew: " + Arrays.toString(done));
        helper.assertTrue(holds(slots.getStackInSlot(EnergizedBlockEntity.FIRST_RESULT), Items.POTION, Potions.AWKWARD) && holds(slots.getStackInSlot(EnergizedBlockEntity.FIRST_RESULT + 1), Items.POTION, Potions.AWKWARD)
                && slots.getStackInSlot(EnergizedBlockEntity.FIRST_RESULT + 2).isEmpty(), "two awkward potions are in the output");
        helper.assertTrue(slots.getStackInSlot(0).isEmpty() && slots.getStackInSlot(1).isEmpty() && holds(slots.getStackInSlot(2), Items.POTION, Potions.AWKWARD), "the water bottles are gone from the left, the awkward potion stayed");
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.INGREDIENT).getCount() == 1 && computer.getEnergy() == 2 * price, "one nether wart and exactly the price are spent: " + computer.getEnergy());
        helper.assertTrue(num(map(done[1]), "fuel") == 1 && slots.getStackInSlot(EnergizedBlockEntity.FUEL).getCount() == 1 && computer.getFuel() == EnergizedBlockEntity.BREWS_PER_POWDER - 1,
                "one blaze powder is burnt, good for nineteen more brews: " + computer.getFuel());

        // the next brew waits for the output to be taken; wart does nothing to an awkward potion
        stand.left().insertItem(0, potion(Potions.WATER), false);
        Object[] blocked = computer.brew();
        helper.assertTrue(Boolean.FALSE.equals(blocked[0]) && String.valueOf(blocked[1]).contains("output"), "a full output stops the next brew: " + Arrays.toString(blocked));
        helper.assertTrue(holds(stand.right().extractItem(0, 1, false), Items.POTION, Potions.AWKWARD) && holds(stand.right().extractItem(1, 1, false), Items.POTION, Potions.AWKWARD), "the potions come out on the right");
        slots.setStackInSlot(0, ItemStack.EMPTY);
        Object[] nothing = computer.getBrewCost();
        helper.assertTrue(nothing[0] == null && String.valueOf(nothing[1]).contains("does nothing"), "nether wart does nothing to an awkward potion: " + Arrays.toString(nothing));
        helper.assertTrue(Boolean.FALSE.equals(computer.brew()[0]) && computer.getEnergy() == 2 * price && slots.getStackInSlot(EnergizedBlockEntity.INGREDIENT).getCount() == 1, "so brew refuses and spends nothing");

        // dragon's breath makes a splash potion linger and leaves its bottle, thrown out on top
        slots.setStackInSlot(EnergizedBlockEntity.INGREDIENT, ItemStack.EMPTY);
        slots.setStackInSlot(2, ItemStack.EMPTY);
        helper.assertTrue(stand.left().insertItem(0, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.SWIFTNESS), false).isEmpty(), "a splash potion goes in on the left");
        helper.assertTrue(stand.top().insertItem(0, new ItemStack(Items.DRAGON_BREATH), false).isEmpty(), "dragon's breath goes in on top");
        Object[] lingering = computer.brew();
        helper.assertTrue(Boolean.TRUE.equals(lingering[0]) && holds(slots.getStackInSlot(EnergizedBlockEntity.FIRST_RESULT), Items.LINGERING_POTION, Potions.SWIFTNESS), "the splash potion lingers: " + Arrays.toString(lingering));
        helper.assertTrue(slots.getStackInSlot(EnergizedBlockEntity.INGREDIENT).isEmpty() && computer.getEnergy() == price, "the breath and the price are spent");
        helper.assertTrue(num(map(lingering[1]), "fuel") == 0 && slots.getStackInSlot(EnergizedBlockEntity.FUEL).getCount() == 1 && computer.getFuel() == EnergizedBlockEntity.BREWS_PER_POWDER - 2,
                "the powder already burning pays for it: " + computer.getFuel());
        helper.assertItemEntityPresent(Items.GLASS_BOTTLE, at, 2.0);
        HiveKit.LOG.info("CHECKED: the Energized Brewing Stand brews the bottles its ingredient does something to for its price in FE and blaze powder, leaves the others, and refuses what it cannot do or pay for");
        helper.succeed();
    }
}
