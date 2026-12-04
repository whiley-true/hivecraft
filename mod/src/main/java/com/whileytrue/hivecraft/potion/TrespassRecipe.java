package com.whileytrue.hivecraft.potion;

import com.mojang.serialization.MapCodec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;

/**
 * A shaped recipe that makes nothing unless the world's setup has the Potion of Trespass on
 * ({@link Trespass#craftable}). Written in a recipe file exactly as a shaped recipe is, under the type
 * {@code hivecraft:trespass_potion}. Whatever crafts asks the recipe whether it matches, so the rule holds
 * at a crafting table, in a crafter and in any mod's machine alike.
 */
public class TrespassRecipe extends ShapedRecipe {
    public TrespassRecipe(ShapedRecipe plain) {
        super(plain.getGroup(), plain.category(), plain.pattern, plain.result, plain.showNotification());
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return super.matches(input, level) && Trespass.craftable(level);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Trespass.RECIPE.get();
    }

    public static class Serializer implements RecipeSerializer<TrespassRecipe> {
        private static final MapCodec<TrespassRecipe> CODEC = ShapedRecipe.Serializer.CODEC.xmap(TrespassRecipe::new, recipe -> recipe);
        private static final StreamCodec<RegistryFriendlyByteBuf, TrespassRecipe> STREAM_CODEC =
                ShapedRecipe.Serializer.STREAM_CODEC.map(TrespassRecipe::new, recipe -> recipe);

        @Override
        public MapCodec<TrespassRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, TrespassRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
