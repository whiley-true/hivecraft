package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.world.TeamLimits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A turtle is counted against its team by where it stands ({@link TeamLimits}), and a turtle moves:
 * each time one has moved, its place in the count is moved with it.
 *
 * <p>Written against CC: Tweaked 1.121.0, where every move a turtle makes goes through
 * {@code TurtleBrain.teleportTo}; {@code require} makes a changed method fail at load.
 * {@code @Pseudo}: without CC: Tweaked there is no turtle to patch.
 */
@Pseudo
@Mixin(targets = "dan200.computercraft.shared.turtle.core.TurtleBrain", remap = false)
public abstract class TurtleMoveMixin {
    @Shadow(remap = false)
    public abstract Level getLevel();

    @Shadow(remap = false)
    public abstract BlockPos getPosition();

    @Unique
    private GlobalPos hivecraft$from;

    @Inject(method = "teleportTo", at = @At("HEAD"), require = 1, remap = false)
    private void hivecraft$whereItStood(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> done) {
        this.hivecraft$from = GlobalPos.of(this.getLevel().dimension(), this.getPosition().immutable());
    }

    @Inject(method = "teleportTo", at = @At("RETURN"), require = 1, remap = false)
    private void hivecraft$whereItStands(Level level, BlockPos pos, CallbackInfoReturnable<Boolean> done) {
        if (done.getReturnValue() && this.hivecraft$from != null && level instanceof ServerLevel world) {
            TeamLimits.moved(world.getServer(), this.hivecraft$from, GlobalPos.of(level.dimension(), pos.immutable()));
        }
        this.hivecraft$from = null;
    }
}
