package com.wygtv.tv;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import org.json.JSONObject;

/**
 * Online backup codes and encryption (plain Java, no Android calls, so it is unit-tested).
 *
 * A code is 12 characters from Crockford's base-32 alphabet (60 random bits), shown as "K7QM-4XHT-9RPB". Typing is
 * forgiving: case, spaces and dashes don't matter, and O/I/L are read as 0/1/1. The server stores a backup under
 * {@link #id} (SHA-256 of the code) and only ever sees it encrypted with AES-256-GCM under a key made from the code
 * ({@link #seal}), so neither the code nor the playlist logins inside reach it.
 */
final class OnlineCode {
    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    static final int LENGTH = 12;
    private static final int ITERATIONS = 20000;
    private static final byte[] SALT = "wygtv-online-backup-key-v1".getBytes(StandardCharsets.UTF_8);

    private OnlineCode() { }

    /** A new random code, e.g. "K7QM-4XHT-9RPB". */
    static String create(SecureRandom random) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) s.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return pretty(s.toString());
    }

    /** What someone typed → the 12 code characters, or null when it can't be a code. */
    static String normalize(String typed) {
        if (typed == null) return null;
        StringBuilder s = new StringBuilder();
        for (char c : typed.toUpperCase(java.util.Locale.ROOT).toCharArray()) {
            if (c == ' ' || c == '-' || c == '_' || c == '.') continue;
            if (c == 'O') c = '0';
            else if (c == 'I' || c == 'L') c = '1';
            else if (c == 'U') c = 'V';
            if (ALPHABET.indexOf(c) < 0) return null;
            s.append(c);
        }
        return s.length() == LENGTH ? s.toString() : null;
    }

    /** "K7QM4XHT9RPB" → "K7QM-4XHT-9RPB" (anything typable as a code is accepted). */
    static String pretty(String code) {
        String c = normalize(code);
        if (c == null) return code;
        return c.substring(0, 4) + "-" + c.substring(4, 8) + "-" + c.substring(8);
    }

    /** Where the server keeps this code's backup: 64 hex characters. */
    static String id(String code) throws Exception {
        byte[] h = MessageDigest.getInstance("SHA-256").digest(("wygtv-online-backup-id:" + normalize(code)).getBytes(StandardCharsets.UTF_8));
        StringBuilder s = new StringBuilder();
        for (byte b : h) s.append(String.format("%02x", b & 0xff));
        return s.toString();
    }

    /** Compresses and encrypts {@code plain} with the code: {"v":1,"iv":"…","data":"…"}. */
    static String seal(String code, String plain, SecureRandom random) throws Exception {
        byte[] iv = new byte[12];
        random.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(code), new GCMParameterSpec(128, iv));
        byte[] data = c.doFinal(gzip(plain.getBytes(StandardCharsets.UTF_8)));
        return new JSONObject().put("v", 1).put("iv", b64(iv)).put("data", b64(data)).toString();
    }

    /** The text {@link #seal} was given; throws when the code is wrong or the data was changed. */
    static String open(String code, String sealed) throws Exception {
        JSONObject o = new JSONObject(sealed);
        if (o.optInt("v") != 1) throw new IllegalArgumentException("unknown backup version");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(code), new GCMParameterSpec(128, unb64(o.getString("iv"))));
        return new String(gunzip(c.doFinal(unb64(o.getString("data")))), StandardCharsets.UTF_8);
    }

    private static SecretKeySpec key(String code) throws Exception {
        String c = normalize(code);
        if (c == null) throw new IllegalArgumentException("not a code");
        PBEKeySpec spec = new PBEKeySpec(c.toCharArray(), SALT, ITERATIONS, 256);
        byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    private static byte[] gzip(byte[] in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) { z.write(in); }
        return out.toByteArray();
    }

    private static byte[] gunzip(byte[] in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(in))) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = z.read(buf)) != -1) { out.write(buf, 0, n); if (out.size() > 50_000_000) throw new IllegalStateException("too big"); }
        }
        return out.toByteArray();
    }

    // Base64 by hand: android.util.Base64 isn't in unit tests and java.util.Base64 needs Android 8.
    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String b64(byte[] d) {
        StringBuilder s = new StringBuilder((d.length + 2) / 3 * 4);
        for (int i = 0; i < d.length; i += 3) {
            int b = (d[i] & 0xff) << 16 | (i + 1 < d.length ? (d[i + 1] & 0xff) << 8 : 0) | (i + 2 < d.length ? d[i + 2] & 0xff : 0);
            s.append(B64[b >> 18 & 63]).append(B64[b >> 12 & 63]);
            s.append(i + 1 < d.length ? B64[b >> 6 & 63] : '=').append(i + 2 < d.length ? B64[b & 63] : '=');
        }
        return s.toString();
    }

    static byte[] unb64(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length() * 3 / 4);
        int buf = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int v = c >= 'A' && c <= 'Z' ? c - 'A' : c >= 'a' && c <= 'z' ? c - 'a' + 26 : c >= '0' && c <= '9' ? c - '0' + 52 : c == '+' ? 62 : c == '/' ? 63 : -1;
            if (v < 0) { if (c == '=') break; continue; }
            buf = buf << 6 | v;
            bits += 6;
            if (bits >= 8) { bits -= 8; out.write(buf >> bits & 0xff); }
        }
        return out.toByteArray();
    }
}
