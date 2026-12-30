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
        check(m.startedAt(a, 6_000, 1_100_000) == 1_000_000, "tuned in mid-song: the feed's time");

        m.heard("X - Bravo", a, 100_000);
        m.filter(b, 130_000);  // The feed answers late; the marker still sets the time.
        check(m.startedAt(b, 130_000, 1_271_000) == 1_241_000, "timed from the marker");

        // A song its marker does not name is taken to lag as much as the last one.
        check(m.startedAt(c, 200_000, 1_500_000) == 1_441_000, "same lag");

        m.tunedIn();
        m.heard("X - Charlie", b, 300_000);
        m.filter(c, 301_000);
        check(m.startedAt(c, 301_000, 1_600_000) == 1_441_000, "reconnected mid-song");

        m.reset();
        check(m.startedAt(c, 400_000, 1_700_000) == 1_400_000, "another station");
    }

    public static void main(String[] args) throws Exception {
        timing();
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
        m.reset();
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
        m.reset();
        check(m.delay(10_000, null) == 10_000, "new station starts unproven");
        check(m.filter(unnamed, 500_000) == unnamed, "and holds nothing back");
        System.out.println("MarkersTest passed");
    }
}
