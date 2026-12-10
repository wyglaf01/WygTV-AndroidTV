package com.wygtv.tv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Online backup codes: typing is forgiving, the backup only opens with its own code, the server never sees it. */
public class OnlineCodeTest {
    private final SecureRandom random = new SecureRandom();

    @Test public void newCodesLookRightAndDiffer() {
        String a = OnlineCode.create(random), b = OnlineCode.create(random);
        assertTrue(a, a.matches("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}"));
        assertNotEquals(a, b);
        assertEquals(a, OnlineCode.pretty(a));
    }

    @Test public void typingIsForgiving() {
        assertEquals("K7QM4XHT9RP0", OnlineCode.normalize(" k7qm 4xht-9rpo "));
        assertEquals("1100AAAAAAAA", OnlineCode.normalize("iLoo-aaaa-aaaa"));
        assertNull(OnlineCode.normalize("K7QM-4XHT"));
        assertNull(OnlineCode.normalize("K7QM-4XHT-9RP#"));
        assertNull(OnlineCode.normalize(null));
    }

    @Test public void sameCodeSameIdHowEverTyped() throws Exception {
        String id = OnlineCode.id("K7QM-4XHT-9RPB");
        assertTrue(id.matches("[0-9a-f]{64}"));
        assertEquals(id, OnlineCode.id("k7qm4xht9rpb"));
        assertNotEquals(id, OnlineCode.id("K7QM-4XHT-9RPC"));
        assertFalse(id.contains("k7qm"));
    }

    @Test public void sealOpensOnlyWithItsCode() throws Exception {
        String code = OnlineCode.create(random);
        String plain = new JSONObject().put("name", "Smith family").put("pass", "secret-login").toString();
        String sealed = OnlineCode.seal(code, plain, random);
        assertFalse(sealed.contains("secret-login"));
        assertFalse(sealed.contains("Smith"));
        assertEquals(1, new JSONObject(sealed).getInt("v"));
        assertEquals(plain, OnlineCode.open(code.toLowerCase(), sealed));
        try {
            OnlineCode.open("0000-0000-0000", sealed);
            fail("opened with the wrong code");
        } catch (Exception expected) { }
    }

    @Test public void base64RoundTrips() {
        for (int n = 0; n < 40; n++) {
            byte[] d = new byte[n];
            random.nextBytes(d);
            assertArrayEquals(d, OnlineCode.unb64(OnlineCode.b64(d)));
        }
        assertEquals("aGVsbG8=", OnlineCode.b64("hello".getBytes(StandardCharsets.UTF_8)));
    }
}
