package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.turtle.OurTurtles;
import net.minecraft.core.Holder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * JEI shows no made-up recipes for the mod's own turtle upgrades.
 *
 * <p>For every turtle upgrade CC: Tweaked tells JEI "a turtle and the upgrade's item make that
 * turtle", normal and advanced alike. The silk pickaxe and the recharger are never loose items and
 * have real recipes of their own, so they stay out of that list.
 *
 * <p>Written against CC: Tweaked 1.121.0; {@code require} makes a changed method fail at load.
 */
@Mixin(targets = "dan200.computercraft.shared.integration.UpgradeRecipeGenerator", remap = false)
public abstract class UpgradeRecipeGeneratorMixin {
    @Inject(method = "lambda$setupCache$0", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$noGeneratedRecipes(Holder.Reference<?> upgrade, CallbackInfo skip) {
        if (OurTurtles.isOurs(upgrade)) skip.cancel();
    }
}
