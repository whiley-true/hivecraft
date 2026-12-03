package com.whileytrue.hivecraft.chest;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a placed team chest knows: whose it is, and that team's colour and name as they were when it
 * was last placed or opened, which every client is told so it can colour the chest. It holds no
 * items: those are the team's, in {@link TeamChestStorage}.
 */
public class TeamChestBlockEntity extends BlockEntity {
    /** The trim of a chest that is nobody's yet: gold, as the item is drawn. */
    public static final int GOLD = 0xE8B923;

    private UUID team;
    private int colour = GOLD;
    private String teamName = "";

    public TeamChestBlockEntity(BlockPos pos, BlockState state) {
        super(TeamChest.TYPE.get(), pos, state);
    }

    /** The team the chest belongs to, or null for one no player placed. */
    public UUID team() {
        return this.team;
    }

    public int colour() {
        return this.colour;
    }

    public String teamName() {
        return this.teamName;
    }

    /** Makes the chest this team's, or brings its colour and name up to date, and tells the clients of any change. */
    public void show(UUID team, int colour, String name) {
        if (team.equals(this.team) && colour == this.colour && name.equals(this.teamName)) return;
        this.team = team;
        this.colour = colour;
        this.teamName = name;
        setChanged();
        if (this.level != null) this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.team != null) tag.putUUID("team", this.team);
        tag.putInt("colour", this.colour);
        tag.putString("team_name", this.teamName);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.team = tag.hasUUID("team") ? tag.getUUID("team") : null;
        this.colour = tag.contains("colour") ? tag.getInt("colour") : GOLD;
        this.teamName = tag.getString("team_name");
        // on a client the colour is in the chest's drawn model: have it drawn again
        if (this.level != null && this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
