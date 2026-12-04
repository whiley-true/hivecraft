package com.whileytrue.hivecraft.compat;

import com.whileytrue.hivecraft.hive.HiveMind;
import com.whileytrue.hivecraft.hive.HiveMindBlockEntity;
import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.network.wired.WiredElement;
import dan200.computercraft.api.network.wired.WiredElementCapability;
import dan200.computercraft.api.network.wired.WiredNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * A HiveMind as part of CC: Tweaked's wired networks: a networking cable or a wired modem on any
 * side of it joins it, and it joins what is on its other sides together, as a cable would. It is a
 * place in the network and nothing more yet: it is no peripheral and has no methods.
 *
 * <p>Compiled against CC: Tweaked's API and only loaded when that mod is installed
 * ({@link HiveMind#NETWORKED}).
 */
public final class HiveMindNetwork {
    private HiveMindNetwork() {}

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterCapabilitiesEvent event) -> event.registerBlockEntity(
                WiredElementCapability.get(), HiveMind.TYPE.get(), (mind, side) -> element(mind)));
    }

    /** Joins the HiveMind to every wired network beside it. Asked again whenever a block beside it changes. */
    public static void join(HiveMindBlockEntity mind) {
        Level level = mind.getLevel();
        Element own = element(mind);
        if (level == null || own == null) return;
        for (Direction side : Direction.values()) {
            BlockPos beside = mind.getBlockPos().relative(side);
            if (!level.isLoaded(beside)) continue;
            WiredElement other = level.getCapability(WiredElementCapability.get(), beside, side.getOpposite());
            if (other != null && other != own) own.node.connectTo(other.getNode());
        }
    }

    /** Takes the HiveMind out of its network: it is being broken. */
    public static void leave(HiveMindBlockEntity mind) {
        if (mind.wired instanceof Element own) own.node.remove();
        mind.wired = null;
    }

    private static Element element(HiveMindBlockEntity mind) {
        if (mind.getLevel() == null || mind.getLevel().isClientSide) return null;
        if (!(mind.wired instanceof Element)) mind.wired = new Element(mind);
        return (Element) mind.wired;
    }

    private static final class Element implements WiredElement {
        private final HiveMindBlockEntity mind;
        private final WiredNode node;

        Element(HiveMindBlockEntity mind) {
            this.mind = mind;
            this.node = ComputerCraftAPI.createWiredNodeForElement(this);
        }

        @Override
        public WiredNode getNode() {
            return node;
        }

        @Override
        public Level getLevel() {
            return mind.getLevel();
        }

        @Override
        public Vec3 getPosition() {
            return Vec3.atCenterOf(mind.getBlockPos());
        }

        @Override
        public String getSenderID() {
            return "hivemind";
        }
    }
}
