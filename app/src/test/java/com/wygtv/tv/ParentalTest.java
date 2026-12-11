package com.wygtv.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ParentalTest {
    @Test public void pinRules() {
        assertTrue(Parental.validPin("1234"));
        assertTrue(Parental.validPin("12345678"));
        assertFalse(Parental.validPin("123"));
        assertFalse(Parental.validPin("123456789"));
        assertFalse(Parental.validPin("12a4"));
        assertFalse(Parental.validPin(null));
    }

    @Test public void pinIsSaltedHash() {
        String h = Parental.hash("salt", "1234");
        assertEquals(64, h.length());
        assertEquals(h, Parental.hash("salt", "1234"));
        assertNotEquals(h, Parental.hash("other", "1234"));
        assertNotEquals(h, Parental.hash("salt", "1235"));
        assertFalse(h.contains("1234"));
    }

    @Test public void keysSitBesideTheHiddenOnes() {
        assertEquals("account_x_locked_categories_vod", Parental.catKey("account_x_", "vod"));
        assertEquals("account_x_locked_channels_live", Parental.chanKey("account_x_"));
    }
}
