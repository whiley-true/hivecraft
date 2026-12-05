package com.whileytrue.hivecraft.backpack;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The Backpack Manager: Advanced Peripherals' Inventory Manager, for a backpack. It holds one
 * memory card (right-click it with a card bound to a player; right-click with an empty hand to
 * take the card back) and is a ComputerCraft peripheral of type {@code backpack_manager} that
 * reads that player's linked backpacks and moves items between one of them and the inventory on
 * one of its own six sides. See {@link BackpackManagerPeripheral}.
 */
public final class BackpackManagerBlock extends Block implements EntityBlock {
    public BackpackManagerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BackpackManagerBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack held, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!BackpackManagerBlockEntity.isMemoryCard(held)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof BackpackManagerBlockEntity manager)) return ItemInteractionResult.FAIL;
        if (!manager.card().isEmpty()) {
            player.displayClientMessage(Component.translatable("block.hivecraft.backpack_manager.full"), true);
            return ItemInteractionResult.CONSUME;
        }
        if (BackpackManagerBlockEntity.ownerOf(held) == null) {
            player.displayClientMessage(Component.translatable("block.hivecraft.backpack_manager.unbound"), true);
            return ItemInteractionResult.CONSUME;
        }
        manager.setCard(held.split(1));
        player.displayClientMessage(Component.translatable("block.hivecraft.backpack_manager.bound", manager.ownerName()), true);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof BackpackManagerBlockEntity manager)) return InteractionResult.FAIL;
        ItemStack card = manager.card();
        if (card.isEmpty()) {
            player.displayClientMessage(Component.translatable("block.hivecraft.backpack_manager.empty"), true);
            return InteractionResult.CONSUME;
        }
        manager.setCard(ItemStack.EMPTY);
        if (!player.getInventory().add(card)) player.drop(card, false);
        player.displayClientMessage(Component.translatable("block.hivecraft.backpack_manager.taken"), true);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof BackpackManagerBlockEntity manager && !manager.card().isEmpty()) {
            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), manager.card());
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
