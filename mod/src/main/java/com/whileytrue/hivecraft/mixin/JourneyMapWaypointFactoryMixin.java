package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JourneyMap names a new waypoint after its x and z until the player types a name. Here the name it
 *  starts with is the word Waypoint. */
@Pseudo
@Mixin(targets = "journeymap.api.common.waypoint.WaypointFactoryImpl", remap = false)
public abstract class JourneyMapWaypointFactoryMixin {
    @Inject(method = "createName", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$plainName(CallbackInfoReturnable<String> info) {
        info.setReturnValue("Waypoint");
    }
}
