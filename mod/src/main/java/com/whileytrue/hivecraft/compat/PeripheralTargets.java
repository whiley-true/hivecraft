package com.whileytrue.hivecraft.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Where a peripheral may move things to. The pack's rule is that nothing travels through a
 * ComputerCraft cable: CC: Tweaked's own pushItems and pullItems are switched off in its config,
 * and this closes the same door in Advanced Peripherals.
 *
 * <p>Advanced Peripherals names the far end of a transfer with a string. One that starts with
 * {@code @} is a side of the block ({@code @top}; a bare {@code @} is the player on an inventory
 * manager) and stays allowed. Any other string is the name of a peripheral on the computer's
 * network, and that is refused.
 *
 * <p>Neither mod is a build dependency of this one, so their classes are reached by name.
 */
public final class PeripheralTargets {
    private PeripheralTargets() {}

    /** The Advanced Peripherals class that resolves every transfer target ({@code mixin} patches it). */
    public static final String AP_BASE = "de.srendi.advancedperipherals.lib.peripherals.BasePeripheral";

    /** A name no peripheral has, so a lookup by it finds nothing. */
    public static final String NOTHING = "\u0000hivecraft:refused";

    private static final String LUA_EXCEPTION = "dan200.computercraft.api.lua.LuaException";

    public static boolean allowed(String target) {
        return target == null || target.startsWith("@");
    }

    public static String refusal(String target) {
        return "'" + target + "' is a peripheral on the network, and nothing moves through the network here."
                + " Name a side of this block instead, such as '@top'";
    }

    /** For a lookup that reports failure by throwing: the target, or a Lua error the program sees. */
    public static String orRefuse(String target) {
        if (allowed(target)) return target;
        throw PeripheralTargets.<RuntimeException>sneak(luaError(refusal(target)));
    }

    /** For a lookup that reports failure by returning nothing: the target, or {@link #NOTHING}. */
    public static String orNothing(String target) {
        return allowed(target) ? target : NOTHING;
    }

    /**
     * Whether Advanced Peripherals carries the patch: empty when it is not installed, otherwise
     * true or false. Loading the class is what applies the patch, so this also brings a patch
     * that no longer fits (a changed Advanced Peripherals) to light at world start.
     */
    public static Optional<Boolean> patchApplied() {
        Class<?> base;
        try {
            base = Class.forName(AP_BASE, false, PeripheralTargets.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return Optional.empty();
        } catch (Throwable e) { // the patch itself failed to apply
            return Optional.of(false);
        }
        for (Method method : base.getDeclaredMethods()) {
            if (method.getName().contains("hivecraft$")) return Optional.of(true);
        }
        return Optional.of(false);
    }

    /** CC: Tweaked's own error type, so the program gets a plain error and the log stays quiet. */
    private static Throwable luaError(String message) {
        try {
            Constructor<?> make = Class.forName(LUA_EXCEPTION, true, PeripheralTargets.class.getClassLoader())
                    .getConstructor(String.class);
            return (Throwable) make.newInstance(message);
        } catch (ReflectiveOperationException | LinkageError e) {
            return new IllegalArgumentException(message);
        }
    }

    /** Throws a checked exception from a method that does not declare it. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneak(Throwable error) throws T {
        throw (T) error;
    }
}
