package com.whileytrue.hivecraft.hive;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;

/**
 * A shaped recipe that only a player's hand can make ({@code hivecraft:hand_crafted}; written as a
 * {@code minecraft:crafting_shaped} recipe is, and to recipe books it is one): it is found at a crafting
 * table a player works, and nowhere else (HandCraft). The HiveMind's four components are made this way, so
 * that the team whose player made one is known (HiveLands.crafted), and none comes out of a machine.
 * A crafting grid of another mod's, though a player works it, finds no such recipe either: it is a
 * crafting table's.
 */
public final class HandCraftedRecipe extends ShapedRecipe {
    private final ShapedRecipePattern shape; // the game keeps these to itself: kept again here, to be written out
    private final ItemStack made;

    public HandCraftedRecipe(String group, CraftingBookCategory category, ShapedRecipePattern shape, ItemStack made, boolean showNotification) {
        super(group, category, shape, made, showNotification);
        this.shape = shape;
        this.made = made;
    }

    /** On a player's own game the recipe is always there to be read; what a grid makes is the server's to say. */
    @Override
    public boolean matches(CraftingInput input, Level level) {
        return (level.isClientSide || HandCraft.byHand()) && super.matches(input, level);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return HiveMind.HAND_CRAFTED.get();
    }

    public static final class Serializer implements RecipeSerializer<HandCraftedRecipe> {
        private static final MapCodec<HandCraftedRecipe> CODEC = RecordCodecBuilder.mapCodec(recipe -> recipe.group(
                Codec.STRING.optionalFieldOf("group", "").forGetter(HandCraftedRecipe::getGroup),
                CraftingBookCategory.CODEC.fieldOf("category").orElse(CraftingBookCategory.MISC).forGetter(HandCraftedRecipe::category),
                ShapedRecipePattern.MAP_CODEC.forGetter(one -> one.shape),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(one -> one.made),
                Codec.BOOL.optionalFieldOf("show_notification", true).forGetter(HandCraftedRecipe::showNotification)
        ).apply(recipe, HandCraftedRecipe::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, HandCraftedRecipe> STREAM_CODEC = StreamCodec.of(
                (buffer, recipe) -> {
                    buffer.writeUtf(recipe.getGroup());
                    buffer.writeEnum(recipe.category());
                    ShapedRecipePattern.STREAM_CODEC.encode(buffer, recipe.shape);
                    ItemStack.STREAM_CODEC.encode(buffer, recipe.made);
                    buffer.writeBoolean(recipe.showNotification());
                },
                buffer -> {
                    String group = buffer.readUtf();
                    CraftingBookCategory category = buffer.readEnum(CraftingBookCategory.class);
                    ShapedRecipePattern shape = ShapedRecipePattern.STREAM_CODEC.decode(buffer);
                    ItemStack made = ItemStack.STREAM_CODEC.decode(buffer);
                    return new HandCraftedRecipe(group, category, shape, made, buffer.readBoolean());
                });

        @Override
        public MapCodec<HandCraftedRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, HandCraftedRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
