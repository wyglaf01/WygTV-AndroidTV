package com.wygtv.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QrCodeTest {
    @Test public void phoneLinkFitsAndHasFinders() {
        boolean[][] m = QrCode.encode("http://192.168.100.200:8642/p/AbCdEfGhJk");
        assertEquals(m.length, m[0].length);
        assertTrue(m.length <= 4 * QrCode.MAX_VERSION + 17);
        int s = m.length;
        for (int[] c : new int[][]{{3, 3}, {s - 4, 3}, {3, s - 4}}) {
            assertTrue(m[c[1]][c[0]]);            // finder centre dark
            assertTrue(!m[c[1] + 2][c[0]]);       // light ring
            assertTrue(m[c[1] + 3][c[0]]);        // dark outer ring
        }
        assertTrue(m[s - 8][8]);                  // the always-dark module
    }

    @Test public void smallestVersionChosen() {
        assertEquals(21, QrCode.encode("WygTV").length);          // version 1
        assertEquals(4 * 9 + 17, QrCode.encode(repeat(180)).length);
    }

    @Test(expected = IllegalArgumentException.class) public void tooLong() { QrCode.encode(repeat(181)); }

    @Test public void reedSolomonKnownValue() {
        // "HELLO WORLD" 1-M data codewords and their published ECC bytes.
        byte[] data = bytes(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17);
        byte[] ecc = QrCode.rsRemainder(data, QrCode.rsDivisor(10));
        assertEquals(java.util.Arrays.toString(bytes(196, 35, 39, 119, 235, 215, 231, 226, 93, 23)), java.util.Arrays.toString(ecc));
    }

    private static String repeat(int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append('a'); return b.toString(); }
    private static byte[] bytes(int... v) { byte[] b = new byte[v.length]; for (int i = 0; i < v.length; i++) b[i] = (byte) v[i]; return b; }
}
