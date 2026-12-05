package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.turtle.OurTurtles;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No "Hold [W] to Ponder" on a silk mining or recharging turtle.
 *
 * <p>CC: Battery gives every turtle item its Turtle Dock scene, whose animation shows a plain
 * turtle; on the mod's own turtles that is the wrong picture. Ponder decides by item alone, so the
 * line (and the key, which only works on a stack the tooltip has seen) is dropped here for stacks
 * carrying one of our upgrades. Ordinary turtles keep the scene.
 *
 * <p>Client only, and only when Create's Ponder is there. Written against Ponder 1.0.82.
 */
@Mixin(targets = "net.createmod.ponder.foundation.PonderTooltipHandler", remap = false)
public abstract class PonderTooltipMixin {
    @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void hivecraft$noPonderOnOurTurtles(List<Component> tooltip, ItemStack stack, CallbackInfo skip) {
        if (OurTurtles.isOurs(stack)) skip.cancel();
    }
}
