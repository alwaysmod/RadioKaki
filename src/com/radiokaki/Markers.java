package com.radiokaki;

import java.util.Locale;

/**
 * The stream carries a marker, such as "ARTIST - TITLE", where each song or jingle starts. A new
 * one means the song feed is worth asking straight away, and tells when a song has ended. The
 * feed is often ahead of the audio, so a new song also waits for its marker. A station that sends
 * none is left to the ordinary polling.
 */
final class Markers {
    private static final long CHECK_MS = 2_500;    // Between checks while the feed catches up
    private static final long WAIT_MS = 15_000;    // For the feed to list the marker's song
    private static final long HOLD_MS = 30_000;    // The longest a listed song waits for its marker
    private static final long HOLD_POLL_MS = 5_000;
    private static final long PROVEN_IDLE_MS = 30_000;
    static final long USUAL_LAG_MS = 13_000;           // Until a station's own lag is measured
    private static final long LEAST_LAG_MS = 5_000;    // Those outside these are odd: a song put
    private static final long MOST_LAG_MS = 22_000;    // on late, or picked up again after a jingle
    private static final long SAME_LAG_MS = 3_000;     // Markers only come every 2.7 seconds.

    private String marker = "";
    private long deadline;     // While checking, else 0
    private String heard;      // The song a marker has named, or null
    private String ended;      // The song a later marker took off air, or null
    private boolean proven;    // This station's markers have named a song from the feed
    private NowPlaying onAir;  // What filter last returned
    private String held;       // The song waiting for its marker, or null
    private long holdUntil;
    private boolean joining = true;  // The next marker is what was already on, not a start
    private long markerAt;           // When the marker was heard, or -1 if not at a start
    private long heardAt = -1;       // The same for the song in heard
    private boolean measured;        // Whether that has been used to work out the lag
    private long lag = USUAL_LAG_MS; // How far the audio runs behind the feed's start times
    private long oddLag;             // The last one measured, if it was odd, else 0

    /** Another station, whose audio was last known to run {@code lag} behind the feed. */
    void reset(long lag) {
        marker = "";
        deadline = 0;
        heard = null;
        ended = null;
        proven = false;
        onAir = null;
        held = null;
        heardAt = -1;
        measured = false;
        this.lag = lag;
        oddLag = 0;
        tunedIn();
    }

    /** The stream has been joined afresh, part way through whatever is on. */
    void tunedIn() {
        joining = true;
    }

    /**
     * When the song started as heard, in epoch milliseconds; {@code now} is the clock of the
     * other methods and {@code wall} the same moment as epoch time.
     */
    long startedAt(NowPlaying song, long now, long wall) {
        if (song.start <= 0) return 0;
        if (heardAt >= 0 && key(song).equals(heard)) {
            long start = wall - (now - heardAt);
            if (!measured) learn(start - song.start);
            measured = true;
            return start;
        }
        return song.start + lag;
    }

    /** An odd lag only counts once the next song has it too. */
    private void learn(long found) {
        boolean odd = found < LEAST_LAG_MS || found > MOST_LAG_MS;
        if (!odd || oddLag != 0 && Math.abs(found - oddLag) < SAME_LAG_MS) lag = found;
        oddLag = odd ? found : 0;
    }

    /** How far the audio runs behind the feed, to give to {@link #reset} next time. */
    long lag() {
        return lag;
    }

    /** Takes a marker as it plays. Returns whether to ask the feed now. */
    boolean heard(String text, NowPlaying shown, long now) {
        if (text == null || text.trim().isEmpty()) return false;
        boolean joined = joining;
        joining = false;
        if (text.equals(marker)) return false;
        marker = text;
        markerAt = joined ? -1 : now;
        if (names(shown)) {  // The feed was ahead of the audio.
            confirm(shown);
            return false;
        }
        deadline = now + WAIT_MS;
        return true;
    }

    /** The song to show, given the feed's latest answer. */
    NowPlaying filter(NowPlaying latest, long now) {
        onAir = choose(latest, now);
        return onAir;
    }

    private NowPlaying choose(NowPlaying latest, long now) {
        boolean waitedEnough = deadline != 0 && now >= deadline;
        if (waitedEnough) deadline = 0;
        if (latest == null || names(latest) || !proven || key(latest).equals(heard)) held = null;
        if (latest == null) return null;
        if (names(latest)) {
            confirm(latest);
            return latest;
        }
        if (proven && !key(latest).equals(heard)) {  // Listed, but not yet heard
            if (!key(latest).equals(held)) {
                held = key(latest);
                holdUntil = now + HOLD_MS;
            }
            // Or the marker was this song, spelled another way.
            if (now >= holdUntil || waitedEnough && marker.contains(" - ")) {
                held = null;
                return latest;
            }
            if (onAir != null && key(onAir).equals(ended)) return null;
            return waitedEnough ? null : onAir;
        }
        // Still the song heard before this marker: it is over.
        if (waitedEnough && key(latest).equals(heard)) ended = key(latest);
        return key(latest).equals(ended) ? null : latest;
    }

    /** The feed could not be read, so go back to the ordinary timing. */
    void failed() {
        deadline = 0;
    }

    /** How long to wait before the next check, given what the ordinary polling would do. */
    long delay(long ordinary, NowPlaying shown) {
        if (deadline != 0) return CHECK_MS;
        if (held != null) return Math.min(ordinary, HOLD_POLL_MS);
        // Between songs, a proven station's markers say when to look. Not if the last one reads
        // like a song the feed has yet to list.
        if (shown == null && proven && !marker.contains(" - ")) return PROVEN_IDLE_MS;
        return ordinary;
    }

    private void confirm(NowPlaying song) {
        if (!key(song).equals(heard)) {
            heardAt = markerAt;
            measured = false;
        }
        heard = key(song);
        held = null;
        if (heard.equals(ended)) ended = null;
        proven = true;
        deadline = 0;
    }

    private boolean names(NowPlaying song) {
        int dash = marker.indexOf(" - ");
        if (song == null || dash < 0) return false;
        String title = plain(song.title);
        return !title.isEmpty() && title.equals(plain(marker.substring(dash + 3)));
    }

    private static String key(NowPlaying song) {
        return song.start + "\n" + song.title;
    }

    /** Letters and digits only, so that case, spacing and punctuation do not matter. */
    private static String plain(String s) {
        StringBuilder out = new StringBuilder();
        s.toLowerCase(Locale.ROOT).codePoints()
                .filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }
}
