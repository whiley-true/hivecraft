package com.whileytrue.hivecraft.world;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * A world that will not close. When a server stops it saves everything, then goes on letting go of its
 * chunks until none has anything left to do, however long that takes. Quit while the world was still being
 * made (the pregeneration, with the game held) and that last step has been seen never to end: on
 * 2026-12-04 a player's own game sat on "Saving world" with its server thread putting the same chunks back
 * on the list to let go of, for ever, the pregeneration itself having stopped as it should. It does not
 * happen every time: a server that runs on its own, stopped the same way, closed in seconds on one try and
 * hung on the next with one chunk left. Why that chunk never settles is not known.
 *
 * So the letting go is given a limit. Everything is saved before it begins; once a server has been
 * stopping for LIMIT_SECONDS, the chunks still on the list are left where they are (mixin/StopGuardMixin)
 * and the server closes, which saves once more as it does. Nothing is lost by it: the limit only ends
 * work that was not getting anywhere. It is said in the log when it happens, with how much was left.
 */
public final class StopGuard {
    public static final int LIMIT_SECONDS = 30;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile long stoppingAt; // when the server began to stop, in milliseconds; 0 = it is not stopping
    private static volatile boolean said;

    private StopGuard() {
    }

    /** The server has begun to stop. */
    public static void stopping() {
        stoppingAt = System.currentTimeMillis();
        said = false;
    }

    /** The server has stopped, or another has started: nothing is being waited for. */
    public static void clear() {
        stoppingAt = 0;
        said = false;
    }

    /** Whether the server has been stopping for longer than it should take to let go of its chunks. */
    public static boolean givenUp() {
        return givenUp(stoppingAt, System.currentTimeMillis());
    }

    /** Whether a stop begun at one time has run past the limit at another. */
    public static boolean givenUp(long began, long now) {
        return began > 0 && now - began > LIMIT_SECONDS * 1000L;
    }

    /** Says once, in the log, that the wait was ended, and with how much still on the list. */
    public static void say(int waiting) {
        if (said) return;
        said = true;
        LOGGER.warn("HiveCraft: the world was still letting go of chunks {} seconds after the server began to stop ({} waiting); "
                + "everything was saved before that, so the wait is ended and the server closes", LIMIT_SECONDS, waiting);
    }
}
