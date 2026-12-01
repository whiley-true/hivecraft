package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** FTB Chunks' minimap can show the player's x, y and z under it. The minimap is never drawn
 *  (FtbClientMixin); should it be, this line draws nothing, whether or not the player has it switched on. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.client.minimap.components.PlayerPosInfoComponent", remap = false)
public abstract class FtbPlayerPosMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noPosition(CallbackInfo info) {
        info.cancel();
    }
}
