package com.wygtv.tv;

import android.widget.Toast;

import org.json.JSONObject;

import java.util.HashSet;

/**
 * Hold OK on a channel in a guide (TV Guide or the Live TV guide): Favorites and channel groups
 * (hiding channels is done by holding OK on a category in Live TV › Hide / show channels);
 * OK while a channel plays: Resume, Favorites and channel groups,
 * saved in the channel's own playlist so channels from other playlists work too.
 */
final class GuideOptions {
    private GuideOptions() {}

    /** What changed, so the guide can drop the row when it no longer belongs in the list. */
    interface Changed { void run(boolean hidden, boolean favorite); }

    static void show(MainActivity a, JSONObject ch, Changed changed) { show(a, ch, null, changed); }

    // What each item does.
    private static final int RESTART = 0, FAV = 1, ADD = 3, NEW = 4, REMOVE = 5, CLOSE = 6, EDIT = 7, START_OVER = 8;

    /** group: a channel group (◆) the list is showing, which adds "Remove from" it; null otherwise. */
    static android.app.AlertDialog show(MainActivity a, JSONObject ch, String group, Changed changed) {
        return build(a, ch, group, changed, null, null);
    }

    /** startOver: a catch-up channel's programme can be watched from its start (↺ at the top); null otherwise. */
    static android.app.AlertDialog show(MainActivity a, JSONObject ch, String group, Changed changed, Runnable startOver) {
        return build(a, ch, group, changed, null, startOver);
    }

    /** OK while a channel plays: Resume at the top. */
    static android.app.AlertDialog showInPlayer(MainActivity a, JSONObject ch, Runnable restart) {
        return build(a, ch, null, null, restart, null);
    }

    /** Same, with "Watch from the start" for the programme on now when the channel has catch-up. */
    static android.app.AlertDialog showInPlayer(MainActivity a, JSONObject ch, Runnable restart, Runnable startOver) {
        return build(a, ch, null, null, restart, startOver);
    }

    private static android.app.AlertDialog build(MainActivity a, JSONObject ch, String group, Changed changed, Runnable restart, Runnable startOver) {
        if (ch == null) return null;
        String pid = ch.optString("playlist");
        JSONObject pl = pid.isEmpty() || pid.equals(a.library.activeId()) ? null : a.library.find(pid);
        if (!pid.isEmpty() && !pid.equals(a.library.activeId()) && pl == null) {
            Toast.makeText(a, "This channel's playlist was removed.", Toast.LENGTH_SHORT).show();
            return null;
        }
        final String pre = pl == null ? a.accountPrefix() : Library.prefixOf(pl);
        final String sid = ch.optString("stream_id"), title = ch.optString("name", "Channel");
        String ext0 = ch.optString("container_extension", "ts");
        final String ext = ext0.isEmpty() ? "ts" : ext0;
        final boolean fav = a.isFavoriteIn(pre, "live", sid);
        final boolean inPlayer = restart != null;
        java.util.List<String> items = new java.util.ArrayList<>();
        final java.util.List<Integer> acts = new java.util.ArrayList<>();
        if (startOver != null) { items.add("↺  Watch from the start (catch-up)"); acts.add(START_OVER); }
        if (inPlayer) { items.add("⟲  Resume"); acts.add(RESTART); }
        items.add(fav ? "★  Remove from Favorites" : "☆  Add to Favorites"); acts.add(FAV);
        items.add("◆  Add to channel group…"); acts.add(ADD);
        items.add("＋  New channel group…"); acts.add(NEW);
        if (group != null) { items.add("✕  Remove from \"" + VirtualCategories.name(a, group) + "\""); acts.add(REMOVE); }
        if (group != null) { items.add("☰  Add / remove channels in \"" + VirtualCategories.name(a, group) + "\""); acts.add(EDIT); }
        items.add("Close"); acts.add(CLOSE);
        final String[] labels = items.toArray(new String[0]);
        android.app.AlertDialog dlg = new Dialogs.Builder(a).setTitle(title)
                .setItems(labels, (d, which) -> {
                    int w = acts.get(which);
                    if (w == START_OVER) {
                        startOver.run();
                    } else if (w == RESTART) {
                        restart.run();
                    } else if (w == FAV) {
                        boolean added = a.toggleFavoriteIn(pre, "live", sid, title, ext);
                        Toast.makeText(a, added ? "★ Added to Favorites" : "Removed from Favorites", Toast.LENGTH_SHORT).show();
                        if (changed != null) changed.run(isHidden(a, pre, sid), added);
                    } else if (w == ADD) {
                        VirtualCategories.addDialog(a, ch);
                    } else if (w == NEW) {
                        VirtualCategories.addToNew(a, ch);
                    } else if (w == EDIT && group != null) {
                        // Shows the group again with its new channels, in whichever guide this was.
                        VirtualCategories.editChannels(a, group, () -> reshow(a, group));
                    } else if (w == REMOVE && group != null) {
                        VirtualCategories.removeFrom(a, group, pid.isEmpty() ? a.library.activeId() : pid, sid);
                        reshow(a, group);
                    }
                }).show();
        return dlg;
    }

    /** Shows a channel group again after its channels changed: the full TV guide or the Live TV list, whichever is open. */
    private static void reshow(MainActivity a, String group) {
        if ("guide".equals(a.mode)) a.showGuide(group, null, false);
        else if ("live".equals(a.mode)) a.loadItems(group);
    }

        /** True when this channel is hidden in its own playlist. Guides show such a row dimmed until the list reloads. */
    static boolean isHidden(MainActivity a, JSONObject ch) {
        if (ch == null) return false;
        String pid = ch.optString("playlist");
        JSONObject pl = pid.isEmpty() || pid.equals(a.library.activeId()) ? null : a.library.find(pid);
        if (pl == null && !pid.isEmpty() && !pid.equals(a.library.activeId())) return false;
        return isHidden(a, pl == null ? a.accountPrefix() : Library.prefixOf(pl), ch.optString("stream_id"));
    }

    private static boolean isHidden(MainActivity a, String pre, String sid) {
        return a.prefs.getStringSet(pre + "hidden_channels_live", new HashSet<>()).contains(sid);
    }

}
