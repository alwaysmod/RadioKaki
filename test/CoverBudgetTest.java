package com.radiokaki;

/** Host-side checks of the rationing of cover lookups. */
public class CoverBudgetTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static int taken(CoverBudget b, boolean onAir, long now) {
        int n = 0;
        while (n < 100 && b.take(onAir, now)) n++;
        return n;
    }

    public static void main(String[] args) {
        CoverBudget b = new CoverBudget();
        check(taken(b, false, 0) == 10, "history's share");
        check(taken(b, true, 1_000) == 5, "the rest is for the song on air");
        check(!b.take(false, 59_999), "full for a minute");
        check(taken(b, false, 60_000) == 10, "history's calls age out");
        check(taken(b, true, 61_000) == 5, "then the others");

        b = new CoverBudget();
        check(taken(b, true, 0) == 15, "the song on air may use it all");
        check(!b.take(false, 1), "and nothing is left over");

        b = new CoverBudget();
        b.refused(1_000);
        check(!b.take(true, 300_999), "paused after a refusal");
        check(b.take(true, 301_000), "then asks again");
        System.out.println("CoverBudgetTest passed");
    }
}
