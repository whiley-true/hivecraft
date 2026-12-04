package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.world.RaidRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A raider never breaks a block the setup protects ({@link RaidRules#spared}): the blocks of the mods a base
 * cannot work without, and the single blocks the host named. MineColonies' raiders break their way through
 * what stands between them and the colony when they are stuck, one block at a time, and this is where each
 * block goes: a protected one is left standing, and the raider has to find another way.
 *
 * <p>Written against MineColonies 1.1.1403, where every block a stuck raider breaks goes through
 * {@code PathingStuckHandler.setAirIfPossible}; {@code require} makes a changed method fail at load.
 * {@code @Pseudo}: without MineColonies there is no raider to patch.
 */
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.pathfinding.navigation.PathingStuckHandler", remap = false)
public abstract class RaidBlocksMixin {
    @Inject(method = "setAirIfPossible", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$spareProtectedBlocks(Level level, BlockPos pos, CallbackInfo info) {
        if (RaidRules.spared(level.getBlockState(pos))) info.cancel();
    }
}
