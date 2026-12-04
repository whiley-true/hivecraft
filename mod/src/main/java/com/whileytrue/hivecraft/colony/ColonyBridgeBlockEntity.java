package com.whileytrue.hivecraft.colony;

import com.whileytrue.hivecraft.HiveKit;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Remembers who placed the bridge: its commands carry that player's standing in the colony. */
public final class ColonyBridgeBlockEntity extends BlockEntity {
    @Nullable private UUID owner;
    private String ownerName = "";
    private final ColonyBridgePeripheral peripheral = new ColonyBridgePeripheral(this);

    public ColonyBridgeBlockEntity(BlockPos pos, BlockState state) {
        super(HiveKit.COLONY_BRIDGE_ENTITY.get(), pos, state);
    }

    public ColonyBridgePeripheral peripheral() {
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
