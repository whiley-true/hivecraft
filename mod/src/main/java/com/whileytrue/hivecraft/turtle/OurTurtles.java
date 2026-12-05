package com.whileytrue.hivecraft.turtle;

import com.whileytrue.hivecraft.HiveKit;
import dan200.computercraft.api.upgrades.UpgradeData;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Telling the mod's own turtles (silk mining, recharging) and upgrades from everybody else's. Both
 * exist as advanced turtles only and only through their recipes, so CC: Tweaked's lists of "every
 * upgrade on every turtle" and other mods' turtle extras are told to leave them out.
 */
public final class OurTurtles {
    private OurTurtles() {}

    private static final ResourceLocation ADVANCED = ResourceLocation.fromNamespaceAndPath("computercraft", "turtle_advanced");
    private static final ResourceLocation[] SIDES = {
            ResourceLocation.fromNamespaceAndPath("computercraft", "left_turtle_upgrade"),
            ResourceLocation.fromNamespaceAndPath("computercraft", "right_turtle_upgrade"),
    };

    /** An upgrade this mod registered. */
    public static boolean isOurs(Holder<?> upgrade) {
        return upgrade.unwrapKey().map(key -> HiveKit.MOD_ID.equals(key.location().getNamespace())).orElse(false);
    }

    public static boolean isAdvancedTurtle(Item item) {
        return ADVANCED.equals(BuiltInRegistries.ITEM.getKey(item));
    }

    /** A turtle item carrying one of this mod's upgrades on either side. */
    public static boolean isOurs(ItemStack stack) {
        if (stack.isEmpty() || !"computercraft".equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace())) return false;
        for (ResourceLocation side : SIDES) {
            DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(side);
            if (type != null && stack.get(type) instanceof UpgradeData<?> upgrade && isOurs(upgrade.holder())) return true;
        }
        return false;
    }
}
