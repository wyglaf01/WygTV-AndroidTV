package com.wygtv.tv;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Settings → Back up / Restore. A backup is one JSON file, "WygTV-backup-YYYY-MM-DD_HH-MM.json", holding every
 * saved preference: playlists, favorites (every playlist), your own Live TV categories, My List, hidden items,
 * Recently watched and all settings (theme, app mode, start-up, guide choice). It is written to Download/WygTV
 * (so it can be copied off the TV) and kept inside the app.
 */
final class Backup {
    static final int REQ_BACKUP = 41, REQ_RESTORE = 42, REQ_PICK = 43;
    private static final String PREFIX = "WygTV-backup-";
    /** Settings of the network drive option, which was removed: old backups may still carry them, they are skipped. */
    static final String OLD_NETDRIVE = "netdrive_";
    /** This TV's online backup code and name (OnlineBackup): never copied into a backup, kept when one is restored. */
    static final String ONLINE = "online_";

    private Backup() { }

    // ------------------------------------------------------------------ back up

    static void backup(MainActivity a) {
        if (needsPermission(a)) { a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_BACKUP); return; }
        String name = PREFIX + new SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(new Date()) + ".json";
        String text;
        try { text = export(a.prefs).toString(2); } catch (Exception e) { Menus.alert(a, "Couldn't build the backup."); return; }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        boolean inApp = write(new File(privateDir(a), name), bytes);
        File shared = new File(sharedDir(), name);
        boolean outside = false;
        if (canUseShared(a)) { File dir = sharedDir(); dir.mkdirs(); outside = dir.isDirectory() && write(shared, bytes); }
        String what;
        try { what = summary(new JSONObject(text).getJSONObject("prefs")); } catch (Exception e) { what = "Everything"; }
        final String local = outside ? "File: " + shared.getAbsolutePath() : inApp ? "Saved inside the app as " + name + " (storage permission was not given, so it isn't in Downloads)." : "";
        final String summary = what;
        final boolean savedHere = inApp || outside;
        if (!savedHere) { Menus.alert(a, "Couldn't save the backup."); return; }
        saved(a, summary, local);
    }

    private static void saved(MainActivity a, String what, String local) {
        new Dialogs.Builder(a).setTitle("Backup saved")
                .setMessage(what + ".\n\n" + local
                        + "\n\nThe file contains your playlist logins, so keep it private.")
                .setPositiveButton("OK", null).show();
    }

    /** All saved preferences, with their types, as JSON. */
    static JSONObject export(SharedPreferences prefs) throws Exception {
        JSONObject values = new JSONObject();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (e.getKey().startsWith(OLD_NETDRIVE) || e.getKey().startsWith(ONLINE)) continue;
            Object v = e.getValue();
            JSONObject item = new JSONObject();
            if (v instanceof String) item.put("t", "s").put("v", v);
            else if (v instanceof Boolean) item.put("t", "b").put("v", v);
            else if (v instanceof Integer) item.put("t", "i").put("v", v);
            else if (v instanceof Long) item.put("t", "l").put("v", v);
            else if (v instanceof Float) item.put("t", "f").put("v", ((Float) v).doubleValue());
            else if (v instanceof Set) { JSONArray arr = new JSONArray(); for (Object s : (Set<?>) v) arr.put(String.valueOf(s)); item.put("t", "set").put("v", arr); }
            else continue;
            values.put(e.getKey(), item);
        }
        return new JSONObject().put("app", "WygTV").put("format", 1)
                .put("created", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date())).put("prefs", values);
    }

    // ------------------------------------------------------------------ Local backups menu

    /** Settings → Manage app → Local backups row: how many backup files this device holds. */
    static String localStatus(MainActivity a) {
        int n = files(a).size();
        return (n == 0 ? "None saved yet" : n == 1 ? "1 saved on this device" : n + " saved on this device")
                + "  •  back up playlists, restore a local backup or delete old ones";
    }

    /** The Local backups list: back up now, restore, delete. {@code after} redraws Settings. */
    static void localMenu(MainActivity a, Runnable after) {
        String[] items = {"Back up playlists", "Restore a local backup (replaces everything)", "Add playlists from a backup", "Delete local backups"};
        new Dialogs.Builder(a).setTitle("Local backups")
                .setItems(items, (d, w) -> {
                    if (w == 0) { backup(a); after.run(); }
                    else if (w == 1) restoreLocal(a);
                    else if (w == 2) addPlaylists(a);
                    else delete(a, after);
                })
                .setNegativeButton("Close", null).show();
    }

    /** Tick the backups to delete, then confirm. Removes both copies (Downloads and in-app) of each ticked backup. */
    static void delete(MainActivity a, Runnable after) {
        List<File> files = files(a);
        if (files.isEmpty()) { Menus.alert(a, "There are no local backups on this device."); return; }
        String[] labels = new String[files.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = label(files.get(i).getName()) + where(files.get(i));
        boolean[] ticked = new boolean[labels.length];
        AlertDialog dialog = new Dialogs.Builder(a).setTitle("Delete which local backups?")
                .setMultiChoiceItems(labels, ticked, (d, which, on) -> ticked[which] = on)
                .setPositiveButton("Delete", (d, w) -> {
                    List<String> names = new ArrayList<>();
                    for (int i = 0; i < ticked.length; i++) if (ticked[i]) names.add(files.get(i).getName());
                    if (names.isEmpty()) { Toast.makeText(a, "Nothing ticked, nothing deleted", Toast.LENGTH_SHORT).show(); return; }
                    confirmDelete(a, names, after);
                })
                .setNeutralButton("Tick all", null)
                .setNegativeButton("Cancel", null).show();
        // Tick all / Untick all without closing the pop-up.
        android.widget.Button all = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (all != null) all.setOnClickListener(v -> {
            boolean on = false;
            for (boolean t : ticked) if (!t) { on = true; break; }
            for (int i = 0; i < ticked.length; i++) { ticked[i] = on; dialog.getListView().setItemChecked(i, on); }
            all.setText(on ? "Untick all" : "Tick all");
        });
    }

    private static void confirmDelete(MainActivity a, List<String> names, Runnable after) {
        String what = names.size() == 1 ? "the backup from " + label(names.get(0)) : names.size() + " backups";
        new Dialogs.Builder(a).setTitle("Delete " + (names.size() == 1 ? "this backup" : names.size() + " backups") + "?")
                .setMessage("This deletes " + what + " from this device. It can't be undone. Online backups are not touched.")
                .setPositiveButton("Delete", (d, w) -> {
                    int gone = 0, stuck = 0;
                    for (String name : names) {
                        boolean any = false, failed = false;
                        for (File dir : new File[]{sharedDir(), privateDir(a)}) {
                            File f = new File(dir, name);
                            if (!f.exists()) continue;
                            if (f.delete()) any = true; else failed = true;
                        }
                        if (failed) stuck++; else if (any) gone++;
                    }
                    after.run();
                    if (stuck > 0) Menus.alert(a, (gone > 0 ? count(gone, "backup", "backups") + " deleted. " : "")
                            + count(stuck, "backup", "backups") + " in Download/WygTV couldn't be deleted (made by an older install). Delete "
                            + (stuck == 1 ? "it" : "them") + " with a file manager.");
                    else Toast.makeText(a, count(gone, "backup", "backups") + " deleted", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancel", null).show();
    }

    // ------------------------------------------------------------------ restore

    /** Where the restore list was opened from: the first screen also offers an online code, Local backups doesn't. */
    private static boolean withOnline = true;
    /** True while picking a backup to ADD playlists from (merge), false for a full restore (replace). */
    private static boolean addMode = false;

    /** Restore list with every local backup, plus "Restore an online backup with a code" (first screen). */
    static void restore(MainActivity a) { addMode = false; withOnline = true; restoreAgain(a); }

    /** Settings → Manage app → Local backups → Restore a local backup: backup files only. */
    static void restoreLocal(MainActivity a) { addMode = false; withOnline = false; restoreAgain(a); }

    /** Settings → Local backups → Add playlists from a backup: merges playlists, keeps everything already here. */
    static void addPlaylists(MainActivity a) { addMode = true; withOnline = true; restoreAgain(a); }

    /** Also used after the storage permission answer, keeping the list the person opened. */
    static void restoreAgain(MainActivity a) {
        if (needsPermission(a)) { a.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_RESTORE); return; }
        restoreList(a, files(a), withOnline);
    }

    /** Every backup file on this device (Download/WygTV and the in-app copy), newest first, one entry per name. */
    private static List<File> files(MainActivity a) {
        List<File> files = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (File dir : new File[]{sharedDir(), privateDir(a)}) {
            File[] list = dir.listFiles();
            if (list == null) continue;
            for (File f : list) if (isBackup(f) && names.add(f.getName())) files.add(f);
        }
        java.util.Collections.sort(files, (x, y) -> y.getName().compareTo(x.getName()));
        return files;
    }

    private static boolean isBackup(File f) { return f.isFile() && f.getName().startsWith(PREFIX) && f.getName().endsWith(".json"); }

    private static String where(File f) { return f.getParentFile() != null && f.getParentFile().equals(sharedDir()) ? "   (Downloads)" : ""; }

    private static void restoreList(MainActivity a, List<File> files, boolean online) {
        List<String> labels = new ArrayList<>();
        for (File f : files) labels.add(label(f.getName()) + where(f));
        Intent pick = pickIntent();
        boolean canPick = pick.resolveActivity(a.getPackageManager()) != null;
        if (canPick) labels.add("Choose a file from another folder…");
        if (online) labels.add(addMode ? "☁  Add playlists from an online backup code…" : "☁  Restore an online backup with a code…");
        if (labels.isEmpty()) {
            Menus.alert(a, addMode ? "There are no local backups on this TV. Pick the backup file with “Add playlists from a backup” after saving one."
                    : "There are no local backups on this TV yet. Use Back up playlists to make one.");
            return;
        }
        String title = addMode ? "Add playlists from which backup?" : online ? "Restore which backup?" : "Restore which local backup?";
        new Dialogs.Builder(a).setTitle(title).setItems(labels.toArray(new String[0]), (d, w) -> {
            int i = w;
            if (online && i == labels.size() - 1) { OnlineBackup.askCode(a, addMode); return; }
            if (i >= files.size()) { a.startActivityForResult(pick, REQ_PICK); return; }
            File f = files.get(i);
            try (InputStream in = new FileInputStream(f)) { String text = read(in); if (addMode) confirmAdd(a, text, label(f.getName())); else confirm(a, text, label(f.getName())); }
            catch (Exception e) { Menus.alert(a, "Couldn't read that backup."); }
        }).setNegativeButton("Cancel", null).show();
    }

    static void onPicked(MainActivity a, Uri uri) {
        if (uri == null) return;
        try (InputStream in = a.getContentResolver().openInputStream(uri)) { String text = read(in); if (addMode) confirmAdd(a, text, "this backup"); else confirm(a, text, "this backup"); }
        catch (Exception e) { Menus.alert(a, "Couldn't read that file."); }
    }

    private static void confirm(MainActivity a, String text, String label) {
        JSONObject backup;
        try { backup = new JSONObject(text); } catch (Exception e) { Menus.alert(a, "That file isn't a WygTV backup."); return; }
        confirm(a, backup, label, null);
    }

    private static void confirmAdd(MainActivity a, String text, String label) {
        JSONObject backup;
        try { backup = new JSONObject(text); } catch (Exception e) { Menus.alert(a, "That file isn't a WygTV backup."); return; }
        confirmAdd(a, backup, label, null);
    }

    /** Asks, then ADDS {@code backup}'s playlists to this TV, keeping everything already here. */
    static void confirmAdd(MainActivity a, JSONObject backup, String label, Runnable before) {
        JSONObject values = backup.optJSONObject("prefs");
        if (!"WygTV".equals(backup.optString("app")) || values == null) { Menus.alert(a, "That isn't a WygTV backup."); return; }
        int[] plan;
        try { plan = planAdd(a.prefs, values); } catch (Exception e) { Menus.alert(a, "Couldn't read that backup."); return; }
        int fresh = plan[0], exists = plan[1];
        if (fresh == 0 && exists == 0) { Menus.alert(a, "That backup has no playlists to add."); return; }
        if (exists == 0) {
            new Dialogs.Builder(a).setTitle("Add playlists?")
                    .setMessage("Adds " + count(fresh, "playlist", "playlists") + " from " + label + " to this TV. Your current playlists stay.")
                    .setPositiveButton("Add", (d, w) -> doAdd(a, values, false, before))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        String msg = (fresh > 0 ? count(fresh, "new playlist", "new playlists") + " will be added. " : "")
                + (exists == 1 ? "1 playlist is" : exists + " playlists are") + " already on this TV. "
                + "Override " + (exists == 1 ? "it" : "them") + " with the backup's login"
                + (fresh > 0 ? ", or add the new " + (fresh == 1 ? "one" : "ones") + " only?" : "?");
        new Dialogs.Builder(a).setTitle("Some already exist").setMessage(msg)
                .setPositiveButton("Add & override", (d, w) -> doAdd(a, values, true, before))
                .setNeutralButton(fresh > 0 ? "Add new only" : "Keep mine", (d, w) -> doAdd(a, values, false, before))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void doAdd(MainActivity a, JSONObject values, boolean override, Runnable before) {
        int[] res;
        try { res = applyAdd(a.prefs, values, override); } catch (Exception e) { Menus.alert(a, "Couldn't add the playlists. Nothing was changed."); return; }
        // If this TV had no playlist selected, make one of the added ones active so a screen shows.
        if (a.library.activeId().isEmpty()) {
            JSONArray all = a.library.all();
            JSONObject last = all.length() > 0 ? all.optJSONObject(all.length() - 1) : null;
            if (last != null) a.library.activate(last);
        }
        if (before != null) before.run();
        a.afterRestore();
        int added = res[0], updated = res[1];
        String t = updated > 0
                ? count(added, "playlist added", "playlists added") + ", " + updated + " overridden"
                : added == 0 ? "Nothing to add" : count(added, "playlist added", "playlists added");
        Toast.makeText(a, t, Toast.LENGTH_LONG).show();
    }

    /** Asks, then restores {@code backup} (an {@link #export} object); {@code before} runs just before the reload. */
    static void confirm(MainActivity a, JSONObject backup, String label, Runnable before) {
        JSONObject values = backup.optJSONObject("prefs");
        if (!"WygTV".equals(backup.optString("app")) || values == null) { Menus.alert(a, "That isn't a WygTV backup."); return; }
        new Dialogs.Builder(a).setTitle("Restore " + label + "?")
                .setMessage("This replaces what is on this TV with the backup: " + summary(values) + ".")
                .setPositiveButton("Restore", (d, w) -> {
                    try { apply(a.prefs, values); } catch (Exception e) { Menus.alert(a, "Restore failed. Nothing was changed."); return; }
                    if (before != null) before.run();
                    a.afterRestore();
                    Toast.makeText(a, "Backup restored", Toast.LENGTH_LONG).show();
                }).setNegativeButton("Cancel", null).show();
    }

    /** Replaces every preference with the backup's (validated first, so a bad file changes nothing). */
    static void apply(SharedPreferences prefs, JSONObject values) throws Exception {
        Map<String, ?> keep = new java.util.HashMap<>(prefs.getAll());
        SharedPreferences.Editor e = prefs.edit().clear();
        for (Map.Entry<String, ?> k : keep.entrySet()) if (k.getKey().startsWith(ONLINE) && k.getValue() instanceof String) e.putString(k.getKey(), (String) k.getValue());
        for (Iterator<String> it = values.keys(); it.hasNext(); ) {
            String k = it.next();
            // Backups made while the (removed) network drive option was set carry its address and sign-in: leave them out.
            if (k.startsWith(OLD_NETDRIVE) || k.startsWith(ONLINE)) continue;
            put(e, k, values.getJSONObject(k));
        }
        e.commit();
    }

    /** Writes one typed value ({"t":..,"v":..}) from a backup into the editor. */
    private static void put(SharedPreferences.Editor e, String k, JSONObject item) throws Exception {
        switch (item.getString("t")) {
            case "s": e.putString(k, item.getString("v")); break;
            case "b": e.putBoolean(k, item.getBoolean("v")); break;
            case "i": e.putInt(k, item.getInt("v")); break;
            case "l": e.putLong(k, item.getLong("v")); break;
            case "f": e.putFloat(k, (float) item.getDouble("v")); break;
            case "set": {
                JSONArray arr = item.getJSONArray("v");
                Set<String> s = new HashSet<>();
                for (int i = 0; i < arr.length(); i++) s.add(arr.getString(i));
                e.putStringSet(k, s);
                break;
            }
            default: break;
        }
    }

    // ---------------------------------------------------------- add playlists (merge, keeps existing)

    /** Identity of a playlist for "already on this TV?": Xtream by server+username, others by URL. */
    private static String playlistIdentity(JSONObject p) {
        String type = p.optString("type");
        if (Library.XTREAM.equals(type))
            return "x|" + p.optString("host").replaceAll("/+$", "").toLowerCase(Locale.ROOT) + "|" + p.optString("user");
        return "u|" + p.optString("url").replaceAll("/+$", "").toLowerCase(Locale.ROOT);
    }

    private static JSONArray backupPlaylists(JSONObject values) throws Exception {
        JSONObject item = values.optJSONObject("playlists");
        return item == null ? new JSONArray() : new JSONArray(item.optString("v", "[]"));
    }

    private static JSONArray currentPlaylists(SharedPreferences prefs) {
        try { return new JSONArray(prefs.getString("playlists", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** How many playlists in {@code values} are new to this TV, and how many already exist: {new, existing}. */
    static int[] planAdd(SharedPreferences prefs, JSONObject values) throws Exception {
        JSONArray backup = backupPlaylists(values), current = currentPlaylists(prefs);
        Set<String> have = new HashSet<>();
        for (int i = 0; i < current.length(); i++) { JSONObject p = current.optJSONObject(i); if (p != null) have.add(playlistIdentity(p)); }
        int fresh = 0, exists = 0;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < backup.length(); i++) {
            JSONObject p = backup.optJSONObject(i);
            if (p == null || (!Library.XTREAM.equals(p.optString("type")) && p.optString("url").isEmpty())) continue;
            String id = playlistIdentity(p);
            if (!seen.add(id)) continue; // ignore duplicates inside the backup
            if (have.contains(id)) exists++; else fresh++;
        }
        return new int[]{fresh, exists};
    }

    /**
     * Adds the backup's playlists to the ones already on this TV without erasing anything.
     * New accounts are appended; an account that already exists is left alone unless {@code override}
     * is set, in which case its password, expiry and guide link are updated. Returns {added, updated}.
     */
    static int[] applyAdd(SharedPreferences prefs, JSONObject values, boolean override) throws Exception {
        JSONArray backup = backupPlaylists(values), current = currentPlaylists(prefs);
        Map<String, Integer> pos = new java.util.HashMap<>();
        for (int i = 0; i < current.length(); i++) { JSONObject p = current.optJSONObject(i); if (p != null) pos.put(playlistIdentity(p), i); }
        int added = 0, updated = 0;
        for (int i = 0; i < backup.length(); i++) {
            JSONObject pl = backup.optJSONObject(i);
            if (pl == null || (!Library.XTREAM.equals(pl.optString("type")) && pl.optString("url").isEmpty())) continue;
            String id = playlistIdentity(pl);
            Integer at = pos.get(id);
            if (at != null) {
                if (!override) continue;
                JSONObject ex = current.getJSONObject(at);
                ex.put("pass", pl.optString("pass"));
                ex.put("expiry", pl.optString("expiry"));
                if (pl.has("epg")) ex.put("epg", pl.optString("epg"));
                updated++;
            } else {
                current.put(pl);
                pos.put(id, current.length() - 1);
                added++;
            }
        }
        prefs.edit().putString("playlists", current.toString()).apply();
        return new int[]{added, updated};
    }

    /** Forgets the address and sign-in the removed network drive option saved on this device (run at start-up). */
    static void forgetNetworkDrive(SharedPreferences prefs) {
        SharedPreferences.Editor e = null;
        for (String k : prefs.getAll().keySet()) if (k.startsWith(OLD_NETDRIVE)) { if (e == null) e = prefs.edit(); e.remove(k); }
        if (e != null) e.apply();
    }

    // ------------------------------------------------------------------ helpers

    /**
     * What a backup holds, counted from its saved values, e.g. "2 playlists, 14 favorites, 3 of your categories,
     * 5 in My List, 7 hidden items and all settings (theme, app mode, start-up, TV guide choice)".
     */
    static String summary(JSONObject values) {
        int playlists = arrayLength(values, "playlists"), categories = arrayLength(values, "virtual_categories"), favorites = 0, myList = 0, hidden = 0;
        for (Iterator<String> it = values.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject item = values.optJSONObject(k);
            if (item == null || !k.startsWith("account_")) continue;
            if (k.contains("_fav_") && "s".equals(item.optString("t")) && !item.optString("v").isEmpty()) favorites++;
            else if (k.contains("_mylist_")) myList += arrayLength(values, k);
            else if ((k.contains("_hidden_categories_") || k.contains("_hidden_channels_")) && "set".equals(item.optString("t"))) {
                JSONArray arr = item.optJSONArray("v");
                hidden += arr == null ? 0 : arr.length();
            }
        }
        return count(playlists, "playlist", "playlists") + ", " + count(favorites, "favorite", "favorites") + ", "
                + count(categories, "own category", "own categories") + ", "
                + myList + " in My List, " + count(hidden, "hidden item", "hidden items")
                + " and all settings (theme, app mode, start-up, TV guide choice)";
    }

    private static String count(int n, String one, String many) { return n + " " + (n == 1 ? one : many); }

    /** Length of a JSON array saved as a string value; 0 when missing or unreadable. */
    private static int arrayLength(JSONObject values, String key) {
        JSONObject item = values.optJSONObject(key);
        if (item == null) return 0;
        try { return new JSONArray(item.optString("v", "[]")).length(); } catch (Exception e) { return 0; }
    }

    /** "WygTV-backup-2026-11-21_16-54.json" → "2026-11-21 16:54". */
    static String label(String name) {
        String core = name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
        if (core.endsWith(".json")) core = core.substring(0, core.length() - 5);
        int us = core.indexOf('_');
        return us < 0 ? core : core.substring(0, us) + " " + core.substring(us + 1).replace('-', ':');
    }

    private static Intent pickIntent() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        return i;
    }

    private static boolean needsPermission(MainActivity a) {
        return !scopedStorage(a) && Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                && !a.prefs.getBoolean("storage_permission_asked", false) && markAsked(a);
    }

    /** Ask once; after that, carry on with the in-app copy if storage stays off. */
    private static boolean markAsked(MainActivity a) { a.prefs.edit().putBoolean("storage_permission_asked", true).apply(); return true; }

    /** Android 11+ with a target SDK of 30+ (the Google Play build): no storage permission exists any more,
     *  and the app may write its own files in Download without one. */
    static boolean scopedStorage(android.content.Context a) {
        return Build.VERSION.SDK_INT >= 30 && a.getApplicationInfo().targetSdkVersion >= 30;
    }

    private static boolean canUseShared(MainActivity a) {
        return scopedStorage(a) || Build.VERSION.SDK_INT < 23 || a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    private static File sharedDir() { return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "WygTV"); }

    private static File privateDir(MainActivity a) { File d = new File(a.getFilesDir(), "backups"); d.mkdirs(); return d; }

    private static boolean write(File f, byte[] bytes) {
        try (OutputStream out = new FileOutputStream(f)) { out.write(bytes); return true; } catch (Exception e) { return false; }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) != -1) { out.write(buf, 0, n); if (out.size() > 20_000_000) throw new IllegalStateException("too big"); }
        return out.toString("UTF-8");
    }
}
