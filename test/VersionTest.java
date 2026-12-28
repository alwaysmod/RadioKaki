package com.radiokaki;

public class VersionTest {
    public static void main(String[] args) {
        check("2.0".equals(Version.of("v2.0")), "a tag with v");
        check("2.0".equals(Version.of("2.0")), "a tag without v");
        check(Version.of("nightly") == null, "a word");
        check(Version.of("v2.0-beta") == null, "a suffix");
        check(Version.of("") == null, "nothing");
        check(Version.newer("2.0", "1.9"), "major");
        check(Version.newer("1.10", "1.9"), "numbers, not text");
        check(Version.newer("2.0.1", "2.0"), "an extra part");
        check(!Version.newer("2.0.0", "2.0"), "trailing zero");
        check(!Version.newer("2.0", "2.0"), "same");
        check(!Version.newer("1.9", "2.0"), "older");
        System.out.println("VersionTest passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
