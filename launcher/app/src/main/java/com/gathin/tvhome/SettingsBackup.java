package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exports and imports all user launcher preferences (grid, appearance, dock/folder layout,
 * app customizations, remote button mappings) as a compact JSON file.
 */
final class SettingsBackup {
    static final int SCHEMA_VERSION = 1;
    static final String DEFAULT_FILE_NAME = "v1tal9-tv-backup.json";
    private static final int MAX_BACKUP_BYTES = 2 * 1024 * 1024;

    static final class Payload {
        final Map<String, Object> settings;
        final Map<String, Object> features;
        final JSONObject layout;
        Set<String> libraryAdded, libraryRemoved;

        Payload(Map<String, Object> settings, Map<String, Object> features, JSONObject layout) {
            this.settings = settings;
            this.features = features;
            this.layout = layout;
        }
    }

    private SettingsBackup() { }

    static File localBackupFile(Context context) {
        File dir = context.getExternalFilesDir("backups");
        if (dir == null) dir = new File(context.getFilesDir(), "backups");
        return new File(dir, DEFAULT_FILE_NAME);
    }

    static boolean hasLocalBackup(Context context) {
        File file = localBackupFile(context);
        return file.isFile() && file.length() > 0;
    }

    static boolean isTransientKey(String key) {
        return key == null
                || key.startsWith("release_")
                || key.startsWith("weather_cache")
                || key.equals("weather_last_updated")
                || key.startsWith("weather_city_locale")
                || key.equals("weather_city_localized")
                || key.equals("calendar_last_attempt")
                || key.equals(Config.SETTINGS_REVISION_KEY)
                || key.equals("settings_changed_at");
    }

    /** Validate against the owning preference store, never against types supplied by the file. */
    static boolean validPreference(boolean features, String key, Object value) {
        if (key == null) return false;
        if (!features) {
            switch (key) {
                case "columns": return integerIn(value, 4, 7);
                case "rows_below_dock": return integerIn(value, 0, 3);
                case "navigation_sounds_volume": return integerIn(value, 0, 100);
                case "dock_opacity": return integerIn(value, 0, 100);
                case "animations": case "advanced_effects": case "navigation_sounds":
                case "app_library": case "show_stats": return value instanceof Boolean;
                case "wallpaper_choice": case "open_on_start": return value instanceof String;
                default: return false;
            }
        }
        switch (key) {
            case "wallpaper_true_color": case "wallpaper_night_dim": case "clock_wallpaper":
            case "clock_glow": case "races_enabled": case "continue_watching":
            case "weather_enabled": case "weather_city": case "weather_details": case "tile_glow":
            case "remote_home_fix": case "remote_long_home_panel": case "remote_play_pause_panel":
            case VpnAutomation.KEY_ENABLED: case VpnAutomation.KEY_DISCONNECT:
                return value instanceof Boolean;
            case "wallpaper_rotation_minutes": case "home_idle_clock_minutes":
                return integerIn(value, 0, 1440);
            case "open_on_start_network_wait": return integerIn(value, 0, 600);
            case "wallpaper_dim": case "clock_wallpaper_dim": case "dock_opacity":
            case "sky_intensity": case "glow_intensity": case "tile_glow_intensity":
                return integerIn(value, 0, 100);
            case "weather_size": return integerIn(value, 8, 24);
            case "remote_panel_key": return integerIn(value, 0, Integer.MAX_VALUE);
            case "wallpaper_order":
                return value instanceof String && WallpaperRotation.validOrder((String) value);
            case "latitude": case "longitude":
                if (!(value instanceof String)) return false;
                if (((String) value).isEmpty()) return true;
                try {
                    double coordinate = Double.parseDouble((String) value);
                    return Double.isFinite(coordinate) && Math.abs(coordinate) <= (key.equals("latitude") ? 90 : 180);
                } catch (NumberFormatException invalid) { return false; }
            case "glow_style":
                return value instanceof String && java.util.Arrays.asList("radial", "horizon", "edge", "off")
                        .contains(((String) value).trim().toLowerCase(java.util.Locale.ROOT));
            case "city": case "launch_actions": case "app_labels": case "app_banners":
            case "remote_mappings": case "remote_taps": case "deleted_scenes":
            case VpnAutomation.KEY_CLIENT: case VpnAutomation.KEY_APPS:
                return value instanceof String;
            default: return false;
        }
    }

    private static boolean integerIn(Object value, int min, int max) {
        return value instanceof Integer && (Integer) value >= min && (Integer) value <= max;
    }

    static String serialize(Map<String, ?> settings, Map<String, ?> features, JSONObject layout)
            throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schema", SCHEMA_VERSION);
        root.put("app", "v1tal9-tv-launcher");
        root.put("exportedAt", System.currentTimeMillis());
        root.put("settings", encodeMap(settings));
        root.put("features", encodeMap(features));
        if (layout != null) root.put("layout", layout);
        return root.toString(2);
    }

    static Payload parse(String json) throws JSONException {
        if (json == null || json.trim().isEmpty()) throw new JSONException("Empty backup");
        JSONObject root = new JSONObject(json);
        int schema = root.optInt("schema", -1);
        if (schema != SCHEMA_VERSION) throw new JSONException("Unsupported schema: " + schema);
        JSONObject settingsObj = root.optJSONObject("settings");
        JSONObject featuresObj = root.optJSONObject("features");
        if (settingsObj == null && featuresObj == null) throw new JSONException("Missing settings payload");
        if (settingsObj == null || featuresObj == null) throw new JSONException("Incomplete settings payload");
        Map<String, Object> settings = decodeMap(settingsObj, false);
        Map<String, Object> features = decodeMap(featuresObj, true);
        JSONObject layout = root.optJSONObject("layout");
        if (layout != null && layout.optInt("version", -1) != 2) {
            throw new JSONException("Invalid layout version");
        }
        Payload payload = new Payload(settings, features, layout);
        // Older schema-1 backups did not contain these lists: leave current choices intact.
        if (root.has("library")) {
            JSONObject library = root.getJSONObject("library");
            Object added = library.get("added"), removed = library.get("removed");
            if (!(added instanceof String) || !(removed instanceof String)) throw new JSONException("Invalid library lists");
            try {
                payload.libraryAdded = LibraryApps.decode((String) added);
                payload.libraryRemoved = LibraryApps.decode((String) removed);
            } catch (IllegalArgumentException invalid) { throw new JSONException("Invalid library lists"); }
        }
        return payload;
    }

    private static JSONObject encodeMap(Map<String, ?> source) throws JSONException {
        JSONObject out = new JSONObject();
        if (source == null) return out;
        for (Map.Entry<String, ?> entry : source.entrySet()) {
            String key = entry.getKey();
            Object val = entry.getValue();
            if (isTransientKey(key) || val == null) continue;
            JSONObject typed = new JSONObject();
            if (val instanceof Boolean) {
                typed.put("t", "b").put("v", val);
            } else if (val instanceof Integer) {
                typed.put("t", "i").put("v", val);
            } else if (val instanceof Long) {
                typed.put("t", "l").put("v", val);
            } else if (val instanceof Float) {
                typed.put("t", "f").put("v", ((Float) val).doubleValue());
            } else if (val instanceof String) {
                typed.put("t", "s").put("v", val);
            } else {
                continue;
            }
            out.put(key, typed);
        }
        return out;
    }

    private static Map<String, Object> decodeMap(JSONObject obj, boolean features) throws JSONException {
        Map<String, Object> out = new LinkedHashMap<>();
        if (obj == null) return out;
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (isTransientKey(key)) continue;
            JSONObject typed = obj.optJSONObject(key);
            if (typed == null || !typed.has("t") || !typed.has("v")) throw new JSONException("Invalid preference: " + key);
            String type = typed.optString("t");
            Object raw = typed.get("v");
            switch (type) {
                case "b":
                    if (!(raw instanceof Boolean)) throw new JSONException("Invalid boolean: " + key);
                    out.put(key, raw);
                    break;
                case "i":
                    if (!(raw instanceof Integer)) throw new JSONException("Invalid integer: " + key);
                    out.put(key, raw);
                    break;
                case "s":
                    if (!(raw instanceof String)) throw new JSONException("Invalid string: " + key);
                    out.put(key, raw);
                    break;
                default:
                    throw new JSONException("Invalid preference type: " + key);
            }
            if (!validPreference(features, key, out.get(key))) throw new JSONException("Invalid preference: " + key);
        }
        return out;
    }

    static String exportToJson(Context context) throws JSONException, IOException {
        SharedPreferences settings = context.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        SharedPreferences features = FeaturePreferences.prefs(context);
        HomeLayout layout = new HomeLayoutStore(context).read();
        JSONObject layoutJson = encodeLayout(layout);
        JSONObject root = new JSONObject(serialize(settings.getAll(), features.getAll(), layoutJson));
        root.put("library", new JSONObject()
                .put("added", LibraryApps.encode(LibraryApps.readForBackup(context, false)))
                .put("removed", LibraryApps.encode(LibraryApps.readForBackup(context, true))));
        return root.toString(2);
    }

    private static JSONObject encodeLayout(HomeLayout layout) throws JSONException {
        JSONArray folders = new JSONArray();
        for (HomeLayout.Folder folder : layout.folders.values()) {
            folders.put(new JSONObject()
                    .put("id", folder.id)
                    .put("name", folder.name)
                    .put("apps", new JSONArray(folder.apps)));
        }
        return new JSONObject()
                .put("version", 2)
                .put("home", new JSONArray(layout.home))
                .put("folders", folders);
    }

    static File exportToLocalFile(Context context) throws IOException, JSONException {
        File target = localBackupFile(context);
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create backup directory");
        }
        String json = exportToJson(context);
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return target;
    }

    static void exportToUri(Context context, Uri uri) throws IOException, JSONException {
        String json = exportToJson(context);
        try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("Cannot open destination");
            out.write(json.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    static void restoreFromLocalFile(Context context) throws IOException, JSONException {
        File source = localBackupFile(context);
        if (!source.isFile()) throw new IOException("Backup file not found");
        try (FileInputStream in = new FileInputStream(source)) {
            restoreFromStream(context, in);
        }
    }

    static void restoreFromUri(Context context, Uri uri) throws IOException, JSONException {
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Cannot read backup file");
            restoreFromStream(context, in);
        }
    }

    static void restoreFromStream(Context context, InputStream in) throws IOException, JSONException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            if (bytes.size() + n > MAX_BACKUP_BYTES) throw new IOException("Backup file too large");
            bytes.write(buf, 0, n);
        }
        restoreFromJson(context, bytes.toString(StandardCharsets.UTF_8.name()));
    }

    static void restoreFromJson(Context context, String json) throws JSONException, IOException {
        Payload payload = parse(json);
        HomeLayout restored = payload.layout == null ? null : decodeLayout(payload.layout);
        if (payload.libraryAdded != null) LibraryApps.restore(context, payload.libraryAdded, payload.libraryRemoved);
        applyPrefs(context.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE), payload.settings);
        applyPrefs(FeaturePreferences.prefs(context), payload.features);
        if (payload.layout != null) {
            if (!new HomeLayoutStore(context).write(restored)) throw new IOException("Cannot restore layout");
        }
        Config.markSettingsChanged(context);
    }

    private static HomeLayout decodeLayout(JSONObject json) throws JSONException {
        HomeLayout layout = new HomeLayout();
        JSONArray home = json.optJSONArray("home");
        if (home != null) {
            for (int i = 0; i < home.length(); i++) {
                String k = home.optString(i, "");
                if (!k.isEmpty()) layout.home.add(k);
            }
        }
        JSONArray folders = json.optJSONArray("folders");
        if (folders != null) {
            for (int i = 0; i < folders.length(); i++) {
                JSONObject f = folders.optJSONObject(i);
                if (f == null) continue;
                String id = f.optString("id", "");
                if (!id.startsWith(HomeLayout.FOLDER_PREFIX)) continue;
                HomeLayout.Folder folder = new HomeLayout.Folder(id, f.optString("name", ""));
                JSONArray apps = f.optJSONArray("apps");
                if (apps != null) {
                    for (int j = 0; j < apps.length(); j++) {
                        String a = apps.optString(j, "");
                        if (!a.isEmpty()) folder.apps.add(a);
                    }
                }
                layout.folders.put(id, folder);
            }
        }
        layout.reconcile(new ArrayList<>());
        return layout;
    }

    private static void applyPrefs(SharedPreferences prefs, Map<String, Object> values) throws IOException {
        SharedPreferences.Editor edit = prefs.edit();
        List<String> existingKeys = new ArrayList<>(prefs.getAll().keySet());
        for (String key : existingKeys) {
            if (!isTransientKey(key)) edit.remove(key);
        }
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = entry.getKey();
            Object v = entry.getValue();
            if (v instanceof Boolean) edit.putBoolean(key, (Boolean) v);
            else if (v instanceof Integer) edit.putInt(key, (Integer) v);
            else if (v instanceof Long) edit.putLong(key, (Long) v);
            else if (v instanceof Float) edit.putFloat(key, (Float) v);
            else if (v instanceof String) edit.putString(key, (String) v);
        }
        if (!edit.commit()) throw new IOException("Cannot restore preferences");
    }
}
