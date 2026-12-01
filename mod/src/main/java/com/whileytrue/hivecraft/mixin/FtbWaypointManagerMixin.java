package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** FTB Chunks has waypoints of its own: its add key, its command, death points, ones shared by other
 *  players, and those saved from before. Here none is ever added, wherever it came from. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.client.map.WaypointManagerImpl", remap = false)
public abstract class FtbWaypointManagerMixin {
    @Inject(method = "add", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noWaypoints(CallbackInfo info) {
        info.cancel();
    }
}
