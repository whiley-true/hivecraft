package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.salvage.GridTable;
import com.whileytrue.hivecraft.salvage.Salvaging;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The salvaging table keeps its grid (see {@link Salvaging}): twelve slots saved with the block,
 * and pipes get the grid to put into and the output to take from, in place of Apotheosis'
 * salvage-on-insert.
 *
 * <p>Written against Apotheosis 8.3.6; {@code require} makes a changed method fail at load.
 * {@code @Pseudo}: without Apotheosis there is no table to patch.
 */
@Pseudo
@Mixin(targets = Salvaging.TABLE, remap = false)
public abstract class SalvagingTableTileMixin extends BlockEntity implements GridTable {
    @Shadow
    @Final
    protected InternalItemHandler output;

    @Unique
    private final InternalItemHandler hivecraft$grid = Salvaging.newGrid(this);
    @Unique
    private boolean hivecraft$powered;
    @Unique
    private final IItemHandler hivecraft$slots = new Salvaging.Handler(this, this);

    private SalvagingTableTileMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public InternalItemHandler hivecraft$grid() {
        return hivecraft$grid;
    }

    @Override
    public InternalItemHandler hivecraft$output() {
        return output;
    }

    @Override
    public boolean hivecraft$powered() {
        return hivecraft$powered;
    }

    @Override
    public void hivecraft$powered(boolean powered) {
        hivecraft$powered = powered;
        setChanged();
    }

    @Inject(method = "getItemHandler", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$gridInOutputOut(CallbackInfoReturnable<IItemHandler> slots) {
        slots.setReturnValue(hivecraft$slots);
    }

    @Inject(method = "saveAdditional", at = @At("HEAD"), require = 1, remap = false)
    private void hivecraft$saveGrid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo done) {
        tag.put(Salvaging.GRID_TAG, hivecraft$grid.serializeNBT(registries));
        tag.putBoolean(Salvaging.POWERED_TAG, hivecraft$powered);
    }

    @Inject(method = "loadAdditional", at = @At("HEAD"), require = 1, remap = false)
    private void hivecraft$loadGrid(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo done) {
        if (tag.contains(Salvaging.GRID_TAG)) hivecraft$grid.deserializeNBT(registries, tag.getCompound(Salvaging.GRID_TAG));
        hivecraft$powered = tag.getBoolean(Salvaging.POWERED_TAG);
    }
}
