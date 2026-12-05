package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.hive.HandCraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the game works out what a player's crafting grid makes (a crafting table's, or the four slots of
 * their own inventory), who that player is is known to the recipes ({@link HandCraft}): a recipe only a
 * player's hand can make (HandCraftedRecipe) is found then, and at no other time.
 */
@Mixin(CraftingMenu.class)
public abstract class CraftingMenuMixin {
    @Inject(method = "slotChangedCraftingGrid", at = @At("HEAD"))
    private static void hivecraft$aPlayerCrafts(AbstractContainerMenu menu, Level level, Player player, CraftingContainer grid, ResultContainer result,
            RecipeHolder<CraftingRecipe> recipe, CallbackInfo info) {
        HandCraft.begin(player);
    }

    @Inject(method = "slotChangedCraftingGrid", at = @At("RETURN"))
    private static void hivecraft$done(AbstractContainerMenu menu, Level level, Player player, CraftingContainer grid, ResultContainer result,
            RecipeHolder<CraftingRecipe> recipe, CallbackInfo info) {
        HandCraft.end();
    }
}
