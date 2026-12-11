package com.gathin.tvhome;

import android.content.SharedPreferences;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.security.cert.Certificate;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReleaseApiCacheTest {
    @Test public void interruptedResponseDoesNotSaveItsEtag() throws Exception {
        Map<String, String> saved = new HashMap<>();
        BrokenResponse response = new BrokenResponse();
        try {
            ReleaseUpdater.fetchFromApi(preferences(saved), 83, response);
            fail("Expected a read failure");
        } catch (IOException expected) {
            assertEquals("interrupted body", expected.getMessage());
        }
        assertTrue(saved.isEmpty());
        assertTrue(response.disconnected);
    }

    @Test public void interruptedReplacementKeepsThePreviousValidatorAndBody() throws Exception {
        Map<String, String> saved = new HashMap<>();
        saved.put("release_api_etag", "old-tag");
        saved.put("release_api_body", "old-body");
        Map<String, String> before = new HashMap<>(saved);
        BrokenResponse response = new BrokenResponse();
        try {
            ReleaseUpdater.fetchFromApi(preferences(saved), 83, response);
            fail("Expected a read failure");
        } catch (IOException expected) { }
        assertEquals("old-tag", response.getRequestProperty("If-None-Match"));
        assertEquals(before, saved);
    }

    @Test public void legacyEtagWithoutBodyDoesNotSendConditionalRequest() throws Exception {
        Map<String, String> saved = new HashMap<>();
        saved.put("release_api_etag", "legacy-tag");
        BrokenResponse response = new BrokenResponse();
        try {
            ReleaseUpdater.fetchFromApi(preferences(saved), 83, response);
            fail("Expected a read failure");
        } catch (IOException expected) { }
        assertNull(response.getRequestProperty("If-None-Match"));
    }

    private static SharedPreferences preferences(Map<String, String> values) {
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                SharedPreferences.Editor.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("putString")) values.put((String) args[0], (String) args[1]);
                    if (method.getName().equals("remove")) values.remove((String) args[0]);
                    return method.getName().equals("apply") ? null : proxy;
                });
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getString")) return values.getOrDefault((String) args[0], (String) args[1]);
                    if (method.getName().equals("edit")) return editor;
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class BrokenResponse extends HttpsURLConnection {
        boolean disconnected;
        BrokenResponse() throws Exception { super(new URL("https://api.github.com/")); }
        @Override public int getResponseCode() { return 200; }
        @Override public String getHeaderField(String name) { return "ETag".equals(name) ? "new-tag" : null; }
        @Override public InputStream getInputStream() {
            return new InputStream() {
                @Override public int read() throws IOException { throw new IOException("interrupted body"); }
            };
        }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
        @Override public String getCipherSuite() { return "test"; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
    }
}
