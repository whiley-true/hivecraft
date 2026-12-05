package com.whileytrue.hivecraft.energized;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The Energized Anvil, the Energized Enchanting Table and the Energized Brewing Stand: an anvil,
 * an enchanting table and a brewing stand a computer works, paid in FE and liquid experience (the
 * first two) or blaze powder (the stand). The vanilla anvil and table are no peripherals at all (they keep nothing: their
 * slots belong to the screen of the player using them), and a vanilla brewing stand brews on blaze
 * powder whenever it can, not when a computer says so.
 *
 * <p>Each faces the player who set it down, holds its slots, an FE buffer and (the first two) a
 * tank of liquid experience, takes and gives items by side (see {@link EnergizedBlockEntity}) and
 * is a peripheral on every side. The work, and what it costs, is in {@link EnergizedWork}: only a
 * computer starts it ({@code craft()}, {@code enchant(level)}, {@code brew()}).
 *
 * <p>It has no screen: a right-click says what it holds, pipes and hoppers fill and empty it.
 */
public final class EnergizedBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public EnergizedBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergizedBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof EnergizedBlockEntity entity && entity.isBrewingStand()) {
            player.displayClientMessage(Component.translatable("block.hivecraft.energized_brewing_stand.status", entity.energy().getEnergyStored(), entity.energy().getMaxEnergyStored(),
                    entity.fuel(), entity.slots().getStackInSlot(EnergizedBlockEntity.FUEL).getCount(),
                    describe(entity, 0, EnergizedBlockEntity.BOTTLES), describe(entity, EnergizedBlockEntity.INGREDIENT), describe(entity, EnergizedBlockEntity.FIRST_RESULT, EnergizedBlockEntity.FUEL)), true);
        } else if (!level.isClientSide && level.getBlockEntity(pos) instanceof EnergizedBlockEntity entity) {
            player.displayClientMessage(Component.translatable("block.hivecraft.energized.status", entity.energy().getEnergyStored(), entity.energy().getMaxEnergyStored(), entity.experience().getFluidAmount(), EnergizedBlockEntity.XP_CAPACITY,
                    describe(entity, EnergizedBlockEntity.LEFT), describe(entity, EnergizedBlockEntity.TOP), describe(entity, EnergizedBlockEntity.OUTPUT)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static Component describe(EnergizedBlockEntity entity, int slot) {
        var stack = entity.slots().getStackInSlot(slot);
        return stack.isEmpty() ? Component.translatable("block.hivecraft.energized.empty") : Component.literal(stack.getCount() + " x ").append(stack.getHoverName());
    }

    /** What the slots `from` up to `to` hold, one after the other; "empty" for nothing at all. */
    private static Component describe(EnergizedBlockEntity entity, int from, int to) {
        MutableComponent all = Component.empty();
        boolean any = false;
        for (int slot = from; slot < to; slot++) {
            if (entity.slots().getStackInSlot(slot).isEmpty()) continue;
            if (any) all.append(", ");
            all.append(entity.slots().getStackInSlot(slot).getHoverName());
            any = true;
        }
        return any ? all : Component.translatable("block.hivecraft.energized.empty");
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof EnergizedBlockEntity entity) {
            for (int slot = 0; slot < entity.slots().getSlots(); slot++) {
                Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, entity.slots().getStackInSlot(slot));
            }
        }
        super.onRemove(state, level, pos, newState, moving);
    }
}
