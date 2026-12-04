package com.whileytrue.hivecraft.ar;

import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;

/**
 * A peripheral of type {@code ar_controller}. A place holder: it answers who placed it and whether
 * that player is in the world, and says plainly that it cannot draw yet. The drawing methods come
 * with the glasses.
 */
public final class ArControllerPeripheral implements IPeripheral {
    private final ArControllerBlockEntity controller;

    ArControllerPeripheral(ArControllerBlockEntity controller) {
        this.controller = controller;
    }

    @Override
    public String getType() {
        return "ar_controller";
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof ArControllerPeripheral that && that.controller == controller;
    }

    @Override
    public Object getTarget() {
        return controller;
    }

    /** Whether the controller can draw on glasses. Not yet: the second value says so. */
    @LuaFunction(mainThread = true)
    public final Object[] isReady() {
        return new Object[] {false, "the AR Controller cannot draw yet: it only knows its owner"};
    }

    /** The name of the player who placed the controller ("" when nobody did). */
    @LuaFunction(mainThread = true)
    public final String getOwner() {
        return controller.ownerName();
    }

    /** The uuid of the player who placed the controller, or nil. */
    @LuaFunction(mainThread = true)
    @Nullable
    public final String getOwnerUuid() {
        return controller.owner() == null ? null : controller.owner().toString();
    }

    /** Whether the owner is in the world now. */
    @LuaFunction(mainThread = true)
    public final boolean isOwnerOnline() {
        return controller.owner() != null && controller.getLevel() instanceof ServerLevel level
                && level.getServer().getPlayerList().getPlayer(controller.owner()) != null;
    }
}
