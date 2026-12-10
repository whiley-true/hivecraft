package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.compat.ComputerLimits;
import com.whileytrue.hivecraft.hive.HiveGate;
import dan200.computercraft.shared.computer.core.ServerComputer;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * CC: Tweaked works a computer's disk capacity out in {@code ServerComputer.createRootMount} and
 * keeps it in the method's one {@code long}. This changes that number to the limit for the
 * computer's kind (see {@link ComputerLimits}). It also keeps a computer off while its team has no hive
 * ({@link HiveGate#mayRun}).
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

    /** A computer or turtle of a team with no hive does not switch on (hive/HiveGate): by hand, by redstone, by another computer, or when its chunk loads. */
    @Inject(method = "turnOn", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$waitsForAHive(CallbackInfo info) {
        ServerComputer computer = (ServerComputer) (Object) this;
        if (!HiveGate.mayRun(computer.getLevel(), computer.getPosition())) info.cancel();
    }
}
