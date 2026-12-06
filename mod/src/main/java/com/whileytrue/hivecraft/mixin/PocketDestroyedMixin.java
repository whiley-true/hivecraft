package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.world.PocketLimit;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A pocket computer that burns or is blown up where it lies is gone, and its player may craft another
 * ({@link PocketLimit}). An item that takes its last harm is discarded, as one that is picked up is, so
 * the game's own events cannot tell the two apart: this looks at the item right after the harm.
 */
@Mixin(ItemEntity.class)
public abstract class PocketDestroyedMixin {
    @Inject(method = "hurt", at = @At("RETURN"))
    private void hivecraft$pocketComputerGone(DamageSource source, float amount, CallbackInfoReturnable<Boolean> hurt) {
        ItemEntity item = (ItemEntity) (Object) this;
        if (item.isRemoved() && item.getServer() != null) PocketLimit.destroyed(item.getServer(), item.getItem());
    }
}
