package com.radiokaki;

import java.util.Arrays;
import java.util.List;

/** Host-side checks of the timetable. */
public class ShowTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Show morning = new Show("Morning", "", "");
        morning.airs(1, "06:00", "10:00");
        Show allDay = new Show("All day", "", "");
        allDay.airs(1, "00:00", "23:59");
        Show late = new Show("Late", "", "");
        late.airs(7, "22:00", "02:00");
        List<Show> shows = Arrays.asList(allDay, morning, late);

        check(Show.onAir(shows, 1, 6 * 60) == morning, "starts on the minute, over a longer show");
        check(Show.onAir(shows, 1, 10 * 60) == allDay, "ends on the minute");
        check(Show.onAir(shows, 1, 23 * 60 + 59) == allDay, "23:59 runs to midnight");
        check(Show.onAir(shows, 7, 23 * 60) == late, "before midnight");
        check(Show.onAir(Arrays.asList(late), 1, 60) == late, "Sunday's show runs into Monday");
        check(Show.onAir(shows, 2, 60) == null, "nothing scheduled");
        check(Show.stationKey("987FM").equals(Show.stationKey("987")), "987");
        check(Show.stationKey("CLASS 95").equals("class95"), "spaces");
        check(Show.shortName("李国煌 Mark Lee").equals("李国煌"), "Chinese name only");
        check(Show.shortName("Ann Nicole").equals("Ann Nicole"), "English name kept");
        System.out.println("ShowTest passed");
    }
}
