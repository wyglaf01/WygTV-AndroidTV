package com.wygtv.tv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class FreeTvListTest {
    private static JSONObject m3u(String url) throws Exception { return new JSONObject().put("type", Library.M3U).put("url", url); }

    @Test public void iptvOrgListsAreKeptApart() throws Exception {
        assertTrue(Library.isFree(m3u(FreeTv.US)));
        assertTrue(Library.isFree(m3u(FreeTv.WORLD)));
        assertTrue(Library.isSeparate(m3u("https://iptv-org.github.io/iptv/languages/spa.m3u")));
        assertFalse(Library.isFree(m3u("https://example.com/iptv-org.github.io/iptv/x.m3u")));
        assertFalse(Library.isFree(new JSONObject().put("type", "xtream").put("url", FreeTv.US)));
        assertFalse(Library.isFree(null));
    }
}
