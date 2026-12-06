package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JourneyMap has switches of its own that a server sets and its admins can change. Here three of them
 *  are fixed.
 *
 *  Hide Coordinate Display is always on: the full map's location reads "Unknown Location", and the line
 *  under the mouse gives the biome and the block only.
 *
 *  Waypoints and death points are always off. JourneyMap then has none: the keys that add one or open the
 *  waypoint manager do nothing, the manager's button is off the full map, the right-click menu has no
 *  waypoint entries, nothing is drawn on either map or as a beacon in the world, and dying leaves no
 *  point behind. So a player makes no waypoint in JourneyMap. HiveCraft's own are set on the app's Map page
 *  and put here by the mod (client/WaypointShower); the four JourneyMapShown mixins let those be drawn, on
 *  the maps and as beacons, by answering yes in the places that only show. */
@Pseudo
@Mixin(targets = "journeymap.client.InternalStateHandler", remap = false)
public abstract class JourneyMapStateMixin {
    @Inject(method = "isHideCoordinates", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$alwaysHidden(CallbackInfoReturnable<Boolean> info) {
        info.setReturnValue(true);
    }

    @Inject(method = "isWaypointsAllowed", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noWaypoints(CallbackInfoReturnable<Boolean> info) {
        info.setReturnValue(false);
    }

    @Inject(method = "isAllowDeathPoints", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noDeathPoints(CallbackInfoReturnable<Boolean> info) {
        info.setReturnValue(false);
    }
}
