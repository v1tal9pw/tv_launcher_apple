package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.AtomicFile;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Opt-in shell access; one package per confirmation, private backup before every change. */
public final class OptimizationActivity extends Activity {
    private static final String ACCESS_PREFS = "optimization_access";
    private static final String KEY_LOCAL = "local";
    private static final String KEY_PROFILE = "selected_profile";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile LocalOptimizationService remote;
    private volatile CleanYourTvCatalog catalog = CleanYourTvCatalog.empty();
    private volatile CleanYourTvCatalog.Profile activeProfile;
    private volatile boolean manualProfile;
    private boolean busy;
    private volatile boolean preferLocal;
    private volatile boolean closed;
    private boolean navigationSounds;
    private LinearLayout rows;
    private SharedPreferences journal;
    private SharedPreferences accessPrefs;
    private volatile JSONArray packages = new JSONArray();

    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(LauncherLocale.wrap(base)); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        navigationSounds = Config.load(this).navigationSounds;
        if (navigationSounds) NavSound.prepare(this);
        journal = getSharedPreferences("optimization_restore", MODE_PRIVATE);
        accessPrefs = getSharedPreferences(ACCESS_PREFS, MODE_PRIVATE);
        catalog = CleanYourTvCatalog.load(this);
        resolveProfile(Collections.emptySet());
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(0xFF161A23);
        rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(48), dp(24), dp(48), dp(24)); scroll.addView(rows); setContentView(scroll);
        preferLocal = accessPrefs.getBoolean(KEY_LOCAL, false);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        navigationSounds = Config.load(this).navigationSounds;
        if (navigationSounds) NavSound.prepare(this);
        if (remote != null) refresh(); else connect();
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        return NavSound.dispatchActivityKey(this, event, navigationSounds, () -> super.dispatchKeyEvent(event));
    }

    private void resolveProfile(Set<String> installed) {
        String savedId = accessPrefs.getString(KEY_PROFILE, "");
        if (!savedId.isEmpty()) {
            CleanYourTvCatalog.Profile saved = catalog.byId(savedId);
            if (saved != null) {
                activeProfile = saved;
                manualProfile = true;
                return;
            }
        }
        manualProfile = false;
        LocalOptimizationService service = remote;
        String manufacturer = service != null && !service.manufacturer().isEmpty()
                ? service.manufacturer() : Build.MANUFACTURER;
        String brand = service != null && !service.brand().isEmpty() ? service.brand() : Build.BRAND;
        String model = service != null && !service.model().isEmpty() ? service.model() : Build.MODEL;
        String device = service != null && !service.device().isEmpty() ? service.device() : Build.DEVICE;
        String product = service != null && !service.product().isEmpty() ? service.product() : Build.PRODUCT;
        activeProfile = catalog.bestMatch(manufacturer, brand, model, device, product, installed);
    }

    private List<CleanYourTvCatalog.Profile> suggestedProfiles() {
        LocalOptimizationService service = remote;
        String manufacturer = service != null && !service.manufacturer().isEmpty()
                ? service.manufacturer() : Build.MANUFACTURER;
        String brand = service != null && !service.brand().isEmpty() ? service.brand() : Build.BRAND;
        String model = service != null && !service.model().isEmpty() ? service.model() : Build.MODEL;
        String device = service != null && !service.device().isEmpty() ? service.device() : Build.DEVICE;
        String product = service != null && !service.product().isEmpty() ? service.product() : Build.PRODUCT;
        Set<String> installed = service != null ? service.installedPackages() : Collections.emptySet();
        return catalog.matchProfiles(manufacturer, brand, model, device, product, installed);
    }

    private void syncInventory() throws Exception {
        LocalOptimizationService service = remote;
        if (service == null) return;
        // First pass populates device props & installed packages if auto-matching hasn't resolved yet.
        JSONArray result = new JSONArray(service.inventory(activeProfile));
        if (!manualProfile) {
            CleanYourTvCatalog.Profile before = activeProfile;
            resolveProfile(service.installedPackages());
            if (activeProfile != before) {
                result = new JSONArray(service.inventory(activeProfile));
            }
        }
        packages = result;
    }

    private void connect() {
        if (preferLocal) {
            run(() -> {
                remote = new LocalOptimizationService(this);
                syncInventory();
            });
            return;
        }
        render();
    }

    private void localSetup() {
        new AlertDialog.Builder(this).setTitle(R.string.optimize_local_connect)
                .setMessage(R.string.optimize_local_setup)
                .setPositiveButton(R.string.optimize_local_connect, (d, w) -> run(() -> {
                    if (!"2000".equals(LocalAdbClient.run(this, "id -u")))
                        throw new IllegalStateException("ADB_USER_REQUIRED");
                    preferLocal = true;
                    remote = new LocalOptimizationService(this);
                    syncInventory();
                    accessPrefs.edit().putBoolean(KEY_LOCAL, true).apply();
                }))
                .setNeutralButton(R.string.optimize_open_settings, (d, w) ->
                        launch(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void closeLocalAdb() {
        run(() -> {
            try { LocalAdbClient.run(this, "settings put global adb_wifi_enabled 0; settings put global adb_enabled 0"); }
            catch (Exception ignored) { /* adbd may close its socket before replying. */ }
            Thread.sleep(600);
            if (LocalAdbClient.portOpen()) throw new IllegalStateException("ADB_PORT_STILL_OPEN");
            preferLocal = false; remote = null; packages = new JSONArray();
            accessPrefs.edit().putBoolean(KEY_LOCAL, false).apply();
        });
    }

    private void render() {
        if (closed || rows == null) return;
        rows.removeAllViews();
        text(getString(R.string.optimize_title), 26);
        text(getString(R.string.optimize_help_catalog, catalog.size(), catalog.brandCount()), 16);
        if (busy) text(getString(R.string.optimize_working), 16);
        button(getString(preferLocal ? R.string.optimize_local_connected : R.string.optimize_local_connect), "", this::localSetup);
        if (preferLocal) button(getString(R.string.optimize_local_close), "", this::closeLocalAdb);

        CleanYourTvCatalog.Profile current = activeProfile;
        String profileValue = current != null
                ? current.shortTitle() + (manualProfile ? "" : " (" + getString(R.string.optimize_auto_tag) + ")")
                : getString(R.string.optimize_profile_none);
        button(getString(R.string.optimize_select_tv), profileValue, this::chooseTvProfile);

        int availableCount = countSelectableCandidates();
        String componentsValue = remote != null && current != null
                ? getString(R.string.optimize_found_count, availableCount, current.packages.size()) : "";
        button(getString(R.string.optimize_profile), componentsValue, this::chooseCleanup);
        button(getString(R.string.optimize_refresh), "", this::refresh);

        int recordedCount = journal.getAll().size();
        String restoreValue = recordedCount > 0 ? String.valueOf(recordedCount) : "";
        button(getString(R.string.optimize_restore_all), restoreValue, this::restoreAll);

        if (current != null) {
            text(getString(R.string.optimize_profile_source_dynamic, current.displayTitle(), current.sourcePath()), 14);
        } else {
            text(getString(R.string.optimize_profile_source_empty, catalog.size(), catalog.brandCount()), 14);
        }
        if (remote != null && current != null && packages.length() == 0) {
            text(getString(R.string.optimize_no_candidates), 16);
        }
        text(getString(R.string.optimize_protected), 14);
        if (rows.getChildCount() > 2) rows.getChildAt(2).requestFocus();
    }

    private int countSelectableCandidates() {
        CleanYourTvCatalog.Profile current = activeProfile;
        if (current == null) return 0;
        int count = 0;
        for (int i = 0; i < packages.length(); i++) {
            JSONObject item = packages.optJSONObject(i);
            if (item == null) continue;
            String pkg = item.optString("package");
            if (QuickSettingsActions.SYSTEM_CLEANER.equals(pkg)) continue;
            int state = item.optInt("state", -1);
            if (!OptimizationPolicy.allowedInProfile(pkg, current) || (state != 0 && state != 1)
                    || journal.contains(pkg)) continue;
            count++;
        }
        return count;
    }

    private void text(String value, int size) {
        TextView label = new TextView(this); label.setText(value); label.setTextColor(0xFFE5E5EA);
        label.setTextSize(size); label.setPadding(dp(8), dp(12), dp(8), dp(12)); rows.addView(label);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void button(String label, String value, Runnable action) {
        SettingsRowView b = (SettingsRowView) getLayoutInflater().inflate(R.layout.optimization_action, rows, false);
        b.setText(label); b.setValue(value == null ? "" : value, true); b.setEnabled(!busy);
        b.setSoundEffectsEnabled(navigationSounds);
        b.setOnClickListener(v -> action.run()); rows.addView(b);
    }

    private void refresh() {
        if (remote == null) { localSetup(); return; }
        run(this::syncInventory);
    }

    private void chooseTvProfile() {
        if (catalog.size() == 0) {
            message(getString(R.string.optimize_no_candidates));
            return;
        }
        List<CleanYourTvCatalog.Profile> suggested = suggestedProfiles();
        int maxSuggested = Math.min(5, suggested.size());
        Set<String> installed = remote != null ? remote.installedPackages() : Collections.emptySet();

        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        for (int i = 0; i < maxSuggested; i++) {
            CleanYourTvCatalog.Profile p = suggested.get(i);
            items.add("★ " + formatProfileRow(p, installed));
            actions.add(() -> selectProfile(p, true));
        }
        items.add(getString(R.string.optimize_browse_brands, catalog.brandCount(), catalog.size()));
        actions.add(this::chooseBrand);

        if (manualProfile) {
            items.add(getString(R.string.optimize_auto_detect));
            actions.add(() -> selectProfile(null, false));
        }

        if (maxSuggested == 0 && !manualProfile) {
            chooseBrand();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.optimize_select_tv)
                .setItems(items.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseBrand() {
        List<String> brands = catalog.brands();
        if (brands.isEmpty()) return;
        String[] labels = new String[brands.size()];
        for (int i = 0; i < brands.size(); i++) {
            String b = brands.get(i);
            labels[i] = b + " (" + catalog.byBrand(b).size() + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.optimize_choose_brand, brands.size()))
                .setItems(labels, (dialog, which) -> chooseModelForBrand(brands.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseModelForBrand(String brand) {
        List<CleanYourTvCatalog.Profile> models = catalog.byBrand(brand);
        if (models.isEmpty()) return;
        Set<String> installed = remote != null ? remote.installedPackages() : Collections.emptySet();
        String[] labels = new String[models.size()];
        for (int i = 0; i < models.size(); i++) {
            labels[i] = formatProfileRow(models.get(i), installed);
        }
        new AlertDialog.Builder(this)
                .setTitle(brand + " (" + models.size() + ")")
                .setItems(labels, (dialog, which) -> selectProfile(models.get(which), true))
                .setNegativeButton(R.string.optimize_back_to_brands, (dialog, which) -> chooseBrand())
                .show();
    }

    private String formatProfileRow(CleanYourTvCatalog.Profile p, Set<String> installed) {
        StringBuilder sb = new StringBuilder(p.displayTitle());
        sb.append("\n").append(getString(R.string.optimize_profile_pkg_count, p.packages.size()));
        if (!installed.isEmpty()) {
            sb.append(" · ").append(getString(R.string.optimize_profile_installed_count, p.installedCount(installed)));
        }
        return sb.toString();
    }

    private void selectProfile(CleanYourTvCatalog.Profile chosen, boolean manual) {
        if (manual && chosen != null) {
            accessPrefs.edit().putString(KEY_PROFILE, chosen.id).apply();
            activeProfile = chosen;
            manualProfile = true;
        } else {
            accessPrefs.edit().remove(KEY_PROFILE).apply();
            manualProfile = false;
            Set<String> installed = remote != null ? remote.installedPackages() : Collections.emptySet();
            resolveProfile(installed);
        }
        if (remote != null) {
            run(this::syncInventory);
        } else {
            render();
        }
    }

    private static final class Candidate {
        final String pkg;
        final String appLabel;
        final int riskOrder;

        Candidate(String pkg, String appLabel, int riskOrder) {
            this.pkg = pkg;
            this.appLabel = appLabel;
            this.riskOrder = riskOrder;
        }
    }

    private String guidanceText(String pkg) {
        char risk = catalog.risk(pkg);
        String badge = getString(OptimizationPolicy.riskLabelRes(risk));
        int exact = OptimizationPolicy.exactGuidance(pkg);
        int descRes = exact != R.string.optimize_hint_unknown
                ? exact
                : OptimizationPolicy.categoryGuidance(catalog.category(pkg));
        if (descRes == R.string.optimize_hint_unknown) {
            descRes = OptimizationPolicy.guidance(pkg);
        }
        String desc = getString(descRes);
        String note = catalog.note(pkg);
        if (exact == R.string.optimize_hint_unknown && !note.isEmpty()) {
            return badge + " · " + desc + " (" + note + ")";
        }
        return badge + " · " + desc;
    }

    private void chooseCleanup() {
        if (remote == null) { localSetup(); return; }
        CleanYourTvCatalog.Profile current = activeProfile;
        if (current == null) {
            chooseTvProfile();
            return;
        }
        List<Candidate> candidates = new ArrayList<>();
        PackageManager pm = getPackageManager();
        for (int i = 0; i < packages.length(); i++) {
            JSONObject item = packages.optJSONObject(i);
            if (item == null) continue;
            String pkg = item.optString("package");
            if (QuickSettingsActions.SYSTEM_CLEANER.equals(pkg)) continue;
            int state = item.optInt("state", -1);
            if (!OptimizationPolicy.allowedInProfile(pkg, current) || (state != 0 && state != 1)
                    || journal.contains(pkg)) continue;
            String label = pkg;
            try { label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
            catch (PackageManager.NameNotFoundException ignored) { }
            candidates.add(new Candidate(pkg, label, OptimizationPolicy.riskOrder(catalog.risk(pkg))));
        }
        if (candidates.isEmpty()) { message(getString(R.string.optimize_no_candidates)); return; }
        Collections.sort(candidates, (a, b) -> {
            int cmp = Integer.compare(a.riskOrder, b.riskOrder);
            if (cmp != 0) return cmp;
            cmp = a.appLabel.compareToIgnoreCase(b.appLabel);
            return cmp != 0 ? cmp : a.pkg.compareTo(b.pkg);
        });
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            String header = c.appLabel.equals(c.pkg) ? c.pkg : c.appLabel + " (" + c.pkg + ")";
            labels[i] = header + "\n" + guidanceText(c.pkg);
        }
        boolean[] checked = new boolean[candidates.size()];
        new AlertDialog.Builder(this).setTitle(current.shortTitle())
                .setMultiChoiceItems(labels, checked,
                        (dialog, index, value) -> checked[index] = value)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.optimize_apply_selected, (dialog, which) -> {
                    List<String> selected = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(candidates.get(i).pkg);
                    if (selected.isEmpty()) return;
                    StringBuilder summary = new StringBuilder(getString(R.string.optimize_batch_warning_catalog));
                    for (String pkg : selected) {
                        summary.append("\n\n").append(pkg).append("\n").append(guidanceText(pkg));
                    }
                    new AlertDialog.Builder(this).setTitle(R.string.optimize_apply_selected)
                            .setMessage(summary.toString())
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok, (d, w) -> run(() -> {
                                for (String pkg : selected) {
                                    if (closed) break;
                                    changePackage(pkg, false, current);
                                }
                                syncInventory();
                                runOnUiThread(() -> message(getString(R.string.optimize_complete)));
                            })).show();
                }).show();
    }

    private void restoreAll() {
        if (remote == null) { localSetup(); return; }
        List<String> recorded = new ArrayList<>(journal.getAll().keySet());
        if (recorded.isEmpty()) { message(getString(R.string.optimize_nothing_to_restore)); return; }
        new AlertDialog.Builder(this).setTitle(R.string.optimize_restore_all)
                .setMessage(getString(R.string.optimize_restore_help) + "\n\n"
                        + android.text.TextUtils.join("\n", recorded))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> run(() -> {
                    for (String pkg : recorded) {
                        if (closed) break;
                        changePackage(pkg, true, activeProfile);
                    }
                    syncInventory();
                    runOnUiThread(() -> message(getString(R.string.optimize_complete)));
                })).show();
    }

    private void changePackage(String pkg, boolean restore, CleanYourTvCatalog.Profile profile) throws Exception {
        if (closed) return;
        LocalOptimizationService service = remote;
        if (service == null) throw new IllegalStateException("ACCESS_LOST");
        if (restore) {
            service.restore(pkg, journal.getInt(pkg, -1));
            if (!journal.edit().remove(pkg).commit()) throw new IllegalStateException("JOURNAL_WRITE_FAILED");
            return;
        }
        String backup = service.prepare(pkg, profile);
        if (closed) return;
        JSONObject data = new JSONObject(backup);
        File directory = new File(getFilesDir(), "optimization-backups");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("BACKUP_FAILED");
        AtomicFile file = new AtomicFile(new File(directory, pkg + ".json"));
        FileOutputStream out = file.startWrite();
        try { out.write(backup.getBytes(StandardCharsets.UTF_8)); file.finishWrite(out); }
        catch (Exception e) { file.failWrite(out); throw e; }
        if (closed) return;
        if (!journal.edit().putInt(pkg, data.getInt("state")).commit())
            throw new IllegalStateException("BACKUP_FAILED");
        try {
            service.freeze(pkg, profile);
        } catch (Exception e) {
            journal.edit().remove(pkg).commit();
            throw e;
        }
    }

    private interface Work { void execute() throws Exception; }

    private void run(Work action) {
        if (busy) return; busy = true; render();
        worker.execute(() -> {
            String error = null;
            try { action.execute(); } catch (Exception e) {
                error = e.getMessage() == null ? "OPERATION_FAILED" : e.getMessage();
                try { if (remote != null) syncInventory(); }
                catch (Exception ignored) { remote = null; packages = new JSONArray(); }
            }
            String result = error;
            runOnUiThread(() -> {
                busy = false; if (closed) return; render();
                if (result != null) message(getString(R.string.optimize_failed) + "\n" + describeError(result));
            });
        });
    }

    private String describeError(String code) {
        if ("SETUPWRAITH_OWNS_WIFI".equals(code)) return getString(R.string.optimize_err_setupwraith_wifi);
        if ("PROTECTED_TV_INPUT_HARDWARE".equals(code)) return getString(R.string.optimize_err_tv_input);
        if ("PROTECTED_SETTINGS_HANDLER".equals(code)) return getString(R.string.optimize_err_settings_handler);
        if ("PROTECTED_INPUT_HANDLER".equals(code)) return getString(R.string.optimize_err_input_handler);
        if ("SET_DEFAULT_HOME_FIRST".equals(code)) return getString(R.string.optimize_err_home_default);
        if ("BOARD_REQUIRES_MANUAL_SETUP".equals(code)) return getString(R.string.optimize_err_cvte_board);
        return code;
    }

    private void launch(Intent intent) {
        try { startActivity(intent); } catch (RuntimeException e) { message(getString(R.string.not_available)); }
    }

    private void message(String value) {
        if (!closed) new AlertDialog.Builder(this).setMessage(value).setPositiveButton(android.R.string.ok, null).show();
    }

    @Override protected void onDestroy() {
        closed = true;
        worker.shutdown();
        super.onDestroy();
    }
}
