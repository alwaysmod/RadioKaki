package com.radiokaki;

import java.util.Locale;

/** A station streamed through StreamTheWorld. */
final class Station {
    final String id;          // Stream mount name
    final String name;
    final String nowPlaying;  // Mount name used by the now-playing feed

    final String logo;        // Drawable resource name
    final String language;
    final String genre;
    final String group;       // Broadcaster

    private Station(String id, String name, String nowPlaying, String logo, String language,
            String genre, String group) {
        this.group = group;
        this.language = language;
        this.genre = genre;
        this.logo = logo;
        this.id = id;
        this.name = name;
        this.nowPlaying = nowPlaying;
    }

    String streamUrl() {
        return "https://playerservices.streamtheworld.com/api/livestream-redirect/" + id + ".aac";
    }

    /** In alphabetical order, which the screen, lists and skip buttons all follow. */
    static final Station[] ALL = {
        new Station("883JIAAAC", "88.3Jia", "883JIA", "logo_jia883",
                "Chinese", "Pop", "So Drama!"),
        new Station("HAO_963AAC", "96.3 Hao FM", "HAO_963", "logo_haofm963",
                "Chinese", "Classics", "SPH Media"),
        new Station("987FMAAC", "987FM", "987FM", "logo_987",
                "English", "Hits", "Mediacorp"),
        new Station("CAPITAL958FMAAC", "CAPITAL 958", "CAPITAL958FM", "logo_capital958",
                "Chinese", "Talk", "Mediacorp"),
        new Station("CLASS95AAC", "CLASS 95", "CLASS95", "logo_class95",
                "English", "Pop", "Mediacorp"),
        new Station("938NOWAAC", "CNA938", "938NOW", "logo_cna938",
                "English", "News", "Mediacorp"),
        new Station("GOLD905AAC", "GOLD 905", "GOLD905", "logo_gold905",
                "English", "Classics", "Mediacorp"),
        new Station("INDIEGO_S01AAC_48", "Indiego", "INDIEGO_S01", "logo_indiego",
                "English", "Indie", "Mediacorp"),
        new Station("KISS_92AAC", "Kiss92", "KISS_92", "logo_kiss92",
                "English", "Pop", "SPH Media"),
        new Station("LOVE972FMAAC", "LOVE 972", "LOVE972FM", "logo_love972",
                "Chinese", "Pop", "Mediacorp"),
        new Station("MONEY_893AAC", "Money FM 89.3", "MONEY_893", "logo_money893",
                "English", "Business", "SPH Media"),
        new Station("OLI968FMAAC", "Oli 968", "OLI968FM", "logo_oli968",
                "Tamil", "Variety", "Mediacorp"),
        new Station("ONE_FM_913AAC", "ONE FM 91.3", "ONE_FM_913", "logo_onefm913",
                "English", "Classics", "SPH Media"),
        new Station("POWER98_LOVESONGSAAC", "Power 98", "POWER98_LOVESONGS", "logo_power98",
                "English", "Love Songs", "So Drama!"),
        new Station("RIA897FMAAC", "Ria 897", "RIA897FM", "logo_ria897",
                "Malay", "Hits", "Mediacorp"),
        new Station("SYMPHONY924AAC", "Symphony 924", "SYMPHONY924", "logo_symphony924",
                "English", "Classical", "Mediacorp"),
        new Station("UFM_1003AAC", "UFM100.3", "UFM_1003", "logo_ufm1003",
                "Chinese", "Pop", "SPH Media"),
        new Station("WARNA942FMAAC", "Warna 942", "WARNA942FM", "logo_warna942",
                "Malay", "Variety", "Mediacorp"),
        new Station("YES933AAC", "YES 933", "YES933", "logo_yes933",
                "Chinese", "Pop", "Mediacorp"),
    };

    /** The station a spoken search means, with or without its "FM", or null. */
    static Station find(String query) {
        String wanted = squash(query);
        if (wanted.isEmpty()) return null;
        for (Station s : ALL) {
            if (squash(s.name).contains(wanted)) return s;
        }
        wanted = wanted.replace("fm", "");
        if (wanted.isEmpty()) return null;
        for (Station s : ALL) {
            String name = squash(s.name).replace("fm", "");
            if (name.contains(wanted) || wanted.contains(name)) return s;
        }
        return null;
    }

    private static String squash(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    static int indexOf(String id) {
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].id.equals(id)) return i;
        }
        return -1;
    }
}
