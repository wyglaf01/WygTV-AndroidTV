package com.wygtv.tv;

/**
 * Which app this build is. The same code builds two apps: WygTV (IPTV playlists, movies, series and
 * antenna TV) and, when built with WYGOTA=1, WygOTA (only live over-the-air TV from an HDHomeRun tuner:
 * no playlists, movies or series). WygOTA is its own app (com.wygtv.ota) with its own name, icon and releases.
 */
final class Brand {
    /** True in the WygOTA app. */
    static final boolean OTA = BuildConfig.OTA;
    /** True in the store builds (GALAXY_STORE=1 or GOOGLE_PLAY=1): the store installs updates, so the in-app updater is off. */
    static final boolean STORE = BuildConfig.STORE;
    /** True in WygTVorg (com.wygtv.org), the separate app built from the WygTVorg branch. */
    static final boolean ORG = "com.wygtv.org".equals(BuildConfig.APPLICATION_ID);
    /** "WygTV", "WygTVorg" or "WygOTA", for anything the person reads. */
    static final String NAME = OTA ? "WygOTA" : ORG ? "WygTVorg" : "WygTV";
    /** Where WygTVorg updates from: every CI build on its branch publishes wygtvorg.apk and version.json there. */
    static final String ORG_RELEASE = "https://github.com/wyglaf01/WygTV-AndroidTV/releases/download/wygtvorg-latest/";
    static final String ORG_APK = "wygtvorg.apk";
    /** Where WygOTA updates from: every CI build on `app` publishes wygota.apk and version.json there. */
    static final String OTA_RELEASE = "https://github.com/wyglaf01/WygTV-AndroidTV/releases/download/wygota-latest/";
    static final String OTA_APK = "wygota.apk";

    private Brand() { }
}
