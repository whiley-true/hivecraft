package com.whileytrue.hivecraft.ar;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The AR Controller: the block in a base through which a computer will draw on its player's
 * glasses. Advanced Peripherals had one until 0.7; 0.8 has only the Smart Glasses, a computer
 * worn on the head, and no block. Today this one is a place holder: a peripheral that knows who
 * placed it and nothing else (see {@link ArControllerPeripheral}).
 */
public final class ArControllerBlock extends Block implements EntityBlock {
    public ArControllerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ArControllerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof Player player && level.getBlockEntity(pos) instanceof ArControllerBlockEntity controller) {
            controller.setOwner(player.getUUID(), player.getGameProfile().getName());
        }
    }
}
