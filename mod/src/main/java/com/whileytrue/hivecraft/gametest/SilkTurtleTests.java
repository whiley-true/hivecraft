package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.turtle.TurtleCommand;
import dan200.computercraft.api.turtle.TurtleCommandResult;
import dan200.computercraft.api.turtle.TurtleSide;
import dan200.computercraft.api.turtle.TurtleVerb;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The silk mining turtle: its recipe, a real turtle digging with what the recipe makes, and the pickaxe staying on. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SilkTurtleTests {
    private SilkTurtleTests() {}

    private static final String OURS = HiveKit.MOD_ID + ":silk_turtle";

    private static ItemStack stack(HolderLookup.Provider registries, String snbt) throws Exception {
        CompoundTag tag = TagParser.parseTag(snbt);
        return ItemStack.parse(registries, tag).orElseThrow(() -> new IllegalStateException("not an item: " + snbt));
    }

    @SafeVarargs
    private static ItemStack pickaxe(HolderLookup.Provider registries, ResourceKey<Enchantment>... enchantments) {
        ItemStack pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
        for (ResourceKey<Enchantment> key : enchantments) {
            Holder<Enchantment> enchantment = registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
            pickaxe.enchant(enchantment, 1);
        }
        return pickaxe;
    }

    private static Optional<RecipeHolder<CraftingRecipe>> craft(GameTestHelper helper, ItemStack... grid) {
        return helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(grid.length, 1, List.of(grid)), helper.getLevel());
    }

    private static boolean isOurs(Optional<RecipeHolder<CraftingRecipe>> found) {
        return found.isPresent() && found.get().id().toString().equals(OURS);
    }

    private static ItemStack silkTurtle(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack fresh = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1}");
        ItemStack pickaxe = pickaxe(registries, Enchantments.SILK_TOUCH);
        var found = craft(helper, fresh, pickaxe);
        helper.assertTrue(isOurs(found), "a new advanced turtle and a silk touch pickaxe find the recipe: " + found.map(RecipeHolder::id));
        return found.get().value().assemble(CraftingInput.of(2, 1, List.of(fresh, pickaxe)), registries);
    }

    @GameTest(template = "empty")
    public static void aNewAdvancedTurtleAndASilkTouchPickaxeMakeASilkTurtle(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack made = silkTurtle(helper);
        CompoundTag tool = ((CompoundTag) made.save(registries)).getCompound("components").getCompound("computercraft:right_turtle_upgrade");
        helper.assertTrue("hivecraft:silk_pickaxe".equals(tool.getString("id")), "the turtle carries the silk pickaxe: " + tool);
        helper.assertTrue(tool.getCompound("components").getCompound("minecraft:enchantments").getCompound("levels").getInt("minecraft:silk_touch") == 1,
                "with silk touch on it: " + tool);
        helper.assertTrue(made.getHoverName().getString().contains("Silk Mining"), "and is named for it: " + made.getHoverName().getString());

        ItemStack fresh = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1}");
        ItemStack used = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1,components:{\"computercraft:computer_id\":7}}");
        ItemStack mining = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1,components:{\"computercraft:right_turtle_upgrade\":{id:\"minecraft:diamond_pickaxe\"}}}");
        ItemStack normal = stack(registries, "{id:\"computercraft:turtle_normal\",count:1}");
        ItemStack silk = pickaxe(registries, Enchantments.SILK_TOUCH);
        helper.assertTrue(isOurs(craft(helper, fresh, pickaxe(registries, Enchantments.SILK_TOUCH, Enchantments.UNBREAKING))), "other enchantments beside silk touch do not matter");
        helper.assertFalse(isOurs(craft(helper, used, silk)), "a turtle that has been placed (it has an id) is not a new one");
        helper.assertFalse(isOurs(craft(helper, mining, silk)), "nor is one that already has a tool");
        helper.assertFalse(isOurs(craft(helper, normal, silk)), "a normal turtle is not an advanced one");
        helper.assertFalse(isOurs(craft(helper, fresh, pickaxe(registries))), "a plain pickaxe makes an ordinary mining turtle, not this");
        helper.assertFalse(isOurs(craft(helper, fresh, pickaxe(registries, Enchantments.FORTUNE))), "fortune is not silk touch");
        helper.assertFalse(isOurs(craft(helper, made, silk)), "a silk turtle is not turned again");
        helper.succeed();
    }

    /** A real turtle placed from the crafted item digs stone and glass and gets stone and glass; an ordinary mining turtle gets cobblestone. */
    @GameTest(template = "empty")
    public static void aSilkTurtleDigsWithSilkTouch(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemStack mining = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1,components:{\"computercraft:right_turtle_upgrade\":{id:\"minecraft:diamond_pickaxe\"}}}");
        Container plain = dig(helper, mining, new BlockPos(0, 1, 0), Blocks.STONE);
        helper.assertTrue(holds(plain, Items.COBBLESTONE) && !holds(plain, Items.STONE), "an ordinary mining turtle gets cobblestone: " + contents(plain));

        ItemStack silk = silkTurtle(helper);
        Container stone = dig(helper, silk, new BlockPos(2, 1, 0), Blocks.STONE);
        helper.assertTrue(holds(stone, Items.STONE) && !holds(stone, Items.COBBLESTONE), "a silk turtle gets the stone itself: " + contents(stone));
        Container glass = dig(helper, silk, new BlockPos(2, 1, 2), Blocks.GLASS);
        helper.assertTrue(holds(glass, Items.GLASS), "and the glass: " + contents(glass));
        HiveKit.LOG.info("CHECKED: a silk turtle digs with silk touch");
        helper.succeed();
    }

    /** turtle.equipRight() takes an ordinary pickaxe off, and leaves the silk one where it is. */
    @GameTest(template = "empty")
    public static void theSilkPickaxeStaysOn(GameTestHelper helper) throws Exception {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        var equip = Class.forName("dan200.computercraft.shared.turtle.core.TurtleEquipCommand").getConstructor(TurtleSide.class);

        ITurtleAccess silk = place(helper, silkTurtle(helper), new BlockPos(0, 1, 0));
        for (TurtleSide side : TurtleSide.values()) {
            TurtleCommandResult result = ((TurtleCommand) equip.newInstance(side)).execute(silk);
            if (side == TurtleSide.RIGHT) {
                helper.assertTrue(!result.isSuccess() && String.valueOf(result.getErrorMessage()).contains("cannot be taken off"),
                        "equipRight is refused: " + result.getErrorMessage());
            } else {
                helper.assertFalse(String.valueOf(result.getErrorMessage()).contains("cannot be taken off"), "the empty side is left to CC: Tweaked");
            }
        }
        ITurtleUpgrade still = silk.getUpgrade(TurtleSide.RIGHT);
        helper.assertTrue(still != null && still.getCraftingItem().is(HiveKit.SILK_PICKAXE.get()), "the silk pickaxe is still on");

        ItemStack mining = stack(registries, "{id:\"computercraft:turtle_advanced\",count:1,components:{\"computercraft:right_turtle_upgrade\":{id:\"minecraft:diamond_pickaxe\"}}}");
        ITurtleAccess plain = place(helper, mining, new BlockPos(2, 1, 0));
        TurtleCommandResult result = ((TurtleCommand) equip.newInstance(TurtleSide.RIGHT)).execute(plain);
        helper.assertTrue(result.isSuccess() && plain.getUpgrade(TurtleSide.RIGHT) == null, "an ordinary pickaxe comes off as before: " + result.getErrorMessage());
        helper.succeed();
    }

    private static ITurtleAccess place(GameTestHelper helper, ItemStack turtleItem, BlockPos where) throws Exception {
        helper.setBlock(where, Block.byItem(turtleItem.getItem()));
        BlockEntity turtle = helper.getBlockEntity(where);
        turtle.applyComponentsFromItemStack(turtleItem);
        return (ITurtleAccess) turtle.getClass().getMethod("getAccess").invoke(turtle);
    }

    /** Places the turtle with `target` above it, has its right-hand tool dig up, and returns the turtle's inventory. */
    private static Container dig(GameTestHelper helper, ItemStack turtleItem, BlockPos where, Block target) throws Exception {
        ITurtleAccess access = place(helper, turtleItem, where);
        helper.setBlock(where.above(), target);
        ITurtleUpgrade tool = access.getUpgrade(TurtleSide.RIGHT);
        helper.assertTrue(tool != null, "the placed turtle has its tool on the right");
        TurtleCommandResult result = tool.useTool(access, TurtleSide.RIGHT, TurtleVerb.DIG, Direction.UP);
        helper.assertTrue(result.isSuccess(), "the turtle dug: " + result.getErrorMessage());
        helper.assertBlockPresent(Blocks.AIR, where.above());
        return access.getInventory();
    }

    private static boolean holds(Container inventory, Item item) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(item)) return true;
        }
        return false;
    }

    private static String contents(Container inventory) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (!inventory.getItem(i).isEmpty()) out.append(inventory.getItem(i)).append(' ');
        }
        return out.isEmpty() ? "(empty)" : out.toString().trim();
    }
}
