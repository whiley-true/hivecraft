package com.whileytrue.hivecraft.compat;

import com.whileytrue.hivecraft.HiveConfig;
import dev.su5ed.mffs.blockentity.ProjectorBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * No force field runs for ever. A projector has a run time: every tick it is switched on uses it,
 * every tick it is off gives some back. One that has used it all must recharge in full before it
 * can be switched on again, and one whose field was beaten down by hits stays off for a while.
 * A projector held off this way reads as not active to MFFS itself, so its field falls and no
 * button, redstone signal or computer brings it back early.
 *
 * <p>The numbers are kept on the projector (the block entity's own persistent data), so they
 * travel with the chunk. They only move while the chunk is loaded.
 *
 * <p>Called from the mixins on MFFS's {@code FortronBlockEntity.isActive} and
 * {@code ProjectorBlockEntity.tickServer}.
 */
public final class ForceFieldLimits {
    private ForceFieldLimits() {}

    /** Run time used, in thousandths of a tick. */
    private static final String USED = "hivecraft_run_used";
    /** Set once the whole run time is used, until it is all back. */
    private static final String RECHARGING = "hivecraft_recharging";
    /** The game time until which a breached projector stays off. */
    private static final String DOWN_UNTIL = "hivecraft_down_until";
    private static final long TICK = 1000;

    /** Whether the machine is a projector that may not run now. Always false on a client. */
    public static boolean locked(Object machine) {
        if (!(machine instanceof ProjectorBlockEntity projector)) return false;
        Level level = projector.getLevel();
        if (level == null || level.isClientSide) return false;
        CompoundTag data = projector.getPersistentData();
        return data.getBoolean(RECHARGING) || level.getGameTime() < data.getLong(DOWN_UNTIL);
    }

    /** One server tick of a projector: uses run time while it is on, gives it back while it is off. */
    public static void tick(Object machine) {
        if (!(machine instanceof ProjectorBlockEntity projector) || projector.getLevel() == null) return;
        CompoundTag data = projector.getPersistentData();
        long max = maxUsed();
        long used = data.getLong(USED);
        boolean recharging = data.getBoolean(RECHARGING);
        if (max <= 0) { // no limit: forget what was counted
            if (used != 0 || recharging) {
                data.remove(USED);
                data.remove(RECHARGING);
                projector.setChanged();
            }
            return;
        }
        long before = used;
        if (projector.isActive()) { // false while locked: the mixin sees to it
            used = Math.min(max, used + TICK);
            if (used >= max) recharging = true;
        } else if (used > 0) {
            used = Math.max(0, used - rechargeStep(max));
            if (used == 0) recharging = false;
        }
        if (used == before) return;
        data.putLong(USED, used);
        if (recharging != data.getBoolean(RECHARGING)) {
            data.putBoolean(RECHARGING, recharging);
            projector.setChanged();
        } else if (projector.getTicks() % 100 == 0) {
            projector.setChanged();
        }
    }

    /** Hits emptied the projector: it stays off for the breach time. */
    public static void breach(ProjectorBlockEntity projector) {
        if (projector.getLevel() == null) return;
        projector.getPersistentData().putLong(DOWN_UNTIL, projector.getLevel().getGameTime() + HiveConfig.BREACH_SECONDS.get() * 20L);
        projector.setChanged();
    }

    /** Seconds the projector may still run before it must recharge; infinite with no limit, 0 while it recharges. */
    public static double runTimeLeft(ProjectorBlockEntity projector) {
        long max = maxUsed();
        if (max <= 0) return Double.POSITIVE_INFINITY;
        CompoundTag data = projector.getPersistentData();
        return data.getBoolean(RECHARGING) ? 0 : (max - data.getLong(USED)) / (double) TICK / 20.0;
    }

    /** Seconds until the projector may be switched on again; 0 when it may be now. */
    public static double lockTime(ProjectorBlockEntity projector) {
        if (projector.getLevel() == null) return 0;
        CompoundTag data = projector.getPersistentData();
        double breach = Math.max(0, data.getLong(DOWN_UNTIL) - projector.getLevel().getGameTime()) / 20.0;
        long max = maxUsed();
        if (max <= 0 || !data.getBoolean(RECHARGING)) return breach;
        return Math.max(breach, Math.ceil(data.getLong(USED) / (double) rechargeStep(max)) / 20.0);
    }

    private static long maxUsed() {
        return HiveConfig.MAX_RUN_SECONDS.get() * 20L * TICK;
    }

    /** What one tick switched off gives back: the whole run time over the recharge time. */
    private static long rechargeStep(long max) {
        long ticks = HiveConfig.RECHARGE_SECONDS.get() * 20L;
        return ticks <= 0 ? max : Math.max(1, max / ticks);
    }
}
