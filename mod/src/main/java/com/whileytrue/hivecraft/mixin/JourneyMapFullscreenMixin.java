package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JourneyMap's full map has a location finder: type an x and a z and the map moves there. A player could
 *  type 0, 0 and read their own position off the map, so here the finder does nothing. */
@Pseudo
@Mixin(targets = "journeymap.client.ui.fullscreen.Fullscreen", remap = false)
public abstract class JourneyMapFullscreenMixin {
    @Inject(method = "executeSearch", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noFinder(CallbackInfo info) {
        info.cancel();
    }
}
