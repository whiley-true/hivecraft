package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.world.StopGuard;
import java.util.Queue;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A stopping server does not wait for ever on chunks that will not be let go ({@link StopGuard}). The game
 * lets go of chunks from a list, for as long as it is told there is time, and a stopping server tells it
 * there always is; and it goes on stopping for as long as any chunk has work left. Both are given the
 * guard's limit: past it there is no more time, and no more work, so the server closes.
 */
@Mixin(ChunkMap.class)
public abstract class StopGuardMixin {
    @Shadow @Final private Queue<Runnable> unloadQueue;

    @ModifyVariable(method = "processUnloads", at = @At("HEAD"), argsOnly = true)
    private BooleanSupplier hivecraft$noTimeLeftPastTheLimit(BooleanSupplier hasMoreTime) {
        return () -> hasMoreTime.getAsBoolean() && !StopGuard.givenUp();
    }

    @Inject(method = "hasWork", at = @At("RETURN"), cancellable = true)
    private void hivecraft$noWorkLeftPastTheLimit(CallbackInfoReturnable<Boolean> has) {
        if (has.getReturnValue() && StopGuard.givenUp()) {
            StopGuard.say(this.unloadQueue.size());
            has.setReturnValue(false);
        }
    }
}
