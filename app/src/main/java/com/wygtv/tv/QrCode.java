package com.wygtv.tv;

import java.nio.charset.StandardCharsets;

/**
 * A small QR code encoder (byte mode, error correction level M, versions 1 to 9: up to 180 bytes), so
 * "Type it on your phone" can show its link as a QR code without an extra library. Plain Java, so it is
 * unit-tested off the device. {@link #encode} returns the modules as [y][x], true = dark.
 */
final class QrCode {
    private QrCode() { }

    // Level M, per version 1..9 (index 0 unused).
    private static final int[] ECC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5};
    static final int MAX_VERSION = 9;

    static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        while (ver <= MAX_VERSION && 4 + 8 + data.length * 8 > dataCodewords(ver) * 8) ver++;
        if (ver > MAX_VERSION) throw new IllegalArgumentException("Text too long for a QR code: " + data.length + " bytes");
        return new Builder(ver).build(addEcc(ver, dataBits(ver, data)));
    }

    // ---------------------------------------------------------------- codewords

    static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int n = ver / 7 + 2;
            r -= (25 * n - 10) * n - 55;
            if (ver >= 7) r -= 36;
        }
        return r;
    }

    static int dataCodewords(int ver) { return rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * BLOCKS[ver]; }

    /** Mode, length, the bytes, terminator and padding: exactly dataCodewords(ver) bytes. */
    private static byte[] dataBits(int ver, byte[] data) {
        int cap = dataCodewords(ver);
        byte[] out = new byte[cap];
        int[] pos = {0};
        put(out, pos, 0b0100, 4);
        put(out, pos, data.length, 8);
        for (byte b : data) put(out, pos, b & 0xFF, 8);
        put(out, pos, 0, Math.min(4, cap * 8 - pos[0]));
        int bytes = (pos[0] + 7) / 8;
        for (int i = bytes, pad = 0xEC; i < cap; i++, pad ^= 0xEC ^ 0x11) out[i] = (byte) pad;
        return out;
    }

    private static void put(byte[] out, int[] pos, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, pos[0]++)
            if (((value >>> i) & 1) != 0) out[pos[0] >>> 3] |= (byte) (0x80 >>> (pos[0] & 7));
    }

    /** Splits into blocks, adds Reed-Solomon error correction and interleaves. */
    private static byte[] addEcc(int ver, byte[] data) {
        int blocks = BLOCKS[ver], ecc = ECC_PER_BLOCK[ver], raw = rawModules(ver) / 8;
        int shortBlocks = blocks - raw % blocks, shortLen = raw / blocks;
        byte[] divisor = rsDivisor(ecc);
        byte[][] all = new byte[blocks][];
        for (int i = 0, k = 0; i < blocks; i++) {
            int len = shortLen - ecc + (i < shortBlocks ? 0 : 1);
            byte[] dat = new byte[len];
            System.arraycopy(data, k, dat, 0, len);
            k += len;
            byte[] rem = rsRemainder(dat, divisor);
            byte[] block = new byte[shortLen + 1];
            // Short blocks get a gap at the data/ecc boundary so every block lines up for interleaving.
            System.arraycopy(dat, 0, block, 0, len);
            System.arraycopy(rem, 0, block, shortLen + 1 - ecc, ecc);
            all[i] = block;
        }
        byte[] out = new byte[raw];
        int n = 0;
        for (int i = 0; i < shortLen + 1; i++)
            for (int j = 0; j < blocks; j++)
                if (i != shortLen - ecc || j >= shortBlocks) out[n++] = all[j][i];
        return out;
    }

    static byte[] rsDivisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < r.length; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < r.length) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }

    static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] r = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= (byte) mul(divisor[i] & 0xFF, factor);
        }
        return r;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    // ---------------------------------------------------------------- module layout

    private static final class Builder {
        final int ver, size;
        final boolean[][] dark, fixed;

        Builder(int ver) {
            this.ver = ver;
            size = ver * 4 + 17;
            dark = new boolean[size][size];
            fixed = new boolean[size][size];
        }

        boolean[][] build(byte[] codewords) {
            for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
            finder(3, 3);
            finder(size - 4, 3);
            finder(3, size - 4);
            int[] align = alignment();
            for (int i = 0; i < align.length; i++)
                for (int j = 0; j < align.length; j++)
                    if (!(i == 0 && j == 0 || i == 0 && j == align.length - 1 || i == align.length - 1 && j == 0)) alignAt(align[i], align[j]);
            format(0); // reserves the format area before the data goes in
            if (ver >= 7) version();
            zigzag(codewords);
            int best = 0;
            long bestPenalty = Long.MAX_VALUE;
            for (int m = 0; m < 8; m++) {
                mask(m);
                format(m);
                long p = penalty();
                if (p < bestPenalty) { bestPenalty = p; best = m; }
                mask(m); // XOR again undoes it
            }
            mask(best);
            format(best);
            return dark;
        }

        void set(int x, int y, boolean d) { dark[y][x] = d; fixed[y][x] = true; }

        void finder(int cx, int cy) {
            for (int dy = -4; dy <= 4; dy++)
                for (int dx = -4; dx <= 4; dx++) {
                    int x = cx + dx, y = cy + dy, dist = Math.max(Math.abs(dx), Math.abs(dy));
                    if (x >= 0 && x < size && y >= 0 && y < size) set(x, y, dist != 2 && dist != 4);
                }
        }

        void alignAt(int cx, int cy) {
            for (int dy = -2; dy <= 2; dy++)
                for (int dx = -2; dx <= 2; dx++) set(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }

        int[] alignment() {
            if (ver == 1) return new int[0];
            int n = ver / 7 + 2, step = (ver * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
            int[] r = new int[n];
            r[0] = 6;
            for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) r[i] = pos;
            return r;
        }

        /** Level M (format bits 00) and the mask number, with BCH check bits, in both copies. */
        void format(int mask) {
            int data = mask, rem = data;
            for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
            int bits = (data << 10 | rem) ^ 0x5412;
            for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
            set(8, 7, bit(bits, 6));
            set(8, 8, bit(bits, 7));
            set(7, 8, bit(bits, 8));
            for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
            for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
            for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
            set(8, size - 8, true);
        }

        void version() {
            int rem = ver;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = ver << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean b = bit(bits, i);
                int a = size - 11 + i % 3, c = i / 3;
                set(a, c, b);
                set(c, a, b);
            }
        }

        void zigzag(byte[] data) {
            int i = 0;
            for (int right = size - 1; right >= 1; right -= 2) {
                if (right == 6) right = 5;
                for (int vert = 0; vert < size; vert++)
                    for (int j = 0; j < 2; j++) {
                        int x = right - j;
                        boolean up = ((right + 1) & 2) == 0;
                        int y = up ? size - 1 - vert : vert;
                        if (!fixed[y][x] && i < data.length * 8) {
                            dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                            i++;
                        }
                    }
            }
        }

        void mask(int m) {
            for (int y = 0; y < size; y++)
                for (int x = 0; x < size; x++) {
                    if (fixed[y][x]) continue;
                    boolean flip;
                    switch (m) {
                        case 0: flip = (x + y) % 2 == 0; break;
                        case 1: flip = y % 2 == 0; break;
                        case 2: flip = x % 3 == 0; break;
                        case 3: flip = (x + y) % 3 == 0; break;
                        case 4: flip = (x / 3 + y / 2) % 2 == 0; break;
                        case 5: flip = x * y % 2 + x * y % 3 == 0; break;
                        case 6: flip = (x * y % 2 + x * y % 3) % 2 == 0; break;
                        default: flip = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                    }
                    if (flip) dark[y][x] = !dark[y][x];
                }
        }

        /** Runs of 5+, 2x2 blocks and dark/light balance (the finder-look-alike rule is left out). */
        long penalty() {
            long p = 0;
            int darkCount = 0;
            for (int y = 0; y < size; y++) {
                int runX = 1, runY = 1;
                for (int x = 0; x < size; x++) {
                    if (dark[y][x]) darkCount++;
                    if (x > 0) {
                        if (dark[y][x] == dark[y][x - 1]) { runX++; if (runX == 5) p += 3; else if (runX > 5) p++; } else runX = 1;
                        if (dark[x][y] == dark[x - 1][y]) { runY++; if (runY == 5) p += 3; else if (runY > 5) p++; } else runY = 1;
                    }
                    if (x > 0 && y > 0) {
                        boolean c = dark[y][x];
                        if (c == dark[y][x - 1] && c == dark[y - 1][x] && c == dark[y - 1][x - 1]) p += 3;
                    }
                }
            }
            int total = size * size;
            p += (long) ((Math.abs(darkCount * 20L - total * 10L) + total - 1) / total - 1) * 10;
            return p;
        }

        static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }
    }
}
