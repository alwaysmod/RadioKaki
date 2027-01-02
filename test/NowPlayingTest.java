package com.radiokaki;

import java.io.ByteArrayInputStream;

/** Host-side checks. With the argument "live", also queries every station's real feed. */
public class NowPlayingTest {
    private static NowPlaying parse(String body, long now) throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nowplaying-info-list>" + body
                + "</nowplaying-info-list>";
        return NowPlaying.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")), now);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        String song = "<nowplaying-info><property name=\"cue_time_duration\"><![CDATA[200000]]></property>"
                + "<property name=\"cue_time_start\"><![CDATA[1000000]]></property>"
                + "<property name=\"cue_title\"><![CDATA[年度总结 ]]></property>"
                + "<property name=\"track_artist_name\"><![CDATA[Jess Lee 李佳薇]]></property></nowplaying-info>";
        NowPlaying n = parse(song, 1_100_000);
        check(n != null && n.title.equals("年度总结") && n.artist.equals("Jess Lee 李佳薇"), "current song");
        check(parse(song, 1_500_000) == null, "finished song is hidden");
        check(parse("", 0) == null, "empty feed");
        check(n.start == 1_000_000 && n.duration == 200_000, "song timing");
        check(NowPlaying.pollDelay(n, 1_010_000) == 30_000, "mid-song poll");
        check(NowPlaying.pollDelay(n, 1_175_000) == 20_000, "poll as the song ends");
        check(NowPlaying.pollDelay(n, 1_193_000) == 4_000, "near the end");
        check(NowPlaying.pollDelay(n, 1_210_000) == 4_000, "overrun");
        check(NowPlaying.pollDelay(null, 0) == 10_000, "no song");
        check(n.position(1_050_000, n.start) == 50_000, "position in the song");
        check(n.position(990_000, n.start) == 0 && n.position(1_230_000, n.start) == 200_000, "position kept inside");
        java.util.List<NowPlaying> two = NowPlaying.parseAll(new ByteArrayInputStream(
                ("<l>" + song + song.replace("年度总结 ", "Earlier") + "</l>").getBytes("UTF-8")));
        check(two.size() == 2 && two.get(1).title.equals("Earlier"), "history order");
        check(NowPlaying.tidy("STOP THE WEDDING!").equals("Stop The Wedding!"), "all caps");
        check(NowPlaying.tidy("DON'T (DJ REMIX) - A.R. P!NK").equals("Don't (DJ Remix) - A.R. P!nk"), "punctuation");
        check(NowPlaying.tidy("Jess Lee 李佳薇").equals("Jess Lee 李佳薇"), "mixed case kept");
        check(ArtMatch.matches("SWEET CAROLINE", "NEIL DIAMOND", "Sweet Caroline", "Neil Diamond"), "case");
        check(ArtMatch.matches("Stay", "Kid LAROI & Justin Bieber", "STAY (feat. X)", "The Kid LAROI"), "extras");
        check(ArtMatch.matches("刀背", "LBI利比", "刀背", "利比"), "Chinese");
        check(!ArtMatch.matches("Stay", "Rihanna", "Stay With Me", "Rihanna"), "other title");
        check(!ArtMatch.matches("Stay", "Rihanna", "Stay", "Zedd"), "other artist");
        check(!ArtMatch.matches("Stay", "", "Stay", "Zedd"), "unknown artist");
        check(ArtMatch.matches("{M) ADAKAH", "RALIFF", "Adakah", "Raliff"), "feed tag");
        check(ArtMatch.matches("MATTA", "YUVAN [+] SAM", "Matta", "Sam"), "Tamil credits");
        check(ArtMatch.matches("Savior", "Ro13ert", "savior", "Rol3ert"), "1 typed for l");
        // Power 98 and 88.3Jia publish no song lengths, and list their jingles with no artist.
        String jingle = "<nowplaying-info><property name=\"cue_time_start\"><![CDATA[1000000]]></property>"
                + "<property name=\"cue_title\"><![CDATA[Power 98]]></property></nowplaying-info>";
        check(parse(jingle, 1_001_000) == null, "a jingle is not a song");
        check(parse(jingle + song, 1_001_000) == null, "nor does the song before it come back");
        // The feed already lists the next song while this one is still heard.
        java.util.List<NowPlaying> ahead = NowPlaying.parseAll(new ByteArrayInputStream(("<l>"
                + song.replace("年度总结 ", "Next").replace("1000000", "1200000") + song
                + song.replace("年度总结 ", "Before") + "</l>").getBytes("UTF-8")));
        check(NowPlaying.earlier(ahead, "年度总结", "Jess Lee 李佳薇", 1_203_000).get(0).title
                .equals("Before"), "the song heard is not an earlier one");
        check(NowPlaying.earlier(ahead, null, null, 1_203_000).get(0).title.equals("年度总结"),
                "earlier songs while nothing plays");
        check(NowPlaying.earlier(ahead, "Gone", "", 1_500_000).size() == 3, "all are over");
        System.out.println("parser and artwork tests passed");

        if (args.length > 0) {
            for (Station s : Station.ALL) {
                NowPlaying p = NowPlaying.fetch(s.nowPlaying);
                System.out.println(s.name + ": " + (p == null ? "(no song)" : p.artist + " - " + p.title));
            }
        }
    }
}
