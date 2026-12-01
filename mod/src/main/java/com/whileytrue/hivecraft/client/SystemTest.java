package com.whileytrue.hivecraft.client;

import com.mojang.blaze3d.platform.GlUtil;
import java.lang.management.ManagementFactory;

/**
 * What this computer is, and the settings recommended for it. A reading of the machine, not a measurement of
 * the game: it takes no time, and it is a first guess. Measuring the running game (tick time and memory
 * under load) is to come.
 *
 * @param threads   processor threads
 * @param memoryGb  the computer's memory, 0 if it could not be read
 * @param gameGb    the memory the game has been given
 * @param graphics  the graphics card, as the driver names it
 */
public record SystemTest(int threads, int memoryGb, int gameGb, String graphics) {
    public static final int MAX_HIVES = 5;
    private static final long GB = 1024L * 1024L * 1024L;

    public static SystemTest run() {
        long memory = 0;
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean system) {
                memory = system.getTotalMemorySize();
            }
        } catch (Throwable e) {
            // not every Java says; the recommendation goes by what the game was given
        }
        String graphics;
        try {
            graphics = GlUtil.getRenderer();
        } catch (Throwable e) {
            graphics = "?";
        }
        return new SystemTest(Runtime.getRuntime().availableProcessors(), (int) Math.round(memory / (double) GB),
                (int) Math.round(Runtime.getRuntime().maxMemory() / (double) GB), graphics);
    }

    /** 0 (least) to 3: the lower of what the processor and the game's memory allow. */
    private int tier() {
        int byThreads = this.threads >= 12 ? 3 : this.threads >= 8 ? 2 : this.threads >= 6 ? 1 : 0;
        int byMemory = this.gameGb >= 10 ? 3 : this.gameGb >= 8 ? 2 : this.gameGb >= 6 ? 1 : 0;
        return Math.min(byThreads, byMemory);
    }

    public int viewDistance() {
        return new int[] {8, 10, 12, 16}[this.tier()];
    }

    public int simulationDistance() {
        return new int[] {6, 8, 10, 12}[this.tier()];
    }

    /** An estimate until a hive's cost is measured: one hive, and one more for each step up. */
    public int hives() {
        int most = this.threads >= 16 && this.gameGb >= 12 ? MAX_HIVES : this.tier() + 1;
        return Math.min(MAX_HIVES, most);
    }
}
