package com.wygtv.tv;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.os.Debug;

/**
 * Keeps WygTV small when the TV box runs short of memory, and notes how much it used, for the "closed unexpectedly"
 * notice ({@link Restarts}). Android closes the biggest apps first when memory runs out, and Fire TV boxes do it early.
 */
final class Memory {
    private Memory() { }

    /** Android asked apps to give memory back: drop pictures and guide data that are fetched again when needed. */
    static void trim(MainActivity a, int level) {
        Restarts.noteMemory(a, "Android asked to free memory (level " + level + ")");
        boolean hidden = level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN;
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || hidden) {
            Details.clearImages();
            ChannelIcons.clearMemory();
            SteampunkBackdrop.clearFrosted();
        }
        if (hidden) {
            // Not on screen: nothing shows the guide data, so it can go (it is fetched again on the way back).
            MiniGuide.clear();
            a.library.extras.clear(); // extra TV guides (XMLTV) are read again from the disk copy when next needed
        }
    }

    /** e.g. "app 85 of 512 MB, native 120 MB • box 300 MB free of 1.9 GB (low)". */
    static String summary(Context c) {
        Runtime r = Runtime.getRuntime();
        long used = (r.totalMemory() - r.freeMemory()) >> 20, max = r.maxMemory() >> 20, nat = Debug.getNativeHeapAllocatedSize() >> 20;
        StringBuilder s = new StringBuilder("app ").append(used).append(" of ").append(max).append(" MB, native ").append(nat).append(" MB");
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(m);
            s.append(" • box ").append(m.availMem >> 20).append(" MB free of ").append(String.format(java.util.Locale.US, "%.1f GB", m.totalMem / 1073741824.0));
            if (m.lowMemory) s.append(" (low)");
        } catch (Exception ignored) { }
        return s.toString();
    }
}
