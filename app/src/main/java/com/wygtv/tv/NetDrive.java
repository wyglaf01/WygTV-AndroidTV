package com.wygtv.tv;

import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;

/**
 * Settings > Backup &amp; update > Network drive: a shared folder on a PC, Mac or NAS on the home network (Windows
 * file sharing / SMB). Once it's set, every backup is also saved there, and Restore lists the backups found there.
 * The drive is saved in preferences (netdrive_*). WygTV only needs its normal network access for this: no extra
 * Android permission or storage prompt.
 */
final class NetDrive {
    static final String HOST = "netdrive_host", SHARE = "netdrive_share", FOLDER = "netdrive_folder",
            USER = "netdrive_user", PASS = "netdrive_pass", ON = "netdrive_on";
    static final String DEFAULT_FOLDER = "WygTV";

    private NetDrive() { }

    /** One saved (or typed) drive location. */
    static final class Place {
        final String host, share, folder, user, pass;

        Place(String host, String share, String folder, String user, String pass) {
            String[] parsed = parse(host);
            this.host = parsed[0];
            this.share = clean(share).isEmpty() ? parsed[1] : clean(share);
            String f = clean(folder);
            this.folder = f.isEmpty() && !parsed[2].isEmpty() ? parsed[2] : f;
            this.user = user == null ? "" : user.trim();
            this.pass = pass == null ? "" : pass;
        }

        /** smb://host/share/folder/ (always ends in /). */
        String url() { return smbUrl(host, share, folder); }

        /** \\host\share\folder, as Windows shows it. */
        String label() { return windowsPath(host, share, folder); }
    }

    // ------------------------------------------------------------------ saved drive

    static boolean configured(SharedPreferences p) { return !p.getString(HOST, "").isEmpty() && !p.getString(SHARE, "").isEmpty(); }

    /** True when backups should also go to the network drive. */
    static boolean active(SharedPreferences p) { return configured(p) && p.getBoolean(ON, true); }

    static Place saved(SharedPreferences p) {
        return new Place(p.getString(HOST, ""), p.getString(SHARE, ""), p.getString(FOLDER, DEFAULT_FOLDER), p.getString(USER, ""), p.getString(PASS, ""));
    }

    static void save(SharedPreferences p, Place d) {
        p.edit().putString(HOST, d.host).putString(SHARE, d.share).putString(FOLDER, d.folder)
                .putString(USER, d.user).putString(PASS, d.pass).putBoolean(ON, true).apply();
    }

    static void forget(SharedPreferences p) { p.edit().remove(HOST).remove(SHARE).remove(FOLDER).remove(USER).remove(PASS).remove(ON).apply(); }

    /** The Settings row's value. */
    static String summary(SharedPreferences p) {
        if (!configured(p)) return "not set up  •  press OK to connect to a shared folder on a PC, Mac or NAS on your home network";
        return saved(p).label() + (p.getBoolean(ON, true) ? "  •  backups are also saved here" : "  •  off: backups stay on this device");
    }

    // ------------------------------------------------------------------ paths (pure, unit tested)

    /** Accepts "nas", "192.168.1.20", "\\NAS\Backups\WygTV", "smb://nas/Backups" or "//nas/Backups" → {host, share, folder}. */
    static String[] parse(String input) {
        String s = input == null ? "" : input.trim().replace('\\', '/');
        if (s.toLowerCase(Locale.ROOT).startsWith("smb://")) s = s.substring(6);
        while (s.startsWith("/")) s = s.substring(1);
        String[] parts = s.split("/", 3);
        String host = parts.length > 0 ? parts[0].trim() : "";
        String share = parts.length > 1 ? clean(parts[1]) : "";
        String folder = parts.length > 2 ? clean(parts[2]) : "";
        return new String[]{host, share, folder};
    }

    /** Trims spaces and slashes at both ends and uses / inside. */
    static String clean(String part) {
        if (part == null) return "";
        String s = part.trim().replace('\\', '/');
        while (s.startsWith("/")) s = s.substring(1);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.trim();
    }

    static String smbUrl(String host, String share, String folder) {
        StringBuilder b = new StringBuilder("smb://").append(host).append('/');
        if (!clean(share).isEmpty()) b.append(clean(share)).append('/');
        if (!clean(folder).isEmpty()) b.append(clean(folder)).append('/');
        return b.toString();
    }

    static String windowsPath(String host, String share, String folder) {
        StringBuilder b = new StringBuilder("\\\\").append(host);
        if (!clean(share).isEmpty()) b.append('\\').append(clean(share).replace('/', '\\'));
        if (!clean(folder).isEmpty()) b.append('\\').append(clean(folder).replace('/', '\\'));
        return b.toString();
    }

    /** Hides Windows' hidden admin shares (C$, ADMIN$, IPC$) and strips the trailing slash jcifs adds. */
    static List<String> visibleShares(String[] names) {
        List<String> out = new ArrayList<>();
        if (names == null) return out;
        for (String n : names) {
            String s = clean(n);
            if (!s.isEmpty() && !s.endsWith("$")) out.add(s);
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    // ------------------------------------------------------------------ SMB (run off the main thread)

    private static CIFSContext context(String user, String pass) throws Exception {
        Properties p = new Properties();
        // SMB 1 for old NAS boxes up to SMB 3.1.1 for current Windows and Samba.
        p.setProperty("jcifs.smb.client.minVersion", "SMB1");
        p.setProperty("jcifs.smb.client.maxVersion", "SMB311");
        p.setProperty("jcifs.smb.client.connTimeout", "6000");
        p.setProperty("jcifs.smb.client.responseTimeout", "15000");
        p.setProperty("jcifs.smb.client.soTimeout", "20000");
        p.setProperty("jcifs.netbios.soTimeout", "1500");
        p.setProperty("jcifs.netbios.retryCount", "1");
        p.setProperty("jcifs.resolveOrder", "DNS,BCAST");
        CIFSContext base = new BaseContext(new PropertyConfiguration(p));
        if (user == null || user.trim().isEmpty()) return base.withGuestCrendentials();
        String u = user.trim(), domain = "";
        int slash = u.indexOf('\\');
        if (slash > 0) { domain = u.substring(0, slash); u = u.substring(slash + 1); }
        return base.withCredentials(new NtlmPasswordAuthenticator(domain, u, pass));
    }

    /** Shared folders on a computer (needs the user name and password when the computer asks for them). */
    static List<String> shares(String host, String user, String pass) throws Exception {
        CIFSContext c = context(user, pass);
        try (SmbFile root = new SmbFile("smb://" + parse(host)[0] + "/", c)) { return visibleShares(root.list()); }
    }

    /** Opens the folder (making it if needed) and writes and deletes a small test file. */
    static void test(Place d) throws Exception {
        CIFSContext c = context(d.user, d.pass);
        try (SmbFile dir = new SmbFile(d.url(), c)) {
            if (!dir.exists()) dir.mkdirs();
            try (SmbFile f = new SmbFile(dir, ".wygtv-test")) {
                try (OutputStream out = f.getOutputStream()) { out.write('1'); }
                f.delete();
            }
        }
    }

    static void upload(Place d, String name, byte[] bytes) throws Exception {
        CIFSContext c = context(d.user, d.pass);
        try (SmbFile dir = new SmbFile(d.url(), c)) {
            if (!dir.exists()) dir.mkdirs();
            try (SmbFile f = new SmbFile(dir, name); OutputStream out = f.getOutputStream()) { out.write(bytes); }
        }
    }

    /** Backup file names in the drive's folder, newest first. */
    static List<String> list(Place d, String prefix) throws Exception {
        CIFSContext c = context(d.user, d.pass);
        List<String> out = new ArrayList<>();
        try (SmbFile dir = new SmbFile(d.url(), c)) {
            if (!dir.exists()) return out;
            for (String n : dir.list()) if (n.startsWith(prefix) && n.endsWith(".json")) out.add(n);
        }
        Collections.sort(out, Collections.reverseOrder());
        return out;
    }

    static String read(Place d, String name) throws Exception {
        CIFSContext c = context(d.user, d.pass);
        try (SmbFile f = new SmbFile(d.url() + name, c); InputStream in = f.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) { out.write(buf, 0, n); if (out.size() > 20_000_000) throw new IllegalStateException("too big"); }
            return out.toString("UTF-8");
        }
    }

    /** Plain words for what went wrong. */
    static String why(Throwable e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (m.contains("logon failure") || m.contains("access is denied") || m.contains("access denied") || m.contains("account"))
            return "The computer turned down the user name or password (or this folder isn't shared with that user).";
        if (m.contains("bad network name") || m.contains("network name cannot be found") || m.contains("not found"))
            return "That shared folder wasn't found on the computer. Check its name, or press Choose shared folder.";
        if (m.contains("unknown host") || m.contains("unknownhost") || m.contains("failed to connect") || m.contains("timed out") || m.contains("timeout") || m.contains("connect"))
            return "The computer didn't answer. Check that it's on and on the same network, that file sharing is on, or type its IP address.";
        return "It didn't work (" + e.getMessage() + ").";
    }

    // ------------------------------------------------------------------ finding computers

    /** A computer that answers on the Windows file sharing port. */
    static final class Found {
        final String ip, name;
        Found(String ip, String name) { this.ip = ip; this.name = name; }
        String summary() { return name.isEmpty() ? ip : name + "  •  " + ip; }
        String address() { return name.isEmpty() ? ip : name; }
    }

    /** Looks for computers with file sharing on (port 445) on this device's own network (the /24 around its address). */
    static List<Found> discover() {
        List<String> prefixes = new ArrayList<>();
        try {
            for (Enumeration<NetworkInterface> it = NetworkInterface.getNetworkInterfaces(); it != null && it.hasMoreElements(); ) {
                NetworkInterface ni = it.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (Enumeration<InetAddress> as = ni.getInetAddresses(); as.hasMoreElements(); ) {
                    InetAddress ad = as.nextElement();
                    if (!(ad instanceof Inet4Address) || !ad.isSiteLocalAddress()) continue;
                    String ip = ad.getHostAddress();
                    String prefix = ip.substring(0, ip.lastIndexOf('.') + 1);
                    if (!prefixes.contains(prefix)) prefixes.add(prefix);
                }
            }
        } catch (Exception ignored) { }
        List<Found> found = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(48);
        try {
            List<Future<String>> jobs = new ArrayList<>();
            for (String prefix : prefixes) for (int i = 1; i < 255; i++) {
                final String ip = prefix + i;
                jobs.add(pool.submit(() -> {
                    try (Socket s = new Socket()) { s.connect(new InetSocketAddress(ip, 445), 400); return ip; } catch (Exception e) { return null; }
                }));
            }
            List<String> open = new ArrayList<>();
            for (Future<String> f : jobs) { try { String ip = f.get(5, TimeUnit.SECONDS); if (ip != null) open.add(ip); } catch (Exception ignored) { } }
            CIFSContext c = null;
            try { c = context("", ""); } catch (Exception ignored) { }
            final CIFSContext names = c;
            List<Future<Found>> named = new ArrayList<>();
            for (String ip : open) named.add(pool.submit(() -> new Found(ip, netbiosName(names, ip))));
            for (Future<Found> f : named) { try { found.add(f.get(6, TimeUnit.SECONDS)); } catch (Exception ignored) { } }
        } finally {
            pool.shutdownNow();
        }
        return found;
    }

    /** The computer's Windows (NetBIOS) name, or "" if it doesn't say. */
    private static String netbiosName(CIFSContext c, String ip) {
        if (c == null) return "";
        try {
            jcifs.NetbiosAddress[] all = c.getNameServiceClient().getNbtAllByAddress(ip);
            for (jcifs.NetbiosAddress n : all) {
                if (n.getNameType() == 0x20 && !n.isGroupAddress(c)) return n.getHostName().trim();
            }
            if (all.length > 0) return all[0].getHostName().trim();
        } catch (Throwable ignored) { }
        return "";
    }

    // ------------------------------------------------------------------ Settings screen

    /** Settings > Backup & update > Network drive: type or find the computer, pick its shared folder, test, save. */
    static void form(MainActivity a) {
        a.mode = "netdrive";
        a.shell("NETWORK DRIVE");
        LinearLayout form = Menus.column(a);
        form.setPadding(a.dp(80), a.dp(4), a.dp(80), 0);
        SharedPreferences p = a.prefs;
        boolean has = configured(p);
        EditText host = a.field(form, "Computer or NAS: its name or IP address, e.g. 192.168.1.20 (or paste \\\\NAS\\Backups)", p.getString(HOST, ""));
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText share = a.field(form, "Shared folder, e.g. Backups (or press Choose shared folder)", p.getString(SHARE, ""));
        EditText folder = a.field(form, "Folder inside it for " + Brand.NAME + " backups", p.getString(FOLDER, DEFAULT_FOLDER));
        EditText user = a.field(form, "User name (leave empty for a guest share; DOMAIN\\name also works)", p.getString(USER, ""));
        EditText pass = a.field(form, "Password", p.getString(PASS, ""));
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Menus.note(a, form, "Use a shared folder on a Windows PC, Mac or NAS on your home network (Windows file sharing, also called SMB). "
                + "On Windows, right-click a folder > Properties > Sharing. On a Mac, System Settings > General > Sharing > File Sharing. "
                + "Use the computer's sign-in name and password, or leave them empty if the share is open to guests. "
                + "Every backup is then also saved there, and Restore lists the backups found there.");
        Typed typed = () -> new Place(host.getText().toString(), share.getText().toString(),
                folder.getText().toString(), user.getText().toString(), pass.getText().toString());
        TextView save = a.button("Save & test", form, () -> check(a, typed.get(), true));
        a.button("⌕  Find computers on my network", form, () -> find(a, host));
        a.button("📁  Choose shared folder", form, () -> chooseShare(a, typed.get(), share));
        a.button("Test connection", form, () -> check(a, typed.get(), false));
        if (has) {
            boolean on = p.getBoolean(ON, true);
            a.button(on ? "Stop saving backups here" : "Save backups here again", form, () -> {
                p.edit().putBoolean(ON, !on).apply();
                Toast.makeText(a, on ? "Backups stay on this device" : "Backups are saved to the network drive too", Toast.LENGTH_SHORT).show();
                form(a);
            });
            a.button("Remove network drive", form, () -> new Dialogs.Builder(a).setTitle("Remove the network drive?")
                    .setMessage("Backups already on " + saved(p).label() + " stay there. " + Brand.NAME + " just stops using it.")
                    .setPositiveButton("Remove", (d, w) -> { forget(p); back(a); })
                    .setNegativeButton("Cancel", null).show());
        }
        a.button("Cancel", form, () -> back(a));
        (has ? save : host).requestFocus();
    }

    /** Back to Settings > Backup & update, on the Network drive row. */
    static void back(MainActivity a) {
        Menus.settingsGroup = Menus.GROUP_BACKUP;
        Menus.settings(a, Menus.netDriveRow);
    }

    private static boolean ready(MainActivity a, Place d, boolean needShare) {
        if (d.host.isEmpty()) { Menus.alert(a, "Type the computer's name or IP address first, or press Find computers on my network."); return false; }
        if (needShare && d.share.isEmpty()) { Menus.alert(a, "Type the shared folder's name, or press Choose shared folder."); return false; }
        return true;
    }

    /** Test the folder; with save, keep it as the network drive when the test works. */
    private static void check(MainActivity a, Place d, boolean save) {
        if (!ready(a, d, true)) return;
        Toast.makeText(a, "Connecting to " + d.label() + "…", Toast.LENGTH_SHORT).show();
        final int gen = a.screenGeneration;
        new Thread(() -> {
            String problem = null;
            try { test(d); } catch (Throwable e) { problem = why(e); }
            final String error = problem;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                if (error != null) {
                    new Dialogs.Builder(a).setTitle("Couldn't use " + d.label()).setMessage(error)
                            .setPositiveButton("OK", null).show();
                    return;
                }
                if (!save) { Menus.alert(a, "It works. " + Brand.NAME + " can save backups in " + d.label() + "."); return; }
                save(a.prefs, d);
                Toast.makeText(a, "Network drive saved. Backups also go to " + d.label(), Toast.LENGTH_LONG).show();
                back(a);
            });
        }, "netdrive-test").start();
    }

    private static void find(MainActivity a, EditText host) {
        Toast.makeText(a, "Looking for computers with file sharing on…", Toast.LENGTH_SHORT).show();
        a.status.setText("Looking for computers on your network…");
        final int gen = a.screenGeneration;
        new Thread(() -> {
            List<Found> found = discover();
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                a.status.setText("");
                if (found.isEmpty()) {
                    Menus.alert(a, "No computer with file sharing answered. Check that it's on, on the same network, and has file sharing turned on, then type its IP address.");
                    return;
                }
                String[] names = new String[found.size()];
                for (int i = 0; i < names.length; i++) names[i] = found.get(i).summary();
                new Dialogs.Builder(a).setTitle(found.size() == 1 ? "Found 1 computer" : "Found " + found.size() + " computers")
                        .setItems(names, (d, w) -> host.setText(found.get(w).ip))
                        .setNegativeButton("Cancel", null).show();
            });
        }, "netdrive-find").start();
    }

    private static void chooseShare(MainActivity a, Place d, EditText share) {
        if (!ready(a, d, false)) return;
        Toast.makeText(a, "Asking " + d.host + " for its shared folders…", Toast.LENGTH_SHORT).show();
        final int gen = a.screenGeneration;
        new Thread(() -> {
            List<String> got = null;
            String problem = null;
            try { got = shares(d.host, d.user, d.pass); } catch (Throwable e) { problem = why(e); }
            final List<String> list = got;
            final String error = problem;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || gen != a.screenGeneration) return;
                if (error != null) { Menus.alert(a, error); return; }
                if (list.isEmpty()) { Menus.alert(a, d.host + " has no shared folders this user can see. Share a folder on it first, or check the user name."); return; }
                new Dialogs.Builder(a).setTitle("Shared folders on " + d.host)
                        .setItems(list.toArray(new String[0]), (x, w) -> share.setText(list.get(w)))
                        .setNegativeButton("Cancel", null).show();
            });
        }, "netdrive-shares").start();
    }

    private interface Typed { Place get(); }
}
