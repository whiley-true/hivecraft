package com.whileytrue.hivecraft.mixin;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One of the lines JourneyMap can put beside its minimap is the player's location: their x, z and y, or
 *  the words "Unknown Location" with coordinates hidden. Here the line is empty, so nothing stands where
 *  the coordinates were.
 *
 *  Another is the biome the player stands in, which JourneyMap puts under the minimap as it comes. That
 *  line is empty too (since mod 2.74.0), whatever the player's own JourneyMap settings say: JourneyMap
 *  draws no slot whose line is empty. The full map still names the biome under the mouse, and the app's
 *  View Location window names the one the player stands in (world/Whereabouts). */
@Pseudo
@Mixin(targets = "journeymap.client.ui.theme.ThemeLabelSource", remap = false)
public abstract class JourneyMapLabelMixin {
    @Inject(method = "getLocation", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$noLocation(CallbackInfoReturnable<Component> info) {
        info.setReturnValue(Component.empty());
    }

    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true, remap = false)
    private static void hivecraft$noBiome(CallbackInfoReturnable<Component> info) {
        info.setReturnValue(Component.empty());
    }
}
