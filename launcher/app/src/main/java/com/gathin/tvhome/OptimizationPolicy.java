package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class OptimizationPolicy {
    static final String SETUPWRAITH = "com.google.android.tungsten.setupwraith";
    static final String TV_INPUT_HARDWARE = "android.permission.TV_INPUT_HARDWARE";
    static final char RISK_SAFE = 'S';
    static final char RISK_OPTIONAL = 'O';
    static final char RISK_CAUTION = 'C';

    private static final Pattern PACKAGE_RE = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$");
    // Same core blocklist as tools/disable.sh, tools/recovery.py and AGENTS.md (#884, #1578, #1711).
    private static final Pattern CORE_RE = Pattern.compile(
            "^(android|android\\.ext\\.(services|shared)|com\\.android\\.systemui|com\\.android\\.shell|"
                    + "com\\.android\\.phone|com\\.android\\.settings|com\\.android\\.tv\\.settings|"
                    + "com\\.(google\\.)?android\\.(permissioncontroller|packageinstaller|ext\\.services|ext\\.shared|modulemetadata)|"
                    + "com\\.google\\.android\\.overlay\\.modules.*|com\\.android\\.providers\\..*|"
                    + "com\\.cltv\\.mal|com\\.mediatek\\.(tis|tv\\.service|tv\\.agent))$");
    private static final Pattern CORE_OK = Pattern.compile(
            "^com\\.android\\.providers\\.(calendar|contacts|userdictionary|blockednumber)$");
    private static final Set<String> ALWAYS_PROTECTED = new HashSet<>(Arrays.asList(
            "com.google.android.gms",
            "com.android.vending",
            "com.gathin.tvhome"));
    private static final Pattern REQUESTED_PERMS_RE = Pattern.compile(
            "requested permissions:(.*?)(?:\\r?\\n\\s*(?:install|runtime) permissions:|\\r?\\n\\s*User \\d+:|$)",
            Pattern.DOTALL);
    private static final Pattern GRANTED_PERMS_RE = Pattern.compile(
            "grantedPermissions:(.*?)(?:\\r?\\n\\s*(?:install|runtime) permissions:|\\r?\\n\\s*User \\d+:|$)",
            Pattern.DOTALL);
    private static final Pattern WIFI_OWNER_RE = Pattern.compile("cname=([^\\s]+)");
    private static final Pattern HANDLER_PKG_RE = Pattern.compile(
            "(?m)^\\s*([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/");

    // Gathin23/cleanyourtv, examples/tcl-65c6k-google-tv/debloat.txt (MIT).
    static final String[] TCL_C6K_PACKAGES = {
            "com.tcl.logkit", "com.tcl.usercenter", "com.google.android.feedback",
            "com.android.tv.feedbackconsent", "com.android.adservices.api",
            "com.android.ondevicepersonalization.services", "com.android.federatedcompute.services",
            "com.tcl.channelplus", "com.tcl.tv.tclhome_passive", "com.tcl.partnercustomizer",
            "com.tcl.interactive", "com.tcl.messagebox", "com.tcl.waterfall.overseas",
            "com.tcl.dashboard", "android.autoinstalls.config.google.gtvpai",
            "com.google.android.partnersetup", "com.tcl.exhibit", "com.tcl.esticker",
            "com.tcl.hotelmenu", "com.tcl.ocean.instructions", "com.tcl.repairguide",
            "com.tcl.smartalexa", "com.tcl.guard", "com.tcl.UpdatePeripheral",
            "com.google.android.play.games", "com.google.android.youtube.tvmusic",
            "com.google.android.katniss"};
    static final String[] PACKAGES = {"com.google.android.apps.tv.launcherx",
            "com.google.android.tvlauncher", "com.google.android.leanbacklauncher",
            "com.tcl.tv.launcher", "com.tcl.launcher",
            "com.falcon.launcher", "com.ffalcon.launcher", "com.google.android.tvrecommendations",
            "com.tcl.logkit", "com.tcl.usercenter", "com.tcl.channelplus",
            "com.tcl.interactive", "com.tcl.messagebox", "com.tcl.waterfall.overseas"};

    private static final Set<String> KNOWN_LAUNCHERS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher",
            "com.tcl.tv.launcher",
            "com.tcl.launcher",
            "com.falcon.launcher",
            "com.ffalcon.launcher",
            "com.mitv.tvhome",
            "com.amazon.tv.launcher",
            "com.oneplus.tv.launcher",
            "com.hisense.tv.customerlauncher",
            "com.haier.launcher.haiermatrix",
            "com.skyworthdigital.sky2dlauncherv4",
            "com.smart.tv.launcher",
            "com.cvte.tv.launcher",
            "com.cvte.tv.launcher.highend",
            "com.cvte.tv.launcher.space"));

    static boolean validPackage(String pkg) {
        return pkg != null && pkg.length() <= 255 && PACKAGE_RE.matcher(pkg).matches();
    }

    static boolean isCoreOrProtected(String pkg) {
        if (!validPackage(pkg)) return true;
        if (ALWAYS_PROTECTED.contains(pkg)) return true;
        return CORE_RE.matcher(pkg).matches() && !CORE_OK.matcher(pkg).matches();
    }

    static boolean isCvteLauncher(String pkg) {
        return pkg != null && (pkg.equals("com.cvte.tv.launcher") || pkg.startsWith("com.cvte.tv.launcher."));
    }

    static boolean allowed(String pkg) {
        if (isCoreOrProtected(pkg)) return false;
        for (String candidate : PACKAGES) if (candidate.equals(pkg)) return true;
        return tclCandidate(pkg);
    }

    static boolean allowedInProfile(String pkg, CleanYourTvCatalog.Profile profile) {
        if (isCoreOrProtected(pkg)) return false;
        if (profile != null) return profile.contains(pkg);
        return allowed(pkg);
    }

    static int riskOrder(char risk) {
        if (risk == RISK_SAFE) return 0;
        if (risk == RISK_OPTIONAL) return 1;
        return 2;
    }

    static int riskLabelRes(char risk) {
        if (risk == RISK_SAFE) return R.string.optimize_risk_safe;
        if (risk == RISK_OPTIONAL) return R.string.optimize_risk_optional;
        return R.string.optimize_risk_caution;
    }

    static int categoryGuidance(String category) {
        if (category == null) return R.string.optimize_hint_unknown;
        switch (category) {
            case "acr": return R.string.optimize_cat_acr;
            case "ads": return R.string.optimize_cat_ads;
            case "telemetry": return R.string.optimize_cat_telemetry;
            case "feedback": return R.string.optimize_cat_feedback;
            case "personalization": return R.string.optimize_cat_personalization;
            case "autoinstall": return R.string.optimize_cat_autoinstall;
            case "retail": return R.string.optimize_cat_retail;
            case "hotel": return R.string.optimize_cat_hotel;
            case "promos": return R.string.optimize_cat_promos;
            case "phone_leftover": return R.string.optimize_cat_phone_leftover;
            case "voice": return R.string.optimize_cat_voice;
            case "cast": return R.string.optimize_cat_cast;
            case "games": return R.string.optimize_cat_games;
            case "music": return R.string.optimize_cat_music;
            case "streaming": return R.string.optimize_cat_streaming;
            case "keyboard": return R.string.optimize_cat_keyboard;
            case "guides": return R.string.optimize_cat_guides;
            case "account_store": return R.string.optimize_cat_account_store;
            case "utility_app": return R.string.optimize_cat_utility_app;
            case "bloat_app": return R.string.optimize_cat_bloat_app;
            case "launcher": return R.string.optimize_cat_launcher;
            case "setupwraith": return R.string.optimize_cat_setupwraith;
            case "updater": return R.string.optimize_cat_updater;
            case "factory": return R.string.optimize_cat_factory;
            case "partner_setup": return R.string.optimize_cat_partner_setup;
            case "vendor_service": return R.string.optimize_cat_vendor_service;
            default: return R.string.optimize_hint_unknown;
        }
    }

    static int exactGuidance(String pkg) {
        if (pkg == null) return R.string.optimize_hint_unknown;
        switch (pkg) {
            case "com.tcl.logkit": return R.string.optimize_hint_logs;
            case "com.tcl.usercenter": return R.string.optimize_hint_account;
            case "com.google.android.feedback":
            case "com.android.tv.feedbackconsent": return R.string.optimize_hint_feedback;
            case "com.android.adservices.api": return R.string.optimize_hint_ads;
            case "com.android.ondevicepersonalization.services":
            case "com.android.federatedcompute.services": return R.string.optimize_hint_personalization;
            case "com.tcl.channelplus":
            case "com.tcl.waterfall.overseas": return R.string.optimize_hint_channels;
            case "com.tcl.tv.tclhome_passive": return R.string.optimize_hint_home_promos;
            case "com.tcl.partnercustomizer": return R.string.optimize_hint_home_rows;
            case "com.tcl.interactive": return R.string.optimize_hint_interactive;
            case "com.tcl.messagebox": return R.string.optimize_hint_messages;
            case "com.tcl.dashboard": return R.string.optimize_hint_dashboard;
            case "android.autoinstalls.config.google.gtvpai": return R.string.optimize_hint_partner_apps;
            case "com.google.android.partnersetup": return R.string.optimize_hint_partner_setup;
            case "com.tcl.exhibit":
            case "com.tcl.esticker": return R.string.optimize_hint_retail;
            case "com.tcl.hotelmenu": return R.string.optimize_hint_hotel;
            case "com.tcl.ocean.instructions":
            case "com.tcl.repairguide": return R.string.optimize_hint_guides;
            case "com.tcl.smartalexa": return R.string.optimize_hint_alexa;
            case "com.tcl.guard": return R.string.optimize_hint_cleaner;
            case "com.tcl.UpdatePeripheral": return R.string.optimize_hint_peripheral;
            case "com.google.android.play.games": return R.string.optimize_hint_games;
            case "com.google.android.youtube.tvmusic": return R.string.optimize_hint_music;
            case "com.google.android.katniss": return R.string.optimize_hint_assistant;
            case SETUPWRAITH: return R.string.optimize_hint_setupwraith;
            case "com.google.android.tvrecommendations":
            case "com.google.android.leanbacklauncher.recommendations":
                return R.string.optimize_hint_recommendations;
            default:
                return R.string.optimize_hint_unknown;
        }
    }

    static int guidance(String pkg) {
        if (pkg == null) return R.string.optimize_hint_unknown;
        int exact = exactGuidance(pkg);
        if (exact != R.string.optimize_hint_unknown) return exact;
        if (launcher(pkg)) return R.string.optimize_hint_stock_launcher;
        String lower = pkg.toLowerCase(Locale.ROOT);
        if (lower.contains("samba") || lower.contains("acr")) return R.string.optimize_hint_acr;
        if (lower.contains("autoinstall")) return R.string.optimize_hint_partner_apps;
        if (lower.contains("partnercustomizer")) return R.string.optimize_hint_home_rows;
        if (lower.contains("demo") || lower.contains("retail") || lower.contains("eshop")
                || lower.contains("esticker")) return R.string.optimize_hint_retail;
        if (lower.contains("alexa")) return R.string.optimize_hint_alexa;
        return R.string.optimize_hint_unknown;
    }

    static boolean tclCandidate(String pkg) {
        for (String candidate : TCL_C6K_PACKAGES) if (candidate.equals(pkg)) return true;
        return false;
    }

    static boolean tclC6k(String model, String device, String product) {
        return (model + " " + device + " " + product).replace('\n', ' ').replace('\r', ' ')
                .toLowerCase(Locale.ROOT)
                .matches(".*\\b(c6k|[0-9]{2}c6k|g08)(\\b|_).*");
    }

    static List<String> candidates(boolean tclC6k) {
        return tclC6k ? new ArrayList<>(Arrays.asList(TCL_C6K_PACKAGES))
                : new ArrayList<>();
    }

    static boolean launcher(String pkg) {
        return pkg != null && (KNOWN_LAUNCHERS.contains(pkg) || isCvteLauncher(pkg));
    }

    /** Mirrors tools/check.py: fail closed if the package asks for TV_INPUT_HARDWARE (HDMI/AV/tuner). */
    static boolean requestsTvInputHardware(String packageDump) {
        if (packageDump == null || packageDump.isEmpty()) return true;
        Matcher requested = REQUESTED_PERMS_RE.matcher(packageDump);
        if (requested.find()) return requested.group(1).contains(TV_INPUT_HARDWARE);
        Matcher granted = GRANTED_PERMS_RE.matcher(packageDump);
        if (granted.find()) return granted.group(1).contains(TV_INPUT_HARDWARE);
        if (packageDump.contains("Service Resolver Table:")) {
            return packageDump.contains("android.media.tv.TvInputService");
        }
        // On Android 8+ (minSdk 26), a permissionless stub has Packages: and User 0: with no permissions block.
        return !(packageDump.contains("Packages:") && packageDump.contains("User 0:"));
    }

    /**
     * Mirrors tools/disable.sh: returns true (unsafe to disable) when setupwraith owns a saved Wi-Fi
     * network or when dumpsys wifi could not report network owners.
     */
    static boolean setupwraithOwnsWifi(String dumpsysWifi) {
        if (dumpsysWifi == null || dumpsysWifi.isEmpty()) return true;
        Matcher matcher = WIFI_OWNER_RE.matcher(dumpsysWifi);
        boolean any = false;
        while (matcher.find()) {
            any = true;
            if (matcher.group(1).toLowerCase(Locale.ROOT).contains("setupwraith")) return true;
        }
        return !any;
    }

    /** Returns true when pkg is the only package answering an essential intent (Settings / TV channel). */
    static boolean isSoleHandler(String queryBriefOutput, String pkg) {
        if (pkg == null || queryBriefOutput == null || queryBriefOutput.isEmpty()) return false;
        Set<String> handlers = new HashSet<>();
        Matcher matcher = HANDLER_PKG_RE.matcher(queryBriefOutput);
        while (matcher.find()) handlers.add(matcher.group(1));
        return handlers.size() == 1 && handlers.contains(pkg);
    }

    /** Returns true when pkg appears in cmd package query-activities --brief for CATEGORY_HOME. */
    static boolean claimsHome(String homeQueryOutput, String pkg) {
        if (pkg == null || homeQueryOutput == null || homeQueryOutput.isEmpty()) return false;
        Matcher matcher = HANDLER_PKG_RE.matcher(homeQueryOutput);
        while (matcher.find()) {
            if (pkg.equals(matcher.group(1))) return true;
        }
        return false;
    }

    private OptimizationPolicy() { }
}
