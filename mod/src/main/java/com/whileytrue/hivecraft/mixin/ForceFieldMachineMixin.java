package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.compat.ForceFieldLimits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Modular Force Field System asks its machines whether they are active in one place,
 * {@code FortronBlockEntity.isActive}: true when switched on or when a redstone signal is at the
 * block. A projector that is recharging or was breached answers no here, whatever the switch and
 * the redstone say (see {@link ForceFieldLimits}).
 *
 * <p>Written against MFFS 5.4.44. Not optional: {@code require} makes a version whose method no
 * longer matches fail to patch, and the mod says so in the log each time a world starts.
 */
@Pseudo
@Mixin(targets = "dev.su5ed.mffs.blockentity.FortronBlockEntity", remap = false)
public abstract class ForceFieldMachineMixin {
    @Inject(method = "isActive", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$notWhileLocked(CallbackInfoReturnable<Boolean> info) {
        if (ForceFieldLimits.locked(this)) info.setReturnValue(false);
    }
}
