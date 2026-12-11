package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class SettingsBackupTest {
    @Test public void importedTypesMustMatchReadersEvenOnAFreshInstall() {
        assertTrue(SettingsBackup.validPreference(false, "columns", 5));
        assertFalse(SettingsBackup.validPreference(false, "columns", "5"));
        assertFalse(SettingsBackup.validPreference(false, "columns", 5L));
        assertFalse(SettingsBackup.validPreference(false, "columns", 5.0f));
        assertFalse(SettingsBackup.validPreference(false, "animations", "true"));
        assertTrue(SettingsBackup.validPreference(false, "animations", true));
        assertFalse(SettingsBackup.validPreference(true, "remote_panel_key", "82"));
        assertFalse(SettingsBackup.validPreference(true, "remote_taps", true));
        assertTrue(SettingsBackup.validPreference(true, "remote_taps", "{}"));
        assertTrue(SettingsBackup.validPreference(false, "dock_opacity", 30));
    }

    @Test public void invalidRangesAndUnknownKeysAreRejected() {
        assertFalse(SettingsBackup.validPreference(false, "columns", 3));
        assertFalse(SettingsBackup.validPreference(false, "columns", 8));
        assertFalse(SettingsBackup.validPreference(false, "rows_below_dock", -1));
        assertFalse(SettingsBackup.validPreference(true, "weather_size", 25));
        assertFalse(SettingsBackup.validPreference(true, "dock_opacity", 101));
        assertFalse(SettingsBackup.validPreference(true, "open_on_start_network_wait", 601));
        assertFalse(SettingsBackup.validPreference(true, "latitude", "NaN"));
        assertFalse(SettingsBackup.validPreference(true, "longitude", "181"));
        assertTrue(SettingsBackup.validPreference(true, "latitude", ""));
        assertTrue(SettingsBackup.validPreference(true, "longitude", "-180"));
        assertFalse(SettingsBackup.validPreference(true, "wallpaper_order", "invalid"));
        assertFalse(SettingsBackup.validPreference(true, "glow_style", "invalid"));
        assertFalse(SettingsBackup.validPreference(false, "unknown", 1));
        assertFalse(SettingsBackup.validPreference(false, "weather_enabled", true));
    }

    @Test public void restoringDoesNotReplaceRevisionOrNetworkCache() {
        assertTrue(SettingsBackup.isTransientKey("settings_revision"));
        assertTrue(SettingsBackup.isTransientKey("calendar_last_attempt"));
        assertTrue(SettingsBackup.isTransientKey("release_api_body"));
        assertTrue(SettingsBackup.isTransientKey("weather_city_locale_key"));
        assertTrue(SettingsBackup.isTransientKey("weather_city_localized"));
        assertFalse(SettingsBackup.isTransientKey("weather_city"));
    }
}
