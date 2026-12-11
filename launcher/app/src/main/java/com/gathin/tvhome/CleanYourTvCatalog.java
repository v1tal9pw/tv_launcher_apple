package com.gathin.tvhome;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline catalog of all CleanYourTV tested TV profiles (from examples/&lt;tv&gt;/tv.json and debloat.txt).
 * Uses a compact deduplicated TSV format so it loads quickly on 1 GB RAM TVs and stays testable on JVM.
 */
final class CleanYourTvCatalog {
    static final String ASSET_NAME = "cleanyourtv_profiles.tsv";
    static final String TCL_C6K_ID = "tcl-65c6k-google-tv";

    private static final Set<String> NOISE_TOKENS = new HashSet<>(Arrays.asList(
            "tv", "atv", "gtv", "dtv", "smart", "smarttv", "android", "androidtv", "google", "googletv",
            "pro", "plus", "max", "mini", "lite", "ultra", "4k", "2k", "8k", "hd", "fhd", "uhd",
            "qled", "oled", "led", "lcd", "laser", "series", "edition", "model", "device", "unknown",
            "generic", "aosp", "sdk", "emulator", "x86", "x86_64", "arm", "arm64", "ranchu", "goldfish",
            "build", "release", "user", "box", "stick", "streamer", "streaming", "player", "projector",
            "eu", "us", "uk", "in", "cn", "jp", "kr", "br", "ru", "au", "ca", "na", "sa", "la",
            "global", "latin", "america", "europe", "india", "asia", "china", "north", "south",
            "mediatek", "amlogic", "realtek", "hisilicon", "rockchip", "allwinner", "soc", "the", "and"));

    private static volatile CleanYourTvCatalog cached;

    static final class Profile {
        final String id;
        final String brand;
        final String tv;
        final String os;
        final List<String> packages;
        private final Set<String> packageSet;
        private final Set<String> tokens;
        private final Set<String> familyTokens;
        private final String brandKey;

        Profile(String id, String brand, String tv, String os, List<String> packages) {
            this.id = id;
            this.brand = brand;
            this.tv = tv;
            this.os = os;
            this.packages = Collections.unmodifiableList(packages);
            this.packageSet = Collections.unmodifiableSet(new LinkedHashSet<>(packages));
            this.brandKey = normalizeBrand(brand);
            Set<String> t = new HashSet<>();
            addTokens(t, id);
            addTokens(t, tv);
            this.tokens = Collections.unmodifiableSet(t);
            Set<String> fam = new HashSet<>();
            for (String tok : t) {
                String stripped = stripScreenSizePrefix(tok);
                if (stripped != null) fam.add(stripped);
            }
            this.familyTokens = Collections.unmodifiableSet(fam);
        }

        boolean contains(String pkg) {
            return pkg != null && packageSet.contains(pkg);
        }

        String sourcePath() {
            return "examples/" + id + "/debloat.txt";
        }

        String shortTitle() {
            int paren = tv.indexOf(" (");
            String base = paren > 0 ? tv.substring(0, paren).trim() : tv;
            return base.isEmpty() ? id : base;
        }

        String displayTitle() {
            return os.isEmpty() ? tv : tv + " · " + os;
        }

        int installedCount(Set<String> installedPackages) {
            if (installedPackages == null || installedPackages.isEmpty()) return 0;
            int count = 0;
            for (String pkg : packages) {
                if (installedPackages.contains(pkg)) count++;
            }
            return count;
        }
    }

    static final class PackageMeta {
        final char risk;
        final String category;
        final String note;

        PackageMeta(char risk, String category, String note) {
            this.risk = risk == OptimizationPolicy.RISK_SAFE
                    || risk == OptimizationPolicy.RISK_OPTIONAL
                    || risk == OptimizationPolicy.RISK_CAUTION
                    ? risk : OptimizationPolicy.RISK_CAUTION;
            this.category = category == null ? "" : category;
            this.note = note == null ? "" : note;
        }
    }

    private final List<Profile> profiles;
    private final Map<String, Profile> byId;
    private final Map<String, List<Profile>> byBrand;
    private final List<String> brands;
    private final Map<String, PackageMeta> metadata;

    private CleanYourTvCatalog(List<Profile> profiles, Map<String, PackageMeta> metadata) {
        this.profiles = Collections.unmodifiableList(profiles);
        this.metadata = Collections.unmodifiableMap(metadata);
        Map<String, Profile> idMap = new LinkedHashMap<>();
        Map<String, List<Profile>> brandMap = new HashMap<>();
        for (Profile profile : profiles) {
            idMap.put(profile.id, profile);
            String b = profile.brand.isEmpty() ? "Other" : profile.brand;
            List<Profile> list = brandMap.get(b);
            if (list == null) {
                list = new ArrayList<>();
                brandMap.put(b, list);
            }
            list.add(profile);
        }
        List<String> sortedBrands = new ArrayList<>(brandMap.keySet());
        Collections.sort(sortedBrands, String.CASE_INSENSITIVE_ORDER);
        Map<String, List<Profile>> frozenBrands = new LinkedHashMap<>();
        for (String b : sortedBrands) {
            List<Profile> list = brandMap.get(b);
            Collections.sort(list, (a, c) -> a.tv.compareToIgnoreCase(c.tv));
            frozenBrands.put(b, Collections.unmodifiableList(list));
        }
        this.byId = Collections.unmodifiableMap(idMap);
        this.byBrand = Collections.unmodifiableMap(frozenBrands);
        this.brands = Collections.unmodifiableList(sortedBrands);
    }

    static CleanYourTvCatalog empty() {
        return new CleanYourTvCatalog(Collections.emptyList(), Collections.emptyMap());
    }

    static CleanYourTvCatalog load(Context context) {
        CleanYourTvCatalog existing = cached;
        if (existing != null) return existing;
        synchronized (CleanYourTvCatalog.class) {
            if (cached != null) return cached;
            try (InputStream in = context.getAssets().open(ASSET_NAME);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                cached = parse(reader);
            } catch (IOException e) {
                Log.w("TvHome.Optimize", "Could not load CleanYourTV catalog", e);
                return empty();
            }
            return cached;
        }
    }

    static CleanYourTvCatalog parse(BufferedReader reader) throws IOException {
        String header = reader.readLine();
        if (header == null) throw new IOException("Empty CleanYourTV catalog");
        String version = header.trim();
        boolean v2 = "V2".equals(version);
        if (!v2 && !"V1".equals(version)) {
            throw new IOException("Unsupported CleanYourTV catalog header: " + version);
        }
        List<String> packageTable = new ArrayList<>();
        Map<String, PackageMeta> metadata = new LinkedHashMap<>();
        List<Profile> profiles = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) continue;
            if (line.startsWith("P\t")) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 2) continue;
                String pkg = parts[1].trim();
                packageTable.add(pkg);
                if (pkg.isEmpty()) continue;
                if (v2) {
                    char risk = parts.length >= 3 && !parts[2].isEmpty()
                            ? parts[2].trim().charAt(0) : OptimizationPolicy.RISK_CAUTION;
                    String category = parts.length >= 4 ? parts[3].trim() : "";
                    String note = parts.length >= 5 ? parts[4].trim() : "";
                    metadata.put(pkg, new PackageMeta(risk, category, note));
                } else {
                    String note = parts.length >= 3 ? parts[2].trim() : "";
                    metadata.put(pkg, new PackageMeta(OptimizationPolicy.RISK_CAUTION, "", note));
                }
            } else if (line.startsWith("T\t")) {
                String[] parts = line.split("\t", -1);
                if (parts.length < 6) continue;
                String id = parts[1].trim();
                String brand = parts[2].trim();
                String tv = parts[3].trim();
                String os = parts[4].trim();
                String idxList = parts[5].trim();
                if (id.isEmpty() || idxList.isEmpty()) continue;
                List<String> pkgs = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (String raw : idxList.split(",")) {
                    if (raw.isEmpty()) continue;
                    int idx;
                    try { idx = Integer.parseInt(raw); }
                    catch (NumberFormatException ignored) { continue; }
                    if (idx < 0 || idx >= packageTable.size()) continue;
                    String pkg = packageTable.get(idx);
                    if (!OptimizationPolicy.isCoreOrProtected(pkg) && seen.add(pkg)) {
                        pkgs.add(pkg);
                    }
                }
                if (!pkgs.isEmpty()) {
                    profiles.add(new Profile(id, brand, tv.isEmpty() ? id : tv, os, pkgs));
                }
            }
        }
        return new CleanYourTvCatalog(profiles, metadata);
    }

    int size() { return profiles.size(); }

    int brandCount() { return brands.size(); }

    List<Profile> profiles() { return profiles; }

    List<String> brands() { return brands; }

    Set<String> allPackages() { return metadata.keySet(); }

    List<Profile> byBrand(String brand) {
        List<Profile> list = byBrand.get(brand);
        return list == null ? Collections.emptyList() : list;
    }

    Profile byId(String id) {
        return id == null ? null : byId.get(id);
    }

    PackageMeta meta(String pkg) {
        return pkg == null ? null : metadata.get(pkg);
    }

    char risk(String pkg) {
        PackageMeta m = meta(pkg);
        return m != null ? m.risk : OptimizationPolicy.RISK_CAUTION;
    }

    String category(String pkg) {
        PackageMeta m = meta(pkg);
        return m != null ? m.category : "";
    }

    String note(String pkg) {
        PackageMeta m = meta(pkg);
        return m != null ? m.note : "";
    }

    boolean containsPackage(String pkg) {
        if (pkg == null || OptimizationPolicy.isCoreOrProtected(pkg)) return false;
        for (Profile profile : profiles) {
            if (profile.contains(pkg)) return true;
        }
        return false;
    }

    /**
     * Returns CleanYourTV profiles matching this TV's system properties, ordered best-first.
     * Returns an empty list if the device's brand/model does not match any known profile.
     */
    List<Profile> matchProfiles(String manufacturer, String brand, String model,
                                String device, String product, Set<String> installedPackages) {
        boolean isC6k = OptimizationPolicy.tclC6k(safe(model), safe(device), safe(product));
        Set<String> brandCandidates = new HashSet<>();
        addBrandAliases(brandCandidates, manufacturer);
        addBrandAliases(brandCandidates, brand);
        addBrandAliases(brandCandidates, model);

        Set<String> modelTokens = new HashSet<>();
        addTokens(modelTokens, model);
        Set<String> deviceTokens = new HashSet<>();
        addTokens(deviceTokens, device);
        Set<String> productTokens = new HashSet<>();
        addTokens(productTokens, product);

        Set<String> modelFamilies = new HashSet<>();
        for (String tok : modelTokens) {
            String stripped = stripScreenSizePrefix(tok);
            if (stripped != null) modelFamilies.add(stripped);
        }

        List<Scored> matches = new ArrayList<>();
        for (Profile profile : profiles) {
            int score = 0;
            if (isC6k && TCL_C6K_ID.equals(profile.id)) score += 1000;

            boolean brandMatched = !profile.brandKey.isEmpty() && brandCandidates.contains(profile.brandKey);
            if (brandMatched) score += 100;

            int hwMatch = 0;
            for (String tok : deviceTokens) {
                if (profile.tokens.contains(tok)) hwMatch += tok.length() >= 4 ? 170 : 120;
            }
            for (String tok : productTokens) {
                if (profile.tokens.contains(tok)) hwMatch += tok.length() >= 4 ? 130 : 90;
            }
            for (String tok : modelTokens) {
                if (profile.tokens.contains(tok)) hwMatch += tok.length() >= 4 ? 150 : 95;
            }
            for (String fam : modelFamilies) {
                if (profile.familyTokens.contains(fam) || profile.tokens.contains(fam)) hwMatch += 90;
            }
            score += hwMatch;

            // Require either an exact C6K match, a brand match, or a strong hardware token match.
            if (score < 100) continue;

            // Tie-break within matching brand/models using installed package overlap when known.
            if (installedPackages != null && !installedPackages.isEmpty()) {
                int overlap = profile.installedCount(installedPackages);
                score += Math.min(40, overlap * 2);
            }
            matches.add(new Scored(profile, score));
        }

        Collections.sort(matches, new Comparator<Scored>() {
            @Override public int compare(Scored a, Scored b) {
                int cmp = Integer.compare(b.score, a.score);
                return cmp != 0 ? cmp : a.profile.tv.compareToIgnoreCase(b.profile.tv);
            }
        });
        List<Profile> out = new ArrayList<>(matches.size());
        for (Scored s : matches) out.add(s.profile);
        return out;
    }

    Profile bestMatch(String manufacturer, String brand, String model,
                      String device, String product, Set<String> installedPackages) {
        List<Profile> ranked = matchProfiles(manufacturer, brand, model, device, product, installedPackages);
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    private static final class Scored {
        final Profile profile;
        final int score;
        Scored(Profile profile, int score) { this.profile = profile; this.score = score; }
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static String normalizeBrand(String value) {
        if (value == null) return "";
        String lower = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        if (lower.isEmpty()) return "";
        if (lower.startsWith("amazon")) return "amazon";
        if (lower.startsWith("nvidia")) return "nvidia";
        if (lower.startsWith("anker") || lower.contains("nebula")) return "anker";
        if (lower.startsWith("onn")) return "onn";
        if (lower.startsWith("xiaomi") || lower.startsWith("redmi") || lower.equals("mi")) return "xiaomi";
        if (lower.startsWith("philips") || lower.equals("tpv") || lower.startsWith("tp vision")) return "philips";
        if (lower.startsWith("sony") || lower.contains("bravia")) return "sony";
        if (lower.startsWith("sber")) return "sber";
        if (lower.startsWith("yandex")) return "yandex";
        if (lower.startsWith("tcl")) return "tcl";
        if (lower.startsWith("ffalcon")) return "ffalcon";
        if (lower.startsWith("hisense")) return "hisense";
        if (lower.startsWith("google")) return "google";
        int space = lower.indexOf(' ');
        return space > 0 ? lower.substring(0, space) : lower;
    }

    private static void addBrandAliases(Set<String> out, String value) {
        if (value == null || value.trim().isEmpty()) return;
        String primary = normalizeBrand(value);
        if (!primary.isEmpty()) out.add(primary);
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.contains("tpv") || lower.contains("philips")) out.add("philips");
        if (lower.contains("redmi") || lower.contains("xiaomi")) {
            out.add("xiaomi");
            out.add("redmi");
        }
        if (lower.contains("tcl") || lower.contains("ffalcon")) {
            out.add("tcl");
            out.add("ffalcon");
        }
        if (lower.contains("skyworth") || lower.contains("coocaa")) {
            out.add("skyworth");
            out.add("coocaa");
        }
        if (lower.contains("amazon")) out.add("amazon");
        if (lower.contains("nvidia")) out.add("nvidia");
        if (lower.contains("bravia") || lower.contains("sony")) out.add("sony");
        if (lower.contains("onn")) out.add("onn");
    }

    private static void addTokens(Set<String> out, String text) {
        if (text == null || text.isEmpty()) return;
        String lower = text.toLowerCase(Locale.ROOT);
        // Keep compound hardware identifiers like bravia_vh2, g08_4k_gb, kd-55x80j.
        for (String chunk : lower.split("[^a-z0-9_-]+")) {
            String trimmed = chunk.replaceAll("^[_-]+|[_-]+$", "");
            if (isUsefulToken(trimmed)) out.add(trimmed);
            for (String sub : trimmed.split("[_-]+")) {
                if (isUsefulToken(sub)) out.add(sub);
            }
        }
    }

    private static boolean isUsefulToken(String token) {
        if (token == null || token.length() < 3) return false;
        if (NOISE_TOKENS.contains(token)) return false;
        // Skip pure 4-digit years like 2023 or pure small numbers.
        if (token.matches("[0-9]+")) return false;
        return true;
    }

    private static String stripScreenSizePrefix(String token) {
        if (token == null || token.length() < 5) return null;
        if (Character.isDigit(token.charAt(0)) && Character.isDigit(token.charAt(1))) {
            String rest = token.substring(2);
            boolean hasLetter = false;
            boolean hasDigit = false;
            for (int i = 0; i < rest.length(); i++) {
                char c = rest.charAt(i);
                if (c >= 'a' && c <= 'z') hasLetter = true;
                else if (c >= '0' && c <= '9') hasDigit = true;
            }
            if (rest.length() >= 3 && hasLetter && hasDigit) return rest;
        }
        return null;
    }
}
