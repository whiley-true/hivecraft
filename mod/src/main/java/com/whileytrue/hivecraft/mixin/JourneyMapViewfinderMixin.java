package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.Viewfinder;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JourneyMap draws its minimap after everything else of the game's, on its own, so the viewfinder's
 *  hiding of the game's own marks (client/Viewfinder) does not reach it, and it sat over the viewfinder's
 *  top right corner. Here it is not drawn while a viewfinder is open. Written against JourneyMap 6.0.0. */
@Pseudo
@Mixin(targets = "journeymap.client.ui.UIManager", remap = false)
public abstract class JourneyMapViewfinderMixin {
    @Inject(method = "drawMiniMap", remap = false, at = @At("HEAD"), cancellable = true)
    private void hivecraft$noMinimapInTheViewfinder(GuiGraphics graphics, CallbackInfo info) {
        if (Viewfinder.isOpen()) info.cancel();
    }
}
