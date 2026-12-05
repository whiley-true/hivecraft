package com.whileytrue.hivecraft.world;

/**
 * A setting that is a whole number on a slider. Its words are hivecraft.set.<id>, with .info for the
 * tooltip and .off for 0 where 0 is no limit.
 *
 * @param step    the slider moves in steps of this
 * @param divisor the number is shown and written divided by this: 15 with divisor 10 is 1.5
 * @param zeroUnlimited 0 means no limit, and is worded and written so ("unlimited")
 */
public record Num(String id, int min, int max, int step, int start, int divisor, boolean zeroUnlimited) {
    public Num(String id, int min, int max, int step, int start) {
        this(id, min, max, step, start, 1, false);
    }

    /** The nearest value the slider can stand at. */
    public int nearest(int value) {
        int clamped = Math.max(this.min, Math.min(this.max, value));
        return this.min + Math.round((clamped - this.min) / (float) this.step) * this.step;
    }
}
