package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Region line a player can put under JourneyMap's minimap gives the region's x and z, which is a
 *  position to within 512 blocks. JourneyMap's own switch leaves it; here it is blank. */
@Pseudo
@Mixin(targets = "journeymap.client.data.WorldData", remap = false)
public abstract class JourneyMapWorldDataMixin {
    @Inject(method = "getRegion", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$noRegion(CallbackInfoReturnable<String> info) {
        info.setReturnValue("");
    }
}
