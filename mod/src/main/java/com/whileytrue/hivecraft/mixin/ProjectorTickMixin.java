package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.compat.ForceFieldLimits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts a projector's run time once each server tick, before the projector's own tick decides
 * whether its field stands (see {@link ForceFieldLimits}). Written against MFFS 5.4.44; required,
 * like {@link ForceFieldMachineMixin}.
 */
@Pseudo
@Mixin(targets = "dev.su5ed.mffs.blockentity.ProjectorBlockEntity", remap = false)
public abstract class ProjectorTickMixin {
    @Inject(method = "tickServer", at = @At("HEAD"), require = 1, remap = false)
    private void hivecraft$countRunTime(CallbackInfo info) {
        ForceFieldLimits.tick(this);
    }
}
