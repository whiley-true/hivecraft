package com.whileytrue.hivecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.whileytrue.hivecraft.client.HiddenCoordinates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** FTB Chunks' large map is never opened: the map is JourneyMap's (FtbClientMixin has the rest).
 *
 *  Should it be reached all the same, the two places it gave a position stay closed. It writes the x, y
 *  and z under the mouse along its bottom edge, followed by the biome and the block: here the line keeps
 *  the biome and the block only. A right click on it offered Add Waypoint, in a box that shows the spot's
 *  coordinates and lets them be typed: here the right click does nothing. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.client.gui.LargeMapScreen", remap = false)
public abstract class FtbLargeMapMixin {
    /** Everything that opens the map asks here, and takes false to mean the player may not use it. */
    @Inject(method = "openMap", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$neverOpened(CallbackInfoReturnable<Boolean> info) {
        info.setReturnValue(false);
    }

    /** The line is built up in one variable, first the position and then the rest added to it; each time
     *  it is stored, the position and the bar that followed it are taken off the front. */
    @ModifyVariable(method = "drawForeground", at = @At("STORE"), ordinal = 0, remap = false)
    private String hivecraft$noPosition(String line) {
        return HiddenCoordinates.offFtbMapLine(line);
    }

    @ModifyExpressionValue(method = "mousePressed", remap = false,
            at = @At(value = "INVOKE", target = "Ldev/ftb/mods/ftblibrary/ui/input/MouseButton;isRight()Z", remap = false))
    private boolean hivecraft$noRightClickMenu(boolean right) {
        return false;
    }
}
