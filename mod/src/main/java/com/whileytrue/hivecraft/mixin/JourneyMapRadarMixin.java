package com.whileytrue.hivecraft.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** JourneyMap shows the mobs inside a box around the player, as far out and as far up and down as the
 *  player's own settings say (64 and 16 blocks unless changed). Here the box is half as big again each
 *  way, so mobs show up from 50% further off: 96 and 24 blocks on those settings. */
@Pseudo
@Mixin(targets = "journeymap.client.model.entity.EntityHelper", remap = false)
public abstract class JourneyMapRadarMixin {
    @ModifyArg(method = "getBB", remap = false, index = 1, at = @At(value = "INVOKE", target = "Ljourneymap/client/model/entity/EntityHelper;getBoundingBox(Lnet/minecraft/world/entity/player/Player;DD)Lnet/minecraft/world/phys/AABB;", remap = false))
    private static double hivecraft$further(double across) {
        return across * 1.5;
    }

    @ModifyArg(method = "getBB", remap = false, index = 2, at = @At(value = "INVOKE", target = "Ljourneymap/client/model/entity/EntityHelper;getBoundingBox(Lnet/minecraft/world/entity/player/Player;DD)Lnet/minecraft/world/phys/AABB;", remap = false))
    private static double hivecraft$higher(double upAndDown) {
        return upAndDown * 1.5;
    }
}
