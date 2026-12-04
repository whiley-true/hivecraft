package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.turtle.Batteries;
import com.whileytrue.hivecraft.turtle.RechargerPeripheral;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.turtle.TurtleCommand;
import dan200.computercraft.api.turtle.TurtleCommandResult;
import dan200.computercraft.api.turtle.TurtleSide;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The recharging turtle: its recipe, real turtles swapping real CC: Battery batteries, and the recharger staying on. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RechargerTests {
    private RechargerTests() {}

    private static final String OURS = HiveKit.MOD_ID + ":recharger_turtle";
    private static final String FRESH = "{id:\"computercraft:turtle_advanced\",count:1}";

    private static ItemStack stack(HolderLookup.Provider registries, String snbt) throws Exception {
        CompoundTag tag = TagParser.parseTag(snbt);
        return ItemStack.parse(registries, tag).orElseThrow(() -> new IllegalStateException("not an item: " + snbt));
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    private static ItemStack battery(String tier, int energy) {
        ItemStack battery = item("cc_battery:battery_" + tier);
        Batteries.setEnergy(battery, energy);
        return battery;
    }

    private static Optional<RecipeHolder<CraftingRecipe>> craft(GameTestHelper helper, ItemStack... grid) {
        return helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(grid.length, 1, List.of(grid)), helper.getLevel());
    }

    private static boolean isOurs(Optional<RecipeHolder<CraftingRecipe>> found) {
        return found.isPresent() && found.get().id().toString().equals(OURS);
    }

    private static ItemStack rechargerTurtle(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack fresh = stack(registries, FRESH);
        ItemStack core = item("advancedperipherals:weak_automata_core");
        ItemStack battery = battery("diamond", 1234);
        var found = craft(helper, fresh, core, battery);
        helper.assertTrue(isOurs(found), "a new advanced turtle, a weak automata core and a diamond battery find the recipe: " + found.map(RecipeHolder::id));
        return found.get().value().assemble(CraftingInput.of(3, 1, List.of(fresh, core, battery)), registries);
    }

    private static ITurtleAccess place(GameTestHelper helper, ItemStack turtleItem, BlockPos where) throws Exception {
        helper.setBlock(where, Block.byItem(turtleItem.getItem()));
        BlockEntity turtle = helper.getBlockEntity(where);
        turtle.applyComponentsFromItemStack(turtleItem);
        return (ITurtleAccess) turtle.getClass().getMethod("getAccess").invoke(turtle);
    }

    @GameTest(template = "empty")
    public static void aNewAdvancedTurtleACoreAndADiamondBatteryMakeARechargingTurtle(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack made = rechargerTurtle(helper);
        CompoundTag saved = ((CompoundTag) made.save(registries)).getCompound("components");
        helper.assertTrue("hivecraft:recharger".equals(saved.getCompound("computercraft:right_turtle_upgrade").getString("id")), "the turtle carries the recharger: " + saved);
        helper.assertFalse(saved.contains("computercraft:left_turtle_upgrade"), "and its left side is free");
        helper.assertTrue(made.getHoverName().getString().contains("Recharging"), "and is named for it: " + made.getHoverName().getString());

        ItemStack fresh = stack(registries, FRESH);
        ItemStack core = item("advancedperipherals:weak_automata_core");
        ItemStack diamond = battery("diamond", 0);
        ItemStack used = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1,components:{\"computercraft:computer_id\":7}}");
        ItemStack normal = stack(registries, "{id:\"computercraft:turtle_normal\",count:1}");
        helper.assertTrue(isOurs(craft(helper, fresh, core, diamond)), "an empty battery will do");
        helper.assertFalse(isOurs(craft(helper, normal, core, diamond)), "a normal turtle is not an advanced one");
        helper.assertFalse(isOurs(craft(helper, used, core, diamond)), "a turtle that has been placed is not a new one");
        helper.assertFalse(isOurs(craft(helper, fresh, core, battery("gold", 0))), "a gold battery is not a diamond one");
        helper.assertFalse(isOurs(craft(helper, fresh, core, battery("netherite", 0))), "nor is a netherite one");
        helper.assertFalse(isOurs(craft(helper, fresh, diamond)), "the core is needed");
        helper.assertFalse(isOurs(craft(helper, made, core, diamond)), "a recharging turtle is not turned again");
        helper.succeed();
    }

    /** A recharging turtle under an ordinary turtle: flat battery out, charged battery in, and every way a swap is refused. */
    @GameTest(template = "empty")
    public static void aRechargingTurtleSwapsBatteries(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ITurtleAccess recharger = place(helper, rechargerTurtle(helper), new BlockPos(1, 1, 1));
        place(helper, stack(registries, "{id:\"computercraft:turtle_normal\",count:1}"), new BlockPos(1, 2, 1));
        BlockPos above = recharger.getPosition().above();
        BlockPos self = recharger.getPosition();
        BlockEntity worker = Batteries.deviceAt(helper.getLevel(), above);
        helper.assertTrue(worker != null, "CC: Battery knows the turtle above");
        Container inventory = recharger.getInventory();

        IPeripheral peripheral = recharger.getPeripheral(TurtleSide.RIGHT);
        helper.assertTrue(peripheral != null && "recharger".equals(peripheral.getType()), "the placed turtle has a recharger peripheral: " + peripheral);
        helper.assertTrue(RechargerPeripheral.target(recharger, "up").equals(above) && RechargerPeripheral.target(recharger, "self").equals(self), "up and self point where they say");

        helper.assertTrue("No battery to swap".equals(RechargerPeripheral.swap(recharger, above, 0)), "nothing in the slot, nothing in the turtle");
        inventory.setItem(0, new ItemStack(Items.COBBLESTONE));
        helper.assertTrue(String.valueOf(RechargerPeripheral.swap(recharger, above, 0)).contains("does not hold a battery"), "cobblestone is no battery");
        helper.assertTrue(String.valueOf(RechargerPeripheral.swap(recharger, self.north(), 0)).contains("No battery powered"), "nothing stands to the north");

        // Install: the worker has no battery and gets the charged one.
        inventory.setItem(0, battery("diamond", 500_000));
        helper.assertTrue(RechargerPeripheral.swap(recharger, above, 0) == null, "a battery goes into a turtle without one");
        helper.assertTrue(Batteries.energy(Batteries.installed(worker)) == 500_000 && inventory.getItem(0).isEmpty(), "it is in the turtle and gone from the slot");

        // Swap: a flat gold battery in the worker, a charged diamond one offered.
        Batteries.install(worker, battery("gold", 10));
        inventory.setItem(0, battery("diamond", 400_000));
        helper.assertTrue(RechargerPeripheral.swap(recharger, above, 0) == null, "a flat battery is swapped for a charged one");
        ItemStack now = Batteries.installed(worker);
        helper.assertTrue("diamond".equals(Batteries.describe(now).get("tier")) && Batteries.energy(now) == 400_000, "the worker runs on the diamond battery: " + Batteries.describe(now));
        ItemStack taken = inventory.getItem(0);
        helper.assertTrue(Batteries.isBattery(taken) && "gold".equals(Batteries.describe(taken).get("tier")) && Batteries.energy(taken) == 10 && taken.getCount() == 1,
                "the gold battery sits in the slot with its charge: " + taken);

        // From a stack: one goes in, the one taken out finds another slot; with no slot free nothing moves.
        ItemStack pair = battery("iron", 32_000);
        pair.setCount(2);
        inventory.setItem(0, pair);
        for (int i = 1; i < inventory.getContainerSize(); i++) inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        helper.assertTrue(String.valueOf(RechargerPeripheral.swap(recharger, above, 0)).contains("No space"), "a full inventory has no room for the battery taken out");
        helper.assertTrue(Batteries.energy(Batteries.installed(worker)) == 400_000 && inventory.getItem(0).getCount() == 2, "and nothing moved");
        inventory.setItem(5, ItemStack.EMPTY);
        helper.assertTrue(RechargerPeripheral.swap(recharger, above, 0) == null, "with a free slot the stack gives one");
        helper.assertTrue(inventory.getItem(0).getCount() == 1 && Batteries.energy(inventory.getItem(5)) == 400_000 && Batteries.energy(Batteries.installed(worker)) == 32_000,
                "one iron battery left, the diamond one in slot 6, the worker on iron");

        // Take out: an empty slot receives the worker's battery.
        inventory.setItem(7, ItemStack.EMPTY);
        helper.assertTrue(RechargerPeripheral.swap(recharger, above, 7) == null && Batteries.installed(worker).isEmpty() && Batteries.energy(inventory.getItem(7)) == 32_000,
                "an empty slot takes the battery out");

        // Itself.
        helper.assertTrue(RechargerPeripheral.swap(recharger, self, 5) == null, "it changes its own battery too");
        helper.assertTrue(Batteries.energy(Batteries.installed(Batteries.deviceAt(helper.getLevel(), self))) == 400_000 && inventory.getItem(5).isEmpty(), "the diamond battery is its own now");
        HiveKit.LOG.info("CHECKED: a recharging turtle swaps batteries");
        helper.succeed();
    }

    /** The upgrade moved onto a normal turtle (the turtle's screen allows that) swaps nothing. */
    @GameTest(template = "empty")
    public static void theRechargerOnlyWorksOnAnAdvancedTurtle(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack normal = stack(registries, "{id:\"computercraft:turtle_normal\",count:1,components:{\"computercraft:right_turtle_upgrade\":{id:\"hivecraft:recharger\"}}}");
        ITurtleAccess turtle = place(helper, normal, new BlockPos(1, 1, 1));
        turtle.getInventory().setItem(0, battery("diamond", 100));
        String refused = RechargerPeripheral.swap(turtle, turtle.getPosition(), 0);
        helper.assertTrue(String.valueOf(refused).contains("advanced turtle"), "a normal turtle is refused: " + refused);
        helper.succeed();
    }

    /** CC: Tweaked's creative tab (JEI's item list) and its made-up upgrade recipes know our upgrades on advanced turtles only. */
    @GameTest(template = "empty")
    public static void ourTurtlesAreAdvancedOnlyInTheLists(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        var addTurtle = Class.forName("dan200.computercraft.shared.ModRegistry").getDeclaredMethod("addTurtle",
                net.minecraft.world.item.CreativeModeTab.Output.class, Class.forName("dan200.computercraft.shared.turtle.items.TurtleItem"), HolderLookup.Provider.class);
        addTurtle.setAccessible(true);
        for (String kind : List.of("turtle_normal", "turtle_advanced")) {
            List<ItemStack> listed = new java.util.ArrayList<>();
            net.minecraft.world.item.CreativeModeTab.Output out = (stack, visibility) -> listed.add(stack);
            addTurtle.invoke(null, out, item("computercraft:" + kind).getItem(), registries);
            long ours = listed.stream().filter(com.whileytrue.hivecraft.turtle.OurTurtles::isOurs).count();
            helper.assertTrue(listed.size() > 3, kind + " is still listed with other upgrades: " + listed.size());
            helper.assertTrue(ours == (kind.equals("turtle_advanced") ? 2 : 0), kind + " lists " + ours + " of our turtles");
        }
        helper.assertTrue(com.whileytrue.hivecraft.turtle.OurTurtles.isOurs(rechargerTurtle(helper)), "a crafted recharging turtle is one of ours");
        helper.assertFalse(com.whileytrue.hivecraft.turtle.OurTurtles.isOurs(stack(registries, FRESH)), "a plain turtle is not");

        Object generator = Class.forName("dan200.computercraft.shared.integration.UpgradeRecipeGenerator")
                .getConstructor(java.util.function.Function.class, HolderLookup.Provider.class)
                .newInstance(java.util.function.Function.identity(), registries);
        var isUpgrade = generator.getClass().getMethod("isUpgrade", ItemStack.class);
        helper.assertTrue((boolean) isUpgrade.invoke(generator, new ItemStack(Items.DIAMOND_PICKAXE)), "a diamond pickaxe still has its made-up recipes");
        helper.assertFalse((boolean) isUpgrade.invoke(generator, new ItemStack(HiveKit.RECHARGER.get())), "the recharger has none");
        helper.assertFalse((boolean) isUpgrade.invoke(generator, new ItemStack(HiveKit.SILK_PICKAXE.get())), "nor has the silk pickaxe");
        HiveKit.LOG.info("CHECKED: our turtles are advanced only in the creative tab and the generated recipes");
        helper.succeed();
    }

    /** turtle.equipRight() leaves the recharger where it is. */
    @GameTest(template = "empty")
    public static void theRechargerStaysOn(GameTestHelper helper) throws Exception {
        var equip = Class.forName("dan200.computercraft.shared.turtle.core.TurtleEquipCommand").getConstructor(TurtleSide.class);
        ITurtleAccess turtle = place(helper, rechargerTurtle(helper), new BlockPos(1, 1, 1));
        TurtleCommandResult result = ((TurtleCommand) equip.newInstance(TurtleSide.RIGHT)).execute(turtle);
        helper.assertTrue(!result.isSuccess() && String.valueOf(result.getErrorMessage()).contains("cannot be taken off"), "equipRight is refused: " + result.getErrorMessage());
        ITurtleUpgrade still = turtle.getUpgrade(TurtleSide.RIGHT);
        helper.assertTrue(still != null && still.getCraftingItem().is(HiveKit.RECHARGER.get()), "the recharger is still on");
        helper.succeed();
    }

    /** In the turtle's screen neither of our upgrades comes out of its slot, and nothing goes on top of it. */
    @GameTest(template = "empty")
    public static void ourUpgradesAreLockedInTheScreen(GameTestHelper helper) throws Exception {
        var slotType = Class.forName("dan200.computercraft.shared.turtle.inventory.UpgradeSlot").getConstructor(
                Container.class, HolderLookup.Provider.class, TurtleSide.class, int.class, int.class, int.class);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        ItemStack modem = item("computercraft:wireless_modem_normal");
        for (ItemStack held : List.of(new ItemStack(HiveKit.RECHARGER.get()), new ItemStack(HiveKit.SILK_PICKAXE.get()))) {
            var holder = new net.minecraft.world.SimpleContainer(held);
            var slot = (net.minecraft.world.inventory.Slot) slotType.newInstance(holder, helper.getLevel().registryAccess(), TurtleSide.RIGHT, 0, 0, 0);
            helper.assertFalse(slot.mayPickup(player), held + " cannot be taken out");
            helper.assertFalse(slot.mayPlace(modem), "nothing swaps onto " + held);
        }
        var holder = new net.minecraft.world.SimpleContainer(modem.copy());
        var slot = (net.minecraft.world.inventory.Slot) slotType.newInstance(holder, helper.getLevel().registryAccess(), TurtleSide.RIGHT, 0, 0, 0);
        helper.assertTrue(slot.mayPickup(player), "a modem still comes out");
        helper.assertTrue(slot.mayPlace(new ItemStack(Items.DIAMOND_PICKAXE)), "and another upgrade still swaps onto it");
        HiveKit.LOG.info("CHECKED: our upgrades are locked in the turtle's screen");
        helper.succeed();
    }
}
