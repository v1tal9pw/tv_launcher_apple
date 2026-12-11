package com.gathin.tvhome;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class CleanYourTvCatalogTest {

    private static CleanYourTvCatalog loadAssetCatalog() throws Exception {
        File asset = new File("src/main/assets/" + CleanYourTvCatalog.ASSET_NAME);
        if (!asset.isFile()) {
            asset = new File("app/src/main/assets/" + CleanYourTvCatalog.ASSET_NAME);
        }
        assertTrue("Catalog asset missing: " + asset.getAbsolutePath(), asset.isFile());
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(asset), StandardCharsets.UTF_8))) {
            return CleanYourTvCatalog.parse(reader);
        }
    }

    @Test public void catalogContainsAllCleanYourTvProfilesAndNoCorePackages() throws Exception {
        CleanYourTvCatalog catalog = loadAssetCatalog();
        assertTrue("Expected >= 340 profiles, got " + catalog.size(), catalog.size() >= 340);
        assertTrue("Expected >= 90 brands, got " + catalog.brandCount(), catalog.brandCount() >= 90);

        CleanYourTvCatalog.Profile c6k = catalog.byId(CleanYourTvCatalog.TCL_C6K_ID);
        assertNotNull("TCL C6K profile must exist", c6k);
        assertEquals(27, c6k.packages.size());
        for (String pkg : OptimizationPolicy.TCL_C6K_PACKAGES) {
            assertTrue("Missing TCL C6K pkg: " + pkg, c6k.contains(pkg));
        }

        assertNotNull(catalog.byId("sony-bravia-4k-vh2"));
        assertNotNull(catalog.byId("nvidia-shield-tv-pro-2019"));
        assertNotNull(catalog.byId("google-chromecast-gtv-4k"));
        assertNotNull(catalog.byId("philips-55oled707"));
        assertNotNull(catalog.byId("hisense-u75-hengshan"));

        for (CleanYourTvCatalog.Profile profile : catalog.profiles()) {
            assertFalse("Empty profile: " + profile.id, profile.packages.isEmpty());
            for (String pkg : profile.packages) {
                assertFalse("Core/protected package leaked into " + profile.id + ": " + pkg,
                        OptimizationPolicy.isCoreOrProtected(pkg));
            }
        }
    }

    @Test public void autoMatchFindsExactDeviceProfiles() throws Exception {
        CleanYourTvCatalog catalog = loadAssetCatalog();

        CleanYourTvCatalog.Profile tcl = catalog.bestMatch(
                "TCL", "TCL", "Smart TV Pro", "G08", "G08_4K_GB", Collections.emptySet());
        assertNotNull(tcl);
        assertEquals(CleanYourTvCatalog.TCL_C6K_ID, tcl.id);

        CleanYourTvCatalog.Profile sony = catalog.bestMatch(
                "Sony", "Sony", "BRAVIA 4K VH2", "BRAVIA_VH2", "BRAVIA_VH2_EU", Collections.emptySet());
        assertNotNull(sony);
        assertEquals("sony-bravia-4k-vh2", sony.id);

        CleanYourTvCatalog.Profile shield = catalog.bestMatch(
                "NVIDIA", "NVIDIA", "SHIELD Android TV", "mdarcy", "mdarcy", Collections.emptySet());
        assertNotNull(shield);
        assertEquals("nvidia-shield-tv-pro-2019", shield.id);

        CleanYourTvCatalog.Profile emulator = catalog.bestMatch(
                "Google", "generic", "sdk_google_atv_x86", "generic_x86", "sdk_atv", Collections.emptySet());
        // Generic emulator must not blindly select a TCL/Sony profile; Google brand may match Google devices,
        // while an unknown manufacturer/brand must return no auto-match.
        CleanYourTvCatalog.Profile unknown = catalog.bestMatch(
                "UnknownCorp", "Unknown", "CustomBox", "custom_dev", "custom_prod", Collections.emptySet());
        assertNull("Unknown device must not auto-match", unknown);
        if (emulator != null) {
            assertEquals("Google", emulator.brand);
        }
    }

    @Test public void installedPackagesHelpDisambiguateWithinBrand() throws Exception {
        CleanYourTvCatalog catalog = loadAssetCatalog();
        CleanYourTvCatalog.Profile target = catalog.byId("philips-55oled707");
        assertNotNull(target);
        Set<String> installed = new HashSet<>(target.packages);
        List<CleanYourTvCatalog.Profile> ranked = catalog.matchProfiles(
                "TPV", "Philips", "55OLED707", "unknown", "unknown", installed);
        assertFalse(ranked.isEmpty());
        assertEquals("philips-55oled707", ranked.get(0).id);
    }

    @Test public void runtimeSafetyGuardsProtectCoreWifiInputsAndHandlers() {
        assertTrue(OptimizationPolicy.isCoreOrProtected("android"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("android.ext.services"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.android.permissioncontroller"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.google.android.overlay.modules.ext.services"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.cltv.mal"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.mediatek.tis"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.google.android.gms"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.android.vending"));
        assertTrue(OptimizationPolicy.isCoreOrProtected("com.gathin.tvhome"));
        assertFalse(OptimizationPolicy.isCoreOrProtected("com.android.providers.calendar"));
        assertFalse(OptimizationPolicy.isCoreOrProtected("com.android.providers.contacts"));

        // Wi-Fi setupwraith guard
        assertTrue(OptimizationPolicy.setupwraithOwnsWifi(""));
        assertTrue(OptimizationPolicy.setupwraithOwnsWifi("cname=com.google.android.tungsten.setupwraith"));
        assertFalse(OptimizationPolicy.setupwraithOwnsWifi("cname=android.uid.system"));

        // TV_INPUT_HARDWARE guard
        assertTrue(OptimizationPolicy.requestsTvInputHardware(""));
        assertTrue(OptimizationPolicy.requestsTvInputHardware(
                "requested permissions:\n  android.permission.TV_INPUT_HARDWARE\ninstall permissions:\n"));
        assertFalse(OptimizationPolicy.requestsTvInputHardware(
                "requested permissions:\n  android.permission.INTERNET\ninstall permissions:\n"));
        assertFalse(OptimizationPolicy.requestsTvInputHardware(
                "Packages:\n  Package [com.example.stub]\n    User 0: ceDataInode=1 installed=true enabled=0\n"));

        // Sole handler & HOME claims
        assertTrue(OptimizationPolicy.isSoleHandler("priority=0\n  com.android.tv.settings/.MainSettings\n",
                "com.android.tv.settings"));
        assertFalse(OptimizationPolicy.isSoleHandler(
                "  com.android.tv.settings/.Main\n  com.vendor.settings/.Main\n", "com.android.tv.settings"));
        assertTrue(OptimizationPolicy.claimsHome("  com.vendor.home/.HomeActivity\n", "com.vendor.home"));
        assertFalse(OptimizationPolicy.claimsHome("  com.gathin.tvhome/.MainActivity\n", "com.vendor.home"));
    }

    @Test public void everyCatalogPackageHasValidRiskAndLocalizedCategory() throws Exception {
        CleanYourTvCatalog catalog = loadAssetCatalog();
        Set<String> allPackages = catalog.allPackages();
        assertTrue("Expected >= 1490 packages, got " + allPackages.size(), allPackages.size() >= 1490);

        int safe = 0;
        int optional = 0;
        int caution = 0;
        for (String pkg : allPackages) {
            char risk = catalog.risk(pkg);
            assertTrue("Invalid risk '" + risk + "' for " + pkg,
                    risk == OptimizationPolicy.RISK_SAFE
                            || risk == OptimizationPolicy.RISK_OPTIONAL
                            || risk == OptimizationPolicy.RISK_CAUTION);
            if (risk == OptimizationPolicy.RISK_SAFE) safe++;
            else if (risk == OptimizationPolicy.RISK_OPTIONAL) optional++;
            else caution++;

            String category = catalog.category(pkg);
            assertFalse("Missing category for " + pkg, category.isEmpty());
            assertNotEquals("Unmapped category '" + category + "' for " + pkg,
                    R.string.optimize_hint_unknown, OptimizationPolicy.categoryGuidance(category));
        }
        assertTrue("Expected safe packages", safe > 200);
        assertTrue("Expected optional packages", optional > 500);
        assertTrue("Expected caution packages", caution > 100);

        assertTrue(OptimizationPolicy.riskOrder(OptimizationPolicy.RISK_SAFE)
                < OptimizationPolicy.riskOrder(OptimizationPolicy.RISK_OPTIONAL));
        assertTrue(OptimizationPolicy.riskOrder(OptimizationPolicy.RISK_OPTIONAL)
                < OptimizationPolicy.riskOrder(OptimizationPolicy.RISK_CAUTION));

        assertEquals(OptimizationPolicy.RISK_SAFE, catalog.risk("com.tcl.logkit"));
        assertEquals(OptimizationPolicy.RISK_SAFE, catalog.risk("com.android.adservices.api"));
        assertEquals(OptimizationPolicy.RISK_SAFE, catalog.risk("android.autoinstalls.config.sony.bravia"));
        assertEquals(OptimizationPolicy.RISK_OPTIONAL, catalog.risk("com.google.android.katniss"));
        assertEquals(OptimizationPolicy.RISK_OPTIONAL, catalog.risk("com.netflix.ninja"));
        assertEquals(OptimizationPolicy.RISK_OPTIONAL, catalog.risk("com.google.android.apps.mediashell"));
        assertEquals(OptimizationPolicy.RISK_CAUTION, catalog.risk("com.google.android.tungsten.setupwraith"));
        assertEquals(OptimizationPolicy.RISK_CAUTION, catalog.risk("com.google.android.apps.tv.launcherx"));
        assertEquals(OptimizationPolicy.RISK_CAUTION, catalog.risk("com.tcl.UpdatePeripheral"));
        assertEquals(OptimizationPolicy.RISK_CAUTION, catalog.risk("com.cvte.tv.fac.menu"));
    }
}
