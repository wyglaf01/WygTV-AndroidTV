package com.wygtv.tv;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * "Type it on your phone": the add-playlist forms show a QR code; the phone opens a small form that this device
 * serves on the home network, and what is sent from it fills in the form on the TV. The server only runs while the
 * QR window is open (at most 15 minutes), answers only on a random one-time path, and stops after the first send.
 */
final class PhoneEntry {
    private PhoneEntry() { }

    static final int PORT = 8642;
    private static final long OPEN_MS = 15 * 60 * 1000L;
    private static final int MAX_BODY = 16 * 1024, MAX_HEAD = 8 * 1024;

    /** One field on the phone page. {@code kind} is "text", "url" or "password". */
    static final class Field {
        final String name, label, value, kind;
        Field(String name, String label, String value, String kind) { this.name = name; this.label = label; this.value = value == null ? "" : value; this.kind = kind; }
    }

    interface Filled { void run(Map<String, String> values); }

    static void open(MainActivity a, String title, String hint, Field[] fields, Filled filled) {
        String ip = lanAddress();
        if (ip == null) {
            Menus.alert(a, "Connect this " + Brand.NAME + " device to your home Wi-Fi or Ethernet first. Your phone and this device need to be on the same network.");
            return;
        }
        Server server;
        try { server = new Server(title, hint, fields); } catch (IOException e) {
            Menus.alert(a, "Couldn't open the phone link on this device. Type the details here instead.");
            return;
        }
        String url = "http://" + ip + ":" + server.socket.getLocalPort() + "/p/" + server.token;

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(a.dp(24), a.dp(12), a.dp(24), a.dp(4));
        ImageView qr = new ImageView(a);
        qr.setImageBitmap(bitmap(url, a.dp(240)));
        box.addView(qr, new LinearLayout.LayoutParams(a.dp(240), a.dp(240)));
        TextView steps = a.label("Scan this with your phone's camera, fill in the form, then tap Send to TV.\n"
                + "Your phone must be on the same Wi-Fi as this device.", 16);
        steps.setGravity(Gravity.CENTER);
        steps.setPadding(0, a.dp(12), 0, a.dp(6));
        box.addView(steps);
        TextView link = a.label("No camera? Open this in your phone's browser:\n" + url, 15);
        link.setTextColor(Theme.MUTED);
        link.setGravity(Gravity.CENTER);
        box.addView(link);

        AlertDialog d = new Dialogs.Builder(a).setTitle("📱  " + title + " on your phone").setView(box).setNegativeButton("Close", null).create();
        Handler ui = new Handler(Looper.getMainLooper());
        Runnable expire = () -> { if (d.isShowing()) d.dismiss(); };
        d.setOnDismissListener(x -> { server.stop(); ui.removeCallbacks(expire); });
        server.onSent = values -> ui.post(() -> {
            if (!d.isShowing() || a.isFinishing() || a.isDestroyed()) return;
            d.dismiss();
            filled.run(values);
        });
        d.show();
        ui.postDelayed(expire, OPEN_MS);
        server.start();
    }

    /** The QR code as a crisp bitmap about {@code px} wide, with the quiet zone, black on white. */
    static Bitmap bitmap(String text, int px) {
        boolean[][] m = QrCode.encode(text);
        int n = m.length + 8, scale = Math.max(2, px / n), w = n * scale;
        int[] pixels = new int[w * w];
        for (int y = 0; y < w; y++)
            for (int x = 0; x < w; x++) {
                int my = y / scale - 4, mx = x / scale - 4;
                boolean dark = my >= 0 && mx >= 0 && my < m.length && mx < m.length && m[my][mx];
                pixels[y * w + x] = dark ? Color.BLACK : Color.WHITE;
            }
        return Bitmap.createBitmap(pixels, w, w, Bitmap.Config.RGB_565);
    }

    /** This device's home-network IPv4 address, Wi-Fi or Ethernet first; null when it has none. */
    static String lanAddress() {
        String other = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress ad : Collections.list(ni.getInetAddresses())) {
                    if (!(ad instanceof Inet4Address) || !ad.isSiteLocalAddress()) continue;
                    String name = ni.getName();
                    if (name.startsWith("wlan") || name.startsWith("eth")) return ad.getHostAddress();
                    if (other == null) other = ad.getHostAddress();
                }
            }
        } catch (Exception ignored) { }
        return other;
    }

    // ---------------------------------------------------------------- the little web server

    static final class Server {
        final ServerSocket socket;
        final String token, title, hint;
        final Field[] fields;
        volatile Filled onSent;
        private volatile boolean stopped;

        Server(String title, String hint, Field[] fields) throws IOException {
            ServerSocket s;
            try { s = new ServerSocket(PORT); } catch (IOException busy) { s = new ServerSocket(0); }
            socket = s;
            this.title = title;
            this.hint = hint;
            this.fields = fields;
            token = token();
        }

        void start() {
            Thread t = new Thread(() -> {
                while (!stopped) {
                    try (Socket c = socket.accept()) {
                        c.setSoTimeout(10_000);
                        handle(c.getInputStream(), c.getOutputStream());
                    } catch (Exception e) {
                        if (stopped) break;
                    }
                }
            }, "WygTV phone entry");
            t.setDaemon(true);
            t.start();
        }

        void stop() {
            stopped = true;
            try { socket.close(); } catch (IOException ignored) { }
        }

        void handle(InputStream in, OutputStream out) throws IOException {
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] req = lines[0].split(" ");
            if (req.length < 2) { send(out, 400, "text/plain", "Bad request"); return; }
            String path = req[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            if (!path.equals("/p/" + token)) {
                send(out, 404, "text/html", page("Link expired", "<p>This link has expired. On the TV, choose <b>Type it on your phone</b> again for a new QR code.</p>"));
                return;
            }
            if (req[0].equals("GET")) { send(out, 200, "text/html", form()); return; }
            if (!req[0].equals("POST")) { send(out, 405, "text/plain", "Method not allowed"); return; }
            int length = -1;
            for (String l : lines) if (l.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) {
                try { length = Integer.parseInt(l.substring(15).trim()); } catch (NumberFormatException ignored) { }
            }
            if (length < 0 || length > MAX_BODY) { send(out, 413, "text/plain", "Too large"); return; }
            byte[] body = new byte[length];
            for (int got = 0; got < length; ) {
                int n = in.read(body, got, length - got);
                if (n < 0) return;
                got += n;
            }
            Map<String, String> values = parseForm(new String(body, StandardCharsets.UTF_8));
            Map<String, String> known = new LinkedHashMap<>();
            for (Field f : fields) known.put(f.name, values.containsKey(f.name) ? values.get(f.name) : "");
            send(out, 200, "text/html", page("Sent to your TV", "<p class=ok>✓ Sent to your TV.</p><p>The TV is saving and loading the playlist now. "
                    + "When it's ready, <b>Manage channels</b> opens on the TV: hide or show categories there, then press <b>OK</b> on <b>Save</b>. You can close this page.</p>"));
            Filled f = onSent;
            stop();
            if (f != null) f.run(known);
        }

        String form() {
            StringBuilder b = new StringBuilder("<form method=post autocomplete=off>");
            for (Field f : fields) {
                String type = f.kind.equals("password") ? "password" : f.kind.equals("url") ? "url" : "text";
                b.append("<label>").append(esc(f.label))
                        .append("<input name=\"").append(esc(f.name)).append("\" type=").append(type.equals("url") ? "text inputmode=url" : type)
                        .append(" autocapitalize=off autocorrect=off spellcheck=false value=\"").append(f.kind.equals("password") ? "" : esc(f.value)).append("\"");
                if (f.kind.equals("password")) b.append(" id=pw");
                b.append("></label>");
                if (f.kind.equals("password"))
                    b.append("<label class=show><input type=checkbox onclick=\"pw.type=this.checked?'text':'password'\"> Show password</label>");
            }
            b.append("<button type=submit>Send to TV</button></form>");
            if (!hint.isEmpty()) b.append("<p class=hint>").append(esc(hint)).append("</p>");
            return page(title, b.toString());
        }

        String page(String heading, String content) {
            return "<!DOCTYPE html><html><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\">"
                    + "<title>" + esc(Brand.NAME + " · " + heading) + "</title><style>"
                    + "body{margin:0;padding:20px;background:#120c06;color:#f3e6cc;font:17px/1.4 system-ui,-apple-system,sans-serif}"
                    + "h1{font-size:21px;color:#f0c878;margin:0 0 4px}.brand{color:#ba904a;font-size:14px;letter-spacing:2px;margin-bottom:18px}"
                    + "label{display:block;margin:0 0 14px;font-size:15px;color:#e8d3a8}"
                    + "input[type=text],input[type=url],input[type=password]{display:block;box-sizing:border-box;width:100%;margin-top:5px;padding:12px;"
                    + "font-size:17px;border-radius:8px;border:1px solid #8a6a3a;background:#24180c;color:#fff}"
                    + ".show{margin-top:-6px;color:#c9b48a}.show input{width:auto;display:inline;margin-right:6px}"
                    + "button{width:100%;padding:14px;font-size:18px;font-weight:600;border:0;border-radius:8px;background:#d9a632;color:#1a1404}"
                    + ".hint{color:#a8977a;font-size:14px}.ok{font-size:22px;color:#9be08f}</style></head><body>"
                    + "<div class=brand>" + esc(Brand.NAME.toUpperCase(java.util.Locale.ROOT)) + "</div><h1>" + esc(heading) + "</h1>" + content + "</body></html>";
        }
    }

    // ---------------------------------------------------------------- plain helpers (unit-tested)

    static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c, state = 0;
        while ((c = in.read()) >= 0) {
            b.write(c);
            if (b.size() > MAX_HEAD) return null;
            state = (c == '\r' && (state == 0 || state == 2)) ? state + 1 : (c == '\n' && (state == 1 || state == 3)) ? state + 1 : 0;
            if (state == 4) {
                String s = b.toString("UTF-8");
                return s.substring(0, s.length() - 4);
            }
        }
        return null;
    }

    static Map<String, String> parseForm(String body) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String pair : body.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            try {
                String k = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), "UTF-8");
                String v = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                out.put(k, v);
            } catch (Exception ignored) { }
        }
        return out;
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                case '\'': b.append("&#39;"); break;
                default: b.append(c);
            }
        }
        return b.toString();
    }

    private static String token() {
        String chars = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 10; i++) b.append(chars.charAt(r.nextInt(chars.length())));
        return b.toString();
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed" : code == 413 ? "Payload Too Large" : "Bad Request";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "; charset=utf-8\r\nContent-Length: " + bytes.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }
}
