package com.gathin.tvhome;

import org.junit.Test;

import java.util.Arrays;
import java.util.Set;

import static org.junit.Assert.*;

public class VpnAutomationTest {

    @Test public void incyProfileUsesSeparateConnectAndDisconnectBroadcasts() {
        VpnAutomation.ClientProfile incy = VpnAutomation.profileForPackage("llc.itdev.incy");
        assertNotNull(incy);
        assertEquals("INCY", incy.displayName);
        assertEquals(VpnAutomation.Mode.SEPARATE, incy.mode);
        assertTrue(incy.supportsBackground());
        assertNotNull(incy.start);
        assertNotNull(incy.stop);

        assertEquals(
                "am broadcast -a llc.itdev.incy.CONNECT -p llc.itdev.incy "
                        + "-n llc.itdev.incy/llc.itdev.incy.receiver.VpnIntentReceiver --include-stopped-packages",
                VpnAutomation.buildShellCommand(incy.start));
        assertEquals(
                "am broadcast -a llc.itdev.incy.DISCONNECT -p llc.itdev.incy "
                        + "-n llc.itdev.incy/llc.itdev.incy.receiver.VpnIntentReceiver --include-stopped-packages",
                VpnAutomation.buildShellCommand(incy.stop));
    }

    @Test public void widgetToggleAndShortcutClientsBuildValidShellCommands() {
        for (String pkg : new String[]{
                "com.v2ray.ang", "com.v2ray.ang.fdroid", "com.v2raytun.android",
                "com.happproxy", "su.happ.proxyutility", "dev.hexasoftware.v2box",
                "xyz.zarazaex.olc", "xyz.zarazaex.olc.fdroid"}) {
            VpnAutomation.ClientProfile profile = VpnAutomation.profileForPackage(pkg);
            assertNotNull("Missing profile: " + pkg, profile);
            assertEquals(VpnAutomation.Mode.TOGGLE, profile.mode);
            assertTrue(profile.supportsBackground());
            String cmd = VpnAutomation.buildShellCommand(profile.start);
            assertNotNull(cmd);
            assertTrue(cmd.startsWith("am broadcast -a "));
            assertTrue(cmd.contains("--include-stopped-packages"));
        }

        VpnAutomation.ClientProfile neko = VpnAutomation.profileForPackage("moe.nb4a");
        assertNotNull(neko);
        assertEquals(VpnAutomation.Mode.SEPARATE, neko.mode);
        assertEquals("am start -n moe.nb4a/io.nekohasekai.sagernet.ui.QuickEnableShortcut",
                VpnAutomation.buildShellCommand(neko.start));
        assertEquals("am start -n moe.nb4a/io.nekohasekai.sagernet.ui.QuickDisableShortcut",
                VpnAutomation.buildShellCommand(neko.stop));

        VpnAutomation.ClientProfile flclash = VpnAutomation.profileForPackage("com.follow.clash");
        assertNotNull(flclash);
        assertEquals(VpnAutomation.Mode.SEPARATE, flclash.mode);
        assertTrue(VpnAutomation.buildShellCommand(flclash.start).contains("--activity-multiple-task"));
    }

    @Test public void shellCommandRejectsUnsafeTokens() {
        VpnAutomation.CommandSpec bad = new VpnAutomation.CommandSpec(
                VpnAutomation.CommandKind.BROADCAST, "a; rm -rf /", "pkg", "pkg/.Rec;id", false);
        assertNull(VpnAutomation.buildShellCommand(bad));
    }

    @Test public void packageListRoundTripsAndFiltersInvalidEntries() {
        String serialized = VpnAutomation.serializePackageList(Arrays.asList(
                "com.google.android.youtube.tv",
                "  com.liskovsoft.smarttubetv.beta ",
                "com.google.android.youtube.tv",
                "not a package!",
                ""));
        assertEquals("com.google.android.youtube.tv,com.liskovsoft.smarttubetv.beta", serialized);

        Set<String> parsed = VpnAutomation.parsePackageList(serialized + ",bad;pkg");
        assertEquals(2, parsed.size());
        assertTrue(parsed.contains("com.google.android.youtube.tv"));
        assertTrue(parsed.contains("com.liskovsoft.smarttubetv.beta"));
    }

    @Test public void ignoreFilterSkipsSystemUiAndOwnVpnClient() {
        assertTrue(VpnAutomation.shouldIgnorePackage(null, "llc.itdev.incy"));
        assertTrue(VpnAutomation.shouldIgnorePackage("", "llc.itdev.incy"));
        assertTrue(VpnAutomation.shouldIgnorePackage("android", "llc.itdev.incy"));
        assertTrue(VpnAutomation.shouldIgnorePackage("com.android.systemui", "llc.itdev.incy"));
        assertTrue(VpnAutomation.shouldIgnorePackage("llc.itdev.incy", "llc.itdev.incy"));
        assertFalse(VpnAutomation.shouldIgnorePackage("com.google.android.youtube.tv", "llc.itdev.incy"));
        assertFalse(VpnAutomation.shouldIgnorePackage("com.gathin.tvhome", "llc.itdev.incy"));
    }

    @Test public void settingsBackupValidatesVpnAutomationKeys() {
        assertTrue(SettingsBackup.validPreference(true, VpnAutomation.KEY_ENABLED, Boolean.TRUE));
        assertFalse(SettingsBackup.validPreference(true, VpnAutomation.KEY_ENABLED, "true"));
        assertTrue(SettingsBackup.validPreference(true, VpnAutomation.KEY_DISCONNECT, Boolean.FALSE));
        assertTrue(SettingsBackup.validPreference(true, VpnAutomation.KEY_CLIENT, "llc.itdev.incy"));
        assertTrue(SettingsBackup.validPreference(true, VpnAutomation.KEY_APPS, "com.google.android.youtube.tv"));
        assertFalse(SettingsBackup.validPreference(true, VpnAutomation.KEY_APPS, 123));
    }
}
