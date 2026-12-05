package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.compat.PeripheralTargets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Advanced Peripherals resolves the far end of every item, fluid and chemical transfer in five
 * methods of its {@code BasePeripheral}. Each takes the target as its only string, and this
 * checks that string first (see {@link PeripheralTargets}).
 *
 * <p>Written against Advanced Peripherals 0.8.2a. Unlike the map changes in this package these are
 * not optional: {@code require} makes a version whose methods no longer match fail to patch, and
 * the mod says so in the log, as an error, each time a world starts
 * ({@link PeripheralTargets#patchApplied}), instead of leaving the door open unnoticed.
 * {@code @Pseudo}: without Advanced Peripherals installed there is nothing to patch.
 */
@Pseudo
@Mixin(targets = PeripheralTargets.AP_BASE, remap = false)
public abstract class BasePeripheralMixin {
    @ModifyVariable(method = {"getItemHandler", "getFluidHandler"},
            at = @At("HEAD"), argsOnly = true, require = 2, remap = false)
    private String hivecraft$refuseNetworkTarget(String target) {
        return PeripheralTargets.orRefuse(target);
    }

    @ModifyVariable(method = {"getItemHandlerOrNull", "getFluidHandlerOrNull", "getChemicalHandlerOrNull"},
            at = @At("HEAD"), argsOnly = true, require = 3, remap = false)
    private String hivecraft$noNetworkTarget(String target) {
        return PeripheralTargets.orNothing(target);
    }
}
