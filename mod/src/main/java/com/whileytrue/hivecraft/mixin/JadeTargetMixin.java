package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.TeamRadar;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Jade says what the player looks at, and of a player it says their name: which the name tags no longer
 *  do for anyone but a team mate (world/TeamBoard). Here a player who is not on the viewer's team is nothing
 *  Jade can look at (its own check of what may be a target says no), so it has no tooltip for them at all:
 *  no name, and no health or armour either, which would tell less than the name but belong to the same
 *  stranger. A team mate is shown as ever. Written against Jade 15.10.0. */
@Pseudo
@Mixin(targets = "snownee.jade.overlay.RayTracing", remap = false)
public abstract class JadeTargetMixin {
    @Inject(method = "canBeTarget", at = @At("HEAD"), cancellable = true, remap = false)
    private void hivecraft$noStrangers(Entity target, Entity viewer, CallbackInfoReturnable<Boolean> info) {
        if (TeamRadar.stranger(target)) info.setReturnValue(false);
    }
}
