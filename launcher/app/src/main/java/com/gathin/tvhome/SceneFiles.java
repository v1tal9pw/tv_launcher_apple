package com.gathin.tvhome;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Bundled, offline 4K Apple-style scenes. Extract once so the cropped wallpaper decoder handles every source. */
final class SceneFiles {
    static final String DEFAULT_SCENE = "01-apple-aurora.webp";
    static final String AURORA_ASSET = "scenes/" + DEFAULT_SCENE;
    static final String DELETED_PREF_KEY = "deleted_scenes";
    private static final String DIR_NAME = "scenes-v4-apple-4k";

    static boolean validName(String name) {
        return name != null && name.matches("[a-zA-Z0-9-]+\\.webp");
    }

    static Set<String> parseDeleted(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String part : raw.split(",")) {
            String name = part.trim();
            if (validName(name)) out.add(name);
        }
        return out;
    }

    static String formatDeleted(Set<String> names) {
        if (names == null || names.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            if (!validName(name)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(name);
        }
        return sb.toString();
    }

    static Set<String> deletedNames(Context context) {
        if (context == null) return Collections.emptySet();
        return parseDeleted(FeaturePreferences.prefs(context).getString(DELETED_PREF_KEY, ""));
    }

    static int deletedCount(Context context) {
        return deletedNames(context).size();
    }

    static synchronized boolean delete(Context context, String name) {
        if (context == null || !validName(name)) return false;
        Set<String> deleted = deletedNames(context);
        boolean added = deleted.add(name);
        FeaturePreferences.prefs(context).edit()
                .putString(DELETED_PREF_KEY, formatDeleted(deleted))
                .apply();
        File file = new File(new File(context.getFilesDir(), DIR_NAME), name);
        boolean removedFile = file.delete();
        return added || removedFile;
    }

    static synchronized void restoreAll(Context context) {
        if (context == null) return;
        FeaturePreferences.prefs(context).edit().remove(DELETED_PREF_KEY).apply();
        images(context);
    }

    static synchronized List<File> images(Context context) {
        cleanupLegacy(new File(context.getFilesDir(), "scenes-v3-fhd"));
        File dir = new File(context.getFilesDir(), DIR_NAME);
        Set<String> deleted = deletedNames(context);
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return Collections.emptyList();
            for (String removed : deleted) {
                File f = new File(dir, removed);
                if (f.exists()) f.delete();
            }
            String[] names = context.getAssets().list("scenes");
            if (names != null) for (String name : names) {
                if (!validName(name) || deleted.contains(name)) continue;
                File output = new File(dir, name);
                if (output.isFile() && output.length() > 0) continue;
                File temporary = new File(dir, name + ".tmp");
                try (InputStream in = context.getAssets().open("scenes/" + name);
                     FileOutputStream out = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[8192]; int n;
                    while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                }
                if (!temporary.renameTo(output)) temporary.delete();
            }
        } catch (Exception ignored) { }
        List<File> result = WallpaperRotation.images(dir);
        if (!deleted.isEmpty()) {
            result.removeIf(file -> deleted.contains(file.getName()));
        }
        return result;
    }

    private static void cleanupLegacy(File legacyDir) {
        if (!legacyDir.isDirectory()) return;
        File[] old = legacyDir.listFiles();
        if (old != null) for (File file : old) file.delete();
        legacyDir.delete();
    }

    static File find(Context context, String name) {
        List<File> files = images(context);
        File exact = WallpaperRotation.find(files, name);
        return exact != null ? exact : WallpaperRotation.find(files, name.replaceFirst("\\.jpg$", ".webp"));
    }

    static String label(String filename) {
        String name = filename.replaceFirst("^[0-9]+-", "").replaceFirst("\\.[^.]+$", "").replace('-', ' ');
        return name.isEmpty() ? filename : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
