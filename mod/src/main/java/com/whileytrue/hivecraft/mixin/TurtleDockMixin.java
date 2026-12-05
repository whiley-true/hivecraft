package com.whileytrue.hivecraft.mixin;

import com.damir00109.ccbattery.block.TurtleDockBlockEntity;
import com.whileytrue.hivecraft.turtle.Batteries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A turtle that ran flat on a Turtle Dock is switched on again once the dock has charged it: the
 * dock's own tick asks {@link Batteries#wakeWhenCharged} about the turtle standing on it.
 *
 * <p>Written against CC: Battery 1.2.0; {@code require} makes a changed method fail at load.
 * {@code @Pseudo}: without CC: Battery there is no dock to patch.
 */
@Pseudo
@Mixin(targets = Batteries.DOCK, remap = false)
public abstract class TurtleDockMixin {
    @Inject(method = "serverTick", at = @At("TAIL"), require = 1, remap = false)
    private static void hivecraft$wakeTheTurtleItCharged(Level level, BlockPos pos, BlockState state, TurtleDockBlockEntity dock, CallbackInfo done) {
        Batteries.wakeWhenCharged(level, pos);
    }
}
