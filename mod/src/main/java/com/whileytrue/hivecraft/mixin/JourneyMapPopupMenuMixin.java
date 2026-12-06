package com.whileytrue.hivecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** A right click on JourneyMap's full map opens a menu. Its waypoint entries go with waypoints
 *  (JourneyMapStateMixin). Chat Position, which wrote the spot's x, y and z into the chat box, is offered
 *  unless the player has switched sharing off; here that switch always reads as off, so the entry is never
 *  put in the menu. Teleport, offered to an operator, is never put in either (JourneyMapNoTeleportMixin).
 *  What is left is the Advanced entry, which has no position in it. */
@Pseudo
@Mixin(targets = "journeymap.client.event.handlers.PopupMenuEventHandler", remap = false)
public abstract class JourneyMapPopupMenuMixin {
    /** The first switch the menu reads is the sharing one; the second, left alone, is whether mapping is on. */
    @ModifyExpressionValue(method = "onFullscreenPopupMenu", remap = false,
            at = @At(value = "INVOKE", target = "Ljourneymap/common/properties/config/BooleanField;get()Ljava/lang/Boolean;", ordinal = 0, remap = false))
    private Boolean hivecraft$noChatPosition(Boolean sharingOff) {
        return Boolean.TRUE;
    }
}
