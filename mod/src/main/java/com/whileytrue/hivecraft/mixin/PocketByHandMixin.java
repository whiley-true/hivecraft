package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.world.PocketLimit;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A pocket computer is made, and used up, by a player's hand alone ({@link PocketLimit#byHandOnly}): whatever
 * else asks the game what a recipe makes (a crafter block, a turtle, an autocrafter, a mechanical crafter)
 * is told there is no recipe that makes one or takes one. So every pocket computer has a player who made
 * it, and none goes into a machine's recipe without the game seeing whose it was.
 */
@Mixin(RecipeManager.class)
public abstract class PocketByHandMixin {
    @Inject(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/RecipeHolder;)Ljava/util/Optional;",
            at = @At("RETURN"), cancellable = true)
    private void hivecraft$noPocketRecipeForAMachine(RecipeType<?> type, RecipeInput input, Level level, RecipeHolder<?> last, CallbackInfoReturnable<Optional<RecipeHolder<?>>> found) {
        Optional<RecipeHolder<?>> recipe = found.getReturnValue();
        if (recipe.isPresent() && PocketLimit.byHandOnly(input, recipe.get(), level)) found.setReturnValue(Optional.empty());
    }

    @Inject(method = "getRecipesFor", at = @At("RETURN"), cancellable = true)
    private void hivecraft$noPocketRecipesForAMachine(RecipeType<?> type, RecipeInput input, Level level, CallbackInfoReturnable<List<RecipeHolder<?>>> found) {
        List<RecipeHolder<?>> recipes = found.getReturnValue();
        if (recipes.stream().anyMatch(recipe -> PocketLimit.byHandOnly(input, recipe, level))) {
            found.setReturnValue(recipes.stream().filter(recipe -> !PocketLimit.byHandOnly(input, recipe, level)).toList());
        }
    }
}
