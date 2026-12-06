package com.whileytrue.hivecraft.camera;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.Tags;

/**
 * The three ways a camera and its stick are put together, taken apart and made longer ({@link Cameras}).
 * Each has to carry the stick's length over, which a recipe written as a file cannot, so they are worked
 * out here; the three files in data/hivecraft/recipe only name which.
 */
public final class CameraRecipe extends CustomRecipe {
    public enum Kind { ON_STICK, OFF_STICK, LONGER }

    private final Kind kind;

    public CameraRecipe(Kind kind, CraftingBookCategory category) {
        super(category);
        this.kind = kind;
    }

    /** What is in the grid: the camera, the thing with a stick, how many wooden sticks, and whether anything else is. */
    private record Grid(ItemStack camera, ItemStack sticked, int rods, int others, int slot) {
        static Grid of(CraftingInput input) {
            ItemStack camera = ItemStack.EMPTY, sticked = ItemStack.EMPTY;
            int rods = 0, others = 0, slot = -1;
            for (int each = 0; each < input.size(); each++) {
                ItemStack stack = input.getItem(each);
                if (stack.isEmpty()) continue;
                if (stack.is(Cameras.DIGITAL_CAMERA.get()) && camera.isEmpty()) {
                    camera = stack;
                } else if (Cameras.hasStick(stack) && sticked.isEmpty()) {
                    sticked = stack;
                    slot = each;
                } else if (stack.is(Tags.Items.RODS_WOODEN)) {
                    rods++;
                } else {
                    others++;
                }
            }
            return new Grid(camera, sticked, rods, others, slot);
        }
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        Grid grid = Grid.of(input);
        if (grid.others() > 0) return false;
        return switch (this.kind) {
            case ON_STICK -> !grid.camera().isEmpty() && grid.sticked().is(Cameras.SELFIE_STICK.get()) && grid.rods() == 0;
            case OFF_STICK -> grid.camera().isEmpty() && grid.sticked().is(Cameras.SELFIE_CAMERA.get()) && grid.rods() == 0;
            case LONGER -> grid.camera().isEmpty() && !grid.sticked().isEmpty() && grid.rods() == 2 && Cameras.length(grid.sticked()) < Cameras.REACH.length;
        };
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        Grid grid = Grid.of(input);
        return switch (this.kind) {
            case ON_STICK -> Cameras.withLength(new ItemStack(Cameras.SELFIE_CAMERA.get()), Cameras.length(grid.sticked()));
            case OFF_STICK -> new ItemStack(Cameras.DIGITAL_CAMERA.get());
            case LONGER -> Cameras.withLength(grid.sticked().copyWithCount(1), Cameras.length(grid.sticked()) + 1);
        };
    }

    /** A selfie camera that comes apart leaves its stick in the grid, as long as it was. */
    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> left = super.getRemainingItems(input);
        Grid grid = Grid.of(input);
        if (this.kind == Kind.OFF_STICK && grid.slot() >= 0) {
            left.set(grid.slot(), Cameras.withLength(new ItemStack(Cameras.SELFIE_STICK.get()), Cameras.length(grid.sticked())));
        }
        return left;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= (this.kind == Kind.OFF_STICK ? 1 : this.kind == Kind.ON_STICK ? 2 : 3);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return switch (this.kind) {
            case ON_STICK -> Cameras.ON_STICK.get();
            case OFF_STICK -> Cameras.OFF_STICK.get();
            case LONGER -> Cameras.LONGER.get();
        };
    }
}
