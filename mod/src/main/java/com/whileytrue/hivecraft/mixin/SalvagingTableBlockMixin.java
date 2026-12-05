package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.salvage.GridTable;
import com.whileytrue.hivecraft.salvage.Salvaging;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The salvaging table's block (see {@link Salvaging}): broken, it drops what was waiting in its
 * grid (Apotheosis drops the output), and it answers redstone, a pulse salvaging once and a signal
 * that stays salvaging every second. Apotheosis' block has no {@code neighborChanged},
 * {@code onPlace} or {@code tick} of its own, so the three are added here.
 *
 * <p>Written against Apotheosis 8.3.6; {@code require} makes a changed method fail at load.
 */
@Pseudo
@Mixin(targets = Salvaging.BLOCK, remap = false)
public abstract class SalvagingTableBlockMixin extends Block {
    private SalvagingTableBlockMixin(Properties properties) {
        super(properties);
    }

    @Inject(method = "onRemove", at = @At("HEAD"), require = 1, remap = false)
    private void hivecraft$dropTheGrid(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving, CallbackInfo done) {
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof GridTable table) Salvaging.dropGrid(level, pos, table);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbour, BlockPos neighbourPos, boolean moving) {
        super.neighborChanged(state, level, pos, neighbour, neighbourPos, moving);
        Salvaging.redstoneChanged(level, pos, this);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        Salvaging.redstoneChanged(level, pos, this);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
        Salvaging.redstoneTick(level, pos, this);
    }
}
