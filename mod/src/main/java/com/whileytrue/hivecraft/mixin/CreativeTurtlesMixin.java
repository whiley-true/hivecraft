package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.turtle.OurTurtles;
import net.minecraft.core.Holder;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No normal silk mining or recharging turtle in the creative tab, and so none in JEI's item list.
 *
 * <p>CC: Tweaked fills its tab with every registered upgrade on a normal turtle and again on an
 * advanced one ({@code ModRegistry.addTurtle}). The mod's own upgrades exist on advanced turtles
 * only, so the normal turtle skips them.
 *
 * <p>Written against CC: Tweaked 1.121.0; {@code require} makes a changed method fail at load.
 */
@Mixin(targets = "dan200.computercraft.shared.ModRegistry", remap = false)
public abstract class CreativeTurtlesMixin {
    @Inject(method = "lambda$addTurtle$0", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private static void hivecraft$advancedOnly(CreativeModeTab.Output out, @Coerce Item turtle, Holder.Reference<?> upgrade, CallbackInfo skip) {
        if (OurTurtles.isOurs(upgrade) && !OurTurtles.isAdvancedTurtle(turtle)) skip.cancel();
    }
}
