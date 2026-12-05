package com.whileytrue.hivecraft.crate;

import com.whileytrue.hivecraft.HiveKit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** A crate's slots: as many as its block says. Pipes and turtles reach them from every side (see {@code HiveCraft.onCapabilities}). */
public final class CrateBlockEntity extends BaseContainerBlockEntity {
    private final int side;
    private NonNullList<ItemStack> items;

    public CrateBlockEntity(BlockPos pos, BlockState state) {
        super(HiveKit.CRATE_ENTITY.get(), pos, state);
        side = state.getBlock() instanceof CrateBlock crate ? crate.side() : 2;
        items = NonNullList.withSize(side * side, ItemStack.EMPTY);
    }

    @Override
    protected Component getDefaultName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    public int getContainerSize() {
        return side * side;
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return new CrateMenu(side, id, inventory, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items = NonNullList.withSize(side * side, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
