package com.wygtv.tv;

/**
 * Settings → Manage app → "When you come back to the app": what shows when you return to the app after leaving it
 * (Home button, another app). "stay" keeps whatever was on screen (as before); the others go to the last channel,
 * the TV guide or the main menu. Coming back from something the app opened itself (an external player, the backup
 * file picker, an update install) never counts as returning.
 */
final class ReturnTo {
    static final String PREF = "return_screen";
    static final String[] KEYS = {"stay", "last", "guide", "menu"};
    static final String[] LABELS = {"Where you left off", "Last channel watched", "TV guide", "Main menu"};

    /** Set when the app itself starts another app or screen, so coming back from it isn't a return. */
    static boolean launchedOwn;

    private ReturnTo() { }

    static String label(MainActivity a) { return LABELS[Menus.indexOf(KEYS, a.prefs.getString(PREF, "stay"))]; }

    /** Called from onRestart: the app was in the background and is showing again. */
    static void onReturn(MainActivity a) {
        boolean own = launchedOwn;
        launchedOwn = false;
        if (own) return;
        String to = a.prefs.getString(PREF, "stay");
        if ("stay".equals(to) || a.library.isEmpty()) return;
        // Mid-setup (adding a tuner or a playlist) stays put.
        if ("setup".equals(a.mode) || "login".equals(a.mode) || "hdhr".equals(a.mode) || "netdrive".equals(a.mode)) return;
        if (a.player != null) a.closePlayer();
        if ("last".equals(to)) {
            if (a.playLast()) return;
            // Nothing watched yet: the TV guide instead.
            a.home();
            if (!a.liveOnly()) a.openGuide(null);
        } else if ("guide".equals(to)) {
            a.home(); // Live TV only (WygOTA): Home is the TV guide
            if (!a.liveOnly()) a.openGuide(null);
        } else {
            a.home();
            // Live TV only has no Home page: the main menu is the side menu, opened over the guide.
            if (a.liveOnly() && a.root != null) a.root.post(() -> NavRail.open(a));
        }
    }
}
