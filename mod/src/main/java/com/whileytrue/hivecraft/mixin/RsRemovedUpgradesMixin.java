package com.whileytrue.hivecraft.mixin;

import com.refinedmods.refinedstorage.common.api.upgrade.UpgradeItem;
import com.refinedmods.refinedstorage.common.upgrade.UpgradeContainer;
import com.whileytrue.hivecraft.world.RemovedBlocks;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Refined Storage's upgrades that are out of play: the autocrafting upgrade (hive_setup.js header point 22:
 * fitted to an exporter, constructor or interface it orders crafts itself, round the app) and the creative
 * range upgrade (endless wireless reach). Every upgrade slot in Refined Storage 2.0.9 is an UpgradeContainer:
 * here it takes neither (by hand, shift-click or a configuration card), and one fitted before counts as none,
 * so the block it sits in does not use it. The blocks ask for an upgrade only through {@code has}, which reads
 * {@code getAmount}. world/RemovedBlocks takes the items themselves out of inventories. {@code require} makes
 * a changed container fail at load.
 */
@Pseudo
@Mixin(value = UpgradeContainer.class, remap = false)
public abstract class RsRemovedUpgradesMixin {
    @Inject(method = "getAmount", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$fittedCountsAsNone(UpgradeItem item, CallbackInfoReturnable<Integer> cir) {
        if (RemovedBlocks.isRemovedUpgrade(item)) cir.setReturnValue(0);
    }

    @Inject(method = "canPlaceItem", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$notInASlot(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (RemovedBlocks.isRemovedUpgrade(stack.getItem())) cir.setReturnValue(false);
    }

    @Inject(method = "addUpgrade", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$notByCard(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (RemovedBlocks.isRemovedUpgrade(stack.getItem())) cir.setReturnValue(false);
    }
}
