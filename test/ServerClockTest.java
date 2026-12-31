package com.radiokaki;

public class ServerClockTest {
    public static void main(String[] args) {
        check(ServerClock.offset(0, 1_001_000, 1_000_000) == 0, "clocks that agree");
        check(ServerClock.offset(0, 4_600_000, 1_000_000) == 3_600_000, "an hour slow");
        check(ServerClock.offset(0, 1_000_000, 4_600_000) == -3_600_000, "an hour fast");
        check(ServerClock.offset(3_600_000, 4_601_000, 1_000_000) == 3_600_000, "kept steady");
        check(ServerClock.offset(3_600_000, 4_610_000, 1_000_000) == 3_610_000, "moved on");
        check(ServerClock.offset(3_600_000, 1_000_000, 1_000_000) == 0, "device clock put right");
        ServerClock.heard(0, 0);
        check(Math.abs(ServerClock.now() - System.currentTimeMillis()) < 100, "no date given");
        ServerClock.heard(System.currentTimeMillis() + 3_500_000, 100);
        check(Math.abs(ServerClock.now() - System.currentTimeMillis() - 3_600_000) < 100, "age added");
        System.out.println("ServerClockTest passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
