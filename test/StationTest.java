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
        String[][] searches = {{"Kiss 92", "Kiss92"}, {"Kiss 92 FM", "Kiss92"},
            {"class 95 fm", "CLASS 95"}, {"Love 97.2 FM", "LOVE 972"}, {"One FM", "ONE FM 91.3"},
            {"Money 89.3", "Money FM 89.3"}, {"987", "987FM"}, {"UFM 100.3", "UFM100.3"}};
        for (String[] s : searches) {
            Station found = Station.find(s[0]);
            check(found != null && found.name.equals(s[1]), "search for " + s[0]);
        }
        for (Station s : Station.ALL) {
            check(Station.find(s.name) == s && Station.find(s.name + " FM") == s, s.name);
        }
        check(Station.find("jazz") == null && Station.find(null) == null, "no such station");
        System.out.println("station list tests passed");
    }
}
