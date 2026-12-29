package com.radiokaki;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A programme in a station's weekly timetable. */
final class Show {
    private static final int DAY = 24 * 60;

    final String title;
    final String photo;  // URL, empty if none
    final String hosts;  // Names separated by commas, empty if none are listed
    private final List<int[]> slots = new ArrayList<>();  // Day (Monday is 1), start, end

    Show(String title, String photo, String hosts) {
        this.title = title;
        this.photo = photo;
        this.hosts = hosts;
    }

    /** Adds a weekly airing, with times as "HH:mm". One ending at or before its start runs past midnight. */
    void airs(int day, String start, String end) {
        int from = minutes(start), to = minutes(end);
        if (from < 0 || to < 0) return;
        if (to == DAY - 1) to = DAY;  // "23:59" means midnight.
        if (to <= from) to += DAY;
        slots.add(new int[] {day, from, to});
    }

    /**
     * The programme on air at a Singapore day and minute, or null. Where timetables overlap, the
     * one that started last wins, then the shorter one.
     */
    static Show onAir(List<Show> shows, int day, int minute) {
        Show best = null;
        int bestAge = 0, bestLength = 0;
        for (Show show : shows) {
            for (int[] slot : show.slots) {
                int age;  // Minutes since it started
                if (slot[0] == day) age = minute - slot[1];
                else if (slot[0] == (day + 5) % 7 + 1) age = minute + DAY - slot[1];  // Yesterday's
                else continue;
                int length = slot[2] - slot[1];
                if (age < 0 || age >= length) continue;
                if (best == null || age < bestAge || age == bestAge && length < bestLength) {
                    best = show;
                    bestAge = age;
                    bestLength = length;
                }
            }
        }
        return best;
    }

    /** "987FM" here is "987" in the timetable feed. */
    static String stationKey(String name) {
        return name.toLowerCase(Locale.ROOT).replace(" ", "").replaceFirst("fm$", "");
    }

    /** "李国煌 Mark Lee" is shown as "李国煌". A name with no Chinese is left alone. */
    static String shortName(String name) {
        int end = 0;  // Just past the last Chinese character
        for (int i = 0; i < name.length(); ) {
            int c = name.codePointAt(i);
            i += Character.charCount(c);
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) end = i;
        }
        return end == 0 ? name : name.substring(0, end);
    }

    private static int minutes(String time) {
        if (!time.matches("\\d{1,2}:\\d\\d")) return -1;
        int colon = time.indexOf(':');
        return Integer.parseInt(time.substring(0, colon)) * 60
                + Integer.parseInt(time.substring(colon + 1));
    }
}
