package com.whileytrue.hivecraft.mixin;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One of the lines JourneyMap can put beside its minimap is the player's location: their x, z and y, or
 *  the words "Unknown Location" with coordinates hidden. Here the line is empty, so nothing stands where
 *  the coordinates were. */
@Pseudo
@Mixin(targets = "journeymap.client.ui.theme.ThemeLabelSource", remap = false)
public abstract class JourneyMapLabelMixin {
    @Inject(method = "getLocation", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$noLocation(CallbackInfoReturnable<Component> info) {
        info.setReturnValue(Component.empty());
    }
}
