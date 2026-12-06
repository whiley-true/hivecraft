package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player's JourneyMap asks the server to move them to a spot on the map, and JourneyMap's server does
 *  it for an operator whatever its settings say. The host is an operator where the setup gives the host
 *  commands (world/HostCommands), and is to keep the commands without the map's teleport: here every such
 *  request is refused, so a game whose own menu still offers it (one without this mod's
 *  JourneyMapNoTeleportMixin) moves nobody. Commands are not touched. {@code require} makes a changed
 *  method fail at load. */
@Pseudo
@Mixin(targets = "journeymap.common.util.JourneyMapTeleport", remap = false)
public abstract class JourneyMapTeleportMixin {
    @Inject(method = "attemptTeleport", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$nobodyTeleports(CallbackInfoReturnable<Boolean> moved) {
        moved.setReturnValue(false);
    }
}
