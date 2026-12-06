package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JourneyMap offers a Teleport entry in the menu a right click on its full map opens, and a Teleport
 *  button in its waypoint manager, to whoever it permits: an operator always, whatever its server settings
 *  say, and the host is one where the setup gives the host commands (world/HostCommands). Every such place
 *  asks this one question first; here the answer is no, so neither is offered to anyone. The server refuses
 *  the request as well (JourneyMapTeleportMixin). {@code require} makes a changed method fail at load. */
@Pseudo
@Mixin(targets = "journeymap.client.command.CmdTeleportWaypoint", remap = false)
public abstract class JourneyMapNoTeleportMixin {
    @Inject(method = "isPermitted", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void hivecraft$nobodyTeleports(CallbackInfoReturnable<Boolean> permitted) {
        permitted.setReturnValue(false);
    }
}
