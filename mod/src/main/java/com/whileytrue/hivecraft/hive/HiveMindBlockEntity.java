package com.whileytrue.hivecraft.hive;

import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.compat.HiveMindNetwork;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * What a HiveMind holds: the modules fitted to it, the power it has made, and nine slots of items.
 *
 * <p>An awake HiveMind makes a little power each tick ({@code power_per_tick}), keeps up to
 * {@code power_buffer} of it, and gives what it has to whatever beside it takes power. On every side
 * it offers that power to be drawn, its nine slots to pipes and hoppers, and, with CC: Tweaked
 * installed, a place in a wired network ({@link HiveMindNetwork}). The slots are a store and no
 * more for now: nothing uses what is put in them, and a module cannot go in by pipe.
 *
 * <p>Whose it is: in a world with teams, the team whose player confirmed it ({@link HiveLands}, which
 * keeps every team's hive; nothing of it is saved here). The clients are told only that it is a team's
 * hive ({@link #founded}), so that their game does not show it being mined.
 *
 * <p>A fitted module stays: there is no way to take one out, and a broken HiveMind does not drop
 * them. The clients are told which are fitted, for the day the block shows them.
 */
public class HiveMindBlockEntity extends BlockEntity {
    public static final int SLOTS = 9;
    /** Ticks a player has to click a second time to fit a module. */
    public static final int CONFIRM_TICKS = 100;

    /** What came of offering a module to a HiveMind. */
    public enum Offer { ASLEEP, FITTED_ALREADY, NEEDS_ANOTHER, ASK_AGAIN, FITTED }

    private final EnumSet<HiveModule> modules = EnumSet.noneOf(HiveModule.class);
    private int energy;
    private final ItemStackHandler items = new ItemStackHandler(SLOTS) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return !(stack.getItem() instanceof HiveModuleItem); // a module is fitted by hand
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
            // a turtle put into a hive with an RC Module fitted is captured: it is the hive's team's from now on
            if (HiveMind.NETWORKED && level instanceof net.minecraft.server.level.ServerLevel server && !getStackInSlot(slot).isEmpty()) {
                com.whileytrue.hivecraft.turtle.TurtleOwners.offered(server, getBlockPos(), modules.contains(HiveModule.RC), getStackInSlot(slot));
            }
        }
    };
    private final IEnergyStorage power = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            return 0;
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            int given = Math.max(0, Math.min(energy, amount));
            if (!simulate && given > 0) {
                energy -= given;
                setChanged();
            }
            return given;
        }

        @Override
        public int getEnergyStored() {
            return energy;
        }

        @Override
        public int getMaxEnergyStored() {
            return HiveConfig.HIVEMIND_BUFFER.get();
        }

        @Override
        public boolean canExtract() {
            return true;
        }

        @Override
        public boolean canReceive() {
            return false;
        }
    };

    // the module a player was last asked to confirm (none: founding the hive): not saved, a restart only means asking again
    @Nullable private UUID asked;
    @Nullable private HiveModule askedFor;
    private long askedAt;
    private boolean toldFounded; // a client's copy: what the server last said of founded()
    private boolean toldEnemies; // a client's copy: whether an enemy can break it (a deathmatch)
    private String toldBoard = ""; // a client's copy: the scoreboard team of the hive's own team

    /** The HiveMind's place in a wired network: made and read by {@link HiveMindNetwork} alone. */
    @Nullable public Object wired;
    private boolean joined;

    public HiveMindBlockEntity(BlockPos pos, BlockState state) {
        super(HiveMind.TYPE.get(), pos, state);
    }

    public boolean awake() {
        return getBlockState().getValue(HiveMindBlock.ACTIVE);
    }

    /** The team whose hive this is, or null: nobody's (asleep, or in a world with no teams). Only the server knows. */
    @Nullable
    public UUID team() {
        return level instanceof net.minecraft.server.level.ServerLevel server && awake() ? HiveLands.owner(server, worldPosition) : null;
    }

    /** Whether this is a team's hive, and so not to be broken or moved. A client knows what it was last told. */
    public boolean founded() {
        return level == null || level.isClientSide ? toldFounded : team() != null;
    }

    /**
     * Whether this player can mine the hive down as its enemy ({@link HiveLands#enemyMayBreak}). A client
     * answers from what it was told and the scoreboard team its player is on, so that the cracks show for
     * the two minutes it takes; the server has the last word when the block breaks.
     */
    public boolean enemyMayBreak(Player player) {
        if (level instanceof net.minecraft.server.level.ServerLevel server) return HiveLands.enemyMayBreak(server, worldPosition, player);
        return toldFounded && toldEnemies && player.getTeam() != null
                && com.whileytrue.hivecraft.world.Teams.otherBoardTeam(player.getTeam().getName(), toldBoard) && HiveLands.diamondPickaxe(player.getMainHandItem());
    }

    /**
     * A player with an empty hand asks to found their team's hive here. The first time they are asked to
     * do it again, since it cannot be undone; a second time within {@link #CONFIRM_TICKS} is the answer.
     */
    public boolean confirmed(Player player) {
        long now = level == null ? 0 : level.getGameTime();
        if (!player.getUUID().equals(asked) || askedFor != null || now - askedAt > CONFIRM_TICKS) {
            asked = player.getUUID();
            askedFor = null;
            askedAt = now;
            return false;
        }
        asked = null;
        return true;
    }

    /** The modules fitted, in the order of {@link HiveModule}. */
    public Set<HiveModule> modules() {
        return java.util.Collections.unmodifiableSet(modules);
    }

    public IEnergyStorage power() {
        return power;
    }

    public IItemHandler items() {
        return items;
    }

    /**
     * A player holds a module to the HiveMind. The first time the player is asked to do it again,
     * since it cannot be undone; a second time within {@link #CONFIRM_TICKS} fits it. The caller
     * takes the item from the player when the answer is {@link Offer#FITTED}.
     */
    public Offer offer(Player player, HiveModule module) {
        if (!awake()) return Offer.ASLEEP;
        if (modules.contains(module)) return Offer.FITTED_ALREADY;
        if (!modules.containsAll(module.requires())) return Offer.NEEDS_ANOTHER;
        long now = level == null ? 0 : level.getGameTime();
        if (!player.getUUID().equals(asked) || askedFor != module || now - askedAt > CONFIRM_TICKS) {
            asked = player.getUUID();
            askedFor = module;
            askedAt = now;
            return Offer.ASK_AGAIN;
        }
        asked = null;
        askedFor = null;
        modules.add(module);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        return Offer.FITTED;
    }

    /** Looks again for wired networks beside it on the next tick: something next to it changed. */
    public void lookForNetworks() {
        joined = false;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, HiveMindBlockEntity mind) {
        if (!mind.joined) {
            mind.joined = true;
            if (HiveMind.NETWORKED) HiveMindNetwork.join(mind);
        }
        if (!state.getValue(HiveMindBlock.ACTIVE)) return;
        int before = mind.energy;
        mind.energy = Math.min(Math.max(mind.energy, HiveConfig.HIVEMIND_BUFFER.get()), mind.energy + HiveConfig.HIVEMIND_POWER.get());
        for (Direction side : Direction.values()) {
            if (mind.energy <= 0) break;
            IEnergyStorage beside = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos.relative(side), side.getOpposite());
            if (beside != null && beside.canReceive()) mind.energy -= beside.receiveEnergy(mind.energy, false);
        }
        if (mind.energy != before) mind.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("modules", moduleNames());
        tag.putInt("energy", energy);
        tag.put("items", items.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        modules.clear();
        ListTag names = tag.getList("modules", Tag.TAG_STRING);
        for (int i = 0; i < names.size(); i++) {
            for (HiveModule module : HiveModule.values()) {
                if (module.itemName().equals(names.getString(i))) modules.add(module);
            }
        }
        energy = tag.getInt("energy");
        toldFounded = tag.getBoolean("founded");
        toldEnemies = tag.getBoolean("enemies");
        toldBoard = tag.getString("board");
        if (tag.contains("items")) items.deserializeNBT(registries, tag.getCompound("items"));
    }

    /** What a client is told: the modules and whether it is a team's hive, and nothing of the power or the items. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.put("modules", moduleNames());
        tag.putBoolean("founded", founded());
        UUID team = team();
        com.whileytrue.hivecraft.world.Teams.Team owner = team == null ? null : com.whileytrue.hivecraft.world.Teams.byId(team);
        if (owner != null && level != null && level.getServer() != null) {
            tag.putBoolean("enemies", HiveLands.deathmatch(level.getServer()));
            tag.putString("board", com.whileytrue.hivecraft.world.Teams.boardName(owner.number()));
        }
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    private ListTag moduleNames() {
        ListTag names = new ListTag();
        for (HiveModule module : modules) names.add(StringTag.valueOf(module.itemName()));
        return names;
    }
}
