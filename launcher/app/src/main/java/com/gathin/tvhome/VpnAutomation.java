package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Background VPN toggle and per-app automation (iPhone Shortcuts style).
 * Supports silent background start/stop via exported broadcasts/shortcuts (e.g. INCY, v2rayNG,
 * v2RayTun, Happ, NekoBox, Clash Meta, FlClash, V2Box, Exclave, husi) with automatic Local ADB
 * fallback on Android 12-14 background foreground-service restrictions.
 */
final class VpnAutomation {
    static final String KEY_ENABLED = "vpn_auto_enabled";
    static final String KEY_CLIENT = "vpn_auto_client";
    static final String KEY_DISCONNECT = "vpn_auto_disconnect";
    static final String KEY_APPS = "vpn_auto_apps";

    private static final long EXIT_DISCONNECT_DELAY_MS = 2_500L;
    private static final long DIRECT_WAIT_MS = 1_250L;
    private static final long FINAL_WAIT_MS = 3_250L;
    private static final long POLL_STEP_MS = 250L;
    private static final Pattern SAFE_TOKEN = Pattern.compile("^[A-Za-z0-9._/$]+$");

    enum Mode {
        /** Distinct silent start and stop commands (ideal: INCY, NekoBox, Clash Meta, FlClash). */
        SEPARATE,
        /** Single silent toggle command (widget broadcast / shortcut: v2rayNG, v2RayTun, Happ, V2Box, Exclave). */
        TOGGLE,
        /** No background API; Control Center opens the VPN app UI. */
        MANUAL
    }

    enum CommandKind {
        BROADCAST,
        ACTIVITY
    }

    static final class CommandSpec {
        final CommandKind kind;
        final String action;
        final String packageName;
        final String component;
        final boolean multipleTask;

        CommandSpec(CommandKind kind, String action, String packageName, String component, boolean multipleTask) {
            this.kind = kind;
            this.action = action;
            this.packageName = packageName;
            this.component = component;
            this.multipleTask = multipleTask;
        }
    }

    static final class ClientProfile {
        final String packageName;
        final String displayName;
        final Mode mode;
        final CommandSpec start;
        final CommandSpec stop;

        ClientProfile(String packageName, String displayName, Mode mode, CommandSpec start, CommandSpec stop) {
            this.packageName = packageName;
            this.displayName = displayName;
            this.mode = mode;
            this.start = start;
            this.stop = stop;
        }

        boolean supportsBackground() {
            return mode != Mode.MANUAL && start != null;
        }
    }

    interface ToggleCallback {
        void onPending(boolean connecting, String clientName);
        void onFinished(boolean wantedConnect, boolean connected, boolean succeeded, String clientName, boolean adbAvailable);
    }

    private static final Map<String, ClientProfile> KNOWN_CLIENTS = new LinkedHashMap<>();
    static {
        // INCY: exported VpnIntentReceiver with separate CONNECT / DISCONNECT broadcasts.
        register(new ClientProfile(
                "llc.itdev.incy", "INCY", Mode.SEPARATE,
                broadcast("llc.itdev.incy.CONNECT", "llc.itdev.incy",
                        "llc.itdev.incy/llc.itdev.incy.receiver.VpnIntentReceiver"),
                broadcast("llc.itdev.incy.DISCONNECT", "llc.itdev.incy",
                        "llc.itdev.incy/llc.itdev.incy.receiver.VpnIntentReceiver")));
        // NekoBox: transparent QuickEnableShortcut / QuickDisableShortcut activities.
        register(new ClientProfile(
                "moe.nb4a", "NekoBox", Mode.SEPARATE,
                activity(null, "moe.nb4a", "moe.nb4a/io.nekohasekai.sagernet.ui.QuickEnableShortcut", false),
                activity(null, "moe.nb4a", "moe.nb4a/io.nekohasekai.sagernet.ui.QuickDisableShortcut", false)));
        // Clash Meta (Meta & Alpha).
        register(new ClientProfile(
                "com.github.metacubex.clash.meta", "Clash Meta", Mode.SEPARATE,
                activity("com.github.metacubex.clash.meta.action.START_CLASH",
                        "com.github.metacubex.clash.meta",
                        "com.github.metacubex.clash.meta/com.github.kr328.clash.ExternalControlActivity", false),
                activity("com.github.metacubex.clash.meta.action.STOP_CLASH",
                        "com.github.metacubex.clash.meta",
                        "com.github.metacubex.clash.meta/com.github.kr328.clash.ExternalControlActivity", false)));
        register(new ClientProfile(
                "com.github.metacubex.clash.alpha", "Clash Meta Alpha", Mode.SEPARATE,
                activity("com.github.metacubex.clash.alpha.action.START_CLASH",
                        "com.github.metacubex.clash.alpha",
                        "com.github.metacubex.clash.alpha/com.github.kr328.clash.ExternalControlActivity", false),
                activity("com.github.metacubex.clash.alpha.action.STOP_CLASH",
                        "com.github.metacubex.clash.alpha",
                        "com.github.metacubex.clash.alpha/com.github.kr328.clash.ExternalControlActivity", false)));
        // FlClash & FlClashX.
        register(new ClientProfile(
                "com.follow.clash", "FlClash", Mode.SEPARATE,
                activity("com.follow.clash.action.START", "com.follow.clash",
                        "com.follow.clash/com.follow.clash.TempActivity", true),
                activity("com.follow.clash.action.STOP", "com.follow.clash",
                        "com.follow.clash/com.follow.clash.TempActivity", true)));
        register(new ClientProfile(
                "com.follow.clashx", "FlClashX", Mode.SEPARATE,
                activity("com.follow.clashx.action.START", "com.follow.clashx",
                        "com.follow.clashx/com.follow.clashx.TempActivity", true),
                activity("com.follow.clashx.action.STOP", "com.follow.clashx",
                        "com.follow.clashx/com.follow.clashx.TempActivity", true)));
        // Widget-broadcast TOGGLE clients.
        register(widgetToggle("com.v2raytun.android", "v2RayTun",
                "com.v2raytun.android.action.widget.click",
                "com.v2raytun.android/com.v2raytun.android.receiver.WidgetProvider1x1"));
        register(widgetToggle("com.v2ray.ang", "v2rayNG",
                "com.v2ray.ang.action.widget.click",
                "com.v2ray.ang/com.v2ray.ang.receiver.WidgetProvider"));
        register(widgetToggle("com.v2ray.ang.fdroid", "v2rayNG (F-Droid)",
                "com.v2ray.ang.fdroid.action.widget.click",
                "com.v2ray.ang.fdroid/com.v2ray.ang.receiver.WidgetProvider"));
        register(widgetToggle("com.happproxy", "Happ",
                "com.happproxy.action.widget.click",
                "com.happproxy/com.happproxy.receiver.WidgetProvider"));
        register(widgetToggle("su.happ.proxyutility", "Happ",
                "su.happ.proxyutility.action.widget.click",
                "su.happ.proxyutility/su.happ.proxyutility.receiver.WidgetProvider"));
        register(widgetToggle("dev.hexasoftware.v2box", "V2Box",
                "dev.hexasoftware.v2box.action.widget.click",
                "dev.hexasoftware.v2box/dev.hexasoftware.v2box.receiver.WidgetProvider"));
        register(widgetToggle("xyz.zarazaex.olc", "olcng",
                "xyz.zarazaex.olc.action.widget.click",
                "xyz.zarazaex.olc/xyz.zarazaex.olc.receiver.WidgetProvider"));
        register(widgetToggle("xyz.zarazaex.olc.fdroid", "olcng (F-Droid)",
                "xyz.zarazaex.olc.fdroid.action.widget.click",
                "xyz.zarazaex.olc.fdroid/xyz.zarazaex.olc.receiver.WidgetProvider"));
        // SagerNet forks (toggle shortcut activity).
        register(new ClientProfile(
                "com.github.dyhkwong.sagernet", "Exclave", Mode.TOGGLE,
                activity(null, "com.github.dyhkwong.sagernet",
                        "com.github.dyhkwong.sagernet/io.nekohasekai.sagernet.QuickToggleShortcut", false),
                null));
        register(new ClientProfile(
                "fr.husi", "husi", Mode.TOGGLE,
                activity(null, "fr.husi", "fr.husi/fr.husi.QuickToggleShortcut", false),
                null));
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Object LOCK = new Object();
    private static Handler main;
    private static boolean autoActivated;
    private static String lastForegroundPkg;
    private static Runnable pendingDisconnect;

    private VpnAutomation() { }

    private static void register(ClientProfile profile) {
        KNOWN_CLIENTS.put(profile.packageName, profile);
    }

    private static CommandSpec broadcast(String action, String pkg, String component) {
        return new CommandSpec(CommandKind.BROADCAST, action, pkg, component, false);
    }

    private static CommandSpec activity(String action, String pkg, String component, boolean multipleTask) {
        return new CommandSpec(CommandKind.ACTIVITY, action, pkg, component, multipleTask);
    }

    private static ClientProfile widgetToggle(String pkg, String name, String action, String component) {
        return new ClientProfile(pkg, name, Mode.TOGGLE, broadcast(action, pkg, component), null);
    }

    private static Handler mainHandler() {
        if (main == null) main = new Handler(Looper.getMainLooper());
        return main;
    }

    static ClientProfile profileForPackage(String pkg) {
        return pkg == null ? null : KNOWN_CLIENTS.get(pkg);
    }

    static boolean supportsBackground(String pkg) {
        ClientProfile profile = profileForPackage(pkg);
        return profile != null && profile.supportsBackground();
    }

    static boolean isEnabled(Context context) {
        return context != null && FeaturePreferences.prefs(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        FeaturePreferences.prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        if (!enabled) cancelPendingDisconnect();
    }

    static boolean disconnectOnExit(Context context) {
        return context == null || FeaturePreferences.prefs(context).getBoolean(KEY_DISCONNECT, true);
    }

    static void setDisconnectOnExit(Context context, boolean disconnect) {
        FeaturePreferences.prefs(context).edit().putBoolean(KEY_DISCONNECT, disconnect).apply();
        if (!disconnect) cancelPendingDisconnect();
    }

    static String savedClientPackage(Context context) {
        if (context == null) return "";
        String value = FeaturePreferences.prefs(context).getString(KEY_CLIENT, "");
        return value == null ? "" : value.trim();
    }

    static void setClientPackage(Context context, String pkg) {
        FeaturePreferences.prefs(context).edit().putString(KEY_CLIENT, pkg == null ? "" : pkg.trim()).apply();
    }

    static Set<String> triggerApps(Context context) {
        if (context == null) return Collections.emptySet();
        return parsePackageList(FeaturePreferences.prefs(context).getString(KEY_APPS, ""));
    }

    static void setTriggerApps(Context context, Collection<String> packages) {
        FeaturePreferences.prefs(context).edit().putString(KEY_APPS, serializePackageList(packages)).apply();
    }

    static boolean isTriggerApp(Context context, String pkg) {
        return pkg != null && !pkg.isEmpty() && triggerApps(context).contains(pkg);
    }

    static Set<String> parsePackageList(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String part : raw.split(",")) {
            String pkg = part.trim();
            if (!pkg.isEmpty() && OptimizationPolicy.validPackage(pkg)) out.add(pkg);
        }
        return out;
    }

    static String serializePackageList(Collection<String> packages) {
        if (packages == null || packages.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : packages) {
            if (raw == null) continue;
            String pkg = raw.trim();
            if (pkg.isEmpty() || !OptimizationPolicy.validPackage(pkg) || !seen.add(pkg)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(pkg);
        }
        return sb.toString();
    }

    static boolean shouldIgnorePackage(String pkg, String vpnClientPkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if ("android".equals(pkg) || "com.android.systemui".equals(pkg)) return true;
        return vpnClientPkg != null && !vpnClientPkg.isEmpty() && vpnClientPkg.equals(pkg);
    }

    /**
     * Resolves the best VPN client for background toggling or automation:
     * 1) Explicit user choice in VPN Automation settings
     * 2) Configured vpn_app in config.xml / theme
     * 3) Auto-detected installed VPN app (prioritizing SEPARATE > TOGGLE > MANUAL)
     */
    static ClientProfile resolveClient(Context context) {
        if (context == null) return null;
        PackageManager pm = context.getPackageManager();
        String chosen = savedClientPackage(context);
        if (!chosen.isEmpty() && isPackageInstalled(pm, chosen)) {
            return profileOrManual(context, chosen);
        }
        try {
            String configured = Config.load(context).vpnApp;
            if (configured != null && !configured.isEmpty() && isPackageInstalled(pm, configured)) {
                return profileOrManual(context, configured);
            }
        } catch (RuntimeException ignored) { }

        List<QuickSettingsActions.VpnApp> installed = QuickSettingsActions.installedVpnApps(context);
        // Check known SEPARATE clients first (even if VpnService query didn't list them).
        for (ClientProfile known : KNOWN_CLIENTS.values()) {
            if (known.mode == Mode.SEPARATE && isPackageInstalled(pm, known.packageName)) {
                return known;
            }
        }
        // Then known TOGGLE clients.
        for (ClientProfile known : KNOWN_CLIENTS.values()) {
            if (known.mode == Mode.TOGGLE && isPackageInstalled(pm, known.packageName)) {
                return known;
            }
        }
        // Finally any other installed VpnService app (MANUAL fallback).
        if (!installed.isEmpty()) {
            QuickSettingsActions.VpnApp first = installed.get(0);
            return new ClientProfile(first.packageName, first.label, Mode.MANUAL, null, null);
        }
        return null;
    }

    static List<ClientProfile> discoverInstalledClients(Context context) {
        if (context == null) return Collections.emptyList();
        PackageManager pm = context.getPackageManager();
        Map<String, ClientProfile> found = new LinkedHashMap<>();
        for (ClientProfile known : KNOWN_CLIENTS.values()) {
            if (isPackageInstalled(pm, known.packageName)) {
                found.put(known.packageName, known);
            }
        }
        for (QuickSettingsActions.VpnApp app : QuickSettingsActions.installedVpnApps(context)) {
            if (!found.containsKey(app.packageName)) {
                found.put(app.packageName, new ClientProfile(app.packageName, app.label, Mode.MANUAL, null, null));
            }
        }
        return new ArrayList<>(found.values());
    }

    private static ClientProfile profileOrManual(Context context, String pkg) {
        ClientProfile known = KNOWN_CLIENTS.get(pkg);
        if (known != null) return known;
        String label = pkg;
        try {
            PackageManager pm = context.getPackageManager();
            CharSequence raw = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (raw != null && raw.length() > 0) label = raw.toString().trim();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
        return new ClientProfile(pkg, label, Mode.MANUAL, null, null);
    }

    private static boolean isPackageInstalled(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationInfo(pkg, 0).enabled;
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Toggles VPN silently in the background from the Control Center tile (without opening the VPN UI).
     * Returns true if a background-capable VPN client was found and the toggle started, or false if the
     * caller should fall back to opening the VPN app / system settings UI.
     */
    static boolean toggleManual(Context context, ToggleCallback callback) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        ClientProfile client = resolveClient(app);
        if (client == null || !client.supportsBackground()) return false;

        boolean currentlyUp = QuickSettingsActions.isVpnConnected(app);
        boolean wantConnect = !currentlyUp;
        synchronized (LOCK) {
            cancelPendingDisconnectLocked();
            autoActivated = false;
        }
        if (callback != null) callback.onPending(wantConnect, client.displayName);

        WORKER.execute(() -> {
            boolean ok = applyVpnState(app, client, wantConnect);
            boolean finalConnected = QuickSettingsActions.isVpnConnected(app);
            boolean adbAvailable = LocalAdbClient.portOpen();
            if (callback != null) {
                mainHandler().post(() -> callback.onFinished(
                        wantConnect, finalConnected, ok || (finalConnected == wantConnect),
                        client.displayName, adbAvailable));
            }
        });
        return true;
    }

    /**
     * Called whenever a real app Activity enters the foreground (from launcher launches, Home onResume,
     * or HomeKeyService AccessibilityEvent). Automatically turns VPN on for selected apps and off
     * after a brief debounce when leaving them.
     */
    static void onForegroundApp(Context context, String pkg) {
        if (context == null || pkg == null || pkg.isEmpty()) return;
        Context app = context.getApplicationContext();
        if (!isEnabled(app)) return;
        ClientProfile client = resolveClient(app);
        if (client == null || !client.supportsBackground()) return;
        if (shouldIgnorePackage(pkg, client.packageName)) return;
        if (isInputMethod(app, pkg)) return;

        boolean trigger = isTriggerApp(app, pkg);
        if (trigger) {
            synchronized (LOCK) {
                lastForegroundPkg = pkg;
                cancelPendingDisconnectLocked();
            }
            WORKER.execute(() -> {
                if (QuickSettingsActions.isVpnConnected(app)) return;
                synchronized (LOCK) {
                    autoActivated = true;
                }
                boolean ok = applyVpnState(app, client, true);
                if (!ok && !QuickSettingsActions.isVpnConnected(app)) {
                    synchronized (LOCK) {
                        autoActivated = false;
                    }
                }
            });
            return;
        }

        synchronized (LOCK) {
            lastForegroundPkg = pkg;
            if (!autoActivated || !disconnectOnExit(app)) return;
            cancelPendingDisconnectLocked();
            Runnable task = () -> {
                synchronized (LOCK) {
                    pendingDisconnect = null;
                    if (!autoActivated || !isEnabled(app) || !disconnectOnExit(app)) return;
                    if (isTriggerApp(app, lastForegroundPkg)) return;
                }
                WORKER.execute(() -> {
                    synchronized (LOCK) {
                        if (!autoActivated || isTriggerApp(app, lastForegroundPkg)) return;
                    }
                    applyVpnState(app, client, false);
                    synchronized (LOCK) {
                        autoActivated = false;
                    }
                });
            };
            pendingDisconnect = task;
            mainHandler().postDelayed(task, EXIT_DISCONNECT_DELAY_MS);
        }
    }

    private static void cancelPendingDisconnect() {
        synchronized (LOCK) {
            cancelPendingDisconnectLocked();
        }
    }

    private static void cancelPendingDisconnectLocked() {
        if (pendingDisconnect != null) {
            mainHandler().removeCallbacks(pendingDisconnect);
            pendingDisconnect = null;
        }
    }

    private static boolean isInputMethod(Context context, String pkg) {
        try {
            InputMethodManager imm = context.getSystemService(InputMethodManager.class);
            if (imm != null) {
                for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                    if (info != null && pkg.equals(info.getPackageName())) return true;
                }
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    private static boolean applyVpnState(Context app, ClientProfile client, boolean wantConnect) {
        if (QuickSettingsActions.isVpnConnected(app) == wantConnect) return true;
        CommandSpec spec = wantConnect ? client.start
                : (client.mode == Mode.SEPARATE ? client.stop : client.start);
        if (spec == null) return false;

        // 1. Direct Android IPC first (fastest, works without ADB when OS allows background start).
        boolean sentDirect = sendDirect(app, spec);
        if (sentDirect && waitForVpnState(app, wantConnect, DIRECT_WAIT_MS)) return true;

        // 2. Local ADB fallback: shell (uid=2000) bypasses Android 12-14 FGS background restrictions.
        if (LocalAdbClient.portOpen()) {
            // Re-check before firing again so a TOGGLE client isn't flipped twice.
            if (QuickSettingsActions.isVpnConnected(app) == wantConnect) return true;
            String shellCmd = buildShellCommand(spec);
            if (shellCmd != null) {
                try {
                    LocalAdbClient.run(app, shellCmd, 2500, 5000);
                } catch (Exception ignored) { }
            }
            if (waitForVpnState(app, wantConnect, FINAL_WAIT_MS)) return true;
            // For disconnect, if the client still holds the tunnel (e.g. TOGGLE client missed click),
            // force-stop only the VPN client itself as a clean final disconnect step.
            if (!wantConnect && QuickSettingsActions.isVpnConnected(app)
                    && SAFE_TOKEN.matcher(client.packageName).matches()) {
                try {
                    LocalAdbClient.run(app, "am force-stop " + client.packageName, 2500, 5000);
                } catch (Exception ignored) { }
                return waitForVpnState(app, false, 1500L);
            }
            return QuickSettingsActions.isVpnConnected(app) == wantConnect;
        }

        // No ADB available: keep waiting a bit longer in case remote VPN handshake takes ~2-3s.
        return waitForVpnState(app, wantConnect, FINAL_WAIT_MS - DIRECT_WAIT_MS);
    }

    private static boolean sendDirect(Context app, CommandSpec spec) {
        try {
            Intent intent = new Intent();
            if (spec.action != null && !spec.action.isEmpty()) intent.setAction(spec.action);
            if (spec.packageName != null && !spec.packageName.isEmpty()) intent.setPackage(spec.packageName);
            ComponentName cn = ComponentName.unflattenFromString(spec.component);
            if (cn != null) intent.setComponent(cn);
            if (spec.kind == CommandKind.BROADCAST) {
                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND);
                app.sendBroadcast(intent);
                return true;
            } else {
                int flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_NO_HISTORY
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION;
                if (spec.multipleTask) flags |= Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
                intent.addFlags(flags);
                app.startActivity(intent);
                return true;
            }
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean waitForVpnState(Context app, boolean expected, long timeoutMs) {
        long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            if (QuickSettingsActions.isVpnConnected(app) == expected) return true;
            try {
                Thread.sleep(POLL_STEP_MS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return QuickSettingsActions.isVpnConnected(app) == expected;
    }

    static String buildShellCommand(CommandSpec spec) {
        if (spec == null || spec.component == null || !SAFE_TOKEN.matcher(spec.component).matches()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        if (spec.kind == CommandKind.BROADCAST) {
            sb.append("am broadcast");
            if (spec.action != null && SAFE_TOKEN.matcher(spec.action).matches()) {
                sb.append(" -a ").append(spec.action);
            }
            if (spec.packageName != null && SAFE_TOKEN.matcher(spec.packageName).matches()) {
                sb.append(" -p ").append(spec.packageName);
            }
            sb.append(" -n ").append(spec.component);
            sb.append(" --include-stopped-packages");
        } else {
            sb.append("am start");
            if (spec.multipleTask) {
                sb.append(" --activity-multiple-task --activity-no-history --activity-no-animation");
            }
            if (spec.action != null && SAFE_TOKEN.matcher(spec.action).matches()) {
                sb.append(" -a ").append(spec.action);
            }
            sb.append(" -n ").append(spec.component);
        }
        return sb.toString();
    }
}
