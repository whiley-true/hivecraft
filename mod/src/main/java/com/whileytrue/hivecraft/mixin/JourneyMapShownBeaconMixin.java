package com.whileytrue.hivecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** JourneyMap's waypoints are off for the player (JourneyMapStateMixin): none can be made, changed or
 *  listed. The waypoints set on the app's Map page are put in JourneyMap by this mod (client/WaypointShower)
 *  and are to be seen all the same. This is one of the four places JourneyMap asks whether waypoints are on
 *  before it shows any (the two lists the maps draw from, the mark on a map, the beacon in the world):
 *  here the answer is yes. Every place that makes or changes one still hears no. */
@Pseudo
@Mixin(targets = "journeymap.client.render.ingame.WaypointRenderer", remap = false)
public abstract class JourneyMapShownBeaconMixin {
    @ModifyExpressionValue(method = "canDrawWaypoint", remap = false, at = @At(value = "INVOKE", target = "Ljourneymap/client/InternalStateHandler;isWaypointsAllowed()Z", remap = false))
    private boolean hivecraft$shown(boolean allowed) {
        return true;
    }
}
