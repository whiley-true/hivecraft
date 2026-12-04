package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.HiveKit;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.turtle.TurtleCommandResult;
import dan200.computercraft.api.turtle.TurtleSide;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A silk mining turtle keeps its pickaxe: {@code turtle.equipLeft()} and {@code equipRight()}
 * swap the tool on a side for the item in the selected slot (or take it off), and this refuses
 * that for the side holding the silk touch pickaxe. It is the only way CC: Tweaked takes a tool
 * off a turtle, so the pickaxe never exists apart from one. The recharger of a recharging turtle
 * stays on the same way.
 *
 * <p>Written against CC: Tweaked 1.121.0; {@code require} makes a changed method fail at load.
 */
@Mixin(targets = "dan200.computercraft.shared.turtle.core.TurtleEquipCommand", remap = false)
public abstract class TurtleEquipCommandMixin {
    @Shadow @Final private TurtleSide side;

    @Inject(method = "execute", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$keepFixedUpgrades(ITurtleAccess turtle, CallbackInfoReturnable<TurtleCommandResult> result) {
        String full = com.whileytrue.hivecraft.turtle.TurtleOwners.refusesEquip(turtle); // a chunk controller, for a team with as many loaders as it may
        if (full != null) {
            result.setReturnValue(TurtleCommandResult.failure(full));
            return;
        }
        ITurtleUpgrade tool = turtle.getUpgrade(side);
        if (tool == null) return;
        if (tool.getCraftingItem().is(HiveKit.SILK_PICKAXE.get())) {
            result.setReturnValue(TurtleCommandResult.failure("The silk touch pickaxe cannot be taken off"));
        } else if (tool.getCraftingItem().is(HiveKit.RECHARGER.get())) {
            result.setReturnValue(TurtleCommandResult.failure("The recharger cannot be taken off"));
        }
    }
}
