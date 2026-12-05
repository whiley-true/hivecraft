package com.whileytrue.hivecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** FTB Chunks is in the pack to claim chunks and keep them loaded, not to draw maps: the map here is
 *  JourneyMap's. FTB Chunks has a switch of its own for a player who may not use its map yet (a game stage
 *  the server can ask for). Here every place that asks about it is told no, so there is no minimap, no
 *  large map on its key or its button in the inventory, no zooming, no waypoints on a key or in the world,
 *  and no death points. Its claim manager is asked about nothing and still opens. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.client.FTBChunksClient", remap = false)
public abstract class FtbClientMixin {
    /** The keys, the waypoints drawn in the world, and death points. */
    @ModifyExpressionValue(method = {"keyPressed", "renderWorldLast", "handlePlayerDeath"}, remap = false,
            at = @At(value = "INVOKE", target = "Ldev/ftb/mods/ftbchunks/FTBChunksWorldConfig;playerHasMapStage(Lnet/minecraft/world/entity/player/Player;)Z", remap = false))
    private boolean hivecraft$noMap(boolean may) {
        return false;
    }

    /** The map button beside the inventory, which is shown only to a player who may use the map. */
    @ModifyExpressionValue(method = "lambda$onSidebarButtonCreated$*", remap = false,
            at = @At(value = "INVOKE", target = "Ldev/ftb/mods/ftbchunks/FTBChunksWorldConfig;playerHasMapStage(Lnet/minecraft/world/entity/player/Player;)Z", remap = false))
    private static boolean hivecraft$noMapButton(boolean may) {
        return false;
    }

    @ModifyExpressionValue(method = "renderHud", remap = false,
            at = @At(value = "INVOKE", target = "Ldev/ftb/mods/ftbchunks/FTBChunksWorldConfig;shouldShowMinimap(Lnet/minecraft/world/entity/player/Player;)Z", remap = false))
    private boolean hivecraft$noMinimap(boolean may) {
        return false;
    }
}
