package com.whileytrue.hivecraft.recipe;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.whileytrue.hivecraft.HiveKit;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.common.crafting.ICustomIngredient;
import net.neoforged.neoforge.common.crafting.IngredientType;

/**
 * A recipe ingredient: this item, carrying this enchantment at any level, whatever else is on it.
 * (NeoForge's own components ingredient wants the whole enchantment list to match, so a pickaxe
 * with silk touch and unbreaking would not pass for one with silk touch.)
 *
 * <pre>{"type": "hivecraft:enchanted", "item": "minecraft:diamond_pickaxe", "enchantment": "minecraft:silk_touch"}</pre>
 */
public record EnchantedIngredient(Item item, Holder<Enchantment> enchantment) implements ICustomIngredient {
    public static final MapCodec<EnchantedIngredient> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
            BuiltInRegistries.ITEM.byNameCodec().fieldOf("item").forGetter(EnchantedIngredient::item),
            Enchantment.CODEC.fieldOf("enchantment").forGetter(EnchantedIngredient::enchantment)
    ).apply(fields, EnchantedIngredient::new));

    @Override
    public boolean test(ItemStack stack) {
        return stack.is(item) && stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).getLevel(enchantment) > 0;
    }

    /** What recipe viewers show: the item with just this enchantment. */
    @Override
    public Stream<ItemStack> getItems() {
        ItemStack example = new ItemStack(item);
        example.enchant(enchantment, 1);
        return Stream.of(example);
    }

    @Override
    public boolean isSimple() {
        return false;
    }

    @Override
    public IngredientType<?> getType() {
        return HiveKit.ENCHANTED_INGREDIENT.get();
    }
}
