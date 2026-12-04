package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.compat.ComputerLimits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * CC: Tweaked works a computer's disk capacity out in {@code ServerComputer.createRootMount} and
 * keeps it in the method's one {@code long}. This changes that number to the limit for the
 * computer's kind (see {@link ComputerLimits}).
 *
 * <p>Written against CC: Tweaked 1.121.0. {@code require} makes a version whose method no longer
 * matches fail when the class loads. {@code @Pseudo}: without CC: Tweaked there is nothing to patch.
 */
@Pseudo
@Mixin(targets = ComputerLimits.CC_COMPUTER, remap = false)
public abstract class ServerComputerMixin {
    @ModifyVariable(method = "createRootMount", at = @At("STORE"), ordinal = 0, require = 1, remap = false)
    private long hivecraft$diskSpaceByKind(long capacity) {
        return ComputerLimits.diskSpace(this, capacity);
    }
}
