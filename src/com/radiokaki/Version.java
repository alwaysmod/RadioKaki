package com.radiokaki;

/** Compares version names such as "1.9" and the release tag "v2.0". */
final class Version {
    /** The version a release tag names, or null if it is not one. */
    static String of(String tag) {
        String v = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
        return v.matches("\\d{1,6}(\\.\\d{1,6})*") ? v : null;
    }

    static boolean newer(String candidate, String installed) {
        String[] a = candidate.split("\\."), b = installed.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
}
