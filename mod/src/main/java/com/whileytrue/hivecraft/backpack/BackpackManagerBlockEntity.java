package com.whileytrue.hivecraft.backpack;

import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Holds the manager's memory card. The card is Advanced Peripherals' own
 * ({@code advancedperipherals:memory_card}) and the player it is bound to is read from its
 * {@code advancedperipherals:owner_id} component, both by name, so that mod's classes are never
 * touched (written against 0.8.2a).
 */
public final class BackpackManagerBlockEntity extends BlockEntity {
    private static final ResourceLocation MEMORY_CARD = ResourceLocation.fromNamespaceAndPath("advancedperipherals", "memory_card");
    private static final ResourceLocation OWNER = ResourceLocation.fromNamespaceAndPath("advancedperipherals", "owner_id");

    private ItemStack card = ItemStack.EMPTY;
    private final BackpackManagerPeripheral peripheral = new BackpackManagerPeripheral(this);

    public BackpackManagerBlockEntity(BlockPos pos, BlockState state) {
        super(BackpackGear.TYPE.get(), pos, state);
    }

    public static boolean isMemoryCard(ItemStack stack) {
        return !stack.isEmpty() && MEMORY_CARD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** The player a memory card is bound to, null for a blank card or anything else. */
    @Nullable
    public static UUID ownerOf(ItemStack stack) {
        if (!isMemoryCard(stack)) return null;
        DataComponentType<?> type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(OWNER);
        return type != null && stack.get(type) instanceof UUID owner ? owner : null;
    }

    public BackpackManagerPeripheral peripheral() {
        return peripheral;
    }

    public ItemStack card() {
        return card;
    }

    public void setCard(ItemStack card) {
        this.card = card;
        setChanged();
    }

    @Nullable
    public UUID owner() {
        return ownerOf(card);
    }

    /** The owner while they are in the world, null otherwise. */
    @Nullable
    public ServerPlayer ownerPlayer() {
        UUID owner = owner();
        return owner != null && level instanceof ServerLevel server ? server.getServer().getPlayerList().getPlayer(owner) : null;
    }

    /** The owner's name while they are online, else their uuid, else an empty string. */
    public String ownerName() {
        ServerPlayer player = ownerPlayer();
        if (player != null) return player.getGameProfile().getName();
        UUID owner = owner();
        return owner != null ? owner.toString() : "";
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!card.isEmpty()) tag.put("card", card.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        card = tag.contains("card") ? ItemStack.parseOptional(registries, tag.getCompound("card")) : ItemStack.EMPTY;
    }
}
