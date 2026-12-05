package com.whileytrue.hivecraft.compat;

import com.whileytrue.hivecraft.HiveConfig;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * How much a ComputerCraft computer may store, by its kind. CC: Tweaked has one limit for every
 * computer ({@code computer_space_limit}); this mod's config has two, so a normal computer can be
 * the cramped one. The patch in {@code mixin} asks here when a computer's disk is made, which is
 * when it starts: a changed limit reaches a computer the next time it boots.
 *
 * <p>A computer whose item carries its own capacity (CC: Tweaked's storage capacity component)
 * keeps it. CC: Tweaked is not a build dependency of this mod, so its classes are reached by name.
 */
public final class ComputerLimits {
    private ComputerLimits() {}

    /** The CC: Tweaked class that makes a computer's disk ({@code mixin} patches it). */
    public static final String CC_COMPUTER = "dan200.computercraft.shared.computer.core.ServerComputer";

    private static Method getFamily;
    private static Field storageCapacity;

    /** The limit for a computer of this family (NORMAL, ADVANCED or COMMAND), or {@code configured} when the config sets none. */
    public static long forFamily(String family, long configured) {
        int limit;
        try {
            limit = ("NORMAL".equals(family) ? HiveConfig.COMPUTER_SPACE_NORMAL : HiveConfig.COMPUTER_SPACE_ADVANCED).get();
        } catch (IllegalStateException notLoadedYet) {
            return configured;
        }
        return limit <= 0 ? configured : limit;
    }

    /** Called from the patch: {@code computer} is CC: Tweaked's ServerComputer, {@code configured} what it would have used. */
    public static long diskSpace(Object computer, long configured) {
        try {
            if (storageCapacity == null) {
                Field field = computer.getClass().getDeclaredField("storageCapacity");
                field.setAccessible(true);
                storageCapacity = field;
                getFamily = computer.getClass().getMethod("getFamily");
            }
            if (storageCapacity.getLong(computer) > 0) return configured; // this computer has a capacity of its own
            return forFamily(String.valueOf(getFamily.invoke(computer)), configured);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return configured;
        }
    }

    /** Whether CC: Tweaked carries the patch: empty when it is not installed. */
    public static Optional<Boolean> patchApplied() {
        Class<?> computer;
        try {
            computer = Class.forName(CC_COMPUTER, false, ComputerLimits.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            return Optional.empty();
        } catch (Throwable e) { // the patch itself failed to apply
            return Optional.of(false);
        }
        for (Method method : computer.getDeclaredMethods()) {
            if (method.getName().contains("hivecraft$")) return Optional.of(true);
        }
        return Optional.of(false);
    }
}
