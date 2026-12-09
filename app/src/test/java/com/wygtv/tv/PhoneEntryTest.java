package com.wygtv.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class PhoneEntryTest {
    private static PhoneEntry.Field[] fields() {
        return new PhoneEntry.Field[]{
                new PhoneEntry.Field("host", "Server", "http://old", "url"),
                new PhoneEntry.Field("user", "Username", "", "text"),
                new PhoneEntry.Field("pass", "Password", "secret", "password")};
    }

    @Test public void parsesForm() {
        Map<String, String> v = PhoneEntry.parseForm("host=http%3A%2F%2Fa.b%3A8080&user=J%C3%BCan+P&pass=p%26ss%3D1&empty=");
        assertEquals("http://a.b:8080", v.get("host"));
        assertEquals("Jüan P", v.get("user"));
        assertEquals("p&ss=1", v.get("pass"));
        assertEquals("", v.get("empty"));
    }

    @Test public void escapes() { assertEquals("&lt;b&gt; &amp; &quot;x&quot; &#39;", PhoneEntry.esc("<b> & \"x\" '")); }

    @Test public void readsHeadOnly() throws Exception {
        ByteArrayInputStream in = new ByteArrayInputStream("GET / HTTP/1.1\r\nHost: x\r\n\r\nBODY".getBytes(StandardCharsets.UTF_8));
        assertEquals("GET / HTTP/1.1\r\nHost: x", PhoneEntry.readHead(in));
        assertNull(PhoneEntry.readHead(new ByteArrayInputStream("GET / HTTP/1.1\r\n".getBytes(StandardCharsets.UTF_8))));
    }

    @Test public void wrongPathIsRefused() throws Exception {
        PhoneEntry.Server s = new PhoneEntry.Server("Login", "", fields());
        try {
            String out = run(s, "GET /p/guess HTTP/1.1\r\n\r\n");
            assertTrue(out.startsWith("HTTP/1.1 404"));
        } finally { s.stop(); }
    }

    @Test public void formNeverShowsThePassword() throws Exception {
        PhoneEntry.Server s = new PhoneEntry.Server("Login", "", fields());
        try {
            String out = run(s, "GET /p/" + s.token + " HTTP/1.1\r\n\r\n");
            assertTrue(out.startsWith("HTTP/1.1 200"));
            assertTrue(out.contains("value=\"http://old\""));
            assertTrue(!out.contains("secret"));
        } finally { s.stop(); }
    }

    @Test public void postFillsKnownFieldsOnly() throws Exception {
        PhoneEntry.Server s = new PhoneEntry.Server("Login", "", fields());
        @SuppressWarnings("unchecked") final Map<String, String>[] got = new Map[1];
        s.onSent = v -> got[0] = v;
        String body = "host=http%3A%2F%2Fnew%3A80&user=wyglaf&pass=pw&evil=1";
        String out = run(s, "POST /p/" + s.token + " HTTP/1.1\r\nContent-Length: " + body.length() + "\r\n\r\n" + body);
        assertTrue(out.startsWith("HTTP/1.1 200"));
        assertEquals("http://new:80", got[0].get("host"));
        assertEquals("wyglaf", got[0].get("user"));
        assertEquals("pw", got[0].get("pass"));
        assertTrue(!got[0].containsKey("evil"));
        assertTrue(s.socket.isClosed()); // one send, then the link stops working
    }

    private static String run(PhoneEntry.Server s, String request) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        s.handle(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)), out);
        return out.toString("UTF-8");
    }
}
