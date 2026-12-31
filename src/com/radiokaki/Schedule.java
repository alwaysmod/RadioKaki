package com.radiokaki;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Programme names and pictures from the feed behind the broadcaster's website. It is not a
 * published API, so every failure just means no programme. Blocking: call off the main thread.
 */
final class Schedule {
    private static final String FEED = new String(Base64.getDecoder().decode(
            "aHR0cHM6Ly93d3cubWVsaXN0ZW4uc2cvYXBpL21jYXBpL3N0YXRpb25zLTE3"
            + "NjI2MT9zdGF0aW9uX3R5cGU9bGl2ZQ=="), StandardCharsets.UTF_8);
    private static final ZoneId SINGAPORE = ZoneId.of("Asia/Singapore");
    private static final long RETRY_AFTER_MS = 5 * 60_000;
    private static final String[] DAYS = {
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"
    };

    private static final LruCache<String, Bitmap> PICTURES = new LruCache<>(6);
    private static final LruCache<String, Long> FAILED = new LruCache<>(50);  // Pictures, and when
    private static Map<String, List<Show>> timetable = new HashMap<>();
    private static LocalDate fetched;  // Day the timetable in memory was downloaded
    private static long retryAt;

    /** The programme on a station now. The timetable is saved in the given directory. */
    static synchronized Show onAir(File directory, Station station) {
        ZonedDateTime now = Instant.ofEpochMilli(ServerClock.now()).atZone(SINGAPORE);
        if (!now.toLocalDate().equals(fetched)) load(new File(directory, "timetable.json"),
                now.toLocalDate());
        List<Show> shows = timetable.get(Show.stationKey(station.name));
        if (shows == null) return null;
        return Show.onAir(shows, now.getDayOfWeek().getValue(),
                now.getHour() * 60 + now.getMinute());
    }

    /**
     * Downloads the timetable the first time it is needed each Singapore day. Until that
     * succeeds, the last saved copy is used.
     */
    private static void load(File saved, LocalDate today) {
        LocalDate savedOn = !saved.exists() ? null
                : Instant.ofEpochMilli(saved.lastModified()).atZone(SINGAPORE).toLocalDate();
        // After a restart, or while downloads fail.
        if (savedOn != null && (timetable.isEmpty() || savedOn.equals(today))) {
            try {
                timetable = parse(new String(Files.readAllBytes(saved.toPath()), "UTF-8"));
                if (savedOn.equals(today)) {
                    fetched = today;
                    Log.i("RadioKaki", "Timetable read from today's saved copy");
                    return;
                }
            } catch (Exception e) {
                Log.w("RadioKaki", "Saved timetable unreadable", e);
            }
        }
        if (SystemClock.elapsedRealtime() < retryAt) return;
        try {
            String slim = slim(new String(Artwork.get(FEED), "UTF-8")).toString();
            timetable = parse(slim);  // Only a readable one is saved.
            fetched = today;
            Log.i("RadioKaki", "Timetable downloaded");
            File part = new File(saved.getPath() + ".part");
            Files.write(part.toPath(), slim.getBytes("UTF-8"));
            Files.move(part.toPath(), saved.toPath(), StandardCopyOption.REPLACE_EXISTING);
            saved.setLastModified(ServerClock.now());  // Read back as the day it is from.
            prune(saved.getParentFile());
        } catch (Exception e) {
            Log.w("RadioKaki", "Timetable lookup failed", e);
            retryAt = SystemClock.elapsedRealtime() + RETRY_AFTER_MS;
        }
    }

    /** Deletes the pictures of programmes no longer in the timetable. */
    private static void prune(File directory) throws Exception {
        Set<String> used = new HashSet<>();
        for (List<Show> shows : timetable.values()) {
            for (Show show : shows) used.add(fileName(show.photo));
        }
        File[] files = directory.listFiles((d, name) -> name.startsWith("programme-"));
        if (used.isEmpty() || files == null) return;
        for (File file : files) {
            if (!used.contains(file.getName())) file.delete();
        }
    }

    /** Named after the link, which changes when the picture does. */
    private static String fileName(String photo) throws Exception {
        return "programme-" + hash(photo) + ".jpg";
    }

    /** Only what is read from the feed: a small part of it. */
    private static JSONArray slim(String feed) throws Exception {
        JSONArray all = new JSONArray(feed).getJSONObject(0)
                .getJSONObject("stations").getJSONArray("items");
        JSONArray stations = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject station = all.getJSONObject(i);
            JSONArray entries = station.optJSONArray("shows");
            JSONArray shows = new JSONArray();
            for (int j = 0; entries != null && j < entries.length(); j++) {
                JSONObject entry = entries.getJSONObject(j);
                JSONArray persons = entry.optJSONArray("persons");
                JSONArray names = new JSONArray();
                for (int k = 0; persons != null && k < persons.length(); k++) {
                    JSONObject person = persons.optJSONObject(k);
                    if (person != null) {
                        names.put(new JSONObject().put("title", person.optString("title")));
                    }
                }
                shows.put(new JSONObject()
                        .put("title", entry.optString("title"))
                        .put("photo", entry.optString("photo"))
                        .put("showDays", entry.optJSONArray("showDays"))
                        .put("persons", names));
            }
            stations.put(new JSONObject()
                    .put("title", station.optString("title"))
                    .put("shows", shows));
        }
        return stations;
    }

    private static Map<String, List<Show>> parse(String json) throws Exception {
        Map<String, List<Show>> all = new HashMap<>();
        JSONArray stations = new JSONArray(json);
        for (int i = 0; i < stations.length(); i++) {
            JSONObject station = stations.getJSONObject(i);
            JSONArray entries = station.getJSONArray("shows");
            List<Show> shows = new ArrayList<>();
            for (int j = 0; j < entries.length(); j++) {
                JSONObject entry = entries.getJSONObject(j);
                JSONArray weeks = entry.optJSONArray("showDays");
                if (weeks == null) continue;
                Show show = new Show(entry.optString("title").trim(), entry.optString("photo"),
                        hosts(entry.optJSONArray("persons")));
                for (int k = 0; k < weeks.length(); k++) {
                    for (int day = 0; day < DAYS.length; day++) {
                        JSONObject times = weeks.getJSONObject(k).optJSONObject(DAYS[day]);
                        if (times != null) {
                            show.airs(day + 1, times.optString("start_time"),
                                    times.optString("end_time"));
                        }
                    }
                }
                if (!show.title.isEmpty()) shows.add(show);
            }
            all.put(Show.stationKey(station.optString("title")), shows);
        }
        return all;
    }

    private static String hosts(JSONArray persons) {
        List<String> names = new ArrayList<>();
        for (int i = 0; persons != null && i < persons.length(); i++) {
            JSONObject person = persons.optJSONObject(i);
            String name = person == null ? "" : person.optString("title").trim();
            if (!name.isEmpty()) names.add(Show.shortName(name));
        }
        return String.join(", ", names);
    }

    /**
     * The programme's picture made square for album art, or null. The square is saved in the
     * given directory the first time it is needed, so it is only downloaded once.
     */
    static Bitmap picture(File directory, Show show) {
        if (show.photo.isEmpty()) return null;
        Bitmap cached = PICTURES.get(show.photo);
        if (cached != null) return cached;
        Long failed = FAILED.get(show.photo);
        if (failed != null && SystemClock.elapsedRealtime() - failed < RETRY_AFTER_MS) return null;
        try {
            File saved = new File(directory, fileName(show.photo));
            Bitmap square = BitmapFactory.decodeFile(saved.getPath());
            if (square != null) {
                Log.i("RadioKaki", "Programme picture read from disk");
            } else {
                byte[] bytes = Artwork.get(show.photo);
                Bitmap wide = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (wide == null) throw new IOException("Unreadable picture");
                square = square(wide);
                save(square, saved);
            }
            PICTURES.put(show.photo, square);
            return square;
        } catch (Exception e) {
            Log.w("RadioKaki", "Programme picture failed", e);
            FAILED.put(show.photo, SystemClock.elapsedRealtime());
            return null;
        }
    }

    /** A picture that cannot be saved is still shown. */
    private static void save(Bitmap picture, File file) {
        try {
            File part = new File(file.getPath() + ".part");
            try (OutputStream out = new FileOutputStream(part)) {
                if (!picture.compress(Bitmap.CompressFormat.JPEG, 90, out)) return;
            }
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            Log.i("RadioKaki", "Programme picture saved, " + picture.getWidth() + "x"
                    + picture.getHeight() + ", " + file.length() + " bytes");
        } catch (IOException e) {
            Log.w("RadioKaki", "Programme picture not saved", e);
        }
    }

    private static String hash(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-1").digest(text.getBytes("UTF-8"));
        return new BigInteger(1, digest).toString(16);
    }

    /**
     * The pictures are wide: people or a logo standing on the bottom edge, with plain margins.
     * Most of the side margin is cut off and the top row is stretched upwards to fill the square.
     * A picture whose top is not plain is cropped to its middle instead.
     */
    private static Bitmap square(Bitmap wide) {
        int w = wide.getWidth(), h = wide.getHeight();
        // 500 of 316 rows' worth of width still holds everything in the usual 660x316 picture.
        int side = Math.min(w, h * 500 / 316);
        if (!plainTop(wide, (w - side) / 2, side)) side = Math.min(w, h);
        side = Math.max(side, Math.min(w, h));
        int left = (w - side) / 2;
        int height = Math.min(h, side);  // Rows of the picture that are kept
        Bitmap square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(square);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (height < side) {
            canvas.drawBitmap(wide, new Rect(left, 0, left + side, 1),
                    new Rect(0, 0, side, side - height), paint);
        }
        canvas.drawBitmap(wide, new Rect(left, h - height, left + side, h),
                new Rect(0, side - height, side, side), paint);
        return square;
    }

    private static boolean plainTop(Bitmap picture, int left, int width) {
        int last = picture.getPixel(left, 0);
        for (int x = left + 1; x < left + width; x++) {
            int pixel = picture.getPixel(x, 0);
            int step = Math.abs(Color.red(pixel) - Color.red(last))
                    + Math.abs(Color.green(pixel) - Color.green(last))
                    + Math.abs(Color.blue(pixel) - Color.blue(last));
            if (step > 24) return false;
            last = pixel;
        }
        return true;
    }
}
