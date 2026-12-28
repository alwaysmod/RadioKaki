package com.radiokaki;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.icu.text.Transliterator;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.json.JSONArray;
import org.json.JSONObject;

/** Cover art from the iTunes Search API. Blocking: call off the main thread. */
final class Artwork {
    private static final LruCache<String, Object> CACHE = new LruCache<>(20);
    private static final Object NONE = new Object();  // Looked up, nothing found.

    private static final long RETRY_AFTER_MS = 60_000;  // Apple limits how often we may ask.
    private static final LruCache<String, Long> FAILED = new LruCache<>(20);

    /** Returns null if there is no confident match or the lookup fails. */
    static Bitmap find(String title, String artist) {
        String key = title + '\n' + artist;
        Object cached = CACHE.get(key);
        if (cached != null) return cached == NONE ? null : (Bitmap) cached;
        Long failed = FAILED.get(key);
        if (failed != null && SystemClock.elapsedRealtime() - failed < RETRY_AFTER_MS) return null;
        try {
            Bitmap found = search(title, artist);
            CACHE.put(key, found == null ? NONE : found);
            return found;
        } catch (Exception e) {
            Log.w("RadioKaki", "Artwork lookup failed", e);
            FAILED.put(key, SystemClock.elapsedRealtime());
            return null;  // Not cached, so a later poll tries again.
        }
    }

    /** Whether a lookup has completed, with or without a match. */
    static boolean known(String title, String artist) {
        return CACHE.get(title + '\n' + artist) != null;
    }

    private static Bitmap search(String title, String artist) throws Exception {
        Bitmap found = search(title, artist, "SG");
        // The Singapore store lists many Chinese songs under English names; Taiwan's does not.
        if (found == null && title.codePoints()
                .anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)) {
            found = search(title, artist, "TW");
        }
        if (found == null && !artist.isEmpty()) found = searchArtist(title, artist);
        return found;
    }

    private static Bitmap search(String title, String artist, String country) throws Exception {
        return pick(results("search?media=music&entity=song&limit=10&country=" + country
                + "&term=" + encode(artist + " " + title)), title, artist);
    }

    /**
     * Apple's song search sometimes returns only covers of a hit and leaves out the original,
     * which is still listed among the artist's songs.
     */
    private static Bitmap searchArtist(String title, String artist) throws Exception {
        JSONArray artists = results("search?media=music&entity=musicArtist&limit=1&country=SG&term="
                + encode(ArtMatch.artists(artist)[0]));
        if (artists.length() == 0) return null;
        return pick(results("lookup?entity=song&limit=200&country=SG&id="
                + artists.getJSONObject(0).getLong("artistId")), title, artist);
    }

    private static JSONArray results(String query) throws Exception {
        String url = "https://itunes.apple.com/" + query;
        return new JSONObject(new String(get(url), "UTF-8")).getJSONArray("results");
    }

    private static String encode(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    /** The cover of the first result that is this song, or null. */
    private static Bitmap pick(JSONArray results, String title, String artist) throws Exception {
        for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String image = r.optString("artworkUrl100");
            if (!image.isEmpty() && ArtMatch.matches(simplified(title), simplified(artist),
                    simplified(r.optString("trackName")), simplified(r.optString("artistName")))) {
                byte[] bytes = get(image.replace("100x100bb", "512x512bb"));
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            }
        }
        return null;
    }

    /** Stations write Simplified Chinese, the Taiwan store Traditional. */
    private static String simplified(String s) {
        if (Build.VERSION.SDK_INT < 29) return s;
        return Transliterator.getInstance("Traditional-Simplified").transliterate(s);
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(4000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
