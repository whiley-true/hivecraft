package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.HiddenCoordinates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A waypoint's tooltip in JourneyMap's waypoint manager has a Position line. Here the line is left in,
 *  with a question mark for the position. */
@Pseudo
@Mixin(targets = "journeymap.client.ui.waypointmanager.waypoint.WaypointSlot", remap = false)
public abstract class JourneyMapWaypointSlotMixin {
    /** Stands in for JourneyMap's own lookup of a line's words, which is the game's. */
    @Redirect(method = "buildTooltips", remap = false,
            at = @At(value = "INVOKE", target = "Ljourneymap/client/Constants;getString(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;", remap = false))
    private String hivecraft$noPosition(String key, Object[] values) {
        return HiddenCoordinates.journeyMapTooltipLine(key, values);
    }
}
