package com.radiokaki;

import java.text.Normalizer;
import java.util.Locale;

/** Decides whether a catalogue entry is the song on air. A wrong cover is worse than none. */
final class ArtMatch {
    static boolean matches(String title, String artist, String foundTitle, String foundArtist) {
        // The Malay and Tamil stations prefix tags such as "{M)" or "ENG (M) -".
        title = title.replaceFirst("^\\s*(ENG\\s*)?[{(\\[]M[)\\]}]\\s*(-\\s*)?", "");
        artist = artist.replaceFirst("\\s*-\\s*ENG\\s*\\(M\\)\\s*$", "");
        String t = title(title);
        if (t.isEmpty() || !t.equals(title(foundTitle))) return false;
        // Credits differ ("A & B", "A ft. B", "LBI利比"), so one shared name is enough.
        for (String a : artists(artist)) {
            for (String b : artists(foundArtist)) {
                // Stations sometimes type the digit for the letter: "Ro13ert" for "Rol3ert".
                String x = squash(a).replace('1', 'l'), y = squash(b).replace('1', 'l');
                if (x.length() > 1 && y.length() > 1 && (x.contains(y) || y.contains(x))) return true;
            }
        }
        return false;
    }

    /** Drops "(Remastered)", "[Live]", "- Radio Edit" and featured artists. */
    private static String title(String s) {
        return squash(s.replaceAll("[(（\\[【].*?[)）\\]】]", " ")
                .replaceAll("(?i)\\s+(-|feat\\.?|ft\\.?)\\s+.*$", ""));
    }

    /** The separate names in a credit such as "A &amp; B ft. C". */
    static String[] artists(String s) {
        return s.split("(?i)\\s*(?:\\[\\+\\]|&|,|/|、|\\+|\\bfeat\\b\\.?|\\bft\\b\\.?|\\band\\b|\\s[x×]\\s)\\s*");
    }

    private static String squash(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]", "");
    }
}
