package com.wygtv.tv;

import java.util.TimeZone;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CatchupTest {
    // 2026-12-12 20:00:00 UTC
    private static final long START = 1797105600000L;
    private static final long END = START + 30 * 60_000L;
    private static final long NOW = START + 3 * 3600_000L;

    @Test public void xtreamChannelDays() throws Exception {
        assertEquals(0, Catchup.days(new JSONObject().put("tv_archive", 0)));
        assertEquals(0, Catchup.days(new JSONObject()));
        assertEquals(7, Catchup.days(new JSONObject().put("tv_archive", 1).put("tv_archive_duration", "7")));
        assertEquals(Catchup.DEFAULT_DAYS, Catchup.days(new JSONObject().put("tv_archive", "1")));
        assertEquals(Catchup.MAX_DAYS, Catchup.days(new JSONObject().put("tv_archive", 1).put("tv_archive_duration", 90)));
    }

    @Test public void playableOnlyInsideTheArchive() throws Exception {
        JSONObject ch = new JSONObject().put("tv_archive", 1).put("tv_archive_duration", "1");
        assertTrue(Catchup.playable(ch, START, END, NOW));
        assertTrue(Catchup.playable(ch, NOW - 60_000L, NOW + 60_000L, NOW)); // on now: from the start
        assertFalse(Catchup.playable(ch, NOW + 60_000L, NOW + 120_000L, NOW)); // not aired yet
        assertFalse(Catchup.playable(ch, NOW - 2 * Catchup.DAY, NOW - 2 * Catchup.DAY + 60_000L, NOW)); // too old
        assertFalse(Catchup.playable(new JSONObject(), START, END, NOW));
    }

    @Test public void xtreamAddressUsesServerTime() {
        String u = Catchup.xtreamUrl("http://tv.example:8080/", "me", "p@ss", "123", START, END, TimeZone.getTimeZone("America/Chicago"));
        assertEquals("http://tv.example:8080/timeshift/me/p%40ss/30/2026-12-12:14-00/123.ts", u);
    }

    @Test public void m3uKinds() {
        String live = "http://s.example/live/u/p/55.ts";
        assertEquals("http://s.example/timeshift/u/p/30/2026-12-12:20-00/55.ts", Catchup.m3uUrl(live, "xc", "", START, END, NOW));
        assertEquals("http://s.example/x.ts?utc=1797105600&lutc=1797116400", Catchup.m3uUrl("http://s.example/x.ts", "shift", "", START, END, NOW));
        assertEquals("http://s.example/x.ts?a=1&utc=1797105600&lutc=1797116400", Catchup.m3uUrl("http://s.example/x.ts?a=1", "", "", START, END, NOW));
        assertEquals("http://s.example/x.m3u8?start=1797105600&end=1797107400",
                Catchup.m3uUrl("http://s.example/x.m3u8", "append", "?start={utc}&end=${end}", START, END, NOW));
        assertEquals("http://arc.example/x/20261212200000/1800",
                Catchup.m3uUrl("http://s.example/x.m3u8", "default", "http://arc.example/x/{utc:YmdHMS}/{duration}", START, END, NOW));
        assertEquals("http://f.example/ch1/index-1797105600-1800.m3u8?token=a",
                Catchup.m3uUrl("http://f.example/ch1/index.m3u8?token=a", "flussonic", "", START, END, NOW));
        assertEquals("http://f.example/ch1/timeshift_abs-1797105600.ts",
                Catchup.m3uUrl("http://f.example/ch1/mpegts", "fs", "", START, END, NOW));
        assertEquals("http://s.example/p?o=180", Catchup.m3uUrl("http://s.example/p", "append", "?o={offset:60}", START, END, NOW));
        assertNull(Catchup.m3uUrl("http://s.example/p", "append", "", START, END, NOW));
        assertNull(Catchup.m3uUrl("http://s.example/p", "weird", "", START, END, NOW));
    }

    @Test public void m3uAttributes() {
        M3u.Playlist p = M3u.parse("#EXTM3U catchup=\"shift\" catchup-days=\"5\"\n"
                + "#EXTINF:-1 tvg-id=\"a\",A\nhttp://s.example/a.ts\n"
                + "#EXTINF:-1 catchup=\"append\" catchup-source=\"?utc={utc}\" catchup-days=\"2\",B\nhttp://s.example/b.ts\n"
                + "#EXTINF:-1 catchup=\"disabled\",C\nhttp://s.example/c.ts\n");
        assertTrue(p.hasCatchup);
        assertEquals("shift", p.channels.get(0).catchup);
        assertEquals(5, p.channels.get(0).catchupDays);
        assertEquals("append", p.channels.get(1).catchup);
        assertEquals("?utc={utc}", p.channels.get(1).catchupSource);
        assertEquals(2, p.channels.get(1).catchupDays);
        assertEquals(0, p.channels.get(2).catchupDays);
        M3u.Playlist none = M3u.parse("#EXTM3U\n#EXTINF:-1,A\nhttp://s.example/a.ts\n");
        assertFalse(none.hasCatchup);
        assertEquals(0, none.channels.get(0).catchupDays);
        M3u.Playlist tvgRec = M3u.parse("#EXTM3U\n#EXTINF:-1 tvg-rec=\"3\",A\nhttp://s.example/live/u/p/9.ts\n");
        assertEquals(3, tvgRec.channels.get(0).catchupDays);
    }

    @Test public void xmltvSinceKeepsPastShows() {
        java.util.List<Xmltv.Program> all = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) all.add(new Xmltv.Program(START + i * 3600_000L, START + (i + 1) * 3600_000L, "p" + i, ""));
        java.util.List<Xmltv.Program> got = Xmltv.since(all, START + 3600_000L + 1, NOW, 2);
        assertEquals("p1", got.get(0).title);
        assertEquals(4, got.size()); // p1, p2 aired; p3 (on now) and p4 ahead
    }
}
