package com.whileytrue.hivecraft.ar;

import com.whileytrue.hivecraft.HiveKit;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Remembers who placed the controller: theirs are the glasses it will draw on. */
public final class ArControllerBlockEntity extends BlockEntity {
    @Nullable private UUID owner;
    private String ownerName = "";
    private final ArControllerPeripheral peripheral = new ArControllerPeripheral(this);

    public ArControllerBlockEntity(BlockPos pos, BlockState state) {
        super(HiveKit.AR_CONTROLLER_ENTITY.get(), pos, state);
    }

    public ArControllerPeripheral peripheral() {
        return peripheral;
    }

    @Nullable
    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return ownerName;
    }

    public void setOwner(UUID owner, String name) {
        this.owner = owner;
        this.ownerName = name;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) {
            tag.putUUID("owner", owner);
            tag.putString("owner_name", ownerName);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        ownerName = tag.getString("owner_name");
    }
}
