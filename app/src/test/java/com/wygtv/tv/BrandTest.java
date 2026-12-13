package com.wygtv.tv;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Runs for each app that CI builds: each one must update from its own APK and keep its own name. */
public class BrandTest {
    @Test public void eachAppUpdatesFromItsOwnRelease() {
        if (Brand.OTA) {
            assertEquals("WygOTA", Brand.NAME);
            assertEquals("com.wygtv.ota", BuildConfig.APPLICATION_ID);
            assertEquals(Brand.OTA_RELEASE, Updater.RELEASE);
            assertEquals("wygota.apk", Updater.APK);
        } else if (Brand.IPTV) {
            assertEquals("WygFreeTv", Brand.NAME);
            assertEquals("com.wygtv.iptv", BuildConfig.APPLICATION_ID);
            assertEquals(Brand.IPTV_RELEASE, Updater.RELEASE);
            assertEquals("wygfreetv.apk", Updater.APK);
        } else {
            assertEquals("WygTV", Brand.NAME);
            assertTrue(BuildConfig.APPLICATION_ID.startsWith("com.wygtv.tv"));
            assertTrue(Updater.APK.startsWith("wygtv"));
        }
    }

    /** A store build is the plain WygTV app or, on Google Play, WygOTA too (never the beta). */
    @Test public void storeBuildIsWygTvOrWygOta() {
        if (!Brand.STORE) return;
        if (Brand.OTA) {
            assertTrue("only Google Play carries WygOTA", BuildConfig.PLAY);
            assertEquals("WygOTA", Brand.NAME);
            assertEquals("com.wygtv.ota", BuildConfig.APPLICATION_ID);
        } else {
            assertEquals("WygTV", Brand.NAME);
            assertEquals("com.wygtv.tv", BuildConfig.APPLICATION_ID);
        }
    }
}
