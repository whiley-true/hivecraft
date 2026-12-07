package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.client.TeamRadar;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JourneyMap shows the mobs inside a box around the player, as far out and as far up and down as the
 *  player's own settings say (64 and 16 blocks unless changed). Here the box is half as big again each
 *  way, so mobs show up from 50% further off: 96 and 24 blocks on those settings.
 *
 *  And the players JourneyMap shows are the viewer's own team mates alone (since mod 2.74.0). Every player
 *  it draws, on the minimap and the full map, with an icon, a name, a line under the mouse or an arrow at
 *  the edge for one off the map, comes from the one list this class makes (getPlayersNearby, which
 *  JourneyMap's PlayersData keeps and everything else reads); the list is handed on without anyone who is
 *  not on the viewer's team (client/TeamRadar). */
@Pseudo
@Mixin(targets = "journeymap.client.model.entity.EntityHelper", remap = false)
public abstract class JourneyMapRadarMixin {
    @ModifyArg(method = "getBB", remap = false, index = 1, at = @At(value = "INVOKE", target = "Ljourneymap/client/model/entity/EntityHelper;getBoundingBox(Lnet/minecraft/world/entity/player/Player;DD)Lnet/minecraft/world/phys/AABB;", remap = false))
    private static double hivecraft$further(double across) {
        return across * 1.5;
    }

    @Inject(method = "getPlayersNearby", at = @At("RETURN"), cancellable = true, remap = false)
    private static void hivecraft$teamMatesOnly(CallbackInfoReturnable<List<?>> info) {
        info.setReturnValue(TeamRadar.teamMates(info.getReturnValue()));
    }

    @ModifyArg(method = "getBB", remap = false, index = 2, at = @At(value = "INVOKE", target = "Ljourneymap/client/model/entity/EntityHelper;getBoundingBox(Lnet/minecraft/world/entity/player/Player;DD)Lnet/minecraft/world/phys/AABB;", remap = false))
    private static double hivecraft$higher(double upAndDown) {
        return upAndDown * 1.5;
    }
}
