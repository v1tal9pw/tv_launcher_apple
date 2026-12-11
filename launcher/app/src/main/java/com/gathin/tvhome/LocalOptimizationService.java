package com.gathin.tvhome;

import android.content.Context;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs the guarded CleanYourTV cleanup flow through an explicitly paired local ADB connection. */
final class LocalOptimizationService {
    private static final String SEP = "__TVHOME_SEP__";
    private final Context context;
    private final Map<String, Integer> prepared = new HashMap<>();
    private volatile String manufacturer = "";
    private volatile String brand = "";
    private volatile String model = "";
    private volatile String device = "";
    private volatile String product = "";
    private volatile boolean tclProfile;
    private volatile Set<String> installedPackages = Collections.emptySet();

    LocalOptimizationService(Context context) { this.context = context.getApplicationContext(); }

    String manufacturer() { return manufacturer; }
    String brand() { return brand; }
    String model() { return model; }
    String device() { return device; }
    String product() { return product; }
    Set<String> installedPackages() { return installedPackages; }

    private String run(String... args) throws Exception { return LocalAdbClient.run(context, String.join(" ", args)); }

    private void shellUser() throws Exception {
        String reply = LocalAdbClient.run(context,
                "id -u; echo " + SEP + "; am get-current-user; echo " + SEP
                        + "; getprop ro.product.manufacturer; echo " + SEP
                        + "; getprop ro.product.brand; echo " + SEP
                        + "; getprop ro.product.model; echo " + SEP
                        + "; getprop ro.product.device; echo " + SEP
                        + "; getprop ro.product.name");
        String[] parts = reply.split(SEP, -1);
        if (parts.length < 7 || !"2000".equals(parts[0].trim()) || !"0".equals(parts[1].trim()))
            throw new IllegalStateException("ADB_USER_REQUIRED");
        manufacturer = parts[2].trim();
        brand = parts[3].trim();
        model = parts[4].trim();
        device = parts[5].trim();
        product = parts[6].trim();
        tclProfile = OptimizationPolicy.tclC6k(model, device, product);
    }

    private int inspectPackage(String pkg, boolean checkTvInput) throws Exception {
        if (OptimizationPolicy.isCoreOrProtected(pkg)) throw new SecurityException("PROTECTED_PACKAGE");
        String dump = run("dumpsys", "package", pkg);
        Matcher match = Pattern.compile("User 0:[^\\r\\n]*enabled=(\\d+)").matcher(dump);
        if (!match.find()) throw new IllegalStateException("PACKAGE_STATE_UNAVAILABLE");
        if (checkTvInput && OptimizationPolicy.requestsTvInputHardware(dump)) {
            throw new SecurityException("PROTECTED_TV_INPUT_HARDWARE");
        }
        return Integer.parseInt(match.group(1));
    }

    private void guardBeforeDisable(String pkg) throws Exception {
        if (OptimizationPolicy.SETUPWRAITH.equals(pkg)) {
            String wifi = run("dumpsys", "wifi");
            if (OptimizationPolicy.setupwraithOwnsWifi(wifi)) {
                throw new IllegalStateException("SETUPWRAITH_OWNS_WIFI");
            }
        }
        String queries = LocalAdbClient.run(context,
                "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME; "
                        + "echo " + SEP + "; "
                        + "cmd package query-activities --brief -a android.settings.SETTINGS; "
                        + "echo " + SEP + "; "
                        + "cmd package query-activities --brief -a android.intent.action.VIEW -t vnd.android.cursor.item/channel");
        String[] parts = queries.split(SEP, -1);
        String homeOut = parts.length > 0 ? parts[0] : "";
        String settingsOut = parts.length > 1 ? parts[1] : "";
        String channelOut = parts.length > 2 ? parts[2] : "";
        if (OptimizationPolicy.launcher(pkg) || OptimizationPolicy.claimsHome(homeOut, pkg)) {
            homeGuard();
        }
        if (OptimizationPolicy.isSoleHandler(settingsOut, pkg)) {
            throw new SecurityException("PROTECTED_SETTINGS_HANDLER");
        }
        if (OptimizationPolicy.isSoleHandler(channelOut, pkg)) {
            throw new SecurityException("PROTECTED_INPUT_HANDLER");
        }
    }

    private void homeGuard() throws Exception {
        if (run("pm", "list", "packages", "com.cvte.").contains("package:com.cvte."))
            throw new IllegalStateException("BOARD_REQUIRES_MANUAL_SETUP");
        String home = run("cmd", "package", "resolve-activity", "--brief", "--user", "0",
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME");
        if (!home.contains(context.getPackageName() + "/"))
            throw new IllegalStateException("SET_DEFAULT_HOME_FIRST");
        String activities = run("dumpsys", "activity", "activities");
        boolean foreground = false;
        for (String line : activities.split("\n"))
            if ((line.contains("mResumedActivity") || line.contains("topResumedActivity"))
                    && line.contains(context.getPackageName() + "/")) foreground = true;
        if (!foreground) throw new IllegalStateException("OPEN_LAUNCHER_FIRST");
    }

    synchronized String inventory(CleanYourTvCatalog.Profile profile) {
        try {
            shellUser();
            JSONArray list = new JSONArray();
            String reply = LocalAdbClient.run(context,
                    "pm list packages --user 0; echo " + SEP + "; pm list packages -d --user 0");
            String[] parts = reply.split(SEP, -1);
            Set<String> installedEntries = new HashSet<>(Arrays.asList(parts[0].trim().split("\\s+")));
            Set<String> disabledEntries = parts.length > 1
                    ? new HashSet<>(Arrays.asList(parts[1].trim().split("\\s+")))
                    : Collections.emptySet();
            Set<String> stripped = new HashSet<>();
            for (String entry : installedEntries) {
                if (entry.startsWith("package:")) stripped.add(entry.substring("package:".length()));
            }
            installedPackages = Collections.unmodifiableSet(stripped);

            List<String> candidates = profile != null
                    ? profile.packages
                    : OptimizationPolicy.candidates(tclProfile);
            for (String pkg : candidates) {
                if (OptimizationPolicy.isCoreOrProtected(pkg)) continue;
                String entry = "package:" + pkg;
                if (installedEntries.contains(entry)) {
                    list.put(new JSONObject().put("package", pkg)
                            .put("state", disabledEntries.contains(entry) ? 3 : 0));
                }
            }
            return list.toString();
        } catch (Exception e) { throw failure(e); }
    }

    synchronized String prepare(String pkg, CleanYourTvCatalog.Profile profile) {
        try {
            shellUser();
            if (!OptimizationPolicy.allowedInProfile(pkg, profile)) {
                throw new SecurityException("PROTECTED_PACKAGE");
            }
            int before = inspectPackage(pkg, true);
            if (before != 0 && before != 1) throw new IllegalStateException("ALREADY_DISABLED");
            guardBeforeDisable(pkg);
            JSONObject backup = new JSONObject().put("package", pkg)
                    .put("profile", profile != null ? profile.id : "")
                    .put("state", before)
                    .put("time", System.currentTimeMillis())
                    .put("packages", run("pm", "list", "packages", "--user", "0"))
                    .put("disabled", run("pm", "list", "packages", "-d", "--user", "0"))
                    .put("properties", run("getprop"))
                    .put("secure", run("settings", "list", "secure"))
                    .put("system", run("settings", "list", "system"))
                    .put("global", run("settings", "list", "global"));
            prepared.put(pkg, before);
            return backup.toString();
        } catch (Exception e) { throw failure(e); }
    }

    synchronized void freeze(String pkg, CleanYourTvCatalog.Profile profile) {
        try {
            shellUser();
            if (!OptimizationPolicy.allowedInProfile(pkg, profile)) {
                throw new SecurityException("PROTECTED_PACKAGE");
            }
            Integer expected = prepared.remove(pkg);
            if (expected == null || expected != inspectPackage(pkg, true)) {
                throw new IllegalStateException("PREPARE_REQUIRED");
            }
            guardBeforeDisable(pkg);
            run("pm", "disable-user", "--user", "0", pkg);
            if (inspectPackage(pkg, false) != 3) throw new IllegalStateException("DISABLE_REFUSED");
        } catch (Exception e) { throw failure(e); }
    }

    synchronized void restore(String pkg, int originalState) {
        try {
            shellUser();
            inspectPackage(pkg, false);
            if (originalState != 0 && originalState != 1) throw new SecurityException("INVALID_ORIGINAL_STATE");
            run("pm", originalState == 0 ? "default-state" : "enable", "--user", "0", pkg);
            if (inspectPackage(pkg, false) != originalState) throw new IllegalStateException("RESTORE_REFUSED");
        } catch (Exception e) { throw failure(e); }
    }

    private static IllegalStateException failure(Exception error) {
        return new IllegalStateException(error.getMessage() == null ? "OPERATION_FAILED" : error.getMessage());
    }

    void destroy() { prepared.clear(); }
}
