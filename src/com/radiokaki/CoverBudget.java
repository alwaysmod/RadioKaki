package com.radiokaki;

import java.util.ArrayDeque;

/**
 * Rations the calls to Apple's search, which allows about 20 a minute. Lists of earlier songs get
 * less than the whole, so that there is always room for the song on air.
 */
final class CoverBudget {
    private static final long WINDOW_MS = 60_000;
    private static final long REFUSED_MS = 5 * 60_000;
    private static final int LIMIT = 15, BACKGROUND_LIMIT = 10;

    private final ArrayDeque<Long> all = new ArrayDeque<>(), background = new ArrayDeque<>();
    private long pausedUntil;

    /** Whether a call may be made now. If so, it is counted. */
    synchronized boolean take(boolean onAir, long now) {
        forget(all, now);
        forget(background, now);
        if (now < pausedUntil || all.size() >= LIMIT) return false;
        if (!onAir) {
            if (background.size() >= BACKGROUND_LIMIT) return false;
            background.add(now);
        }
        all.add(now);
        return true;
    }

    /** Apple turned a call down: ask nothing for a while. */
    synchronized void refused(long now) {
        pausedUntil = now + REFUSED_MS;
    }

    private static void forget(ArrayDeque<Long> calls, long now) {
        while (!calls.isEmpty() && now - calls.peek() >= WINDOW_MS) calls.remove();
    }
}
