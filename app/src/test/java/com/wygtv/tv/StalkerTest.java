package com.wygtv.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class StalkerTest {
    @Test public void macIsNormalized() {
        assertEquals("00:1A:79:AB:CD:EF", Stalker.normalizeMac("00:1a:79:ab:cd:ef"));
        assertEquals("00:1A:79:AB:CD:EF", Stalker.normalizeMac(" 001A79ABCDEF "));
        assertEquals("00:1A:79:AB:CD:EF", Stalker.normalizeMac("00-1A-79-AB-CD-EF"));
        assertEquals("", Stalker.normalizeMac("00:1A:79:"));
        assertEquals("", Stalker.normalizeMac(null));
    }

    @Test public void portalRootAndEndpoints() {
        assertEquals("http://tv.example.com:8080", Stalker.root("http://tv.example.com:8080/c/"));
        assertEquals("http://tv.example.com", Stalker.root("tv.example.com/c"));
        assertEquals("http://tv.example.com/stalker_portal", Stalker.root("http://tv.example.com/stalker_portal/c/index.html"));
        assertEquals(Arrays.asList("http://h/stalker_portal/server/load.php"), Stalker.endpoints("http://h/stalker_portal/c/"));
        assertEquals(Arrays.asList("http://h:80/portal.php", "http://h:80/server/load.php", "http://h:80/stalker_portal/server/load.php"), Stalker.endpoints("http://h:80/c/"));
        assertEquals("http://h/stalker_portal/c/", Stalker.refererFor("http://h/stalker_portal/server/load.php"));
        assertEquals("http://h:80/c/", Stalker.refererFor("http://h:80/portal.php"));
    }

    @Test public void linksAreCleaned() {
        assertEquals("http://s/live.ts?a=1", Stalker.cleanLink("ffmpeg http://s/live.ts?a=1", "", "5"));
        assertEquals("http://s/play/live.php?mac=x&stream=1234&extension=ts", Stalker.cleanLink("ffmpeg http://s/play/live.php?mac=x&stream=&extension=ts", "ffmpeg http://localhost/ch/1234_", "9"));
        assertEquals("http://s/play/live.php?stream=9", Stalker.cleanLink("auto http://s/play/live.php?stream=", "", "9"));
        assertTrue(Stalker.directCmd("ffmpeg http://real.host/abc.ts"));
        assertFalse(Stalker.directCmd("ffmpeg http://localhost/ch/1234_"));
    }

    @Test public void picturesAndExpiry() {
        assertEquals("http://h:80/stalker_portal/misc/logos/320/1.png", Stalker.absolute("http://h:80/stalker_portal", "/stalker_portal/misc/logos/320/1.png"));
        assertEquals("http://h/misc/logos/320/1.png", Stalker.absolute("http://h", "1.png"));
        assertEquals("", Stalker.absolute("http://h", ""));
        assertEquals("", Stalker.expiry("0000-00-00 00:00:00"));
        assertEquals("1700000000", Stalker.expiry("1700000000"));
        assertTrue(Stalker.expiry("2027-03-01 00:00:00").matches("\\d+"));
        assertEquals("Unlimited", Stalker.expiry("Unlimited"));
    }

    @Test public void serialComesFromMac() {
        assertEquals(13, Stalker.hex("MD5", "00:1A:79:AB:CD:EF").substring(0, 13).length());
        assertEquals(64, Stalker.hex("SHA-256", "x").length());
    }
}
