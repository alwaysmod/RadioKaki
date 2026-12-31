package com.radiokaki;

/**
 * The time as the song feed's server has it. Song times come from there, and a car unit's own
 * clock can be well off. Until the feed has answered, and while the two roughly agree, this is
 * the device's clock.
 */
final class ServerClock {
    private static final long AGREE_MS = 5_000;   // The server only tells whole seconds, and late.
    private static final long STEADY_MS = 2_000;  // Smaller changes would make the progress jump.

    private static volatile long offset;

    static long now() {
        return System.currentTimeMillis() + offset;
    }

    /** Takes the time in an answer: its date, and how many seconds it sat in a cache. */
    static synchronized void heard(long date, int age) {
        if (date > 0) {
            offset = offset(offset, date + Math.max(0, age) * 1000L, System.currentTimeMillis());
        }
    }

    /** The new offset, given the one so far. */
    static long offset(long before, long server, long device) {
        long found = server - device;
        if (Math.abs(found) < AGREE_MS) return 0;
        return Math.abs(found - before) < STEADY_MS ? before : found;
    }
}
