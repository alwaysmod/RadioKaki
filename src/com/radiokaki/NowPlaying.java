package com.radiokaki;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** The song on air, from Triton's public now-playing feed. */
final class NowPlaying {
    /** Grace period after a song's stated end; the stream also lags the feed. */
    private static final long GRACE_MS = 30_000;

    private static final long IDLE_POLL_MS = 10_000;  // No song, or no timing
    private static final long MID_POLL_MS = 30_000;   // Catches songs cut short
    private static final long END_POLL_MS = 4_000;    // Waiting for the next song
    private static final long END_WINDOW_MS = 5_000;  // Before the stated end

    final String title;
    final String artist;
    final long start;     // Epoch milliseconds, 0 if not published
    final long duration;  // Milliseconds, 0 if not published

    private NowPlaying(String title, String artist, long start, long duration) {
        this.title = title;
        this.artist = artist;
        this.start = start;
        this.duration = duration;
    }

    /** Whether the song should still be on air at the given time. */
    boolean current(long now) {
        return start <= 0 || duration <= 0 || now <= start + duration + GRACE_MS;
    }

    /** A station's own jingle, as listed by the feeds that publish no song lengths. */
    boolean jingle() {
        return artist.isEmpty() && duration <= 0;
    }

    /**
     * How far into the song the given time is, or -1 if the feed did not say when it started or
     * how long it runs. {@code from} is when it started as heard, which can be later than the
     * feed says: see {@link Markers#startedAt}.
     */
    long position(long now, long from) {
        if (start <= 0 || duration <= 0) return -1;
        return Math.max(0, Math.min(duration, now - from));
    }

    /** How long to wait before asking the feed again. */
    static long pollDelay(NowPlaying song, long now) {
        if (song == null || song.start <= 0 || song.duration <= 0) return IDLE_POLL_MS;
        long untilWindow = song.start + song.duration - END_WINDOW_MS - now;
        return Math.max(END_POLL_MS, Math.min(MID_POLL_MS, untilWindow));
    }

    static NowPlaying fetch(String mount) throws Exception {
        List<NowPlaying> songs = fetch(mount, 1);
        return onAir(songs, ServerClock.now());
    }

    /** The latest songs published for a station, newest first. */
    static List<NowPlaying> fetch(String mount, int count) throws Exception {
        URL url = new URL("https://np.tritondigital.com/public/nowplaying?mountName=" + mount
                + "&numberToFetch=" + count + "&eventType=track");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try (InputStream in = c.getInputStream()) {
            ServerClock.heard(c.getDate(), c.getHeaderFieldInt("Age", 0));
            return parseAll(in);
        } finally {
            c.disconnect();
        }
    }

    /** Returns null when no song is on air (talk segment, ads, or nothing published). */
    static NowPlaying parse(InputStream xml, long now) throws Exception {
        return onAir(parseAll(xml), now);
    }

    static NowPlaying onAir(List<NowPlaying> songs, long now) {
        return songs.isEmpty() || songs.get(0).jingle() || !songs.get(0).current(now)
                ? null : songs.get(0);
    }

    /**
     * The songs before the one on air, newest first. The feed is often ahead of the audio, so the
     * song being heard, if known, is what counts; else {@code title} is null.
     */
    static List<NowPlaying> earlier(List<NowPlaying> songs, String title, String artist,
            long now) {
        int from = onAir(songs, now) == null ? 0 : 1;
        for (int i = 0; title != null && i < songs.size(); i++) {
            if (songs.get(i).title.equals(title) && songs.get(i).artist.equals(artist)) {
                from = i + 1;
                break;
            }
        }
        List<NowPlaying> earlier = new ArrayList<>(songs.subList(from, songs.size()));
        earlier.removeIf(NowPlaying::jingle);
        return earlier;
    }

    static List<NowPlaying> parseAll(InputStream xml) throws Exception {
        NodeList entries = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(xml).getElementsByTagName("nowplaying-info");
        List<NowPlaying> songs = new ArrayList<>();
        for (int e = 0; e < entries.getLength(); e++) {
            NodeList props = ((Element) entries.item(e)).getElementsByTagName("property");
            String title = "", artist = "";
            long start = 0, duration = 0;
            for (int i = 0; i < props.getLength(); i++) {
                Element p = (Element) props.item(i);
                String value = p.getTextContent().trim();
                switch (p.getAttribute("name")) {
                    case "cue_title": title = value; break;
                    case "track_artist_name": artist = value; break;
                    case "cue_time_start": start = number(value); break;
                    case "cue_time_duration": duration = number(value); break;
                    default: break;
                }
            }
            if (!title.isEmpty()) {
                songs.add(new NowPlaying(tidy(title), tidy(artist), start, duration));
            }
        }
        return songs;
    }

    /** The feed often shouts. Text that already has lowercase letters is left as written. */
    static String tidy(String s) {
        if (s.codePoints().anyMatch(Character::isLowerCase)) return s;
        StringBuilder out = new StringBuilder();
        // Split before each word: after a space or punctuation, but not inside "DON'T" or "P!NK".
        for (String word : s.split("(?<=[\\s(\\[{\\-/.&+,\"])")) {
            if (word.matches("(DJ|MC|TV|UK|USA|II|III)\\W*")) {
                out.append(word);
            } else {
                int first = word.offsetByCodePoints(0, Math.min(1, word.length()));
                out.append(word, 0, first).append(word.substring(first).toLowerCase(Locale.ROOT));
            }
        }
        return out.toString();
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
