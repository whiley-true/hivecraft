package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JourneyMap can put a waypoint, or any spot on the full map, into the chat box as text with its x, y
 *  and z. Here that text is empty. */
@Pseudo
@Mixin(targets = "journeymap.client.waypoint.ClientWaypointImpl", remap = false)
public abstract class JourneyMapWaypointMixin {
    @Inject(method = "toChatString(Ljourneymap/api/v2/common/waypoint/Waypoint;Z)Ljava/lang/String;", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$noChatText(CallbackInfoReturnable<String> info) {
        info.setReturnValue("");
    }
}
