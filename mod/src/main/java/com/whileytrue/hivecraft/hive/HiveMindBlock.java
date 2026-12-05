package com.whileytrue.hivecraft.hive;

import com.mojang.serialization.MapCodec;
import com.whileytrue.hivecraft.compat.HiveMindNetwork;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The HiveMind: a caged plinth, a glass tank with the mind in it, a cap and an aerial. It is placed
 * asleep and woken with a right click ({@link #ACTIVE}); awake it lights up, powers itself and takes
 * modules, each held to it and then held to it again to say it is meant, since a fitted module never
 * comes out. What it holds is in {@link HiveMindBlockEntity}.
 *
 * <p>Still to be built: one to a team, whose it is, not being broken or moved, and its own screen
 * (a right click on an awake one only says how many modules it has).
 */
public class HiveMindBlock extends BaseEntityBlock {
    public static final MapCodec<HiveMindBlock> CODEC = simpleCodec(HiveMindBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    /** How much light an awake HiveMind gives. */
    public static final int LIGHT = 10;
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(0.0, 0.0, 0.0, 16.0, 5.0, 16.0),
            Block.box(2.0, 5.0, 2.0, 14.0, 13.0, 14.0),
            Block.box(1.0, 13.0, 1.0, 15.0, 16.0, 15.0));

    public HiveMindBlock(Properties properties) {
        super(properties);
        registerDefaultState(this.stateDefinition.any().setValue(ACTIVE, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HiveMindBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, HiveMind.TYPE.get(), HiveMindBlockEntity::serverTick);
    }

    /** An empty hand wakes a sleeping HiveMind; on an awake one it says how many modules are fitted. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!state.getValue(ACTIVE)) {
            level.setBlock(pos, state.setValue(ACTIVE, true), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.0f);
            player.displayClientMessage(Component.translatable("hivecraft.hivemind.woken"), true);
            if (level instanceof net.minecraft.server.level.ServerLevel server) HiveLands.woken(server, pos, player); // it becomes its team's hive, with land
        } else if (level.getBlockEntity(pos) instanceof HiveMindBlockEntity mind) {
            player.displayClientMessage(Component.translatable("hivecraft.hivemind.modules", mind.modules().size(), HiveModule.values().length), true);
        }
        return InteractionResult.CONSUME;
    }

    /** A module in the hand is offered to the HiveMind; anything else is as an empty hand. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(held.getItem() instanceof HiveModuleItem item)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof HiveMindBlockEntity mind)) return ItemInteractionResult.FAIL;
        HiveModule module = item.module();
        Component name = held.getHoverName();
        switch (mind.offer(player, module)) {
            case ASLEEP -> player.displayClientMessage(Component.translatable("hivecraft.hivemind.asleep"), true);
            case FITTED_ALREADY -> player.displayClientMessage(Component.translatable("hivecraft.hivemind.fitted_already", name), true);
            case NEEDS_ANOTHER -> player.displayClientMessage(Component.translatable("hivecraft.hivemind.needs", name, module.requires().stream()
                    .filter(needed -> !mind.modules().contains(needed))
                    .map(needed -> HiveMind.MODULES.get(needed).get().getDescription().getString())
                    .collect(Collectors.joining(", "))), true);
            case ASK_AGAIN -> player.displayClientMessage(Component.translatable("hivecraft.hivemind.ask_again", name), true);
            case FITTED -> {
                held.consume(1, player);
                level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.0f, 1.2f);
                player.displayClientMessage(Component.translatable("hivecraft.hivemind.fitted", name), true);
            }
        }
        return ItemInteractionResult.CONSUME;
    }

    /** A block beside it changed: there may be a cable to join, or one gone. */
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moved) {
        super.neighborChanged(state, level, pos, block, from, moved);
        if (level.getBlockEntity(pos) instanceof HiveMindBlockEntity mind) mind.lookForNetworks();
    }

    /** A broken HiveMind spills its nine slots and leaves its network. Its modules go with it. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof HiveMindBlockEntity mind) {
            for (int slot = 0; slot < mind.items().getSlots(); slot++) {
                Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), mind.items().getStackInSlot(slot));
            }
            if (HiveMind.NETWORKED) HiveMindNetwork.leave(mind);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(getDescriptionId() + ".info").withStyle(ChatFormatting.GRAY));
    }
}
