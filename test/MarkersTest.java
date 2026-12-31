package com.radiokaki;

import java.io.ByteArrayInputStream;

/** Host-side checks of the stream markers. */
public class MarkersTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static NowPlaying song(String title, long start) throws Exception {
        String xml = "<l><nowplaying-info><property name=\"cue_title\">" + title
                + "</property><property name=\"cue_time_start\">" + start
                + "</property></nowplaying-info></l>";
        return NowPlaying.parseAll(new ByteArrayInputStream(xml.getBytes("UTF-8"))).get(0);
    }

    /** The feed runs ahead of the audio, so a song is timed from its marker. */
    private static void timing() throws Exception {
        NowPlaying a = song("Alpha", 1_000_000), b = song("Bravo", 1_200_000),
                c = song("Charlie", 1_400_000);
        Markers m = new Markers();
        // The first marker is the song already on when we tune in, not its start.
        m.heard("X - Alpha", null, 5_000);
        m.filter(a, 6_000);
        check(m.startedAt(a, 6_000, 1_100_000) == 1_013_000, "tuned in mid-song: the usual lag");

        m.heard("X - Bravo", a, 100_000);
        m.filter(b, 113_000);  // The feed answers late; the marker still sets the time.
        check(m.startedAt(b, 113_000, 1_224_000) == 1_211_000, "timed from the marker");

        // A song its marker does not name is taken to lag as much as the last one.
        check(m.startedAt(c, 200_000, 1_500_000) == 1_411_000, "same lag");

        m.tunedIn();
        m.heard("X - Charlie", b, 300_000);
        m.filter(c, 301_000);
        check(m.startedAt(c, 301_000, 1_600_000) == 1_411_000, "reconnected mid-song");

        m.reset(Markers.USUAL_LAG_MS);
        check(m.startedAt(c, 400_000, 1_700_000) == 1_413_000, "another station");
        m.reset(11_000);
        check(m.startedAt(c, 400_000, 1_700_000) == 1_411_000, "back to one measured before");
    }

    /** Plays a song's start, {@code lag} behind the feed, and returns the lag then kept. */
    private static long after(Markers m, String title, long start, long lag) throws Exception {
        NowPlaying s = song(title, start);
        m.heard("X - " + title, null, start + lag);  // The two clocks are the same here.
        m.filter(s, start + lag);
        check(m.startedAt(s, start + lag, start + lag) == start + lag, title + " from its marker");
        m.startedAt(s, start + lag + 9_000, start + lag + 9_000);  // Asked again as it plays
        return m.lag();
    }

    private static void oddLags() throws Exception {
        Markers m = new Markers();
        m.heard("JINGLE", null, 1);
        check(after(m, "One", 1_000_000, 12_000) == 12_000, "measured");
        check(after(m, "Two", 2_000_000, 29_000) == 12_000, "an odd one is left out");
        check(after(m, "Three", 3_000_000, 14_000) == 14_000, "back to normal");
        check(after(m, "Four", 4_000_000, 29_000) == 14_000, "odd again, but not in a row");
        check(after(m, "Five", 5_000_000, 90_000) == 14_000, "odd in another way");
        check(after(m, "Six", 6_000_000, 29_000) == 14_000, "and another");
        check(after(m, "Seven", 7_000_000, 28_000) == 28_000, "twice in a row: the station's own");
    }

    public static void main(String[] args) throws Exception {
        timing();
        oddLags();
        NowPlaying first = song("OB-LA-DI, OB-LA-DA", 1), next = song("银耳", 2);
        Markers m = new Markers();

        check(m.delay(10_000, null) == 10_000, "no markers: ordinary polling");
        check(!m.heard("BEATLES - OB-LA-DI, OB-LA-DA", first, 0), "feed already there");
        check(m.delay(10_000, null) == 10_000, "a song-like marker keeps the ordinary wait");

        check(m.heard("STATION JINGLE", first, 100_000), "jingle asks the feed");
        check(!m.heard("STATION JINGLE", first, 101_000), "repeated marker");
        check(m.filter(first, 102_000) == first, "song stays while waiting");
        check(m.delay(30_000, first) == 2_500, "quick checks");
        check(m.filter(first, 115_000) == null, "song over");
        check(m.filter(first, 130_000) == null, "and stays over");
        check(m.delay(10_000, null) == 30_000, "proven station polls less between songs");

        check(m.heard("Yisa Yu 郁可唯 - 银耳", null, 200_000), "next song asks the feed");
        check(m.filter(first, 201_000) == null, "old song not brought back");
        check(m.filter(next, 204_000) == next, "new song");
        check(m.delay(30_000, next) == 30_000, "checks stop once the feed catches up");

        // A jingle, then the next song before the wait is up: no flash of the programme.
        check(m.heard("LINER", next, 300_000), "liner");
        check(m.heard("BEATLES - OB-LA-DI, OB-LA-DA", next, 305_000), "song after liner");
        check(m.filter(next, 315_000) == next, "wait restarts");

        // The feed is ahead: its next song waits for the marker.
        NowPlaying early = song("Early Bird", 3);
        m.reset(Markers.USUAL_LAG_MS);
        m.heard("Yisa Yu 郁可唯 - 银耳", null, 318_000);
        check(m.filter(next, 319_000) == next, "current song");
        check(m.filter(early, 320_000) == next, "held until heard");
        check(m.delay(30_000, next) == 5_000, "looks again while holding");
        check(m.heard("SINGER - Early Bird", next, 330_000), "its marker plays");
        check(m.filter(early, 331_000) == early, "shown with its marker");

        // A song the marker spells differently is shown after a while anyway.
        NowPlaying unnamed = song("Spelled Differently", 4);
        check(m.filter(unnamed, 340_000) == early, "held");
        check(m.filter(unnamed, 370_000) == unnamed, "but not for ever");
        NowPlaying other = song("Other Spelling", 5);
        check(m.heard("SINGER - Othr Spelling", unnamed, 380_000), "marker");
        check(m.filter(other, 381_000) == unnamed, "held while waiting");
        check(m.filter(other, 395_000) == other, "shown once the wait is up, no programme between");

        m.heard("JINGLE", unnamed, 400_000);
        m.failed();
        check(m.delay(10_000, null) != 2_500, "a failed check ends the quick ones");
        m.reset(Markers.USUAL_LAG_MS);
        check(m.delay(10_000, null) == 10_000, "new station starts unproven");
        check(m.filter(unnamed, 500_000) == unnamed, "and holds nothing back");
        System.out.println("MarkersTest passed");
    }
}
