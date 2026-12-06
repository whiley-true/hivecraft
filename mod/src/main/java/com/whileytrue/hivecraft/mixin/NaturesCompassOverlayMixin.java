package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.HiddenCoordinates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A held Nature's Compass that has found its biome writes the biome's x and z on the screen, under
 *  "Coordinates". Every line it writes passes through here, and the one that is a position is swapped for
 *  a line saying the coordinates are in HiveCraft: the app's View Location window shows them to the player
 *  alone (world/Whereabouts). The other lines, the distance among them, are as they were.
 *  {@code require} makes a changed method fail at load. */
@Pseudo
@Mixin(targets = "com.chaosthedude.naturescompass.client.NaturesCompassOverlay", remap = false)
public abstract class NaturesCompassOverlayMixin {
    @ModifyArg(method = "render", remap = false, require = 1, index = 1,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lcom/chaosthedude/naturescompass/util/RenderUtils;drawConfiguredStringOnHUD(Lnet/minecraft/client/gui/GuiGraphics;Ljava/lang/String;IIII)V"))
    private String hivecraft$noCoordinates(String line) {
        return HiddenCoordinates.naturesCompassLine(line);
    }
}
