package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.HiveKit;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The two upgrade slots of a turtle's screen are locked while they hold the silk touch pickaxe or
 * the recharger, so a player cannot drag either off and put it on another turtle. Taking out
 * (click, shift-click, number key, drop) asks {@code mayPickup}; putting another item on top of
 * it, which swaps the two, only asks {@code mayPlace}, so both say no.
 *
 * <p>Written against CC: Tweaked 1.121.0; {@code require} makes a changed method fail at load.
 */
@Mixin(targets = "dan200.computercraft.shared.turtle.inventory.UpgradeSlot", remap = false)
public abstract class UpgradeSlotMixin extends Slot {
    private UpgradeSlotMixin(Container container, int slot, int x, int y) {
        super(container, slot, x, y);
    }

    private boolean hivecraft$locked() {
        ItemStack held = getItem();
        return held.is(HiveKit.SILK_PICKAXE.get()) || held.is(HiveKit.RECHARGER.get());
    }

    @Override
    public boolean mayPickup(Player player) {
        return !hivecraft$locked() && super.mayPickup(player);
    }

    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$keepFixedUpgrades(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (hivecraft$locked()) result.setReturnValue(false);
    }
}
