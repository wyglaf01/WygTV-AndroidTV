package com.wygtv.tv;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.OptIn;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;

import java.util.List;

/**
 * Notices when the whole TV box restarted (or Android closed the app) while the app was on screen, and says so at
 * the next start with what was playing and which decoders were in use, since there is no crash report for that.
 * {@link Crash} covers errors inside the app itself; this covers everything that takes the app down from outside.
 */
@OptIn(markerClass = UnstableApi.class)
final class Restarts {
    private static final String FG = "diag_on_screen", BOOT = "diag_boot", WHAT = "diag_playing", VIDEO = "diag_video_decoder",
            AUDIO = "diag_audio_decoder", SEEN_EXIT = "diag_seen_exit", SINCE = "diag_playing_since", MEM = "diag_memory";

    private Restarts() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("wygtv", Context.MODE_PRIVATE); }

    /** Android's count of device starts, or -1 where it isn't available (Android 6). */
    static int bootCount(Context c) {
        if (Build.VERSION.SDK_INT < 24) return -1;
        try { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT); } catch (Exception e) { return -1; }
    }

    /** The app is on screen. commit(), not apply(): a box that restarts a moment later must still find this saved. */
    static void onStart(Context c) {
        prefs(c).edit().putBoolean(FG, true).putInt(BOOT, bootCount(c)).commit();
    }

    static void onStop(Context c) { prefs(c).edit().putBoolean(FG, false).apply(); }

    /** Records which decoders a player picked and what it is playing, for the restart notice. */
    static void watch(Context c, ExoPlayer p, String role) {
        p.addAnalyticsListener(new AnalyticsListener() {
            @Override public void onVideoDecoderInitialized(EventTime t, String name, long at, long took) {
                prefs(c).edit().putString(VIDEO, name).putString(WHAT, role + " " + playing(p)).putLong(SINCE, System.currentTimeMillis())
                        .putString(MEM, "when it started playing: " + Memory.summary(c)).commit();
            }
            @Override public void onAudioDecoderInitialized(EventTime t, String name, long at, long took) {
                prefs(c).edit().putString(AUDIO, name).apply();
            }
        });
    }

    /** The latest memory reading (e.g. when Android asked for memory back), shown in the notice if the app is closed. */
    static void noteMemory(Context c, String when) { prefs(c).edit().putString(MEM, when + ": " + Memory.summary(c)).apply(); }

    /** Android's importance number in words: whether the app was on screen when it was closed. */
    static String importanceName(int i) {
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "on screen";
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return "partly on screen (importance " + i + ")";
        if (i < ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) return "in the background (importance " + i + ")";
        return "in the background, not on screen (importance " + i + ")";
    }

    private static String playing(ExoPlayer p) {
        MediaItem m = p.getCurrentMediaItem();
        if (m == null || m.localConfiguration == null) return "";
        String path = m.localConfiguration.uri.getPath();
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        return "(" + (slash >= 0 ? path.substring(slash + 1) : path) + ")"; // HDHomeRun: the channel number, e.g. v7.1
    }

    /** At start-up, before {@link #onStart}: if the box restarted (or Android closed the app) while it was showing, say so once. */
    static void showLast(MainActivity a) {
        SharedPreferences p = prefs(a);
        boolean wasOnScreen = p.getBoolean(FG, false);
        int before = p.getInt(BOOT, -1), now = bootCount(a);
        String why = null;
        lastExitAt = 0; lastExitDetail = null;
        if (wasOnScreen && before >= 0 && now > before) why = "Your TV box restarted while " + Brand.NAME + " was on screen.";
        else if (wasOnScreen) why = systemExit(a);
        if (why == null) return;
        String video = p.getString(VIDEO, ""), audio = p.getString(AUDIO, ""), what = p.getString(WHAT, "");
        final boolean software = video.startsWith("c2.android") || video.startsWith("OMX.google") || video.contains("ffmpeg");
        StringBuilder m = new StringBuilder(why).append("\n\n");
        if (!what.isEmpty()) m.append("Playing: ").append(what.trim()).append('\n');
        if (!video.isEmpty()) m.append("Video decoder: ").append(video).append(software ? " (software)" : "").append('\n');
        if (!audio.isEmpty()) m.append("Audio decoder: ").append(audio).append('\n');
        if (lastExitAt > 0 && p.getLong(SINCE, 0) > 0 && lastExitAt >= p.getLong(SINCE, 0))
            m.append("Played for ").append(Math.round((lastExitAt - p.getLong(SINCE, 0)) / 60000.0)).append(" min before it closed\n");
        if (lastExitDetail != null) m.append(lastExitDetail).append('\n');
        String mem = p.getString(MEM, "");
        if (!mem.isEmpty()) m.append("Memory ").append(mem).append('\n');
        m.append("Version ").append(versionName(a)).append(" • Android ").append(Build.VERSION.RELEASE).append(" • ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL);
        if (software) m.append("\n\nThe picture was being decoded by the processor (Settings > Video decoder: Software first), which works the box hardest. Switching to the box's own decoder may stop this.");
        final boolean preview = !software && what.startsWith("Guide preview") && !PreviewDelay.okOnly(a.prefs);
        if (preview) m.append("\n\nThe box's own decoder was showing the guide preview. ").append(Brand.NAME)
                .append(" now starts a fresh decoder for every channel, which should stop this. If it happens again, the preview can wait until you press OK, so the decoder isn't restarted as you scroll.");
        Dialogs.Builder d = new Dialogs.Builder(a);
        d.setTitle(Brand.NAME + " was closed unexpectedly").setMessage("Take a photo of this so it can be fixed:\n\n" + m);
        if (software) {
            d.setPositiveButton("Use the box's own decoder", (x, w) -> {
                a.prefs.edit().putString(Players.PREF_DECODER, "auto").apply();
                android.widget.Toast.makeText(a, "Video decoder: Automatic (device default)", android.widget.Toast.LENGTH_LONG).show();
            }).setNegativeButton("Keep as is", null);
        } else if (preview) {
            d.setPositiveButton("Preview only when I press OK", (x, w) -> {
                a.prefs.edit().putString(PreviewDelay.PREF, PreviewDelay.OK_ONLY).apply();
                android.widget.Toast.makeText(a, "Live preview switches: Only when I press OK (Settings > Manage app > Appearance)", android.widget.Toast.LENGTH_LONG).show();
            }).setNegativeButton("Keep as is", null);
        } else d.setPositiveButton("OK", null);
        d.show();
    }

    /** Set by {@link #systemExit}: when Android closed the app, and the technical details (reason, signal, memory) for the photo. */
    private static long lastExitAt;
    private static String lastExitDetail;

    private static String reasonName(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_SIGNALED: return "signaled";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "start-up failure";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "too much resource use";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "low memory";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "native crash";
            case ApplicationExitInfo.REASON_ANR: return "not responding";
            default: return "code " + r;
        }
    }

    /** Why Android closed the app last time (Android 11+), when it was something other than the person leaving it. */
    private static String systemExit(MainActivity a) {
        if (Build.VERSION.SDK_INT < 30) return null;
        try {
            ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
            List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(a.getPackageName(), 0, 1);
            if (exits.isEmpty()) return null;
            ApplicationExitInfo e = exits.get(0);
            SharedPreferences p = prefs(a);
            if (e.getTimestamp() <= p.getLong(SEEN_EXIT, 0)) return null;
            p.edit().putLong(SEEN_EXIT, e.getTimestamp()).apply();
            lastExitAt = e.getTimestamp();
            // e.g. "Reason: signaled (2), signal 9 • memory 412 MB (RSS 655 MB) • on screen". Signal 9 is a kill by the
            // system; 6 or 11 point at a crash inside Android's own media code.
            StringBuilder d = new StringBuilder("Reason: ").append(reasonName(e.getReason())).append(" (").append(e.getReason()).append(')');
            if (e.getReason() == ApplicationExitInfo.REASON_SIGNALED || e.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE)
                d.append(", signal ").append(e.getStatus());
            if (e.getPss() > 0 || e.getRss() > 0) d.append(" • memory ").append(e.getPss() >> 10).append(" MB (RSS ").append(e.getRss() >> 10).append(" MB)");
            d.append(" • ").append(importanceName(e.getImportance()));
            String desc = e.getDescription();
            if (desc != null && !desc.trim().isEmpty()) d.append(" • ").append(desc.trim());
            lastExitDetail = d.toString();
            switch (e.getReason()) {
                case ApplicationExitInfo.REASON_LOW_MEMORY: return "The TV box ran out of memory and Android closed " + Brand.NAME + ".";
                case ApplicationExitInfo.REASON_CRASH_NATIVE: return "A part of Android used for video or sound failed and closed " + Brand.NAME + ".";
                case ApplicationExitInfo.REASON_ANR: return Brand.NAME + " stopped responding and Android closed it.";
                case ApplicationExitInfo.REASON_SIGNALED:
                case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE:
                    return "Android closed " + Brand.NAME + (desc == null || desc.trim().isEmpty() ? "." : " (" + desc.trim() + ").");
                default: return null; // a normal exit, an app error (Crash shows those) or the person closing it
            }
        } catch (Exception ex) { return null; }
    }

    private static String versionName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }
}
