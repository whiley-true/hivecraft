package com.whileytrue.hivecraft.hive;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** A HiveMind module: an item that cannot be placed. Its tooltip says what it is for and which casing it is built on. */
public class HiveModuleItem extends Item {
    private final HiveModule module;

    public HiveModuleItem(HiveModule module, Properties properties) {
        super(properties);
        this.module = module;
    }

    public HiveModule module() {
        return module;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(getDescriptionId() + ".info").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(module.advanced() ? "hivecraft.module.advanced" : "hivecraft.module.basic")
                .withStyle(module.advanced() ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY));
    }
}
