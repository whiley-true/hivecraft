package com.whileytrue.hivecraft.power;

import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import java.util.OptionalLong;

/**
 * The global {@code hivecraft} table every computer and turtle gets:
 *
 * <ul>
 * <li>{@code hivecraft.wakeIn(seconds)}: switch this computer on again in that many seconds (1 to
 * 86400) of world time, counted from now. It does not switch it off: call {@code os.shutdown()}
 * next. A second call replaces the first. Returns the seconds.</li>
 * <li>{@code hivecraft.wakeDue()}: seconds until the timer set, nil when there is none.</li>
 * <li>{@code hivecraft.cancelWake()}: forget the timer; true when there was one.</li>
 * </ul>
 *
 * The timer belongs to the block the computer stands in when it asks (see {@link WakeTimers}), so
 * it is for computers and turtles, not pocket computers.
 */
public final class WakeApi implements ILuaAPI {
    private final IComputerSystem computer;

    public WakeApi(IComputerSystem computer) {
        this.computer = computer;
    }

    @Override
    public String[] getNames() {
        return new String[]{"hivecraft"};
    }

    @LuaFunction(mainThread = true)
    public final int wakeIn(double seconds) throws LuaException {
        if (!(seconds >= 1 && seconds <= WakeTimers.MAX_SECONDS)) {
            throw new LuaException("Expected 1 to " + WakeTimers.MAX_SECONDS + " seconds, got " + seconds);
        }
        int whole = (int) Math.ceil(seconds);
        WakeTimers.schedule(computer.getLevel(), computer.getPosition(), computer.getID(), whole);
        return whole;
    }

    @LuaFunction(mainThread = true)
    public final Object[] wakeDue() {
        OptionalLong due = WakeTimers.due(computer.getLevel().getServer(), computer.getID());
        return due.isPresent() ? new Object[]{due.getAsLong()} : new Object[]{null};
    }

    @LuaFunction(mainThread = true)
    public final boolean cancelWake() {
        return WakeTimers.cancel(computer.getLevel().getServer(), computer.getID());
    }
}
