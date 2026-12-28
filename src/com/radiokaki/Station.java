package com.radiokaki;

/** A Mediacorp station streamed through StreamTheWorld. */
final class Station {
    final String id;          // Stream mount name
    final String name;
    final String nowPlaying;  // Mount name used by the now-playing feed

    final String logo;        // Drawable resource name
    final String language;
    final String genre;

    private Station(String id, String name, String nowPlaying, String logo, String language,
            String genre) {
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

    static final Station[] ALL = {
        new Station("YES933AAC", "YES 933", "YES933", "logo_yes933",
                "Chinese", "Pop"),
        new Station("987FMAAC", "987FM", "987FM", "logo_987",
                "English", "Hits"),
        new Station("CLASS95AAC", "CLASS 95", "CLASS95", "logo_class95",
                "English", "Pop"),
        new Station("GOLD905AAC", "GOLD 905", "GOLD905", "logo_gold905",
                "English", "Classics"),
        new Station("LOVE972FMAAC", "LOVE 972", "LOVE972FM", "logo_love972",
                "Chinese", "Pop"),
        new Station("CAPITAL958FMAAC", "CAPITAL 958", "CAPITAL958FM", "logo_capital958",
                "Chinese", "Talk"),
        new Station("938NOWAAC", "CNA938", "938NOW", "logo_cna938",
                "English", "News"),
        new Station("SYMPHONY924AAC", "Symphony 924", "SYMPHONY924", "logo_symphony924",
                "English", "Classical"),
        new Station("WARNA942FMAAC", "Warna 942", "WARNA942FM", "logo_warna942",
                "Malay", "Variety"),
        new Station("RIA897FMAAC", "Ria 897", "RIA897FM", "logo_ria897",
                "Malay", "Hits"),
        new Station("OLI968FMAAC", "Oli 968", "OLI968FM", "logo_oli968",
                "Tamil", "Variety"),
        new Station("INDIEGO_S01AAC_48", "Indiego", "INDIEGO_S01", "logo_indiego",
                "English", "Indie"),
    };

    static int indexOf(String id) {
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].id.equals(id)) return i;
        }
        return -1;
    }
}
