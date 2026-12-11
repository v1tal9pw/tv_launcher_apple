package com.gathin.tvhome;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.Set;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Real Android JSON / preferences / AtomicFile checks, isolated from the owner's launcher data. */
public final class BackupAndUpdateSmoke extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        File directory = new File(getContext().getCacheDir(), "backup-smoke-" + System.nanoTime());
        String prefix = directory.getName();
        Context isolated = new ContextWrapper(getTargetContext()) {
            @Override public File getFilesDir() { return directory; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return getContext().getSharedPreferences(prefix + name, mode);
            }
        };
        int status = Activity.RESULT_OK;
        try {
            check(directory.mkdirs(), "create isolated storage");
            SharedPreferences settings = isolated.getSharedPreferences(Config.SETTINGS_NAME, 0);
            check(settings.edit().putInt("columns", 5).putLong("settings_revision", 20).commit(), "seed settings");
            LibraryApps.restore(isolated, Set.of("example.added"), Set.of("example.hidden"));
            String backup = SettingsBackup.exportToJson(isolated);
            LibraryApps.restore(isolated, Set.of("example.changed"), Collections.emptySet());
            SettingsBackup.restoreFromJson(isolated, backup);
            check(LibraryApps.load(isolated).equals(Set.of("example.added")), "restore additions");
            check(LibraryApps.loadRemoved(isolated).equals(Set.of("example.hidden")), "restore hidden apps");
            check(settings.getLong("settings_revision", 0) == 21, "advance current revision");

            JSONObject legacy = new JSONObject(backup);
            legacy.remove("library");
            LibraryApps.restore(isolated, Set.of("example.current"), Collections.emptySet());
            SettingsBackup.restoreFromJson(isolated, legacy.toString());
            check(LibraryApps.load(isolated).equals(Set.of("example.current")), "legacy preserves lists");

            JSONObject invalid = new JSONObject(backup);
            invalid.getJSONObject("settings").put("columns", new JSONObject().put("t", "s").put("v", "5"));
            try {
                SettingsBackup.restoreFromJson(isolated, invalid.toString());
                throw new AssertionError("wrong type accepted");
            } catch (org.json.JSONException expected) { }
            check(settings.getInt("columns", 0) == 5, "invalid import leaves preferences intact");
            check(LibraryApps.load(isolated).equals(Set.of("example.current")), "invalid import leaves lists intact");

            LibraryApps.restore(isolated, Collections.emptySet(), Collections.emptySet());
            String emptyLists = SettingsBackup.exportToJson(isolated);
            LibraryApps.restore(isolated, Set.of("example.added"), Set.of("example.hidden"));
            SettingsBackup.restoreFromJson(isolated, emptyLists);
            check(LibraryApps.load(isolated).isEmpty() && LibraryApps.loadRemoved(isolated).isEmpty(), "restore empty lists");

            SharedPreferences api = FeaturePreferences.prefs(isolated);
            String sha = "a".repeat(64);
            String body = "{\"tag_name\":\"v84\",\"assets\":[{\"name\":\"tvhome-84.apk\",\"size\":1500000,"
                    + "\"digest\":\"sha256:" + sha + "\",\"browser_download_url\":\"https://github.com/"
                    + ReleaseUpdater.REPOSITORY + "/releases/download/v84/tvhome-84.apk\"}]}";
            check(ReleaseUpdater.fetchFromApi(api, 83, new Response(200, body)).code == 84, "parse API update");
            check("tag84".equals(api.getString("release_api_etag", "")), "save ETag");
            check(body.equals(api.getString("release_api_body", "")), "save matching response");
            // A CDN check may clear or replace the badge cache; the API cache must stand alone.
            check(ReleaseUpdater.fetchFromApi(api, 83, new Response(304, "")).code == 84, "304 uses its own body");
            check(ReleaseUpdater.fetchFromApi(api, 84, new Response(304, "")) == null, "304 respects installed version");
            try {
                ReleaseUpdater.fetchFromApi(api, 83, new Response(200, "broken JSON"));
                throw new AssertionError("malformed response accepted");
            } catch (org.json.JSONException expected) { }
            check(body.equals(api.getString("release_api_body", "")), "bad JSON preserves cache");
            result.putString("stream", "Backup and API cache regressions passed\n");
        } catch (Throwable error) {
            status = Activity.RESULT_CANCELED;
            result.putString("stream", android.util.Log.getStackTraceString(error));
        } finally {
            getContext().deleteSharedPreferences(prefix + Config.SETTINGS_NAME);
            getContext().deleteSharedPreferences(prefix + FeaturePreferences.NAME);
            File[] files = directory.listFiles();
            if (files != null) for (File file : files) file.delete();
            directory.delete();
        }
        finish(status, result);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Response extends HttpsURLConnection {
        private final int code;
        private final String body;
        Response(int code, String body) throws Exception {
            super(new URL("https://api.github.com/")); this.code = code; this.body = body;
        }
        @Override public int getResponseCode() { return code; }
        @Override public String getHeaderField(String key) { return "ETag".equals(key) ? "tag84" : null; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)); }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
        @Override public String getCipherSuite() { return "test"; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
    }
}
