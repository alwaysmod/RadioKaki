package com.radiokaki;

import java.util.HashMap;
import java.util.Map;

/** Host-side checks of the station list. */
public class StationTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        Map<String, Integer> groups = new HashMap<>();
        for (int i = 0; i < Station.ALL.length; i++) {
            Station s = Station.ALL[i];
            check(i == 0 || Station.ALL[i - 1].name.compareToIgnoreCase(s.name) < 0,
                    "alphabetical order at " + s.name);
            groups.merge(s.group, 1, Integer::sum);
        }
        check(groups.get("Mediacorp") == 12 && groups.get("SPH Media") == 5
                && groups.get("So Drama!") == 2 && groups.size() == 3, "groups " + groups);
        System.out.println("station list tests passed");
    }
}
