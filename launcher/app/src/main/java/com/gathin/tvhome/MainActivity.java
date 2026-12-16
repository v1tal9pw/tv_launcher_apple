package com.gathin.tvhome;

import android.content.pm.ResolveInfo;
import android.graphics.LinearGradient;
import android.os.Build;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.ViewTreeObserver;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatPropertyCompat;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import java.io.File;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.animation.Animator;
import android.animation.ArgbEvaluator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.widget.EditText;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.Context;
import android.content.res.Resources;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * tvOS-inspired home: a glass dock, an expanding app grid, folders, and app-colour focus lighting.
 */
public class MainActivity extends Activity implements AppAdapter.TileListener {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }


    static final String ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS";
    private Config integrationConfig;
    private IntegrationController integration;
    private long settingsRevision;
    private String liveTvInputId, inputUriScheme, sourcePanelExtra;
    private List<String> inputSources;
    private boolean coocaaSources, inputsConnectedOnly;
    static final String ACTION_QUICK_SETTINGS = "com.gathin.tvhome.action.QUICK_SETTINGS";
    static final String EXTRA_QUICK_FOCUS = "com.gathin.tvhome.extra.QUICK_FOCUS";
    static volatile boolean remotePanelForeground;
    private static MainActivity foregroundInstance;
    private static final int LAUNCHER_SETTINGS_REQUEST = 42;

    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    private static final long MINUTE_MS = 60_000L;
    private static final long STATS_MS = 10_000L;
    private static final long TIME_VALID_AFTER_MS = 1_735_689_600_000L;
    private View clockBlock;
    private View hero;
    private TextView heroMeta;
    private LinearLayout heroDots;
    private ImageView heroArt;
    private boolean cinematic, ambientEnabled, tileGlowEnabled, started, pillsShown;
    private float glowAlpha = 1f;
    private float tileGlowAlpha = 1f;
    private String glowStyle = Config.GLOW_RADIAL;
    private CharSequence wifiLabel;
    private int wifiIcon;
    private int glassAccent;
    private float HERO_ART_ALPHA = .5f;
    private final Map<String, Bitmap> heroArtCache = new HashMap<>();
    private String heroArtKey;
    private List<RaceWeekend.Race> raceCalendar;
    private View racePanel;
    private TextView raceKicker, raceHeadline, raceSessions;
    private View btnLibraryTop;
    private boolean libraryFromTopBar;
    private long idleClockMs;
    private ContinueWatchingView continueShelf;
    private boolean continueEnabled, restoreContinueFocus, continueShelfFits;
    private ImageView continueBackdrop, continueBackdropPrev;
    private View continueScrim;
    private Bitmap continueBackdropBlurred;
    private String continueBackdropKey;
    private int continueBackdropRequest;
    private Map<Integer, String> mappedAppKeys = Collections.emptyMap(), mappedHoldAppKeys = Collections.emptyMap(),
            mappedAppScancodes = Collections.emptyMap();
    private final Runnable showIdleClock = this::openIdleClock;
    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateClockVisibility();
            raceCalendar = Config.load(MainActivity.this).raceCalendar;
            updateRace();
        }
    };
    private String liveTvPkg;
    private String liveTvAction;
    private String inputAction;
    private String sourcePanelService;
    private String sourcePanelAction;

    private AppAdapter adapter;
    private RecyclerView grid;
    private AppAdapter homeAdapter;
    private AppAdapter preparedFolderAdapter;
    private RecyclerView homeGrid, folderGrid;
    private View homeGridHost, folderGridHost;
    private FrameLayout root;
    /** The theme's picture, its rotating collection, or the bundled Aurora (Launcher settings). */
    private WallpaperPlayer wallpaperPlayer;
    private HeaderGlass headerGlass;
    private GlassView glass;
    private ImageView ambient;
    private TextView heroName;
    /** Glow colour on screen, and the one a running cross-fade is heading to. */
    private int ambientColor = -1, ambientTarget = -1;
    /** Advanced effects blend the glow from one app's colour to the next instead of dipping it. */
    private ValueAnimator ambientAnimator;
    /** Top-shelf title a running cross-fade is heading to; the old one stays on screen until it ends. */
    private String heroLabel;
    private boolean heroShown;
    private TextView greeting;
    /** greeting_name: said after the greeting, which is shown in capitals. */
    private String greetingName = "";
    private int greetingColor;
    /** System info under the clock (show_stats, or Launcher settings). Off: the line is gone and nothing is read. */
    private TextView stats;
    private boolean showStats;
    /** Current weather line under the clock. Populated by WeatherFetcher when a city is configured. */
    private WeatherFetcher weatherFetcher;
    private View btnInputs, btnSettings;
    private TextView btnWifi;
    private QuickSettingsPanel quickSettings;
    private QuickSettingsPanel cachedQuickPanel;
    private final Runnable prewarmQuickPanel = this::prewarmQuickSettings;
    private final Rect tileRect = new Rect();
    private boolean resumeQuickSettings;
    private boolean quickSettingsWasOpenOnPause;
    private long quickLaunchAt;
    private final Runnable cancelStaleQuickResume = () -> {
        if (resumeQuickSettings && !hasWindowFocus()) resumeQuickSettings = false;
    };
    private int quickSettingsFocus = R.id.quickAllSettings;
    private boolean openInputsAfterPanel;
    private boolean quickSettingsAwaitingLayout;
    private TextView shamsiDate;
    private boolean shamsi;
    private String vpnApp;
    private float glassTargetX, glassTargetY;
    private boolean glassShown;
    // Static so they survive the activity being destroyed while another app is open (low-memory TVs,
    // or Developer options → "Don't keep activities"); they only reset when the process dies.
    private static int lastFocused = 0;
    /** App of the last focused tile, so focus follows it when the app list changes. */
    private static String lastFocusedKey;
    private float density;
    private PopupWindow tileMenu;
    private boolean restoreMenuFocus = true;
    private boolean menuReleaseGuard;
    private String movingKey;
    private List<String> moveSnapshot;
    private HomeLayout savingLayout;
    private MoveIndicator moveIndicator;
    private HomeLayoutStore layoutStore;
    private DockDecoration dockDecoration;
    private View topBar, gridHost, folderPanel;
    private TextView folderTitle;
    private FolderTransition folderMotion;
    private View folderBackdrop;
    private boolean expanded;
    private boolean gridTransition;
    private int gridTransitionRequest;
    private ValueAnimator gridSlide;
    private String folderReturnKey;
    private AlertDialog editDialog;
    private int rowsBelowDock;
    private boolean savingOrderNow, paused = true, refreshPending;
    private int focusRequest;
    private String requestedFocusKey;
    private boolean confirmDown;
    private int moveAnimationRequest;
    /** Scroll during a reorder is viewport movement, not part of the neighbouring tiles' animation. */
    private int moveScrollX, moveScrollY;
    /** Module cards (res/values/config.xml, module_cards): discovered on resume, shown only after the owner's Show. */
    private boolean moduleCards;
    /** Calmer motion for weak GPUs (config.xml, reduced_motion): stiff spring, short fades, no replay. */
    private boolean reducedMotion;
    /** Launcher settings: Animations off jumps every transition to its end; advanced effects add lift and colour blends. */
    private boolean animations, advancedEffects;
    /** Hebrew mirrors the app grid and the header buttons (values-iw/bools.xml). */
    private boolean rtlAppGrid, rtlMenuBar;
    private boolean navigationSounds;
    private boolean wasStopped;
    /** config settings_key_keycodes / settings_key_panel, so the Settings button works on Home without the helper. */
    private int[] settingsKeycodes = new int[0];
    private boolean settingsKeyPanel;
    /** App Library (config.xml app_library, or Launcher settings): the pill after the last row, and its shelf. */
    private boolean appLibraryEnabled;
    private AppLibraryDialog appLibrary;
    /**
     * Focus is on its way to the App Library pill: it takes focus a frame later, and keys queued meanwhile
     * (a held or repeated Down) must count from the pill, not from the tile Android still shows focused.
     */
    private boolean libraryRequested;
    /** Festive skin from the theme (see Festival); applied while it is active today. */
    private Festival festival = Festival.NONE;
    private boolean festive;
    private DiyaDrawable diya;
    private BellDrawable bell;
    private MarigoldDrawable marigold;
    /** The day the petal shower last played, so it greets the first Home of each day only. */
    private static LocalDate lastPetalShower;
    /** hidden_apps as the adapter sees them (config.xml or a theme's config.json): a hidden app gets no card either. */
    private Set<String> hiddenApps = Collections.emptySet();
    private List<Cards.Card> cards = Collections.emptyList();
    /** The grid has been laid out and focused since the last resume; the card prompt waits for this. */
    private boolean tilesReady;
    private Dialog cardPrompt;
    /** Set when a decision could not be saved: no more prompts until the next resume, instead of asking in a loop. */
    private boolean promptsPaused;
    /** The Inputs or Module cards dropdown while one is open, so onPause can close it. */
    private PopupWindow openPopup;
    /**
     * Home was only paused since it was last shown: Android TV opens Wi-Fi and its other settings pages as a
     * side panel over Home. Closing the panel then keeps Home as it was, a focused header button included.
     */
    private boolean onlyPaused;
    /** The tiles have been built at least once by this activity; see tilesOutdated(). */
    private boolean tilesLoaded;
    /** PackageManager's change counter when the tiles were last built. */
    private int packageSequence;
    /** The glow mask is painted once and tinted as focus moves, matching main's backdrop. */
    private BitmapDrawable ambientGlow;
    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    && Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())) return;
            if (savingOrderNow) { refreshPending = true; return; }
            if (!started) { tilesLoaded=false; return; }
            dismissTileMenu(false);
            if (movingKey != null) finishMove(false, false);
            if (appLibrary != null) appLibrary.refresh();
            String key = lastFocusedKey;
            int slot = lastFocused;
            reloadTiles();
            syncFolderPresentation();
            if (!paused) focusKey(key, slot);
            // A newly installed app may have brought a card with it.
            showCardPrompt();
        }
    };

    private final BroadcastReceiver screenOnReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                checkUpdatesOnPowerOn();
            }
        }
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Refreshes the network pill when the connection changes: at boot Wi-Fi often connects after Home is shown. */
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(() -> {
                updateWifiLabel();
                if (integration != null) integration.refreshHeader();
                if (weatherFetcher != null) weatherFetcher.networkAvailable();
                retryPendingPowerOnUpdates();
            });
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(()->{updateWifiLabel();if(integration!=null)integration.refreshHeader();});
        }
        @Override public void onCapabilitiesChanged(@NonNull Network network,@NonNull NetworkCapabilities caps) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                handler.post(() -> {
                    if (weatherFetcher != null) weatherFetcher.networkAvailable();
                    retryPendingPowerOnUpdates();
                });
            if(integrationConfig!=null && integrationConfig.wifiStatusWarnings)
                handler.post(()->{updateWifiLabel();if(integration!=null)integration.refreshHeader();});
        }
    };
    /** Shows the Inputs pill once the TV registers an input: at boot HDMI inputs can appear after Home is shown. */
    /** Listens for any VPN coming up or going down, even one this app's traffic is excluded from. */
    private final ConnectivityManager.NetworkCallback vpnCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(() -> {
                updateWifiLabel();
                if (integration != null) integration.refreshHeader();
                if (quickSettings != null && quickSettings.isShowing()) quickSettings.refreshLiveStatus();
            });
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(() -> {
                updateWifiLabel();
                if (integration != null) integration.refreshHeader();
                if (quickSettings != null && quickSettings.isShowing()) quickSettings.refreshLiveStatus();
            });
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            updateClockVisibility();
            updateRace();
            if(integration!=null) { integration.refreshHeader(); integration.refreshRace(); }
            updateWifiLabel();
            folderBackdrop.invalidate();
            wallpaperPlayer.update();
            if (headerGlass != null) headerGlass.schedule();
            if (weatherFetcher != null) weatherFetcher.refresh();
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        resumeQuickSettings = savedInstanceState != null
                ? savedInstanceState.getBoolean("quick_settings_open", false)
                : ACTION_QUICK_SETTINGS.equals(getIntent().getAction());
        if (savedInstanceState != null) {
            quickSettingsFocus = savedInstanceState.getInt("quick_settings_focus", R.id.quickAllSettings);
            if (resumeQuickSettings) quickLaunchAt = SystemClock.elapsedRealtime();
        } else if (ACTION_QUICK_SETTINGS.equals(getIntent().getAction())) {
            quickSettingsFocus = getIntent().getIntExtra(EXTRA_QUICK_FOCUS, R.id.quickAllSettings);
            quickLaunchAt = SystemClock.elapsedRealtime();
            setIntent(new Intent(Intent.ACTION_MAIN));
        }
        // config.xml, overlaid by config.json from a pushed theme (see Config and tools/theme.sh).
        Config cfg = Config.load(this);
        integrationConfig = cfg;
        settingsRevision = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE).getLong(Config.SETTINGS_REVISION_KEY, 0);
        liveTvInputId=cfg.liveTvInputId; inputSources=cfg.inputSources; inputUriScheme=cfg.inputUriScheme;
        sourcePanelExtra=cfg.sourcePanelExtra; coocaaSources=cfg.coocaaSources; inputsConnectedOnly=cfg.inputsConnectedOnly;
        if (cfg.restoreKeyServices) ServiceRepair.restore(this);
        settingsKeycodes = cfg.settingsKeycodes;
        settingsKeyPanel = cfg.settingsKeyPanel;
        appLibraryEnabled = cfg.appLibrary;
        festival = cfg.festival;
        festive = festival.active(LocalDate.now());
        COLUMNS = cfg.columns;
        reducedMotion = cfg.reducedMotion;
        animations = cfg.animations;
        advancedEffects = cfg.animations && cfg.advancedEffects;
        rtlAppGrid = getResources().getBoolean(R.bool.rtl_app_grid);
        rtlMenuBar = getResources().getBoolean(R.bool.rtl_menu_bar);
        navigationSounds = cfg.navigationSounds;
        if (navigationSounds) prepareSyntheticClick();
        idleClockMs = cfg.homeIdleClockMinutes * MINUTE_MS;
        mappedAppKeys = RemoteKeys.parseAppKeys(cfg.appKeys);
        mappedHoldAppKeys = RemoteKeys.parseHoldAppKeys(cfg.appKeys);
        mappedAppScancodes = RemoteKeys.parseAppScancodes(cfg.appKeys);
        liveTvPkg = cfg.liveTvPackage;
        liveTvAction = cfg.liveTvAction;
        inputAction = cfg.inputAction;
        sourcePanelService = cfg.sourcePanelService;
        sourcePanelAction = cfg.sourcePanelAction;

        root = findViewById(R.id.root);
        continueEnabled = cfg.continueWatching;
        continueBackdropPrev = findViewById(R.id.continueBackdropPrev);
        continueBackdrop = findViewById(R.id.continueBackdrop);
        continueScrim = findViewById(R.id.continueScrim);
        continueBackdropPrev.forceHasOverlappingRendering(false);
        continueBackdrop.forceHasOverlappingRendering(false);
        continueScrim.setBackground(continueScrimDrawable());
        continueShelf = findViewById(R.id.continueWatching);
        continueShelf.bind(new ContinueWatchingView.Host() {
            @Override public void changed() {
                if (paused || homeGrid == null) return;
                updateGridPadding(); alignFocusedTile();
            }
            @Override public void focused() {
                focusRequest++; requestedFocusKey = null; hideGlass(); hideHero();
            }
            @Override public void selectionChanged() {
                if (paused || homeGrid == null) return;
                updateContinueBackdrop();
            }
            @Override public void leave(int keyCode) {
                if (paused || adapter != homeAdapter) return;
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    View header = firstTopButton();
                    if (header != root) {
                        focusRequest++; requestedFocusKey = null;
                        if (header.requestFocusFromTouch()) playNavigationSound(keyCode);
                    }
                } else {
                    playNavigationSound(keyCode);
                    focusTile(Math.min(lastFocused, COLUMNS - 1));
                }
            }
        }, cfg);
        root.setFocusableInTouchMode(true);
        topBar = findViewById(R.id.topBar);
        gridHost = findViewById(R.id.gridHost);
        folderPanel = findViewById(R.id.folderPanel);
        folderTitle = findViewById(R.id.folderTitle);
        homeGridHost = gridHost;
        folderGridHost = findViewById(R.id.folderGridHost);
        folderBackdrop = findViewById(R.id.folderBackdrop);
        folderMotion = new FolderTransition(root, folderBackdrop,
                homeGridHost, reducedMotion, animations, folderPanel, folderTitle, folderGridHost);
        folderTitle.setSoundEffectsEnabled(navigationSounds);
        folderTitle.setTextColor(getResources().getColorStateList(R.color.app_action_text, getTheme()));
        folderPanel.setBackground(new GlassPanelDrawable(density, 36));
        folderTitle.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            renameFolder(adapter.activeFolder());
        });
        folderTitle.setOnFocusChangeListener((v, focused) -> updateFolderTitle());
        folderTitle.setOnKeyListener((v, code, event) -> {
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (adapter.appCount() > 0) playNavigationSound(code);
                    focusTile(Math.min(lastFocused, adapter.columns() - 1));
                }
                return true;
            }
            return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_LEFT
                    || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        });
        root.setBackgroundColor(cfg.backgroundColor);
        // The root colour is always opaque (Config), so the window's own black fill under it would be
        // one more full-screen pass every frame for nothing.
        getWindow().setBackgroundDrawable(null);
        // Decoded while the tiles load; onResume waits for it, so the first frame still has it.
        wallpaperPlayer = new WallpaperPlayer(this, root, cfg);
        ((HomeBackdropView) folderBackdrop).bind(wallpaperPlayer);
        glass = findViewById(R.id.glass);
        glass.setStyle(cfg.glassStyle);
        if (festive) glass.setAccent(festival.accentColor());
        glowStyle = cfg.glowStyle;
        glowAlpha = cfg.glowIntensity / 100f;
        boolean glowActive = !Config.GLOW_OFF.equals(glowStyle) && glowAlpha > 0f;
        ambient = findViewById(R.id.ambient);
        ambientEnabled = cfg.ambientGlow && glowActive;
        if (!ambientEnabled) ambient.setVisibility(View.GONE);
        tileGlowAlpha = cfg.tileGlowIntensity / 100f;
        tileGlowEnabled = cfg.tileGlowIntensity > 0;
        if (!tileGlowEnabled) glass.setVisibility(View.INVISIBLE);
        hero = findViewById(R.id.hero);
        hero.forceHasOverlappingRendering(false);
        heroMeta = findViewById(R.id.heroMeta);
        heroDots = findViewById(R.id.heroDots);
        heroArt = findViewById(R.id.heroArt);
        cinematic = cfg.cinematicHome;
        HERO_ART_ALPHA=cfg.cinematicArt/100f;
        heroName = findViewById(R.id.heroName);
        // dock_title false: the name on the top shelf never shows; the glow still follows the dock.
        if (!cfg.dockTitle) hero.setVisibility(View.GONE);
        if (cinematic) setUpCinematicShelf();
        clockBlock = findViewById(R.id.leftBlock);
        raceCalendar = cfg.raceCalendar;
        racePanel = findViewById(R.id.racePanel);
        racePanel.setBackground(new GlassPanelDrawable(density, 20));
        raceKicker = findViewById(R.id.raceKicker);
        raceHeadline = findViewById(R.id.raceHeadline);
        raceSessions = findViewById(R.id.raceSessions);
        greeting = findViewById(R.id.greeting);
        greetingColor = greeting.getCurrentTextColor();
        greetingName = cfg.greetingName;
        stats = findViewById(R.id.stats);
        showStats = cfg.showStats;
        weatherFetcher = new WeatherFetcher(this);
        weatherFetcher.bind(findViewById(R.id.weather));
        btnWifi = findViewById(R.id.btnWifi);
        shamsiDate = findViewById(R.id.shamsiDate);
        shamsi = cfg.shamsiDate;
        if (shamsi) {
            shamsiDate.setVisibility(View.VISIBLE);
            TextView date = findViewById(R.id.date);
            date.setTextSize(11f);
            date.setPadding(0, (int) (4 * density), 0, 0);
        }
        vpnApp = cfg.vpnApp;
        moduleCards = cfg.moduleCards;
        hiddenApps = new HashSet<>(cfg.hiddenApps);

        grid = homeGrid = findViewById(R.id.grid);
        folderGrid = findViewById(R.id.folderGrid);
        configureGrid(homeGrid, COLUMNS);
        configureGrid(folderGrid, AppAdapter.FOLDER_COLUMNS);
        dockDecoration = new DockDecoration(COLUMNS, density).configure(cfg);
        dockDecoration.setShowNames(cfg.alwaysShowNames);
        grid.addItemDecoration(dockDecoration);
        folderGrid.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(@NonNull Rect out, @NonNull View view,
                    @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                if (!(parent.getAdapter() instanceof AppAdapter)) return;
                AppAdapter contents = (AppAdapter) parent.getAdapter();
                int count = contents.getItemCount(), columns = contents.columns(), remainder = count % columns;
                int position = parent.getChildAdapterPosition(view);
                if (remainder == 0 || position < count - remainder || position < 0) return;
                // Shift the final partial row as a unit, keeping real tile/focus bounds together.
                // A right-to-left grid fills that row from the right, so it moves the other way.
                int shift = Math.round((columns - remainder) * parent.getWidth() / (2f * columns));
                out.left = rtlAppGrid ? -shift : shift;
                out.right = -out.left;
            }
        });
        adapter = homeAdapter = new AppAdapter(this, this, COLUMNS, cfg);
        grid.setAdapter(adapter);
        layoutStore = new HomeLayoutStore(this);
        moveIndicator = new MoveIndicator(this, rtlAppGrid);
        moveIndicator.setVisibility(View.GONE);
        root.addView(moveIndicator, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        registerReceiver(packageChanges, packages);
        // Apps on adopted (USB) storage come and go with the drive, announced without a package: URI.
        IntentFilter storage = new IntentFilter();
        storage.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        storage.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE);
        registerReceiver(packageChanges, storage);
        registerReceiver(screenOnReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));
        checkUpdatesOnPowerOn();

        // tvOS layout: push the dock row towards the bottom of the screen, leaving room for
        // rows_below_dock grid rows under it; the rest of the grid stays below until you press Down.
        rowsBelowDock = cfg.rowsBelowDock;

        btnInputs = findViewById(R.id.btnInputs);
        if (cfg.iconOnlyInputs) makeIconOnly((TextView) btnInputs);
        btnSettings = findViewById(R.id.btnSettings);
        btnInputs.setSoundEffectsEnabled(navigationSounds);
        btnWifi.setSoundEffectsEnabled(navigationSounds);
        btnSettings.setSoundEffectsEnabled(navigationSounds);
        btnInputs.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            showInputs();
        });
        btnWifi.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            openNetworkPill();
        });
        btnWifi.setOnLongClickListener(v -> {
            openSettings(Settings.ACTION_WIFI_SETTINGS);
            return true;
        });
        btnSettings.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            openQuickSettings();
        });
        if (!cfg.showNetworkPill) btnWifi.setVisibility(View.GONE);
        btnLibraryTop = findViewById(R.id.btnLibraryTop);
        btnLibraryTop.setVisibility(cfg.libraryButton && cfg.appLibrary ? View.VISIBLE : View.GONE);
        btnLibraryTop.setSoundEffectsEnabled(navigationSounds);
        btnLibraryTop.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            libraryFromTopBar = true;
            onLibraryRequested();
        });
        makeIconOnly(btnWifi);
        btnWifi.setMaxWidth(Math.round((cfg.wifiLabelWidth > 0 ? cfg.wifiLabelWidth : 180) * density));
        if (advancedEffects) {
            for (View button : headerButtons()) {
                button.setOnFocusChangeListener((view, focused) -> view.animate()
                        .scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f)
                        .setDuration(160).start());
            }
        }
        btnWifi.setOnFocusChangeListener((view, focused) -> {
            ViewGroup.LayoutParams params = btnWifi.getLayoutParams();
            params.width = focused ? ViewGroup.LayoutParams.WRAP_CONTENT : Math.round(42 * density);
            btnWifi.setLayoutParams(params);
            btnWifi.setPaddingRelative(Math.round((focused ? 16 : 10) * density), 0,
                    Math.round((focused ? 20 : 10) * density), 0);
            btnWifi.setCompoundDrawablePadding(Math.round((focused ? 9 : 0) * density));
            btnWifi.setText(focused ? wifiLabel : null);
            if (advancedEffects) view.animate().scaleX(focused ? 1.04f : 1f)
                    .scaleY(focused ? 1.04f : 1f).setDuration(160).start();
        });
        if (festive) applyFestiveSkin();
        headerGlass = new HeaderGlass(root, findViewById(R.id.topButtons), this::drawHeaderScene);
        wallpaperPlayer.setOnChanged(() -> {
            if (headerGlass != null) headerGlass.schedule();
            syncQuickPanelBackdrop();
        });

        // Header and grid directions share the activity key router. Do not send Down through
        // TextView/Android focus search to the RecyclerView container instead of an actual card.

        // Hide the glass when focus leaves the tiles.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            boolean onTile = newF != null && newF.getId() == R.id.card;
            if (!onTile) hideGlass();
        });

        // Folder/span/padding changes move children without emitting a scroll delta. Realign the
        // floating highlight after layout as well as on focus and scroll events.
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            alignFocusedTile();
        });

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) {
            cm.registerDefaultNetworkCallback(networkCallback);
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(), vpnCallback);
        }
    }

    private void configureGrid(RecyclerView target, int columns) {
        target.setLayoutManager(new GridLayoutManager(this, columns) {
            // Mirror only the app grids; the header and other locales keep their own layouts.
            @Override protected boolean isLayoutRTL() {
                return rtlAppGrid;
            }

            @Override public boolean onRequestChildFocus(@NonNull RecyclerView parent,
                    @NonNull RecyclerView.State state, @NonNull View child, View focused) {
                return (target == grid && gridTransition) || (target == homeGrid && !expanded)
                        || super.onRequestChildFocus(parent, state, child, focused);
            }
        });
        GridLayoutManager spans = (GridLayoutManager) target.getLayoutManager();
        spans.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) {
                RecyclerView.Adapter<?> tiles = target.getAdapter();
                return tiles instanceof AppAdapter && ((AppAdapter) tiles).isLibraryAt(position)
                        ? spans.getSpanCount() : 1;
            }
        });
        target.setHasFixedSize(true);
        target.setPreserveFocusAfterLayout(false);
        target.setItemAnimator(null);
        target.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (target == grid) updateGridPadding();
            if (r - l != or - ol && target.getAdapter() instanceof AppAdapter) {
                ((AppAdapter) target.getAdapter()).resizeAttachedTiles(target);
                target.invalidateItemDecorations();
            }
        });
        target.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (rv == grid && movingKey != null) {
                    moveScrollX += dx;
                    moveScrollY += dy;
                }
                if (rv == grid) alignFocusedTile();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        remotePanelForeground = true;
        foregroundInstance = this;
        VpnAutomation.onForegroundApp(this, getPackageName());
        UpdateInstallReceiver.clearPendingRelaunch(this);
        RemoteControlOverlay.closeIfShowing();
        quickSettingsWasOpenOnPause = false;
        android.content.SharedPreferences prefs = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        long revision = prefs.getLong(Config.SETTINGS_REVISION_KEY, 0);
        if (Config.settingsChanged(settingsRevision, revision)) { recreate(); return; }
        String savedWallpaper = prefs.getString(Config.WALLPAPER_CHOICE_KEY, Config.WALLPAPER_THEME);
        if ((PersonalWallpapers.isUserImported(savedWallpaper)
                && PersonalWallpapers.file(this, savedWallpaper) == null)
                || (PersonalWallpapers.isCollection(savedWallpaper)
                && PersonalWallpapers.listPhotos(this).isEmpty())) {
            prefs.edit().remove(Config.WALLPAPER_CHOICE_KEY).apply();
            recreate();
            return;
        }
        // A festival that started or ended while Home was in the background: rebuild with or without it.
        if (festive != festival.active(LocalDate.now())) {
            recreate();
            return;
        }
        // Only paused, by a side panel such as Wi-Fi settings: a header button keeps its focus instead of
        // handing it to a tile. After an app, or Home pressed, focus returns to the tile as before.
        View focused = getCurrentFocus();
        boolean keepHeader = onlyPaused && headerButtons().contains(focused);
        boolean returnedFromStop = wasStopped;
        wasStopped = false;
        onlyPaused = false;
        paused = false;
        if (navigationSounds) {
            if (returnedFromStop) NavSound.refresh(this);
            else NavSound.prepare(this);
        }
        if (integration == null) integration = new IntegrationController(this, root, integrationConfig);
        integration.resume();
        continueShelf.start(continueEnabled);
        tilesReady = false;
        promptsPaused = false;
        glassShown = false;
        glass.setAlpha(0f);
        heroShown = false;
        hero.setAlpha(0f);
        ambient.setAlpha(0f);
        // Read these before reload(): rebinding can move focus to the first tile and overwrite them.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        if (homeGrid.getAdapter() == null) homeGrid.setAdapter(homeAdapter);
        if (tilesOutdated()) reloadTiles();
        wallpaperPlayer.start();
        headerGlass.setActive(true);
        if (savingOrderNow && savingLayout != null) adapter.restoreLayout(savingLayout);
        syncFolderPresentation();
        updateClockVisibility();
        updateRace();
        RaceCalendarStore.refreshIfNeeded(this, () -> {
            if (isDestroyed() || isFinishing()) return;
            raceCalendar = Config.load(this).raceCalendar;
            updateRace();
        });
        if (pillsShown) refreshPillsAfterNextDraw();
        else {
            updateWifiLabel();
            pillsShown = true;
        }
        restartIdleClock();
        if (showStats) startStats();
        weatherFetcher.refresh();
        ReleaseUpdater.checkAuto(this, release -> refreshUpdateBadges());
        showUpdateBannerIfNeeded();
        handler.postDelayed(minuteTick, MINUTE_MS);
        if (festive && diya != null) {
            diya.start();
            LocalDate today = LocalDate.now();
            if (animations && !reducedMotion && !today.equals(lastPetalShower)) {
                lastPetalShower = today;
                handler.postDelayed(this::playPetalShower, 450);
            }
        }

        // Return to the app we left from, or the same slot if that app is gone. Always refocus: after
        // reload() the view that holds focus may no longer show the app it had.
        if (restoreContinueFocus && !expanded && adapter == homeAdapter && continueShelf.hasItems()) {
            continueShelf.post(continueShelf::focusRemembered);
        } else if (!keepHeader) {
            int pos = adapter.positionOf(returnKey);
            focusTile(pos >= 0 ? pos : returnSlot);
        }
        // The card prompt waits for a laid out grid.
        grid.post(() -> {
            tilesReady = true;
            if (adapter == homeAdapter) for (String key : homeAdapter.keys()) {
                if (homeAdapter.folder(key) != null) { prepareFolder(key); break; }
            }
            if (resumeQuickSettings && !paused) {
                if (RemoteControlOverlay.wasConfirmWithoutBack(quickLaunchAt)) {
                    resumeQuickSettings = false;
                    showCardPrompt();
                } else if (hasWindowFocus()) {
                    handler.removeCallbacks(cancelStaleQuickResume);
                    showQuickSettings();
                } else {
                    handler.removeCallbacks(cancelStaleQuickResume);
                    handler.postDelayed(cancelStaleQuickResume, 450);
                }
            } else {
                showCardPrompt();
                if (cachedQuickPanel == null) {
                    handler.removeCallbacks(prewarmQuickPanel);
                    handler.postDelayed(prewarmQuickPanel, 650);
                }
            }
        });
    }

    /**
     * Rebuilds the tiles; the module cards the owner chose to show stand in for their app's tile.
     * Every step into the card code runs under CardFeature: if it fails, the tiles are the ordinary
     * ones and cards stay off for this process.
     */
    private void reloadTiles() {
        // Read these before reload(): rebinding can move focus to the first tile and overwrite them.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        // Taken before the reload, so a change that lands while it runs still counts next time.
        try {
            android.content.pm.ChangedPackages changed = getPackageManager().getChangedPackages(packageSequence);
            if (changed != null) packageSequence = changed.getSequenceNumber();
        } catch (RuntimeException ignored) {
            // tilesLoaded alone then decides; the package receiver still reloads on every change.
        }
        tilesLoaded = true;
        final List<Cards.Card> none = Collections.emptyList();
        heroArtCache.clear();
        heroArtKey = null;
        final List<ResolveInfo> leanback = getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0);
        cards = moduleCards ? CardFeature.run(() -> Cards.discover(this, hiddenApps,
                () -> Cards.load(Cards.storeFile(this)), leanback), none) : none;
        String folder = adapter.activeFolder();
        preparedFolderAdapter = null;
        homeAdapter.reload(cards.isEmpty() ? none : CardFeature.run(() -> Cards.shown(cards), none), leanback);
        if (folder != null && homeAdapter.folder(folder) != null) {
            adapter = homeAdapter.folderAdapter(folder);
            preparedFolderAdapter = adapter;
            folderGrid.setAdapter(adapter);
        } else {
            adapter = homeAdapter;
            grid = homeGrid;
            gridHost = homeGridHost;
        }
        lastFocusedKey = returnKey;
        lastFocused = returnSlot;
    }

    /**
     * Whether an app may have been installed, updated, removed or switched on or off since the tiles were
     * built. The package receiver reloads on each such change; this covers a broadcast held back while Home
     * was in the background, without re-reading every app's label and banner on every Home press.
     */
    private boolean tilesOutdated() {
        if (!tilesLoaded) return true;
        try {
            return getPackageManager().getChangedPackages(packageSequence) != null;
        } catch (RuntimeException e) {
            return true;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        remotePanelForeground = false;
        if (foregroundInstance == this) foregroundInstance = null;
        paused = true;
        dismissUpdateBanner();
        if (headerGlass != null) headerGlass.setActive(false);
        if (integration != null) integration.pause();
        restoreContinueFocus = continueShelf.hasFocus();
        continueShelf.stop();
        root.removeCallbacks(showIdleClock);
        cancelGridTransition();
        folderMotion.cancel();
        updateFolderTitle();
        focusRequest++;
        requestedFocusKey = null;
        dismissTileMenu(false);
        if (editDialog != null) editDialog.dismiss();
        if (movingKey != null && !savingOrderNow) finishMove(false, false);
        handler.removeCallbacks(minuteTick);
        handler.removeCallbacks(prewarmQuickPanel);
        handler.removeCallbacks(cancelStaleQuickResume);
        libraryRequested = false;
        wallpaperPlayer.stop();
        if (diya != null) diya.stop();
        if (appLibrary != null) appLibrary.close();
        quickSettingsWasOpenOnPause = quickSettings != null;
        if (quickSettings != null) {
            resumeQuickSettings = true;
            quickLaunchAt = SystemClock.elapsedRealtime();
            quickSettingsFocus = quickSettings.selectedControl();
            quickSettings.closeWithoutFocus();
        }
        // Nothing of ours stays on screen over another app; an undecided prompt simply returns next time.
        if (cardPrompt != null) cardPrompt.dismiss();
        if (openPopup != null) openPopup.dismiss();
        stopAmbientAnimation();
        onlyPaused = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        wasStopped = true;
        stopStats();
        unregisterReceiver(timeReceiver);
        handler.removeCallbacks(clockCheck);
        onlyPaused = false;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // Launcher preferences are read once, in onCreate; settings reports when any choice changed.
        if (requestCode == LAUNCHER_SETTINGS_REQUEST && resultCode == RESULT_OK) recreate();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            handler.removeCallbacks(cancelStaleQuickResume);
            if (resumeQuickSettings && !paused && tilesReady && quickSettings == null) {
                if (RemoteControlOverlay.wasConfirmWithoutBack(quickLaunchAt)) {
                    resumeQuickSettings = false;
                } else {
                    showQuickSettings();
                }
            }
            showCardPrompt();
            restartIdleClock();
        } else root.removeCallbacks(showIdleClock);
    }

    @Override
    protected void onDestroy() {
        if(integration!=null) integration.close();
        super.onDestroy();
        handler.removeCallbacks(clockCheck);
        handler.removeCallbacks(prewarmQuickPanel);
        handler.removeCallbacks(cancelStaleQuickResume);
        root.removeCallbacks(showIdleClock);
        if (cachedQuickPanel != null) {
            cachedQuickPanel.detach();
            cachedQuickPanel = null;
        }
        if (dockDecoration != null) dockDecoration.releaseCache();
        wallpaperPlayer.close();
        if (headerGlass != null) headerGlass.setActive(false);
        continueShelf.close();
        unregisterReceiver(packageChanges);
        try { unregisterReceiver(screenOnReceiver); } catch (RuntimeException ignored) { }
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) {
            cm.unregisterNetworkCallback(networkCallback);
            cm.unregisterNetworkCallback(vpnCallback);
        }
        if (weatherFetcher != null) weatherFetcher.cancel();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("quick_settings_open", resumeQuickSettings || quickSettings != null);
        state.putInt("quick_settings_focus", quickSettings != null
                ? quickSettings.selectedControl() : quickSettingsFocus);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onBackPressed() {
        if (folderMotion.isRunning() && adapter.activeFolder() == null) return;
        if (quickSettings != null) quickSettings.dismiss();
        else if (appLibrary != null) appLibrary.close();
        else if (continueShelf.hasFocus()) focusTile(lastFocused);
        else if (tileMenu != null) dismissTileMenu(true);
        else if (movingKey != null && !savingOrderNow) finishMove(false, true);
        else if (!savingOrderNow && adapter.activeFolder() != null) closeFolder();
        else if (!savingOrderNow && expanded) returnHome();
    }

    // ---- glass highlight -------------------------------------------------------------------------

    @Override
    public void onTileFocused(int position, View card) {
        if (requestedFocusKey != null && !requestedFocusKey.equals(adapter.keyAt(position))) return;
        if (adapter == homeAdapter && expanded && position >= 0 && position < adapter.columns()
                && movingKey == null && !folderMotion.isRunning()) setExpanded(false);
        lastFocused = position;
        lastFocusedKey = adapter.keyAt(position);
        continueShelf.setFocusedPackage(adapter == homeAdapter && !expanded && position < COLUMNS
                && !homeAdapter.isFolder(position) ? homeAdapter.packageAt(position) : null);
        if (adapter == homeAdapter && !folderMotion.isRunning()) prepareFolder(lastFocusedKey);
        if (folderMotion.isRunning()) {
            // Let the panel own motion while entering or leaving a folder. A second tile zoom
            // would redraw the panel's hardware layer on every frame.
            card.animate().cancel();
            card.setScaleX(AppAdapter.FOCUS_SCALE);
            card.setScaleY(AppAdapter.FOCUS_SCALE);
            TextView caption = ((View) card.getParent()).findViewById(R.id.name);
            caption.animate().cancel();
            caption.setAlpha(1f);
            caption.setTranslationY(dp(4));
        }
        if (tileGlowEnabled) {
            boolean whiteFocus = cinematic && integrationConfig.cinematicWhiteFocus
                    && adapter == homeAdapter && position < COLUMNS;
            glass.setTint(whiteFocus ? Color.WHITE : adapter.ambientColorAt(position));
        }
        if (headerGlass != null && !expanded && !gridTransition && ambientEnabled && headerGlass.hasVisibleChild()) {
            headerGlass.schedule();
        }
        alignTilePresentation(position, card);
        if (gridTransition) return;
        ensureTileVisible(position, card);
    }

    /** Presentation callbacks never request scrolling or layout for the RecyclerView. */
    private void alignFocusedTile() {
        if (paused || quickSettings != null || tileMenu != null || editDialog != null) return;
        View card = getCurrentFocus();
        if (card == null || card.getId() != R.id.card) return;
        RecyclerView.ViewHolder holder = grid.findContainingViewHolder(card);
        if (holder == null) return;
        int position = holder.getBindingAdapterPosition();
        if (position == RecyclerView.NO_POSITION
                || (requestedFocusKey != null && !requestedFocusKey.equals(adapter.keyAt(position)))) return;
        alignTilePresentation(position, card);
    }

    private void alignTilePresentation(int position, View card) {
        if (folderMotion.isRunning()) return;
        // Tile rect in root coordinates, using layout positions (ignores the scale animation).
        Rect r = tileRect;
        r.set(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        // offsetDescendantRectToMyCoords uses layout bounds, not the host's GPU translation.
        r.offset(0, Math.round(gridHost.getTranslationY()));
        float pad = GlassView.HALO_INSET_DP * density;
        float w = card.getWidth() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float h = card.getHeight() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float x = r.exactCenterX() - w / 2f;
        float y = r.exactCenterY() - h / 2f;

        ViewGroup.LayoutParams lp = glass.getLayoutParams();
        if (lp.width != (int) w || lp.height != (int) h) {
            lp.width = (int) w;
            lp.height = (int) h;
            glass.setLayoutParams(lp);
            glass.setRadius(AppAdapter.cornerRadius(card.getWidth(), density) * AppAdapter.FOCUS_SCALE);
        }
        glassTargetX = x;
        glassTargetY = y;
        if (!glassShown) {
            glass.setTranslationX(x);
            glass.setTranslationY(y);
            if (tileGlowEnabled) {
                glass.animate().alpha(tileGlowAlpha).setDuration(motion(reducedMotion ? 100 : 180)).start();
            } else {
                glass.setAlpha(0f);
            }
            glassShown = true;
        } else {
            // Coloured light belongs to the selected tile, so it never slides across empty space.
            glass.setTranslationX(x);
            glass.setTranslationY(y);
        }
        onTileFocusFrame(card);
        if (continueShelf.isShown() && adapter == homeAdapter && !expanded) {
            showGlowOnly(position);
        } else if (adapter.activeFolder() == null && !expanded && !gridTransition && position < COLUMNS)
            showHero(position, r.top);
        else if (adapter.activeFolder() == null && !gridTransition && position < adapter.appCount()) showGlowOnly(position);
        else hideHero();
    }

    private void ensureTileVisible(int position, View card) {
        View item = (View) card.getParent();
        if (adapter.activeFolder() == null && !expanded && position < COLUMNS) {
            // The collapsed dock shares the expanded layout. Only the host translates; do not
            // start another smooth scroll from focus/global-layout callbacks.
            GridLayoutManager layout = (GridLayoutManager) grid.getLayoutManager();
            View first = layout.findViewByPosition(0);
            if (first == null || Math.abs(layout.getDecoratedTop(first) - grid.getPaddingTop()) > 1)
                layout.scrollToPositionWithOffset(0, 0);
        } else {
            if ((expanded || adapter.activeFolder() != null) && position < adapter.columns() * 2) {
                // With a long app list, focus-search can carry the old collapsed offset into the
                // expanded layout. Keep both opening rows, including the entire dock, on screen.
                // Coming back up from the rows below, glide there like every other row does: a
                // jump to the top would snap the dock into view.
                GridLayoutManager layout = (GridLayoutManager) grid.getLayoutManager();
                int dy = distanceToFirstRow(layout, item);
                if (Math.abs(dy) > 1) {
                    if (reducedMotion || !animations) layout.scrollToPositionWithOffset(0, 0);
                    else grid.smoothScrollBy(0, dy);
                }
            } else {
                float pad = GlassView.HALO_INSET_DP * density;
                Rect want = new Rect(0, -(int) pad * 2, item.getWidth(), item.getHeight() + (int) pad);
                grid.requestChildRectangleOnScreen(item, want, reducedMotion || !animations);
            }
        }
    }

    /**
     * How far the grid must scroll for its first row, the dock on Home, to sit at the top again.
     * The item is the focused one in the second row, or null: then 0 once the first row is gone.
     */
    private int distanceToFirstRow(GridLayoutManager layout, View item) {
        View first = layout.findViewByPosition(0);
        if (first != null) return layout.getDecoratedTop(first) - grid.getPaddingTop();
        if (item == null) return 0;
        // Already scrolled out and recycled, so the focused item is in the second row: the first
        // sits right above it, one item tall plus the inset the dock band adds under its row.
        return layout.getDecoratedTop(item) - grid.getPaddingTop()
                - layout.getDecoratedMeasuredHeight(item) - dockDecoration.rowInset();
    }

    @Override public void onTileFocusFrame(View card) {
        if (!card.isFocused() || !glassShown) return;
        // Scale the cached light with the icon's existing GPU animation; no bitmap rebuild per frame.
        glass.setScaleX(card.getScaleX() / AppAdapter.FOCUS_SCALE);
        glass.setScaleY(card.getScaleY() / AppAdapter.FOCUS_SCALE);
        // Advanced effects lift the tile; the light rises with it.
        glass.setTranslationY(glassTargetY + card.getTranslationY());
        if (movingKey != null) {
            int position = adapter.positionOf(movingKey);
            moveIndicator.follow(glassTargetX + glass.getLayoutParams().width / 2f,
                    glassTargetY + glass.getLayoutParams().height / 2f,
                    card.getWidth() * card.getScaleX(), card.getHeight() * card.getScaleY(),
                    position, adapter.appCount(), adapter.columns());
        }
    }

    // ---- top shelf -------------------------------------------------------------------------------

    private void showHero(int position, float dockTopInRoot) {
        String label = adapter.labelAt(position);
        if (label.trim().isEmpty()) { hideHero(); return; }
        int color = adapter.ambientColorAt(position);
        float y = dockTopInRoot - 14 * density - 26 * density - hero.getHeight();
        // Compare with where the shelf is heading, not with what it shows: during a cross-fade the old
        // title is still on screen, and a quick Right-Left would otherwise end on the neighbour's.
        boolean changed = !label.equals(heroLabel);
        heroLabel = label;
        if (cinematic && hero.getVisibility() == View.VISIBLE) showHeroArt(position);

        if (reducedMotion || !animations) {
            // Snap the shelf instead of sliding and fading it: each of those frames repaints the
            // full-screen panel, and this switch exists for the GPUs that cannot afford it.
            hero.animate().cancel();
            stopAmbientAnimation();
            fillHero(position, label);
            hero.setY(y);
            hero.setTranslationX(0f);
            hero.setAlpha(1f);
            setAmbient(color);
            if (ambientEnabled && !heroShown) {
                ambient.animate().cancel();
                ambient.setAlpha(animations ? 0f : glowAlpha);
                if (animations) ambient.animate().alpha(glowAlpha).setDuration(160).start();
            }
            heroShown = true;
            return;
        }

        if (!heroShown) {
            stopAmbientAnimation();
            fillHero(position, label);
            hero.setY(y);
            hero.setTranslationX(0f);
            hero.animate().alpha(1f).setDuration(260).start();
            setAmbient(color);
            if (ambientEnabled) ambient.animate().alpha(glowAlpha).setDuration(600).start();
            heroShown = true;
        } else if (changed) {
            if (label.contentEquals(heroName.getText())) {
                // Back on the title still showing before its fade-out ended: replacing the animation
                // drops the pending swap to the other title.
                hero.setY(y);
                hero.animate().alpha(1f).translationX(0f).setDuration(120).start();
            } else {
                hero.animate().alpha(0f).translationX(-12 * density).setDuration(120).withEndAction(() -> {
                    fillHero(position, label);
                    hero.setY(y);
                    hero.setTranslationX(12 * density);
                    hero.animate().alpha(1f).translationX(0f).setDuration(200).start();
                }).start();
            }
            if (advancedEffects) blendAmbientTo(color);
            else fadeAmbientTo(color);
        } else {
            hero.setY(y);
        }
    }

    /** Cross-fades the glow to this colour; a newer target replaces a fade still on its way. */
    private void fadeAmbientTo(int color) {
        if (!ambientEnabled) return;
        if (color == ambientTarget) return;
        stopAmbientAnimation();
        ambientTarget = color;
        if (color == ambientColor) {
            // Still showing this colour: replacing the alpha animation drops the pending swap.
            ambient.animate().alpha(glowAlpha).setDuration(300).start();
            return;
        }
        ambient.animate().alpha(glowAlpha * 0.35f).setDuration(200).withEndAction(() -> {
            setAmbient(color);
            ambient.animate().alpha(glowAlpha).setDuration(500).start();
        }).start();
    }

    /**
     * The glow used to be a full-screen radial GradientDrawable. On Android 10 that drawable is
     * drawn on the CPU, so fading it for half a second redrew 1920×1080 every frame and the
     * highlight looked like it was running at a few frames per second. A small bitmap stretched
     * over the screen is one texture. Tinting the same mask avoids repainting or uploading it
     * when the focused app changes.
     */
    private void setAmbient(int color) {
        if (!ambientEnabled) return;
        ambientTarget = color;
        if (color == ambientColor && ambientGlow != null) return;
        ambientColor = color;
        if (ambientGlow == null) {
            ambientGlow = new BitmapDrawable(getResources(), AmbientGlow.createMask(glowStyle));
            ambient.setImageDrawable(ambientGlow);
        }
        ambientGlow.setTint(0xFF000000 | color);
    }

    /** The material sees the scene under the controls, never a second copy of their text/icons. */
    private void drawHeaderScene(Canvas canvas) {
        wallpaperPlayer.drawBackground(canvas);
        if (ambient.getDrawable() != null && ambient.getAlpha() > 0f) {
            int save = canvas.saveLayerAlpha(0, 0, root.getWidth(), root.getHeight(),
                    Math.round(255 * ambient.getAlpha()));
            ambient.draw(canvas);
            canvas.restoreToCount(save);
        }
        if (continueBackdrop != null && continueBackdrop.getVisibility() == View.VISIBLE
                && continueBackdrop.getDrawable() != null && continueBackdrop.getAlpha() > 0f) {
            int save = canvas.saveLayerAlpha(0, 0, root.getWidth(), root.getHeight(),
                    Math.round(255 * continueBackdrop.getAlpha()));
            continueBackdrop.draw(canvas);
            if (continueScrim != null && continueScrim.getVisibility() == View.VISIBLE
                    && continueScrim.getAlpha() > 0f) {
                continueScrim.draw(canvas);
            }
            canvas.restoreToCount(save);
        }
    }

    /**
     * Advanced effects: the glow stays lit and its tint blends from the colour on screen to the next app's.
     * Each frame only changes the tint of the same mask, so nothing is repainted or uploaded.
     */
    private void blendAmbientTo(int color) {
        if (!ambientEnabled) return;
        if (color == ambientTarget) return;
        stopAmbientAnimation();
        ambient.animate().cancel();
        ambient.animate().alpha(glowAlpha).setDuration(180).start();
        ambientTarget = color;
        if (color == ambientColor) return;
        // A quick Right-Left continues from the colour actually on screen.
        ValueAnimator blend = ValueAnimator.ofObject(new ArgbEvaluator(), ambientColor, color);
        blend.setDuration(360);
        blend.addUpdateListener(animation -> {
            setAmbient((int) animation.getAnimatedValue());
            ambientTarget = color;
        });
        ambientAnimator = blend;
        blend.start();
    }

    private void stopAmbientAnimation() {
        if (ambientAnimator == null) return;
        ambientAnimator.removeAllUpdateListeners();
        ambientAnimator.cancel();
        ambientAnimator = null;
    }

    private void hideHero() {
        hideHero(true);
    }

    private void hideHero(boolean fadeAmbient) {
        if (!heroShown) return;
        heroShown = false;
        // Cancel label/colour end actions before fading away so they cannot revive the shelf
        // halfway through expansion.
        hero.animate().cancel();
        hero.animate().alpha(0f).setDuration(motion(reducedMotion ? 100 : 160)).start();
        if (fadeAmbient) {
            stopAmbientAnimation();
            ambient.animate().cancel();
            if (ambientEnabled) ambient.animate().alpha(0f).setDuration(motion(reducedMotion ? 140 : 300)).start();
        }
        heroArt.animate().cancel();
        heroArt.animate().alpha(0f).setDuration(motion(reducedMotion ? 140 : 300)).start();
    }

    private void hideGlass() {
        if (!glassShown) return;
        glassShown = false;
        glass.animate().alpha(0f).setDuration(motion(160)).start();
    }

    /** A transition's length under launcher settings' Animations switch: off, it ends on the next frame. */
    private long motion(long millis) {
        return animations ? (reducedMotion ? Math.min(millis,Motion.REDUCED_MS) : millis) : 0;
    }

    // ---- navigation ------------------------------------------------------------------------------

    @Override
    public boolean onTileVerticalKey(int position, int keyCode) {
        int columns = adapter.columns(), count = adapter.appCount();
        AppOrder.Direction direction = GridNavigation.direction(keyCode, rtlAppGrid);
        if (direction == null) return false;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && position < columns) {
            if (adapter.activeFolder() != null) {
                if (folderTitle.getVisibility() != View.VISIBLE) return true;
                focusRequest++;
                requestedFocusKey = null;
                if (folderTitle.requestFocusFromTouch()) playNavigationSound(keyCode);
                return true;
            }
            if (expanded) {
                playNavigationSound(keyCode);
                setExpanded(false);
                focusTile(position);
                return true;
            }
            if (continueShelf.isShown() && continueShelf.focusRemembered()) {
                focusRequest++;
                requestedFocusKey = null;
                playNavigationSound(keyCode);
                return true;
            }
            View header = firstTopButton();
            if (header != root) {
                focusRequest++;
                requestedFocusKey = null;
                if (header.requestFocusFromTouch()) playNavigationSound(keyCode);
            }
            return true;
        }
        int target = adapter.activeFolder() == null ? AppOrder.target(position, count, columns, direction)
                : AppOrder.centeredTarget(position, count, columns, direction);
        // Down from the last row leads on to the App Library, like the end of an iPhone's Home pages.
        if (direction == AppOrder.Direction.DOWN && target == position && adapter.isLibraryAt(count)) {
            if (focusLibrary()) playNavigationSound(keyCode);
            return true;
        }
        if (target != position) {
            playNavigationSound(keyCode);
            if (adapter.activeFolder() == null && !expanded && target >= columns)
                setExpanded(true);
        }
        focusTile(target);
        return true;
    }

    private void prepareSyntheticClick() {
        NavSound.prepare(this);
    }

    private void playSyntheticClick() {
        NavSound.play(true);
    }

    private void playNavigationSound(int keyCode) {
        if (!navigationSounds) return;
        // TCL queues firmware sound effects behind focus rendering; the preloaded local click stays in sync.
        NavSound.play(true);
    }

    private void updateGridPadding() {
        int want = dp(adapter.activeFolder() != null ? 18 : 24);
        int side = adapter.activeFolder() == null
                ? getResources().getDimensionPixelSize(R.dimen.home_grid_side_padding) : 0;
        if (grid.getPaddingTop() != want || grid.getPaddingLeft() != side || grid.getPaddingRight() != side)
            grid.setPadding(side, want, side, grid.getPaddingBottom());
        if (!gridTransition) gridHost.setTranslationY(adapter.activeFolder() == null && !expanded
                ? collapsedGridOffset() : 0f);
        updateContinuePresentation();
    }

    private boolean hasContinueWatching() { return continueEnabled && continueShelf != null && continueShelf.hasItems(); }

    private void updateContinuePresentation() {
        if (continueShelf == null || homeGridHost == null) return;
        boolean shown = hasContinueWatching() && adapter == homeAdapter && !expanded;
        // Continue Watching occupies the existing top-shelf space. Home's dock geometry never changes.
        homeGridHost.setClipBounds(null);
        if (shown) {
            View first = homeGrid.getLayoutManager() == null ? null : homeGrid.getLayoutManager().findViewByPosition(0);
            View card = first == null ? null : first.findViewById(R.id.card);
            if (card == null) shown = false;
            else {
                int dockTop = Math.round(homeGridHost.getY() + homeGrid.getTop() + first.getTop() + card.getTop()) - dp(16);
                Rect header = new Rect(0, 0, topBar.getWidth(), topBar.getHeight()); root.offsetDescendantRectToMyCoords(topBar, header);
                int bottom = dockTop - dp(18), available = bottom - header.bottom - dp(20);
                int height = Math.min(dp(ContinueWatchingView.HEIGHT_DP), available);
                shown = height >= dp(142);
                if (shown) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) continueShelf.getLayoutParams();
                    int top = bottom - height;
                    if (lp.topMargin != top || lp.height != height) { lp.gravity = Gravity.TOP; lp.topMargin = top; lp.height = height; continueShelf.setLayoutParams(lp); }
                    hideHero();
                }
            }
        }
        // Focus changes fade in the existing top-shelf space; folders/grid transitions hide it immediately.
        continueShelfFits = shown;
        continueShelf.present(shown, !paused && adapter == homeAdapter && !expanded);
        updateContinueBackdrop();
    }

    /** Apple TV-style top/bottom/left vignette so full-screen Continue Watching art keeps clock & dock legible. */
    private Drawable continueScrimDrawable() {
        int w = 480, h = 270;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint paint = new Paint();
        paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x9E05070B, 0x3A05070B, 0x0005070B, 0x0005070B, 0x7A05070B, 0xDB05070B},
                new float[]{0f, 0.20f, 0.36f, 0.48f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{0x6605070B, 0x2205070B, 0x0005070B},
                new float[]{0f, 0.28f, 0.50f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        BitmapDrawable scrim = new BitmapDrawable(getResources(), bmp);
        scrim.setGravity(Gravity.FILL);
        return scrim;
    }

    private void updateContinueBackdrop() {
        if (continueBackdrop == null || continueBackdropPrev == null || continueScrim == null) return;
        boolean show = !paused && hasContinueWatching() && adapter == homeAdapter && !expanded
                && (continueShelfFits || gridTransition);
        ContinueWatchingRepository.Item item = show ? continueShelf.currentItem() : null;
        if (item == null || item.artwork.isEmpty()) {
            hideContinueBackdrop(!paused && animations && !reducedMotion && adapter == homeAdapter);
            return;
        }
        String key = item.pkg + '\n' + item.artwork;
        if (key.equals(continueBackdropKey)) {
            if (continueBackdrop.getDrawable() != null) {
                revealContinueBackdrop(null, ContinueWatchingArtwork.cachedBlur(item));
            }
            return;
        }
        continueBackdropKey = key;
        int request = ++continueBackdropRequest;
        Bitmap cached = ContinueWatchingArtwork.cachedFull(item);
        if (cached != null) {
            revealContinueBackdrop(cached, ContinueWatchingArtwork.cachedBlur(item));
            return;
        }
        ContinueWatchingArtwork.loadFull(this, item, bitmap -> {
            if (request != continueBackdropRequest || !key.equals(continueBackdropKey)
                    || paused || isFinishing() || isDestroyed()) return;
            Bitmap resolved = bitmap != null ? bitmap : ContinueWatchingArtwork.cached(item);
            if (resolved == null) {
                hideContinueBackdrop(animations && !reducedMotion);
                return;
            }
            revealContinueBackdrop(resolved, ContinueWatchingArtwork.cachedBlur(item));
        });
    }

    private void revealContinueBackdrop(Bitmap next, Bitmap blurred) {
        int request = ++continueBackdropRequest;
        if (blurred != null && !blurred.isRecycled()) {
            continueBackdropBlurred = blurred;
            syncQuickPanelBackdrop();
        }
        continueBackdrop.animate().cancel();
        continueBackdropPrev.animate().cancel();
        continueScrim.animate().cancel();
        boolean animate = animations && !reducedMotion && !paused;
        long duration = motion(320);

        if (next != null) {
            Drawable existing = continueBackdrop.getDrawable();
            boolean sameBitmap = existing instanceof BitmapDrawable
                    && ((BitmapDrawable) existing).getBitmap() == next;
            if (!sameBitmap || continueBackdrop.getVisibility() != View.VISIBLE) {
                boolean crossfade = animate && existing != null
                        && continueBackdrop.getVisibility() == View.VISIBLE
                        && continueBackdrop.getAlpha() > 0.01f;
                if (crossfade) {
                    continueBackdropPrev.setImageDrawable(existing);
                    continueBackdropPrev.setAlpha(continueBackdrop.getAlpha());
                    continueBackdropPrev.setVisibility(View.VISIBLE);
                } else {
                    continueBackdropPrev.setImageDrawable(null);
                    continueBackdropPrev.setAlpha(0f);
                    continueBackdropPrev.setVisibility(View.GONE);
                }
                continueBackdrop.setImageBitmap(next);
                continueBackdrop.setAlpha(animate ? 0f : 1f);
                continueBackdrop.setVisibility(View.VISIBLE);
            }
        } else if (continueBackdrop.getVisibility() != View.VISIBLE) {
            continueBackdrop.setVisibility(View.VISIBLE);
        }

        if (continueScrim.getVisibility() != View.VISIBLE) {
            continueScrim.setAlpha(animate ? 0f : 1f);
            continueScrim.setVisibility(View.VISIBLE);
        }

        if (!animate) {
            continueBackdrop.setAlpha(1f);
            continueScrim.setAlpha(1f);
            continueBackdropPrev.setAlpha(0f);
            continueBackdropPrev.setVisibility(View.GONE);
            continueBackdropPrev.setImageDrawable(null);
            return;
        }

        android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.3f);
        continueBackdrop.animate()
                .alpha(1f)
                .setDuration(duration)
                .setInterpolator(interp)
                .withEndAction(() -> {
                    if (request != continueBackdropRequest) return;
                    continueBackdropPrev.setAlpha(0f);
                    continueBackdropPrev.setVisibility(View.GONE);
                    continueBackdropPrev.setImageDrawable(null);
                })
                .start();
        if (continueScrim.getAlpha() < 0.99f) {
            continueScrim.animate()
                    .alpha(1f)
                    .setDuration(duration)
                    .setInterpolator(interp)
                    .start();
        }
    }

    private void hideContinueBackdrop(boolean animate) {
        if (continueBackdrop == null || continueBackdropPrev == null || continueScrim == null) return;
        int request = ++continueBackdropRequest;
        continueBackdropKey = null;
        if (continueBackdropBlurred != null) {
            continueBackdropBlurred = null;
            syncQuickPanelBackdrop();
        }
        continueBackdrop.animate().cancel();
        continueBackdropPrev.animate().cancel();
        continueScrim.animate().cancel();
        if (!animate || (continueBackdrop.getVisibility() != View.VISIBLE
                && continueBackdropPrev.getVisibility() != View.VISIBLE
                && continueScrim.getVisibility() != View.VISIBLE)) {
            continueBackdrop.setAlpha(0f);
            continueBackdrop.setVisibility(View.GONE);
            continueBackdrop.setImageDrawable(null);
            continueBackdropPrev.setAlpha(0f);
            continueBackdropPrev.setVisibility(View.GONE);
            continueBackdropPrev.setImageDrawable(null);
            continueScrim.setAlpha(0f);
            continueScrim.setVisibility(View.GONE);
            return;
        }
        long duration = motion(240);
        android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.3f);
        if (continueBackdrop.getVisibility() == View.VISIBLE) {
            continueBackdrop.animate().alpha(0f).setDuration(duration).setInterpolator(interp)
                    .withEndAction(() -> {
                        if (request != continueBackdropRequest) return;
                        continueBackdrop.setVisibility(View.GONE);
                        continueBackdrop.setImageDrawable(null);
                    }).start();
        }
        if (continueBackdropPrev.getVisibility() == View.VISIBLE) {
            continueBackdropPrev.animate().alpha(0f).setDuration(duration).setInterpolator(interp)
                    .withEndAction(() -> {
                        if (request != continueBackdropRequest) return;
                        continueBackdropPrev.setVisibility(View.GONE);
                        continueBackdropPrev.setImageDrawable(null);
                    }).start();
        }
        if (continueScrim.getVisibility() == View.VISIBLE) {
            continueScrim.animate().alpha(0f).setDuration(duration).setInterpolator(interp)
                    .withEndAction(() -> {
                        if (request != continueBackdropRequest) return;
                        continueScrim.setVisibility(View.GONE);
                    }).start();
        }
    }

    private float collapsedGridOffset() {
        int inner = grid.getWidth() - grid.getPaddingLeft() - grid.getPaddingRight();
        int itemH = AppAdapter.itemHeightPx(AppAdapter.tileHeightPx(
                AppAdapter.tileWidthPx(inner, COLUMNS, density)), density);
        // Hide the next row completely below the viewport while leaving clean breathing room under the dock.
        return Math.max(0, grid.getHeight() - grid.getPaddingTop()
                - itemH * (1 + rowsBelowDock) - dockDecoration.rowInset());
    }

    private void cancelGridTransition() {
        gridTransitionRequest++;
        if (gridSlide != null) {
            gridSlide.removeAllListeners();
            gridSlide.removeAllUpdateListeners();
            gridSlide.cancel();
            gridSlide = null;
        }
        gridTransition = false;
    }

    private void setExpanded(boolean value) {
        if (expanded == value) return;
        // Home and the expanded grid use identical bounds, padding, and row positions. One GPU
        // translation owns the slide; reversals start at its current value without a relayout snap.
        cancelGridTransition();
        expanded = value;
        gridTransition = true;
        updateContinuePresentation();
        int transitionRequest = gridTransitionRequest;
        grid.stopScroll();
        // Expanding to row 2 keeps ambient glow lit so it transitions directly to the focused row-2 app
        // instead of fading to 0 for 300ms and restarting a second 360ms fade-in when the slide ends.
        hideHero(!value);
        topBar.animate().cancel();
        if (!value && (topBar.getVisibility() != View.VISIBLE || topBar.getAlpha() < 0.05f)) {
            topBar.setTranslationY(animations && !reducedMotion ? -dp(18) : 0f);
        }
        topBar.setVisibility(View.VISIBLE);
        android.view.ViewPropertyAnimator topFade = topBar.animate()
                .alpha(value ? 0f : 1f)
                .translationY(value && animations && !reducedMotion ? -dp(14) : 0f)
                .setDuration(motion(value ? 180 : 240))
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f))
                .withEndAction(() -> {
                    if (transitionRequest == gridTransitionRequest && expanded) {
                        topBar.setVisibility(View.INVISIBLE);
                        topBar.setTranslationY(0f);
                    }
                });
        if (topBar.isHardwareAccelerated()) topFade.withLayer();
        topFade.start();
        float target = value ? 0f : collapsedGridOffset();
        // Up on the dock can come before the glide back to the first row has finished. The slide
        // carries the rest of that scroll, so the collapsed dock lands at the top without a jump.
        int scroll = value ? 0 : distanceToFirstRow((GridLayoutManager) grid.getLayoutManager(), null);
        int[] unscrolled = {scroll};
        gridSlide = ValueAnimator.ofFloat(gridHost.getTranslationY(), target);
        gridSlide.setDuration(motion(360));
        gridSlide.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f));
        gridSlide.addUpdateListener(animation -> {
            if (transitionRequest != gridTransitionRequest || gridSlide != animation) return;
            gridHost.setTranslationY((Float) animation.getAnimatedValue());
            if (!value && hasContinueWatching()) updateContinuePresentation();
            if (unscrolled[0] != 0) {
                int left = Math.round(scroll * (1f - animation.getAnimatedFraction()));
                grid.scrollBy(0, unscrolled[0] - left);
                unscrolled[0] = left;
            }
            alignFocusedTile();
        });
        gridSlide.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (transitionRequest != gridTransitionRequest) return;
                gridSlide = null;
                gridTransition = false;
                updateContinuePresentation();
                View card = getCurrentFocus();
                // Only a tile: the App Library pill is in the grid too, but takes no glass or top shelf.
                RecyclerView.ViewHolder holder = card == null || card.getId() != R.id.card ? null
                        : grid.findContainingViewHolder(card);
                if (holder != null && holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION
                        && requestedFocusKey == null) {
                    int pos = holder.getBindingAdapterPosition();
                    alignTilePresentation(pos, card);
                    ensureTileVisible(pos, card);
                } else {
                    alignFocusedTile();
                }
            }
        });
        gridSlide.start();
    }

    @Override public void onFolderOpened(String key) {
        if (savingOrderNow || adapter.folder(key) == null) return;
        prepareFolder(key);
        folderReturnKey = key;
        folderBackdrop.setVisibility(View.VISIBLE);
        cancelGridTransition();
        homeGridHost.setTranslationY(expanded ? 0f : collapsedGridOffset());
        root.requestFocusFromTouch();
        homeGrid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        adapter = preparedFolderAdapter;
        grid = folderGrid;
        gridHost = folderGridHost;
        folderGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        syncFolderPresentation();
        homeGridHost.setVisibility(View.VISIBLE);
        animateFolder(true);
        focusTile(0);
    }

    private void syncFolderPresentation() {
        folderMotion.cancel();
        cancelGridTransition();
        topBar.animate().cancel();
        boolean inFolder = adapter.activeFolder() != null;
        updateContinuePresentation();
        homeGrid.setDescendantFocusability(inFolder ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        folderGrid.setDescendantFocusability(inFolder ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        folderGridHost.setVisibility(inFolder ? View.VISIBLE : View.INVISIBLE);
        homeGridHost.setVisibility(inFolder ? View.INVISIBLE : View.VISIBLE);
        HomeLayout.Folder folder = adapter.folder(adapter.activeFolder());
        folderPanel.setVisibility(inFolder ? View.VISIBLE : View.GONE);
        folderBackdrop.setAlpha(inFolder ? 1f : 0f);
        folderBackdrop.setVisibility(inFolder ? View.VISIBLE : View.GONE);
        folderTitle.setVisibility(folder != null ? View.VISIBLE : View.GONE);
        updateFolderTitle();
        topBar.setVisibility(inFolder || expanded ? View.INVISIBLE : View.VISIBLE);
        topBar.setAlpha(inFolder || expanded ? 0f : 1f);
        topBar.setTranslationY(0f);
        ((GridLayoutManager) grid.getLayoutManager()).setSpanCount(adapter.columns());
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) gridHost.getLayoutParams();
        int sideMargin = inFolder ? dp(180) : getResources().getDimensionPixelSize(R.dimen.home_grid_margin);
        lp.setMarginStart(sideMargin);
        lp.setMarginEnd(sideMargin);
        lp.topMargin = dp(inFolder ? 94 : 12);
        lp.bottomMargin = dp(inFolder ? 40 : 0);
        gridHost.setLayoutParams(lp);
        if (inFolder) layoutFolderContents();
        else {
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            gridHost.setLayoutParams(lp);
            int side = getResources().getDimensionPixelSize(R.dimen.home_grid_side_padding);
            grid.setPadding(side, dp(24), side, dp(40));
        }
        hideHero();
        hero.animate().cancel();
        hero.setAlpha(0f);
        ambient.animate().cancel();
        ambient.setAlpha(0f);
        hideGlass();
        grid.invalidateItemDecorations();
        ((GridLayoutManager) grid.getLayoutManager()).scrollToPositionWithOffset(0, 0);
        grid.post(() -> {
            updateGridPadding();
        });
    }

    private void closeFolder() {
        closeFolder(folderReturnKey);
    }

    private void closeFolder(String focus) {
        root.requestFocusFromTouch();
        for (int i = 0; i < folderGrid.getChildCount(); i++) {
            View child = folderGrid.getChildAt(i);
            child.findViewById(R.id.card).animate().cancel();
            child.findViewById(R.id.name).animate().cancel();
        }
        focusRequest++;
        requestedFocusKey = null;
        adapter = homeAdapter;
        grid = homeGrid;
        gridHost = homeGridHost;
        homeGridHost.setVisibility(View.VISIBLE);
        homeGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        folderGrid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (adapter.positionOf(focus) >= COLUMNS && !expanded) {
            expanded = true;
            updateGridPadding();
        }
        topBar.setVisibility(expanded ? View.INVISIBLE : View.VISIBLE);
        topBar.setAlpha(expanded ? 0f : 1f);
        topBar.setTranslationY(0f);
        animateFolder(false);
        focusKey(focus, 0);
    }

    private void animateFolder(boolean opening) {
        glass.animate().cancel();
        glass.setAlpha(0f);
        glassShown = false;
        folderMotion.start(opening, () -> {
            if (!opening) {
                folderGridHost.setVisibility(View.INVISIBLE);
                folderPanel.setVisibility(View.GONE);
                folderTitle.setVisibility(View.GONE);
                folderBackdrop.setVisibility(View.GONE);
            } else homeGridHost.setVisibility(View.INVISIBLE);
            updateFolderTitle();
            alignFocusedTile();
            updateGridPadding();
        });
    }

    private void prepareFolder(String key) {
        if (homeAdapter.folder(key) == null || adapter != homeAdapter) return;
        if (preparedFolderAdapter != null && key.equals(preparedFolderAdapter.activeFolder())) return;
        preparedFolderAdapter = homeAdapter.folderAdapter(key);
        folderGrid.setAdapter(preparedFolderAdapter);
        folderGridHost.setVisibility(View.INVISIBLE);
        layoutFolderContents();
    }

    private void layoutFolderContents() {
        AppAdapter contents = (AppAdapter) folderGrid.getAdapter();
        if (contents == null || contents.activeFolder() == null || root.getWidth() <= 0 || root.getHeight() <= 0) return;
        int innerWidth = root.getWidth() - dp(360);
        int tileHeight = AppAdapter.tileHeightPx(AppAdapter.tileWidthPx(innerWidth, contents.columns(), density));
        int rows = (contents.getItemCount() + contents.columns() - 1) / contents.columns();
        int maxPanelHeight = root.getHeight() - dp(106);
        int gridHeight = Math.min(maxPanelHeight - dp(32),
                rows * AppAdapter.itemHeightPx(tileHeight, density) + dp(36));
        int panelHeight = gridHeight + dp(32);
        int panelTop = dp(78) + (maxPanelHeight - panelHeight) / 2;
        FrameLayout.LayoutParams panel = (FrameLayout.LayoutParams) folderPanel.getLayoutParams();
        panel.height = panelHeight;
        panel.topMargin = panelTop;
        panel.bottomMargin = 0;
        folderPanel.setLayoutParams(panel);
        FrameLayout.LayoutParams host = (FrameLayout.LayoutParams) folderGridHost.getLayoutParams();
        host.height = gridHeight;
        host.topMargin = panelTop + dp(16);
        host.bottomMargin = 0;
        folderGridHost.setLayoutParams(host);
        folderGrid.setPadding(0, dp(18), 0, dp(18));
        FrameLayout.LayoutParams title = (FrameLayout.LayoutParams) folderTitle.getLayoutParams();
        title.topMargin = panelTop - dp(64);
        folderTitle.setLayoutParams(title);
        folderGrid.invalidateItemDecorations();
    }

    private void updateFolderTitle() {
        if (adapter == null) return;
        HomeLayout.Folder folder = adapter.folder(adapter.activeFolder());
        boolean unnamed = folder == null || folder.name.isEmpty();
        boolean revealed = !unnamed || folderTitle.isFocused();
        folderTitle.setText(unnamed ? folderTitle.isFocused() ? getString(R.string.untitled_folder) : "" : folder.name);
        folderTitle.setContentDescription(unnamed ? getString(R.string.untitled_folder) : folder.name);
        folderTitle.setBackgroundResource(revealed ? R.drawable.pill_bg : 0);
        // Keep the empty title in the D-pad path, but draw nothing until the user goes Up to it.
        if (!folderMotion.isRunning()) folderTitle.setAlpha(revealed ? 1f : 0f);
    }

    private boolean isTileFocused(int position) {
        View focused = getCurrentFocus();
        if (focused == null || focused.getId() != R.id.card) return false;
        RecyclerView.ViewHolder holder = grid.findContainingViewHolder(focused);
        return holder != null && holder.getBindingAdapterPosition() == position;
    }

    private void returnHome() {
        if (!paused && !folderMotion.isRunning() && animations && !reducedMotion) {
            if (adapter != homeAdapter) {
                if (expanded) {
                    expanded = false;
                    homeGridHost.setTranslationY(collapsedGridOffset());
                    GridLayoutManager lm = (GridLayoutManager) homeGrid.getLayoutManager();
                    if (lm != null) lm.scrollToPositionWithOffset(0, 0);
                }
                closeFolder(homeAdapter.keyAt(0));
                return;
            }
            if (expanded) {
                GridLayoutManager lm = (GridLayoutManager) homeGrid.getLayoutManager();
                if (lm != null && lm.findViewByPosition(0) == null) {
                    homeGrid.stopScroll();
                    lm.scrollToPositionWithOffset(0, 0);
                }
                setExpanded(false);
                focusTile(0);
                return;
            }
            if (!isTileFocused(0)) focusTile(0);
            return;
        }
        // Older RecyclerView/Android TV focus recovery can pull the viewport back to a recycled
        // bottom-row child while Home is laying out. Release that child before resetting the grid.
        root.requestFocusFromTouch();
        adapter = homeAdapter;
        grid = homeGrid;
        gridHost = homeGridHost;
        homeGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        // Android 9 delivers a new Home intent while paused, then calls onResume. Persist the
        // reset now so onResume cannot restore the app from the old, scrolled row.
        lastFocused = 0;
        lastFocusedKey = adapter.keyAt(0);
        expanded = false;
        syncFolderPresentation();
        ((GridLayoutManager) grid.getLayoutManager()).scrollToPositionWithOffset(0, 0);
        focusTile(0);
    }

    private void focusTile(int position) {
        libraryRequested = false;
        if (paused) return;
        if (adapter.appCount() == 0) {
            if (!focusLibrary()) firstTopButton().requestFocus();
            return;
        }
        int pos = Math.max(0, Math.min(position, adapter.appCount() - 1));
        String key = adapter.keyAt(pos);
        lastFocused = pos;
        lastFocusedKey = key;
        requestedFocusKey = key;
        int request = ++focusRequest;
        grid.stopScroll();
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(pos);
        if (holder == null) grid.scrollToPosition(pos);
        requestTileFocus(key, request, 0);
    }

    private void requestTileFocus(String key, int request, int attempt) {
        if (paused || request != focusRequest || tileMenu != null || editDialog != null) return;
        if (attempt > 24) { requestedFocusKey = null; return; }
        int pos = adapter.positionOf(key);
        if (pos < 0) { requestedFocusKey = null; return; }
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(pos);
        if (holder != null && !grid.isComputingLayout() && !grid.hasPendingAdapterUpdates()) {
            View card = holder.itemView.findViewById(R.id.card);
            // A remote/mouse click on a dialog can leave the window in touch mode. Explicitly
            // return focus to the requested tile before OK can activate a different app.
            if (card.requestFocusFromTouch()) {
                // A successful request is not proof that focus survived layout. Older TV builds
                // can restore the previous header button later in the same frame. Keep the intent
                // until the next traversal finishes, then retry if the card lost focus.
                grid.postOnAnimation(() -> grid.post(() -> {
                    if (paused || request != focusRequest || tileMenu != null || editDialog != null) return;
                    int currentPosition = adapter.positionOf(key);
                    RecyclerView.ViewHolder current = currentPosition < 0 ? null
                            : grid.findViewHolderForAdapterPosition(currentPosition);
                    if (current == holder && holder.getBindingAdapterPosition() == currentPosition
                            && card.isFocused() && !grid.hasPendingAdapterUpdates()) {
                        boolean alreadyFocused = currentPosition == lastFocused && key.equals(lastFocusedKey);
                        requestedFocusKey = null;
                        if (alreadyFocused) {
                            if (!gridTransition) ensureTileVisible(currentPosition, card);
                        } else {
                            onTileFocused(currentPosition, card);
                        }
                    } else {
                        requestTileFocus(key, request, attempt + 1);
                    }
                }));
                return;
            }
        }
        // Attached views can briefly refuse focus during a rebuild as well. Do not leave the
        // pending key stuck forever just because a holder happened to exist on the first attempt.
        if (attempt < 24) {
            grid.postOnAnimation(() -> requestTileFocus(key, request, attempt + 1));
        } else {
            requestedFocusKey = null;
        }
    }

    private void focusKey(String key, int fallback) {
        if (paused || tileMenu != null) return;
        int pos = adapter.positionOf(key);
        focusTile(pos >= 0 ? pos : fallback);
    }

    // ---- app actions and remote reordering -------------------------------------------------------

    boolean handleTopBarDirection(View focused, KeyEvent event) {
        List<View> buttons = new ArrayList<>();
        for (View button : headerButtons())
            if (button.getVisibility() == View.VISIBLE) buttons.add(button);
        int index = buttons.indexOf(focused);
        if (index < 0) return false;
        if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (adapter.appCount() > 0) playNavigationSound(code);
            if (!continueShelf.isShown() || !continueShelf.focusRemembered()) focusTile(Math.min(lastFocused, COLUMNS - 1));
        } else {
            focusRequest++;
            requestedFocusKey = null;
            libraryRequested = false;
            if (rtlMenuBar && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT))
                code = code == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            int next = code == KeyEvent.KEYCODE_DPAD_LEFT ? Math.max(0, index - 1)
                    : code == KeyEvent.KEYCODE_DPAD_RIGHT ? Math.min(buttons.size() - 1, index + 1) : index;
            if (next != index && buttons.get(next).requestFocusFromTouch()) playNavigationSound(event.getKeyCode());
        }
        return true;
    }

    private int dp(float value) { return Math.round(value * density); }

    /** KEYCODE_SETTINGS, or a vendor code listed in settings_key_keycodes (TCL Google TV remotes send 83). */
    private boolean isSettingsKey(int code) {
        if (code == KeyEvent.KEYCODE_SETTINGS) return true;
        for (int listed : settingsKeycodes) if (listed == code) return true;
        return false;
    }

    private static boolean isConfirm(int key) {
        return key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_BUTTON_A;
    }

    @Override
    public boolean onTileClicked() {
        if (folderMotion.isRunning()) return true;
        if (movingKey != null) {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            saveMove();
            return true;
        }
        if (tileMenu != null || savingOrderNow) return true;
        playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
        return false;
    }

    @android.annotation.SuppressLint("RtlHardcoded")
    @Override
    public void onTileLongPressed(int position, View card) {
        if (movingKey != null || tileMenu != null || savingOrderNow || paused || folderMotion.isRunning()) return;
        String key = adapter.keyAt(position);
        if (key == null) return;
        final int fallback = position;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(8), dp(8), dp(8), dp(8));
        TextView title = new TextView(this);
        title.setText(adapter.labelAt(position));
        title.setTextSize(13);
        title.setTextColor(0xCFFFFFFF);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(14), dp(8), dp(14), dp(12));
        panel.addView(title);
        PopupWindow popup = new PopupWindow(panel, dp(264), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(dp(16));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setAnimationStyle(0);
        tileMenu = popup;
        restoreMenuFocus = true;
        menuReleaseGuard = true;
        TextView move = addAppAction(panel, R.string.move_app, R.drawable.ic_move, () -> {
            dismissTileMenu(false);
            beginMove(key);
        });
        if (adapter.isApp(position)) {
            boolean inDock = adapter.activeFolder() == null && position < COLUMNS;
            addAppAction(panel, inDock ? R.string.tile_replace_in_dock : R.string.tile_add_to_dock, R.drawable.ic_move, () -> {
                dismissTileMenu(false);
                showDockTargets(key, inDock);
            });
        }
        if (adapter.isFolder(position)) {
            addAppAction(panel, R.string.rename_folder, R.drawable.ic_folder, () -> {
                dismissTileMenu(false);
                renameFolder(key);
            });
        } else if (adapter.isApp(position)) {
            boolean inFolder = adapter.activeFolder() != null;
            addAppAction(panel, inFolder ? R.string.remove_from_folder : R.string.move_to, R.drawable.ic_folder, () -> {
                dismissTileMenu(false);
                if (inFolder) removeFolderItem(key);
                else showMoveTo(key);
            });
            if(SystemSettings.appInfo(this,adapter.packageAt(position))!=null)
                addAppAction(panel, R.string.app_settings, R.drawable.ic_settings, () -> {
                dismissTileMenu(false);
                adapter.openAppSettings(key);
            });
            String targetPkg = adapter.packageAt(position);
            String targetLabel = adapter.labelAt(position);
            if (QuickSettingsActions.canForceStopApp(targetPkg, getPackageName())) {
                addAppAction(panel, R.string.tile_force_stop, R.drawable.ic_force_stop, () -> {
                    dismissTileMenu(false);
                    QuickSettingsActions.forceStopApp(this, targetPkg, targetLabel);
                });
            }
            if (appLibraryEnabled) addAppAction(panel, R.string.library_remove_shortcut, R.drawable.ic_quick_close, () -> {
                dismissTileMenu(false);
                removeFromHome(key);
            });
        }
        popup.setOnDismissListener(() -> {
            if (tileMenu == popup) tileMenu = null;
            adapter.setMenuKey(null);
            if (restoreMenuFocus && !paused) focusKey(key, fallback);
        });
        // Use transformed screen bounds so the gap starts at the focused tile's visible edge.
        Rect tile = new Rect();
        card.getGlobalVisibleRect(tile);
        int[] screen = new int[2], window = new int[2];
        root.getLocationOnScreen(screen);
        root.getLocationInWindow(window);
        int inset = dp(16), gap = dp(12);
        int leftSpace = tile.left - screen[0] - inset - gap;
        int rightSpace = screen[0] + root.getWidth() - inset - tile.right - gap;
        boolean right = rightSpace >= dp(264) || (leftSpace < dp(264) && rightSpace >= leftSpace);
        int width = Math.min(dp(264), Math.max(1, right ? rightSpace : leftSpace));
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight() - inset * 2, View.MeasureSpec.AT_MOST));
        int height = panel.getMeasuredHeight();
        popup.setWidth(width);
        popup.setHeight(height);
        int x = right ? tile.right + gap : tile.left - gap - width;
        int y = Math.max(screen[1] + inset, Math.min(tile.centerY() - height / 2,
                screen[1] + root.getHeight() - inset - height));
        panel.setBackground(new FrostedGlassDrawable(root,
                new Rect(x - screen[0], y - screen[1], x - screen[0] + width, y - screen[1] + height),
                density, 26));
        adapter.setMenuKey(key);
        popup.showAtLocation(root, Gravity.TOP | Gravity.LEFT,
                x - screen[0] + window[0], y - screen[1] + window[1]);
        panel.setAlpha(0f);
        panel.setPivotX(right ? 0 : width);
        panel.setPivotY(height / 2f);
        panel.setScaleX(.94f); panel.setScaleY(.94f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(motion(180))
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        move.requestFocusFromTouch();
    }


    /** A dock shortcut edits the same atomic layout as Move and folders. */
    private void showDockTargets(String key, boolean replacing) {
        HomeLayout original = homeAdapter.snapshotLayout();
        List<String> visible = homeAdapter.keys();
        int offset = replacing ? Math.min(COLUMNS, visible.size()) : 0;
        int count = replacing ? visible.size()-offset : Math.min(COLUMNS, visible.size());
        if (count == 0) return;
        String[] labels = new String[count];
        for (int i=0;i<count;i++) labels[i]=homeAdapter.labelAt(offset+i);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(replacing ? R.string.tile_replace_in_dock : R.string.tile_add_to_dock)
                .setAdapter(new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
                    @Override public View getView(int position, View convertView, ViewGroup parent) {
                        TextView row=(TextView)super.getView(position,convertView,parent);
                        row.setTextColor(getResources().getColorStateList(R.color.glass_action_text,getTheme()));
                        row.setTextSize(17); row.setMinHeight(dp(52)); row.setPadding(dp(18),dp(12),dp(18),dp(12));
                        row.setBackgroundResource(R.drawable.glass_menu_row); return row;
                    }
                }, (d,which) -> {
                    editDialog=null;
                    HomeLayout draft=original.copy();
                    String target=visible.get(offset+which);
                    if (!key.equals(target)) {
                        // Adding chooses a dock place for this app. Replacing swaps this dock app with that place.
                        draft.placeInDock(key,target,replacing);
                        saveFolderChange(draft,key);
                    }
                }).setNegativeButton(R.string.cancel,null).create();
        showEditDialog(dialog,key,false);
    }

    private void showMoveTo(String key) {
        if (savingOrderNow) return;
        HomeLayout layout = adapter.snapshotLayout();
        List<String> labels = new ArrayList<>(), destinations = new ArrayList<>();
        labels.add(getString(R.string.new_folder));
        destinations.add("new");
        if (adapter.activeFolder() != null) {
            labels.add(getString(R.string.move_to_home));
            destinations.add(null);
        }
        for (HomeLayout.Folder folder : layout.folders.values()) {
            if (folder.id.equals(adapter.activeFolder())) continue;
            labels.add(folder.name.isEmpty() ? getString(R.string.unnamed_folder) : folder.name);
            destinations.add(folder.id);
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.move_to)
                .setAdapter(new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
                    @Override public View getView(int position, View convertView, ViewGroup parent) {
                        TextView row = (TextView) super.getView(position, convertView, parent);
                        row.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                        row.setTextSize(17);
                        row.setTextColor(getResources().getColorStateList(R.color.glass_action_text, getTheme()));
                        row.setBackgroundResource(R.drawable.glass_menu_row);
                        row.setMinHeight(dp(52));
                        row.setPadding(dp(18), dp(12), dp(18), dp(12));
                        android.graphics.drawable.Drawable icon = getDrawable(R.drawable.ic_folder).mutate();
                        icon.setBounds(0, 0, dp(22), dp(22));
                        row.setCompoundDrawablesRelative(icon, null, null, null);
                        row.setCompoundDrawablePadding(dp(14));
                        row.setCompoundDrawableTintList(getResources().getColorStateList(R.color.glass_action_text, getTheme()));
                        return row;
                    }
                }, (d, which) -> {
                    editDialog = null;
                    String destination = destinations.get(which);
                    if ("new".equals(destination)) editFolderName(key, null);
                    else {
                        HomeLayout draft = adapter.snapshotLayout();
                        draft.moveTo(key, destination);
                        saveFolderChange(draft, destination == null ? key : destination);
                    }
                }).setNegativeButton(R.string.cancel, null).create();
        showEditDialog(dialog, key, false);
    }

    private void renameFolder(String key) {
        if (!savingOrderNow && adapter.folder(key) != null) editFolderName(null, key);
    }

    private void editFolderName(String appKey, String folderKey) {
        HomeLayout.Folder folder = adapter.folder(folderKey);
        if (folderKey != null && folder == null) return;
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        input.setTextColor(Color.WHITE);
        input.setTextSize(22);
        input.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        input.setPadding(dp(24), dp(16), dp(24), dp(16));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        input.setHint(R.string.folder_name);
        input.setText(folder != null ? folder.name : suggestFolderName(appKey));
        input.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(folder != null ? R.string.rename_folder : R.string.new_folder)
                .setView(input).setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.done, null).create();
        showEditDialog(dialog, appKey != null ? appKey : folderKey, true);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            HomeLayout draft = adapter.snapshotLayout();
            String focus;
            if (folderKey == null) focus = draft.createFolder(appKey, name);
            else {
                HomeLayout.Folder target = draft.folders.get(folderKey);
                if (target == null) {
                    editDialog = null;
                    dialog.dismiss();
                    return;
                }
                target.name = name;
                focus = folderKey;
            }
            editDialog = null;
            dialog.dismiss();
            saveFolderChange(draft, focus);
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        input.requestFocus();
    }

    private String suggestFolderName(String appKey) {
        if (appKey == null) return "";
        int pos = adapter.positionOf(appKey);
        String pkg = pos >= 0 ? adapter.packageAt(pos) : null;
        String label = pos >= 0 ? adapter.labelAt(pos) : null;
        if (pkg == null) {
            ComponentName cn = ComponentName.unflattenFromString(appKey);
            if (cn != null) pkg = cn.getPackageName();
        }
        return FolderNamer.suggest(this, pkg, label);
    }

    private void showEditDialog(AlertDialog dialog, String focus, boolean keyboard) {
        editDialog = dialog;
        boolean returnToTitle = folderTitle.isFocused();
        hideGlass();
        dialog.setOnDismissListener(d -> {
            if (editDialog == dialog) editDialog = null;
            if (!paused && !savingOrderNow && editDialog == null) {
                if (returnToTitle && adapter.activeFolder() != null) folderTitle.requestFocusFromTouch();
                else focusKey(focus, lastFocused);
            }
        });
        if (keyboard && dialog.getWindow() != null) {
            // Anchor the editor above the TV keyboard; neither window may pan or resize Home.
            Window window = dialog.getWindow();
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            android.view.WindowManager.LayoutParams params = window.getAttributes();
            params.y = dp(24);
            window.setAttributes(params);
        }
        dialog.show();
        NavSound.attachDialog(dialog, () -> navigationSounds);
        if (!keyboard && dialog.getListView() != null) {
            dialog.getListView().setSelector(new ColorDrawable(Color.TRANSPARENT));
            dialog.getListView().setPadding(dp(12), 0, dp(12), dp(4));
            dialog.getListView().setDivider(null);
            dialog.getListView().setSelection(0);
            dialog.getListView().requestFocusFromTouch();
        }
        if (dialog.getWindow() != null) {
            // Keep the first measured frame opaque, then capture only the dialog's footprint.
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0xFF343840));
            dialog.getWindow().setLayout(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT);
            dialog.getWindow().setDimAmount(.32f);
            View decor = dialog.getWindow().getDecorView();
            int[] previous = {Integer.MIN_VALUE, 0, 0, 0};
            Runnable material = () -> {
                if (!dialog.isShowing() || decor.getWidth() <= 0 || decor.getHeight() <= 0) return;
                int[] location = new int[2], home = new int[2];
                decor.getLocationOnScreen(location);
                root.getLocationOnScreen(home);
                int x = location[0] - home[0], y = location[1] - home[1];
                int width = decor.getWidth(), height = decor.getHeight();
                if (previous[0] == x && previous[1] == y && previous[2] == width && previous[3] == height) return;
                previous[0] = x; previous[1] = y; previous[2] = width; previous[3] = height;
                dialog.getWindow().setBackgroundDrawable(new FrostedGlassDrawable(root,
                        new Rect(x, y, x + width, y + height), density, 28));
            };
            decor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> material.run());
            decor.post(material);
            for (int which : new int[]{AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE}) {
                android.widget.Button button = dialog.getButton(which);
                if (button == null) continue;
                button.setAllCaps(false);
                button.setTextSize(16);
                button.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
                button.setTextColor(getResources().getColorStateList(R.color.glass_action_text, getTheme()));
                button.setBackgroundResource(R.drawable.glass_menu_row);
                button.setPadding(dp(18), dp(10), dp(18), dp(10));
            }
        }
    }

    private void removeFolderItem(String key) {
        if (savingOrderNow || key == null || adapter.activeFolder() == null) return;
        int position = adapter.positionOf(key);
        if (position < 0) return;
        String label = adapter.labelAt(position);
        List<String> remaining = adapter.keys();
        remaining.remove(key);
        String next = remaining.isEmpty() ? key : remaining.get(Math.min(position, remaining.size() - 1));
        HomeLayout draft = adapter.snapshotLayout();
        draft.moveTo(key, null);
        saveFolderChange(draft, next, !remaining.isEmpty(), label);
    }

    private void saveFolderChange(HomeLayout draft, String focus) {
        saveFolderChange(draft, focus, false, null);
    }

    private void saveFolderChange(HomeLayout draft, String focus, boolean keepFolder, String removedLabel) {
        if (savingOrderNow) return;
        savingOrderNow = true;
        savingLayout = draft.copy();
        final String originalFolder = adapter.activeFolder();
        AppOrderStore.WRITER.execute(() -> {
            boolean saved = layoutStore.write(draft);
            handler.post(() -> {
                if (isDestroyed()) return;
                savingOrderNow = false;
                savingLayout = null;
                if (saved) {
                    preparedFolderAdapter = null;
                    boolean staying = originalFolder != null && draft.folders.containsKey(originalFolder)
                            && (keepFolder || originalFolder.equals(focus));
                    if (adapter != homeAdapter) homeAdapter.restoreLayout(draft);
                    if (originalFolder != null && !staying) {
                        closeFolder(focus);
                    } else if (staying) {
                        adapter.restoreLayout(draft);
                        preparedFolderAdapter = adapter;
                        layoutFolderContents();
                        updateFolderTitle();
                    } else {
                        adapter.restoreLayout(draft);
                        syncFolderPresentation();
                    }
                    if (!paused) {
                        if (staying && originalFolder.equals(focus)) folderTitle.requestFocusFromTouch();
                        else focusKey(focus, lastFocused);
                        if (removedLabel != null) root.announceForAccessibility(
                                getString(R.string.folder_item_removed, removedLabel));
                    }
                } else if (!paused) {
                    Toast.makeText(this, R.string.folder_save_failed, Toast.LENGTH_LONG).show();
                    focusKey(lastFocusedKey, lastFocused);
                }
                if (refreshPending) {
                    refreshPending = false;
                    reloadTiles();
                    syncFolderPresentation();
                    if (!paused) focusKey(focus, 0);
                }
            });
        });
    }

    private TextView addAppAction(LinearLayout panel, int title, int icon, Runnable action) {
        TextView row = new TextView(this);
        row.setText(title);
        row.setTextSize(16);
        row.setTextColor(getResources().getColorStateList(R.color.app_action_text, getTheme()));
        row.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(50));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        android.graphics.drawable.Drawable glyph = getDrawable(icon).mutate();
        glyph.setBounds(0, 0, dp(20), dp(20));
        row.setCompoundDrawablesRelative(glyph, null, null, null);
        row.setCompoundDrawablePadding(dp(12));
        row.setCompoundDrawableTintList(getResources().getColorStateList(R.color.app_action_text, getTheme()));
        row.setBackgroundResource(R.drawable.glass_menu_row);
        row.setFocusable(true);
        row.setClickable(true);
        row.setSoundEffectsEnabled(navigationSounds);
        row.setOnClickListener(v -> {
            playNavigationSound(KeyEvent.KEYCODE_DPAD_CENTER);
            action.run();
        });
        row.setOnKeyListener((v, code, event) -> {
            if (isConfirm(code)) {
                // The release of the long press must not activate the newly focused menu action.
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                    menuReleaseGuard = false;
                if (menuReleaseGuard) {
                    if (event.getAction() == KeyEvent.ACTION_UP) menuReleaseGuard = false;
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    playNavigationSound(code);
                    action.run();
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int index = panel.indexOfChild(row);
                    int next = code == KeyEvent.KEYCODE_DPAD_UP ? index - 1 : index + 1;
                    if (next >= 1 && next < panel.getChildCount()) {
                        playNavigationSound(code);
                        panel.getChildAt(next).requestFocus();
                    }
                }
                return true;
            }
            return false;
        });
        panel.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void dismissTileMenu(boolean restoreFocus) {
        restoreMenuFocus = restoreFocus;
        if (tileMenu != null) tileMenu.dismiss();
    }

    private void beginMove(String key) {
        if (adapter.positionOf(key) < 0) return;
        moveSnapshot = adapter.keys();
        movingKey = key;
        moveScrollX = moveScrollY = 0;
        confirmDown = false;
        adapter.setMovingKey(key);
        moveIndicator.setVisibility(View.VISIBLE);
        focusKey(key, 0);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if(appLibrary!=null && !appLibrary.popup.isShowing()) {
            int code=event.getKeyCode();
            if(code==KeyEvent.KEYCODE_BACK){
                if(event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled())appLibrary.close();
                return true;
            }
            if(isConfirm(code)||code==KeyEvent.KEYCODE_DPAD_UP||code==KeyEvent.KEYCODE_DPAD_DOWN
                    ||code==KeyEvent.KEYCODE_DPAD_LEFT||code==KeyEvent.KEYCODE_DPAD_RIGHT)return true;
        }
        if (RemoteButtonMapper.handle(this, event)) return true;
        if(event.getKeyCode()>=1000 && integrationConfig!=null && RemoteKeys.handle(this,event,
                mappedAppKeys.get(event.getKeyCode()),
                mappedHoldAppKeys.get(event.getKeyCode())))return true;
        String mapped = mappedAppScancodes.get(event.getScanCode());
        if (mapped == null) mapped = mappedAppKeys.get(event.getKeyCode());
        if (mapped != null && !RemoteLearning.reserved(event.getKeyCode())) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) RemoteKeys.launch(this, mapped);
            return true;
        }
        if (isSettingsKey(event.getKeyCode())) {
            // settings_key_panel (on by default): toggle the glass control panel, matching long-press Home;
            // off, open the TV's own Settings (or close the panel if already open).
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                if (quickSettings != null) quickSettings.dismiss();
                else if (settingsKeyPanel) openQuickSettings();
                else openSettings(Settings.ACTION_SETTINGS);
            }
            return true;
        }
        if (quickSettings != null)
            return quickSettings.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
        if (continueShelf.hasFocus()) {
            if (continueShelf.handle(event)) return true;
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_BUTTON_A)
                return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();
        if (folderMotion.isRunning() && code != KeyEvent.KEYCODE_BACK
                && (isConfirm(code) || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) return true;
        if (code == KeyEvent.KEYCODE_MENU && movingKey == null && tileMenu == null && editDialog == null
                && !paused && quickSettings == null && appLibrary == null) {
            View focused = getCurrentFocus();
            RecyclerView.ViewHolder holder = focused == null ? null : grid.findContainingViewHolder(focused);
            if (holder != null) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled())
                    onTileLongPressed(holder.getBindingAdapterPosition(), focused);
                return true;
            }
        }
        if (android.util.Log.isLoggable("TvHomeMotion", android.util.Log.DEBUG)
                && event.getAction() == KeyEvent.ACTION_DOWN)
            android.util.Log.d("TvHomeMotion", "key=" + code + " expanded=" + expanded
                    + " transition=" + gridTransition + " offset=" + gridHost.getTranslationY()
                    + " requested=" + requestedFocusKey + " last=" + lastFocused
                    + " paused=" + paused + " focus=" + getCurrentFocus());
        if (movingKey == null) {
            boolean arrow = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
            if (arrow && !paused && tileMenu == null && editDialog == null && !savingOrderNow) {
                // Visible header focus takes priority over a stale pending tile request.
                if (handleTopBarDirection(getCurrentFocus(), event)) return true;
                if (handleLibraryDirection(getCurrentFocus(), event)) return true;
                // Continue from the latest requested key even when RecyclerView still holds focus
                // on an old/recycled child. Android's geometric focus search cannot do that.
                int position = adapter.positionOf(requestedFocusKey);
                if (position < 0) {
                    View focused = getCurrentFocus();
                    RecyclerView.ViewHolder holder = focused == null ? null
                            : grid.findContainingViewHolder(focused);
                    if (holder != null) position = holder.getBindingAdapterPosition();
                    else if (focused == root || focused == grid || focused == null)
                        position = adapter.positionOf(lastFocusedKey);
                }
                if (position >= 0) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        int dx = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 0);
                        int dy = code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0);
                        adapter.setNavigationDirection(dx, dy);
                        onTileVerticalKey(position, code);
                    }
                    return true;
                }
            }
            return super.dispatchKeyEvent(event);
        }
        if (isConfirm(code)) {
            if (!savingOrderNow) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) confirmDown = true;
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    boolean confirm = confirmDown && !event.isCanceled();
                    confirmDown = false;
                    if (confirm) saveMove();
                }
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!savingOrderNow && event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) finishMove(false, true);
            return true;
        }
        AppOrder.Direction direction = GridNavigation.direction(code, rtlAppGrid);
        if (direction == null) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN && !savingOrderNow) {
            int from = adapter.positionOf(movingKey);
            int to = adapter.activeFolder() == null
                    ? AppOrder.target(from, adapter.appCount(), adapter.columns(), direction)
                    : AppOrder.centeredTarget(from, adapter.appCount(), adapter.columns(), direction);
            if (adapter.activeFolder() == null && !expanded && to >= COLUMNS) setExpanded(true);
            if (to != from) {
                playNavigationSound(code);
                animateMove(from, to);
                focusKey(movingKey, to);
            }
        }
        return true;
    }

    private void animateMove(int from, int to) {
        int scrollX = moveScrollX, scrollY = moveScrollY;
        java.util.Map<String, android.graphics.Point> before = new java.util.HashMap<>();
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            int pos = grid.getChildAdapterPosition(child);
            // Tiles only: the App Library row after the last row has no key and never moves.
            if (pos < 0 || adapter.keyAt(pos) == null) continue;
            before.put(adapter.keyAt(pos), new android.graphics.Point(
                    child.getLeft() + Math.round(child.getTranslationX()),
                    child.getTop() + Math.round(child.getTranslationY())));
            child.animate().cancel();
            child.setTranslationX(0f);
            child.setTranslationY(0f);
        }
        adapter.move(from, to);
        grid.invalidateItemDecorations();
        int animationRequest = ++moveAnimationRequest;
        grid.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                grid.getViewTreeObserver().removeOnPreDrawListener(this);
                if (paused || movingKey == null || animationRequest != moveAnimationRequest) return true;
                for (int i = 0; i < grid.getChildCount(); i++) {
                    View child = grid.getChildAt(i);
                    int pos = grid.getChildAdapterPosition(child);
                    String key = adapter.keyAt(pos);
                    android.graphics.Point old = key == null ? null : before.get(key);
                    if (old == null || key.equals(movingKey)) continue;
                    // Focus may scroll before this layout is drawn. Subtract that shared movement
                    // so unchanged rows do not animate back to their old viewport coordinates.
                    child.setTranslationX(old.x - (moveScrollX - scrollX) - child.getLeft());
                    child.setTranslationY(old.y - (moveScrollY - scrollY) - child.getTop());
                    child.animate().translationX(0).translationY(0).setDuration(motion(140)).start();
                }
                return true;
            }
        });
    }

    private void saveMove() {
        if (movingKey == null || savingOrderNow) return;
        savingOrderNow = true;
        savingLayout = adapter.snapshotLayout();
        final HomeLayout confirmed = savingLayout.copy();
        AppOrderStore.WRITER.execute(() -> {
            boolean saved = layoutStore.write(confirmed);
            handler.post(() -> {
                if (isDestroyed()) return;
                savingOrderNow = false;
                savingLayout = null;
                if (saved) {
                    if (adapter != homeAdapter) homeAdapter.restoreLayout(confirmed);
                    finishMove(true, !paused);
                } else if (paused) {
                    finishMove(false, false);
                } else {
                    Toast.makeText(this, R.string.app_order_failed, Toast.LENGTH_LONG).show();
                }
                if (refreshPending) {
                    refreshPending = false;
                    if (movingKey != null) finishMove(false, false);
                    String key = lastFocusedKey;
                    int slot = lastFocused;
                    reloadTiles();
                    syncFolderPresentation();
                    if (!paused) focusKey(key, slot);
                }
            });
        });
    }

    private void finishMove(boolean saved, boolean restoreFocus) {
        String key = movingKey;
        int fallback = adapter.positionOf(key);
        if (!saved && moveSnapshot != null) adapter.applyOrder(moveSnapshot);
        movingKey = null;
        moveAnimationRequest++;
        moveSnapshot = null;
        confirmDown = false;
        adapter.setMovingKey(null);
        moveIndicator.setVisibility(View.GONE);
        // Never leave a translation on a recycled item after cancelling mid-animation.
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            child.animate().cancel();
            child.setTranslationX(0f);
            child.setTranslationY(0f);
        }
        if (restoreFocus) {
            focusKey(key, Math.max(0, fallback));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (ACTION_QUICK_SETTINGS.equals(intent.getAction())) {
            setIntent(new Intent(Intent.ACTION_MAIN));
            boolean explicitFocus = intent.hasExtra(EXTRA_QUICK_FOCUS);
            int focus = intent.getIntExtra(EXTRA_QUICK_FOCUS, R.id.quickAllSettings);
            if (!explicitFocus && (quickSettings != null || (paused && quickSettingsWasOpenOnPause))) {
                quickSettingsWasOpenOnPause = false;
                resumeQuickSettings = false;
                if (quickSettings != null) quickSettings.dismiss();
            } else if (paused) {
                quickSettingsFocus = focus;
                resumeQuickSettings = true;
                quickLaunchAt = SystemClock.elapsedRealtime();
            } else if (explicitFocus) {
                quickSettingsFocus = focus;
                if (quickSettings == null) showQuickSettings();
            } else {
                openQuickSettings();
            }
            return;
        }
        quickSettingsWasOpenOnPause = false;
        resumeQuickSettings = false;
        restoreContinueFocus = false;
        onlyPaused = false;
        if (appLibrary != null) appLibrary.close();
        dismissTileMenu(false);
        if (editDialog != null) editDialog.dismiss();
        if (movingKey != null && !savingOrderNow) finishMove(false, false);
        if (quickSettings != null) {
            if (paused) quickSettings.closeWithoutFocus();
            else {
                handleHomeWithOpenPanel();
                return;
            }
        }
        if (!savingOrderNow) returnHome();
    }

    // ---- App Library -------------------------------------------------------------------------------

    @Override
    public void onLibraryRequested() {
        if (!appLibraryEnabled || paused || appLibrary != null) return;
        if (openPopup != null) openPopup.dismiss();
        if (quickSettings != null) quickSettings.closeWithoutFocus();
        hideGlass();
        hideHero();
        appLibrary = new AppLibraryDialog(this, root, animations, reducedMotion, navigationSounds,
                homeAdapter::containsPackage, () -> {
                    // A shortcut added or removed: rebuild the tiles under the shelf, without moving focus to them.
                    reloadTiles();
                    syncFolderPresentation();
                }, () -> {
                    appLibrary = null;
                    if (!paused && !isFinishing()) grid.post(() -> {
                        if (!paused && appLibrary == null) {
                            if (libraryFromTopBar && btnLibraryTop.getVisibility() == View.VISIBLE) {
                                libraryFromTopBar = false;
                                btnLibraryTop.requestFocusFromTouch();
                            } else if (!focusLibrary()) focusKey(lastFocusedKey, lastFocused);
                        }
                    });
                });
        appLibrary.show();
    }

    @Override
    public void onLibraryFocused() {
        focusRequest++;
        requestedFocusKey = null;
        hideGlass();
        hideHero();
    }

    /**
     * Focus on the App Library pill after the last row, expanding Home's grid first and scrolling the pill on
     * screen. False when there is none (switched off, or inside a folder).
     */
    private boolean focusLibrary() {
        if (paused || adapter != homeAdapter || !adapter.isLibraryAt(adapter.appCount())) return false;
        int position = adapter.appCount();
        int request = ++focusRequest;
        requestedFocusKey = null;
        libraryRequested = true;
        // The pill spans a whole row, so it always starts the row after the last app, even below a short dock.
        if (!expanded && position > 0) setExpanded(true);
        grid.stopScroll();
        if (grid.findViewHolderForAdapterPosition(position) == null) grid.scrollToPosition(position);
        grid.post(() -> focusLibraryNow(position, request, 0));
        return true;
    }

    private void focusLibraryNow(int position, int request, int attempt) {
        if (paused || request != focusRequest || appLibrary != null || attempt > 12) {
            if (request == focusRequest) libraryRequested = false;
            return;
        }
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(position);
        View button = holder != null ? holder.itemView.findViewById(R.id.btnLibrary) : null;
        if (button == null || !button.requestFocusFromTouch()) {
            grid.postOnAnimation(() -> focusLibraryNow(position, request, attempt + 1));
            return;
        }
        libraryRequested = false;
        Rect row = new Rect(0, 0, holder.itemView.getWidth(), holder.itemView.getHeight());
        grid.requestChildRectangleOnScreen(holder.itemView, row, reducedMotion || !animations);
    }

    /** Up from the App Library pill returns to the last row, in the column focus left it from; nothing else moves. */
    private boolean handleLibraryDirection(View focused, KeyEvent event) {
        if (!libraryRequested && (focused == null || focused.getId() != R.id.btnLibrary)) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
            libraryRequested = false;
            int count = adapter.appCount();
            if (count == 0) {
                if (firstTopButton().requestFocusFromTouch())
                    playNavigationSound(KeyEvent.KEYCODE_DPAD_UP);
            } else {
                int columns = adapter.columns();
                int lastRow = ((count - 1) / columns) * columns;
                playNavigationSound(KeyEvent.KEYCODE_DPAD_UP);
                focusTile(Math.min(lastRow + Math.max(0, lastFocused) % columns, count - 1));
            }
        }
        return true;
    }

    /** Hold OK on a tile, Remove from Home: off Home (and out of its folder), still in the App Library. */
    private void removeFromHome(String key) {
        int position = adapter.positionOf(key);
        String pkg = adapter.packageAt(position);
        if (pkg == null || savingOrderNow) return;
        if (!LibraryApps.save(this, pkg, false)) {
            Toast.makeText(this, R.string.library_save_failed, Toast.LENGTH_LONG).show();
            focusKey(key, position);
            return;
        }
        List<String> remaining = adapter.keys();
        remaining.remove(key);
        String next = remaining.isEmpty() ? null : remaining.get(Math.min(position, remaining.size() - 1));
        reloadTiles();
        syncFolderPresentation();
        if (!paused) focusKey(next, Math.max(0, position - 1));
    }

    // ---- festive skin ------------------------------------------------------------------------------

    /**
     * Swaps the pill icons for the festival's: a bell for Inputs that swings when focused, a diya for the
     * network whose flame follows the connection, and a marigold for Settings that turns when focused.
     */
    private void applyFestiveSkin() {
        bell = new BellDrawable(density);
        marigold = new MarigoldDrawable(density);
        diya = new DiyaDrawable(density);
        bell.setReducedMotion(reducedMotion || !animations);
        marigold.setReducedMotion(reducedMotion || !animations);
        diya.setReducedMotion(reducedMotion || !animations);
        setFestiveIcon((TextView) btnInputs, bell);
        setFestiveIcon(btnWifi, diya);
        // Settings is an icon-only glass button here: the marigold replaces its gear and keeps its own colours.
        ImageView settings = (ImageView) btnSettings;
        settings.setImageTintList(null);
        settings.setImageDrawable(marigold);
        addFocusAction(btnInputs, bell::ring);
        addFocusAction(btnSettings, marigold::turn);
    }

    private static void setFestiveIcon(TextView pill, Drawable icon) {
        // The pills tint their icons to follow focus; the festive ones keep their own colours.
        pill.setCompoundDrawableTintList(null);
        pill.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
    }

    /** Runs {@code action} when the view gains focus, keeping any focus listener it already had. */
    private static void addFocusAction(View view, Runnable action) {
        View.OnFocusChangeListener previous = view.getOnFocusChangeListener();
        view.setOnFocusChangeListener((v, focused) -> {
            if (previous != null) previous.onFocusChange(v, focused);
            if (focused) action.run();
        });
    }

    private void playPetalShower() {
        if (isFinishing() || isDestroyed() || paused) return;
        PetalShowerView shower = new PetalShowerView(this);
        root.addView(shower, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shower.play(60, 2200, () -> root.removeView(shower));
    }

    private static int liftTowardsWhite(int argb, float amount) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        r += (int) ((255 - r) * amount);
        g += (int) ((255 - g) * amount);
        b += (int) ((255 - b) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---- system info (config.xml show_stats, or Launcher settings) --------------------------------

    /** Background reader. Started only while Home is resumed and show_stats is on. */
    private HandlerThread statsThread;
    /** The current run's handler; a run whose handler is no longer this one stops (volatile: read off-thread). */
    private volatile Handler statsBg;

    private void startStats() {
        if (statsThread != null) return;
        stats.setVisibility(View.VISIBLE);
        cpuTotalPrev = -1;
        idlePrev = -1;
        procStatDead = false;
        statsThread = new HandlerThread("stats");
        statsThread.start();
        // Each start gets its own handler, held by its task: stopStats on the main thread can clear the field
        // at any moment without the reader tripping over it.
        Handler bg = new Handler(statsThread.getLooper());
        statsBg = bg;
        bg.post(new Runnable() {
            @Override
            public void run() {
                if (statsBg != bg) return;
                String line = readStatsLine();
                handler.post(() -> {
                    if (showStats && stats != null && statsBg == bg) stats.setText(line);
                });
                if (statsBg == bg) bg.postDelayed(this, STATS_MS);
            }
        });
    }

    private void stopStats() {
        if (statsThread == null) return;
        statsBg.removeCallbacksAndMessages(null);
        statsThread.quit();
        statsThread = null;
        statsBg = null;
        // Paused (the quick panel or an app on top): keep the last line on screen. Taking it away moved the grid up
        // under a glass highlight that stayed put.
        if (!showStats) stats.setVisibility(View.GONE);
    }

    /** One quiet line, e.g. "CPU 8%  ·  Memory 430 MB free  ·  Storage 3.1 GB free". Runs off the main thread. */
    private static void appendStat(StringBuilder line, String part) {
        if (line.length() > 0) line.append("  \u00B7  ");
        line.append(part);
    }

    private String readStatsLine() {
        int cpu = cpuPercent();
        if (cpu < 0) {
            try {
                Thread.sleep(200);             // second sample, so the first line already has a CPU figure
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "";
            }
            cpu = cpuPercent();
        }
        // Android 8 and later hide /proc/stat from apps on many TVs: then the line leaves CPU out rather than
        // showing a dash that never fills in.
        StringBuilder line = new StringBuilder();
        if (cpu >= 0) line.append(getString(R.string.stats_cpu, cpu));
        long[] mem = memUsedOfTotalMb();
        if (mem != null) appendStat(line, getString(R.string.stats_memory, mem[0], mem[1]));
        String free = formatGb(getResources(), Environment.getDataDirectory().getFreeSpace());
        if (!free.isEmpty()) appendStat(line, getString(R.string.stats_storage, free));
        return StatsText.forLocale(line.toString(), getResources().getConfiguration().getLocales().get(0));
    }

    // -1: need another sample. -2: this source cannot be read (Android 9 hides /proc/stat from apps).
    private static final int CPU_UNREADABLE = -2;
    private long cpuTotalPrev = -1, cpuIdlePrev = -1;
    private boolean procStatDead;
    private long idlePrev = -1, wallPrev = -1;

    private int cpuPercent() {
        if (!procStatDead) {
            int fromStat = cpuFromProcStat();
            if (fromStat != CPU_UNREADABLE) return fromStat;
            procStatDead = true;
            idlePrev = -1;
        }
        return cpuFromIdle();
    }

    private int cpuFromProcStat() {
        String s = readFirstLine("/proc/stat");
        if (s == null || !s.startsWith("cpu")) return CPU_UNREADABLE;
        String[] t = s.trim().split("\\s+");
        if (t.length < 5) return CPU_UNREADABLE;
        try {
            long user = Long.parseLong(t[1]), nice = Long.parseLong(t[2]), sys = Long.parseLong(t[3]);
            long idle = Long.parseLong(t[4]);
            long iowait = t.length > 5 ? Long.parseLong(t[5]) : 0;
            long irq = t.length > 6 ? Long.parseLong(t[6]) : 0;
            long soft = t.length > 7 ? Long.parseLong(t[7]) : 0;
            long total = user + nice + sys + idle + iowait + irq + soft;
            long idleAll = idle + iowait;
            if (cpuTotalPrev < 0) {
                cpuTotalPrev = total;
                cpuIdlePrev = idleAll;
                return -1;
            }
            long dt = total - cpuTotalPrev, di = idleAll - cpuIdlePrev;
            cpuTotalPrev = total;
            cpuIdlePrev = idleAll;
            if (dt <= 0) return -1;
            int busy = (int) Math.round((dt - di) * 100.0 / dt);
            return Math.max(0, Math.min(100, busy));
        } catch (NumberFormatException e) {
            return CPU_UNREADABLE;
        }
    }

    /** Busy percent from cpuidle time (microseconds) across the cores. -1 until the second sample. */
    private int cpuFromIdle() {
        long idle = 0;
        int cores = 0;
        for (int i = 0; i < 8; i++) {
            boolean any = false;
            for (int state = 0; state < 8; state++) {
                String t = readFirstLine("/sys/devices/system/cpu/cpu" + i
                        + "/cpuidle/state" + state + "/time");
                if (t == null) break;
                try {
                    idle += Long.parseLong(t.trim());
                    any = true;
                } catch (NumberFormatException e) {
                    break;
                }
            }
            if (!any) break;
            cores++;
        }
        if (cores == 0) return -1;
        long wall = SystemClock.elapsedRealtime() * 1000L;
        if (idlePrev < 0) {
            idlePrev = idle;
            wallPrev = wall;
            return -1;
        }
        long di = idle - idlePrev;
        long dw = (wall - wallPrev) * cores;
        idlePrev = idle;
        wallPrev = wall;
        if (dw <= 0) return -1;
        int busy = (int) Math.round((dw - di) * 100.0 / dw);
        return Math.max(0, Math.min(100, busy));
    }

    private long[] memUsedOfTotalMb() {
        long available = -1, total = -1;
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
            String line;
            String[] t;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("MemAvailable:")) {
                    t = line.split("\\s+");
                    if (t.length >= 2) available = Long.parseLong(t[1]) / 1024;
                } else if (line.startsWith("MemTotal:")) {
                    t = line.split("\\s+");
                    if (t.length >= 2) total = Long.parseLong(t[1]) / 1024;
                }
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        if (available < 0 || total <= 0) return null;
        return new long[]{Math.max(0, total - available), total};
    }

    private static String readFirstLine(String path) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(path))) {
            return r.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    private static String formatGb(Resources res, long bytes) {
        if (bytes <= 0) return "";
        double gb = bytes / (1024.0 * 1024 * 1024);
        return gb >= 10 ? res.getString(R.string.storage_gb_whole, gb)
                : res.getString(R.string.storage_gb_decimal, gb);
    }

    // ---- top bar ---------------------------------------------------------------------------------

    /** Some TVs (Coocaa OS) set the network time without ACTION_TIME_CHANGED, so keep checking until it is valid. */
    private final Runnable clockCheck = this::updateClockVisibility;

    private void updateClockVisibility() {
        boolean valid = System.currentTimeMillis() >= TIME_VALID_AFTER_MS;
        clockBlock.setVisibility(valid ? View.VISIBLE : View.INVISIBLE);
        handler.removeCallbacks(clockCheck);
        if (valid) {
            updateGreeting();
        } else {
            handler.postDelayed(clockCheck, 1_000L);
        }
    }

    private void updateGreeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int res;
        if (hour < 5) res = R.string.good_night;
        else if (hour < 12) res = R.string.good_morning;
        else if (hour < 17) res = R.string.good_afternoon;
        else if (hour < 22) res = R.string.good_evening;
        else res = R.string.good_night;
        String festiveGreeting = festive ? festival.greetingText(getResources()) : "";
        if (!festiveGreeting.isEmpty()) {
            greeting.setText(festiveGreeting);
            greeting.setTextColor(liftTowardsWhite(festival.accentColor(), 0.25f));
        } else {
            greeting.setText(greetingName.isEmpty() ? getString(res)
                    : getString(R.string.greeting_with_name, getString(res), greetingName));
            greeting.setTextColor(greetingColor);
        }
        if (shamsi) shamsiDate.setText(Shamsi.today(getResources()));
    }

    // ---- race-weekend panel (a theme's race_calendar) -----------------------------------------------

    private static final int RACE_RED = 0xFFFF3B2F;

    /**
     * Shows or hides the race-weekend panel for this minute. Text only, set once a minute with the clock:
     * nothing animates, so the panel costs the GPU nothing between ticks.
     */
    List<RaceWeekend.Race> currentRaces() { return raceCalendar; }

    void updateRace() {
        if (raceCalendar.isEmpty()) { racePanel.setVisibility(View.GONE); return; }
        RaceWeekend.State s = RaceWeekend.at(raceCalendar, java.time.Instant.now());
        if (s == null) {
            racePanel.setVisibility(View.GONE);
            return;
        }
        RaceWeekend.Race race = s.race;
        raceKicker.setText(race.place.isEmpty()
                ? getString(R.string.race_kicker_no_place, race.round, race.shortName())
                : getString(R.string.race_kicker, race.round, race.shortName(), race.place));

        if (s.live != null) {
            SpannableString live = new SpannableString("\u25CF  " + getString(R.string.race_live, s.live.title(getResources())));
            live.setSpan(new android.text.style.ForegroundColorSpan(RACE_RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            raceHeadline.setText(live);
        } else if (s.next != null) {
            String in = RaceWeekend.countdown(getResources(),s.untilNext);
            raceHeadline.setText(s.next.isRace() ? getString(R.string.race_lights_out, in)
                    : getString(R.string.race_next, s.next.title(getResources()), in));
        } else {
            raceHeadline.setText(R.string.race_finished);
        }

        // FP1 FRI 11:00 PM   FP2 SAT 2:30 AM ...: done sessions fade, the live one is red, the next one bright.
        java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern(
                android.text.format.DateFormat.is24HourFormat(this) ? "EEE HH:mm" : "EEE h:mm a", Locale.getDefault())
                .withZone(java.time.ZoneId.systemDefault());
        android.text.SpannableStringBuilder row = new android.text.SpannableStringBuilder();
        for (int i = 0; i < race.sessions.size(); i++) {
            RaceWeekend.Session session = race.sessions.get(i);
            if (i > 0) row.append("     ");
            int start = row.length();
            row.append(session.shortName(getResources())).append("  ").append(when.format(session.start).toUpperCase(Locale.getDefault()));
            int color;
            switch (s.statuses.get(i)) {
                case DONE: color = 0x47FFFFFF; break;
                case LIVE: color = RACE_RED; break;
                case NEXT: color = 0xFFFFFFFF; break;
                default: color = 0x99FFFFFF;
            }
            row.setSpan(new android.text.style.ForegroundColorSpan(color), start, row.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        raceSessions.setText(row);
        racePanel.setVisibility(View.VISIBLE);
    }

    private void refreshPillsAfterNextDraw() {
        root.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                // Posted from inside the frame's traversal, so it runs after that frame is drawn. A post straight
                // from onResume would run first: the frame is only scheduled after onResume returns.
                handler.post(() -> {
                    if (isDestroyed()) return;
                    updateWifiLabel();
                });
                return true;
            }
        });
        root.invalidate();   // a resume that changes nothing on screen still draws once, so the refresh runs
    }

    /** Shows the Wi-Fi network name on the button when we can read it, otherwise the connection type. */
    private void updateWifiLabel() {
        String text = getString(R.string.wifi);
        boolean vpn = false, online = false;
        int icon = R.drawable.ic_wifi;
        // The diya's flame: 0 is out (offline), 1 to 4 follow the Wi-Fi signal, Ethernet burns steady at 4.
        int flame = 0;
        boolean steady = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            boolean wifi = false, ethernet = false;
            // All networks, not just the active one: with a VPN up the active network is the VPN itself.
            for (Network net : cm != null ? cm.getAllNetworks() : new Network[0]) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps == null) continue;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    vpn = true;
                    continue;
                }
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                online = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ethernet = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true;
            }
            if (!online) {
                text = getString(R.string.offline);
                vpn = false;
            } else if (ethernet) {
                text = getString(R.string.ethernet);
                icon = R.drawable.ic_ethernet;
                flame = 4;
                steady = true;
            } else if (wifi) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                String ssid = info != null ? info.getSSID() : null;
                flame = info != null ? Math.max(1, Math.min(4, WifiManager.calculateSignalLevel(info.getRssi(), 5))) : 3;
                if (ssid != null) {
                    ssid = ssid.replace("\"", "").trim();
                    if (!ssid.isEmpty() && !ssid.contains("unknown") && !ssid.equals("0x")) text = ssid;
                }
            }
        } catch (Exception ignored) {
        }
        // With a VPN app configured, a VPN that is down matters too: show a red "VPN off" capsule then.
        boolean vpnDown = !vpn && online && !vpnApp.isEmpty();
        if (vpn || vpnDown) {
            // Network name, then the green lock-and-VPN (or red "VPN off") capsule drawn in place of the word.
            String badge = getString(vpn ? R.string.vpn : R.string.vpn_off);
            VpnBadge span = new VpnBadge(vpn ? getDrawable(R.drawable.ic_lock) : null, density);
            // The pill has a maximum width and ellipsizes at the end, which would cut the badge off after
            // a long network name, so shorten the name to whatever room the badge leaves. The total paddings
            // include the Wi-Fi icon.
            TextPaint paint = btnWifi.getPaint();
            float room = btnWifi.getMaxWidth() - btnWifi.getTotalPaddingStart() - btnWifi.getTotalPaddingEnd()
                    - span.getSize(paint, badge, 0, badge.length(), null) - paint.measureText(" ") - 2 * density;
            String name = TextUtils.ellipsize(text, paint, Math.max(0, room), TextUtils.TruncateAt.END).toString();
            // A long badge ("VPN отключён") can leave room for a stub like "MT…", which says nothing and, after
            // rounding, can push the badge itself out of the pill. Show the badge alone then.
            // The space stays even then: a line holding only the span gets no font metrics and collapses.
            text = name.length() < text.length() && name.length() < 5 ? "" : name;
            SpannableString label = new SpannableString(text + " " + badge);
            label.setSpan(span, text.length() + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            wifiLabel = label;
        } else {
            wifiLabel = text;
        }
        btnWifi.setContentDescription(wifiLabel);
        CharSequence visibleLabel = btnWifi.hasFocus() ? wifiLabel : null;
        if (!TextUtils.equals(btnWifi.getText(), visibleLabel)) btnWifi.setText(visibleLabel);
        if (festive && diya != null) {
            if (online && flame == 0) flame = 3;   // online some other way (cellular, USB tethering)
            diya.setSteady(steady);
            diya.setFlame(flame);
        } else {
            if (icon != wifiIcon) {
                wifiIcon = icon;
                btnWifi.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
            }
        }
    }

    /** The network pill opens the VPN app when one is configured and installed, otherwise Wi-Fi settings. */
    private void openNetworkPill() {
        Intent i = vpnApp.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(vpnApp);
        if (i == null && !vpnApp.isEmpty()) i = getPackageManager().getLaunchIntentForPackage(vpnApp);
        if (i != null) open(i);
        else openSettings(Settings.ACTION_WIFI_SETTINGS);
    }

    private void openSettings(String action) {
        // Settings shares one task across its panels. NEW_TASK alone can bring its previous
        // submenu or an underlying app task back to the front instead of opening cleanly.
        open(systemIntent(this, action).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    static boolean toggleForegroundPanel() {
        MainActivity current = foregroundInstance;
        if (current == null || current.paused || current.isFinishing() || current.isDestroyed()) return false;
        current.handler.post(() -> {
            if (current.paused || current.isFinishing() || current.isDestroyed()) return;
            if (current.quickSettings != null) current.quickSettings.dismiss();
            else current.openQuickSettings();
        });
        return true;
    }

    /** Smoothly dismisses the foreground launcher's Control Center when Home is pressed. */
    static boolean dismissForegroundPanelForHome() {
        MainActivity current = foregroundInstance;
        if (current == null || current.paused || current.isFinishing() || current.isDestroyed()
                || current.quickSettings == null) return false;
        current.handler.post(() -> {
            if (current.paused || current.isFinishing() || current.isDestroyed()) return;
            current.handleHomeWithOpenPanel();
        });
        return true;
    }

    /** Handles Home directly when the launcher is already foreground, avoiding redundant Activity intents. */
    static boolean returnForegroundHome() {
        MainActivity current = foregroundInstance;
        if (current == null || current.paused || current.isFinishing() || current.isDestroyed()) return false;
        current.handler.post(() -> {
            if (current.paused || current.isFinishing() || current.isDestroyed()) return;
            current.handleForegroundHome();
        });
        return true;
    }

    private void handleForegroundHome() {
        quickSettingsWasOpenOnPause = false;
        resumeQuickSettings = false;
        restoreContinueFocus = false;
        onlyPaused = false;
        if (appLibrary != null) appLibrary.close();
        dismissTileMenu(false);
        if (editDialog != null) editDialog.dismiss();
        if (movingKey != null && !savingOrderNow) finishMove(false, false);
        if (quickSettings != null) {
            handleHomeWithOpenPanel();
            return;
        }
        if (!savingOrderNow) returnHome();
    }

    private void handleHomeWithOpenPanel() {
        quickSettingsWasOpenOnPause = false;
        resumeQuickSettings = false;
        restoreContinueFocus = false;
        onlyPaused = false;
        if (appLibrary != null) appLibrary.close();
        dismissTileMenu(false);
        if (editDialog != null) editDialog.dismiss();
        if (movingKey != null && !savingOrderNow) finishMove(false, false);
        if (quickSettings == null) {
            if (!savingOrderNow) returnHome();
            return;
        }
        boolean needReturnHome = !savingOrderNow && (expanded || adapter != homeAdapter || lastFocused != 0);
        if (needReturnHome) {
            quickSettings.closeForAction(() -> {
                if (!paused && !savingOrderNow) returnHome();
            });
        } else {
            quickSettings.dismiss();
        }
    }

    void openQuickSettings() {
        openInputsAfterPanel = false;
        quickSettingsFocus = R.id.quickAllSettings;
        showQuickSettings();
    }

    void openSourceControls() {
        if (quickSettings != null) {
            showInputs();
            return;
        }
        openInputsAfterPanel = true;
        quickSettingsFocus = R.id.quickInputs;
        showQuickSettings();
    }

    private Bitmap activeQuickBackdrop() {
        if (continueBackdropKey != null && continueBackdropBlurred != null && !continueBackdropBlurred.isRecycled()) {
            return continueBackdropBlurred;
        }
        return wallpaperPlayer != null ? wallpaperPlayer.quickBackdrop() : null;
    }

    private void checkUpdatesOnPowerOn() {
        ReleaseUpdater.checkOnPowerOn(this, release -> refreshUpdateBadges());
    }

    private void retryPendingPowerOnUpdates() {
        ReleaseUpdater.retryPendingPowerOnCheck(this, release -> refreshUpdateBadges());
    }

    private View updateBannerPill;
    private final Runnable hideUpdateBanner = this::dismissUpdateBanner;

    private void refreshUpdateBadges() {
        if (isFinishing() || isDestroyed()) return;
        if (quickSettings != null) quickSettings.refreshUpdateBadge();
        if (cachedQuickPanel != null && cachedQuickPanel != quickSettings) {
            cachedQuickPanel.refreshUpdateBadge();
        }
        showUpdateBannerIfNeeded();
    }

    private void showUpdateBannerIfNeeded() {
        if (paused || isFinishing() || isDestroyed() || root == null) return;
        ReleaseUpdater.Release pending = ReleaseUpdater.pendingBannerRelease(this);
        if (pending == null) return;
        ReleaseUpdater.markUpdateNotified(this, pending.code);
        dismissUpdateBanner();

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setFocusable(false);
        pill.setClickable(false);
        pill.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        pill.setPadding(dp(16), dp(10), dp(18), dp(10));
        pill.setElevation(dp(12));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(dp(999));
        bg.setColor(0xD91A1D24);
        bg.setStroke(Math.max(1, Math.round(density)), 0x44FFFFFF);
        pill.setBackground(bg);

        View dot = new View(this);
        android.graphics.drawable.GradientDrawable dotBg = new android.graphics.drawable.GradientDrawable();
        dotBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dotBg.setColor(0xFF30D158);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotLp.setMarginEnd(dp(10));
        pill.addView(dot, dotLp);

        TextView text = new TextView(this);
        text.setText(getString(R.string.update_banner_pill, pending.code));
        text.setTextColor(Color.WHITE);
        text.setTextSize(14);
        text.setTypeface(UiFont.get(this, R.string.font_medium));
        text.setSingleLine(true);
        pill.addView(text);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        lp.topMargin = dp(26);
        lp.setMarginEnd(dp(34));
        root.addView(pill, lp);
        updateBannerPill = pill;

        if (animations && !reducedMotion) {
            pill.setAlpha(0f);
            pill.setTranslationY(-dp(14));
            pill.animate().alpha(1f).translationY(0f).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        handler.removeCallbacks(hideUpdateBanner);
        handler.postDelayed(hideUpdateBanner, 6500L);
    }

    private void dismissUpdateBanner() {
        handler.removeCallbacks(hideUpdateBanner);
        View pill = updateBannerPill;
        if (pill == null) return;
        updateBannerPill = null;
        if (animations && !reducedMotion && pill.getParent() == root) {
            pill.animate().alpha(0f).translationY(-dp(10)).setDuration(220)
                    .withEndAction(() -> { if (pill.getParent() == root) root.removeView(pill); }).start();
        } else if (pill.getParent() == root) {
            root.removeView(pill);
        }
    }

    private void syncQuickPanelBackdrop() {
        Bitmap backdrop = activeQuickBackdrop();
        if (cachedQuickPanel != null) cachedQuickPanel.updateBackdrop(backdrop);
        if (quickSettings != null && quickSettings != cachedQuickPanel) quickSettings.updateBackdrop(backdrop);
        if (headerGlass != null && headerGlass.hasVisibleChild()) headerGlass.schedule();
    }

    private QuickSettingsPanel obtainQuickPanel() {
        android.graphics.Bitmap prebuiltBackdrop = activeQuickBackdrop();
        if (cachedQuickPanel != null && cachedQuickPanel.matchesHost(root)) {
            cachedQuickPanel.updateBackdrop(prebuiltBackdrop);
            return cachedQuickPanel;
        }
        if (cachedQuickPanel != null) {
            cachedQuickPanel.detach();
            cachedQuickPanel = null;
        }
        QuickSettingsPanel panel = new QuickSettingsPanel(this, root, prebuiltBackdrop,
                reducedMotion, animations, navigationSounds,
                new QuickSettingsPanel.Listener() {
                    @Override public void onAction(int control) { openQuickControl(control); }
                    @Override public boolean onLongAction(int control) {
                        if (control == R.id.quickVpn) {
                            openVpnAppUi();
                            return true;
                        }
                        return false;
                    }
                    @Override public void onOpened() {
                        if (openInputsAfterPanel) {
                            openInputsAfterPanel = false;
                            showInputs();
                        }
                    }
                    @Override public boolean onLauncherMenu() { showSettingsMenu(); return true; }
                    @Override public void onClosed(boolean restoreFocus) {
                        quickSettings = null;
                        openInputsAfterPanel = false;
                        if (restoreFocus && !paused) {
                            resumeQuickSettings = false;
                            quickSettingsFocus = R.id.quickAllSettings;
                            focusRequest++;
                            requestedFocusKey = null;
                        }
                    }
                });
        panel.setReusable(true);
        cachedQuickPanel = panel;
        return panel;
    }

    private void prewarmQuickSettings() {
        if (paused || isFinishing() || isDestroyed() || quickSettings != null || cachedQuickPanel != null) return;
        if (root.getWidth() == 0 || !root.isLaidOut()) return;
        obtainQuickPanel().prewarm();
    }

    private void showQuickSettings() {
        if (paused || isFinishing() || quickSettings != null) return;
        if (root.getWidth() == 0 || !root.isLaidOut()) {
            resumeQuickSettings = true;
            if (!quickSettingsAwaitingLayout) {
                quickSettingsAwaitingLayout = true;
                root.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        if (root.getWidth() == 0) return;
                        root.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        quickSettingsAwaitingLayout = false;
                        if (resumeQuickSettings && !paused) handler.post(MainActivity.this::showQuickSettings);
                    }
                });
            }
            return;
        }
        handler.removeCallbacks(prewarmQuickPanel);
        cancelGridTransition();
        focusRequest++;
        requestedFocusKey = null;
        resumeQuickSettings = false;
        // Reuse the pre-warmed panel and pre-blurred backdrop so opening incurs zero inflation,
        // zero TextClock Binder IPC, and zero layout traversals.
        QuickSettingsPanel panel = obtainQuickPanel();
        quickSettings = panel;
        panel.open(quickSettingsFocus);
    }

    private void openQuickControl(int control) {
        if (control == R.id.quickInputs) { showInputs(); return; }
        if (control == R.id.quickSleepTimer) {
            quickSettingsFocus = control;
            int mins = SleepTimer.cycle(this);
            String msg = mins > 0
                    ? getString(R.string.quick_sleep_set, mins)
                    : getString(R.string.quick_sleep_cancelled);
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            if (quickSettings != null) quickSettings.refreshLiveStatus();
            return;
        }
        if (control == R.id.quickClearAll) {
            quickSettingsFocus = control;
            QuickSettingsActions.clearBackground(this, null, new QuickSettingsActions.CleanupFeedback() {
                @Override public void onStatus(String message, boolean finished) {
                    Toast.makeText(MainActivity.this, message, finished ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
                    if (finished && quickSettings != null) quickSettings.refreshLiveStatus();
                }

                @Override public void onNeedAdbSetup() {
                    if (paused || isFinishing() || isDestroyed()) return;
                    Intent setup = new Intent(MainActivity.this, OptimizationActivity.class);
                    Runnable openSetup = () -> launchQuickIntent(control, setup, false);
                    if (quickSettings != null) quickSettings.closeForAction(openSetup);
                    else openSetup.run();
                }
            });
            return;
        }
        int externalSettingsFlags = Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP;
        if (control == R.id.quickBluetooth) {
            quickSettingsFocus = control;
            QuickSettingsActions.resolveBluetooth(this, resolved -> {
                if (paused || isFinishing() || isDestroyed()) return;
                Intent btIntent = resolved.addFlags(externalSettingsFlags);
                resumeQuickSettings = true;
                Runnable launch = () -> launchQuickIntent(control, btIntent, false);
                if (quickSettings != null) quickSettings.closeForAction(launch);
                else launch.run();
            });
            return;
        }
        if (control == R.id.quickSound) {
            quickSettingsFocus = control;
            QuickSettingsActions.resolveSound(this, resolved -> {
                if (paused || isFinishing() || isDestroyed()) return;
                Intent soundIntent = resolved.addFlags(externalSettingsFlags);
                resumeQuickSettings = true;
                Runnable launch = () -> launchQuickIntent(control, soundIntent, false);
                if (quickSettings != null) quickSettings.closeForAction(launch);
                else launch.run();
            });
            return;
        }
        if (control == R.id.quickVpn) {
            quickSettingsFocus = control;
            boolean handled = VpnAutomation.toggleManual(this, new VpnAutomation.ToggleCallback() {
                @Override public void onPending(boolean connecting, String clientName) {
                    if (quickSettings != null) quickSettings.setVpnPendingSubtitle(connecting);
                }

                @Override public void onFinished(boolean wantedConnect, boolean connected,
                                                 boolean succeeded, String clientName, boolean adbAvailable) {
                    if (isFinishing() || isDestroyed()) return;
                    updateWifiLabel();
                    if (integration != null) integration.refreshHeader();
                    if (quickSettings != null) quickSettings.refreshLiveStatus();
                    if (succeeded) {
                        Toast.makeText(MainActivity.this,
                                getString(connected ? R.string.quick_vpn_connected_toast
                                        : R.string.quick_vpn_disconnected_toast, clientName),
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this,
                                getString(adbAvailable ? R.string.quick_vpn_bg_failed
                                        : R.string.quick_vpn_bg_failed_adb, clientName),
                                Toast.LENGTH_LONG).show();
                    }
                }
            });
            if (!handled) openVpnAppUi();
            return;
        }
        // Keep LauncherSettingsActivity in Home's task (startActivityForResult), but isolate
        // external TV settings in their own task so OEM overlays (e.g. TCL Display & Sound)
        // dismissing MainSettings never push MainActivity behind the last opened app.
        boolean launcherSettings = control == R.id.quickLauncherSettings;
        Intent intent = launcherSettings ? new Intent(this, LauncherSettingsActivity.class)
                : QuickSettingsActions.intent(this, control)
                .addFlags(externalSettingsFlags);
        if (launcherSettings) intent.putExtra(HomePreviewView.DOCK_PACKAGE, continueShelf.focusedPackage());
        quickSettingsFocus = control;
        resumeQuickSettings = true;
        Runnable launch = () -> launchQuickIntent(control, intent, launcherSettings);
        if (quickSettings != null) quickSettings.closeForAction(launch);
        else launch.run();
    }

    private void openVpnAppUi() {
        int externalSettingsFlags = Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP;
        quickSettingsFocus = R.id.quickVpn;
        List<QuickSettingsActions.VpnApp> vpns = QuickSettingsActions.installedVpnApps(this);
        String preferred = VpnAutomation.savedClientPackage(this);
        if (preferred.isEmpty()) preferred = vpnApp;
        QuickSettingsActions.VpnApp matched = null;
        if (!preferred.isEmpty()) {
            for (QuickSettingsActions.VpnApp app : vpns) {
                if (preferred.equals(app.packageName)) { matched = app; break; }
            }
        }
        if (matched != null || vpns.size() == 1) {
            QuickSettingsActions.VpnApp target = matched != null ? matched : vpns.get(0);
            Intent vpnLaunch = new Intent(target.launchIntent)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            resumeQuickSettings = true;
            Runnable launch = () -> launchQuickIntent(R.id.quickVpn, vpnLaunch, false);
            if (quickSettings != null) quickSettings.closeForAction(launch);
            else launch.run();
            return;
        }
        if (vpns.size() > 1) {
            Runnable openChooser = () -> showVpnChooser(vpns);
            if (quickSettings != null) quickSettings.closeForAction(openChooser);
            else openChooser.run();
            return;
        }
        Intent vpnSettings = QuickSettingsActions.systemIntent(
                this, Settings.ACTION_VPN_SETTINGS, Config.load(this).settingsRoutes)
                .addFlags(externalSettingsFlags);
        resumeQuickSettings = true;
        Runnable launch = () -> launchQuickIntent(R.id.quickVpn, vpnSettings, false);
        if (quickSettings != null) quickSettings.closeForAction(launch);
        else launch.run();
    }

    private void showVpnChooser(List<QuickSettingsActions.VpnApp> vpns) {
        if (isFinishing() || isDestroyed()) return;
        Intent sysVpn = QuickSettingsActions.systemVpnSettingsIntent(this);
        int extra = sysVpn != null ? 1 : 0;
        String[] labels = new String[vpns.size() + extra];
        for (int i = 0; i < vpns.size(); i++) labels[i] = vpns.get(i).label;
        if (sysVpn != null) labels[vpns.size()] = getString(R.string.quick_vpn_settings);
        new AlertDialog.Builder(this)
                .setTitle(R.string.quick_vpn_choose)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < vpns.size()) {
                        Intent launch = new Intent(vpns.get(which).launchIntent)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        launchQuickIntent(R.id.quickVpn, launch, false);
                    } else if (sysVpn != null) {
                        Intent launch = new Intent(sysVpn).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
                                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        launchQuickIntent(R.id.quickVpn, launch, false);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void launchQuickIntent(int control, Intent intent, boolean launcherSettings) {
        quickSettingsFocus = control;
        resumeQuickSettings = true;
        quickLaunchAt = SystemClock.elapsedRealtime();
        try {
            if (launcherSettings) startActivityForResult(intent, LAUNCHER_SETTINGS_REQUEST);
            else startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            resumeQuickSettings = false;
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
            handler.post(this::showQuickSettings);
        }
    }

    /** Standard settings first, with optional firmware destinations supplied by config.xml or a theme. */
    static Intent systemIntent(Context context, String standardAction) {
        return QuickSettingsActions.systemIntent(context, standardAction, Config.load(context).settingsRoutes);
    }

    /** The Live TV app's launch intent: its leanback entry point, or the configured action if it has none. */
    Intent liveTvIntent() {
        if (liveTvPkg.isEmpty()) return null;
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
        if (i != null || liveTvAction.isEmpty()) return i;
        Intent byAction = new Intent(liveTvAction).setPackage(liveTvPkg);
        return getPackageManager().resolveActivity(byAction, 0) != null ? byAction : null;
    }

    /** The TV's own source-selection panel, for TVs that have no TvInputManager (TCL Android TV 9): a
     *  service, or an activity on sets whose panel is a dialog (BYINTEK U4's QuickSourceActivity). */
    private void openSourcePanel() {
        Intent i = new Intent(sourcePanelAction);
        ComponentName c = ComponentName.unflattenFromString(sourcePanelService);
        if (c != null) i.setComponent(c);
        int eq = sourcePanelExtra.indexOf('=');
        if (eq > 0) {
            try {
                i.putExtra(sourcePanelExtra.substring(0, eq).trim(),
                        Integer.parseInt(sourcePanelExtra.substring(eq + 1).trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            if (getPackageManager().resolveActivity(i, 0) != null) {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            startService(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** Switches to a passthrough input (HDMI, AV). The standard way is ACTION_VIEW on its channel URI,
     *  which the Live TV app handles; where nothing takes that, the configured `input_action` is sent
     *  with the same URI instead (XGIMI's HDMI player only answers com.xgimi.action.hdmiPlayer). */
    private Integer mappedSource(String inputId) {
        return InputSources.mapped(inputSources, inputId);
    }

    private static void fold(View view, List<View> folded) {
        view.setVisibility(View.GONE);
        folded.add(view);
    }

    void openInput(String inputId) {
        // A CEC device is a child input of its HDMI port; the vendor source number belongs to the port
        // (MiTV-MFFU0). Only that lookup uses the parent: the generic path below still opens the child.
        String sourceId = inputId;
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) {
            try {
                TvInputInfo info = tim.getTvInputInfo(inputId);
                if (info != null && info.getParentId() != null) sourceId = info.getParentId();
            } catch (RuntimeException ignored) {
            }
        }
        Integer source = mappedSource(sourceId);
        if (source != null && source >= 0 && !inputAction.isEmpty()) {
            try {
                startActivity(new Intent(inputAction).putExtra("input", source.intValue())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                // fall through to the standard way
            }
        }
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        Intent view = (inputUriScheme.isEmpty()
                ? new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel")
                : new Intent(Intent.ACTION_VIEW, uri.buildUpon().scheme(inputUriScheme).build()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Aim it at the TV app first: apps installed later (a streaming app, a file manager) can claim the same
        // channel URI too, and with two or more handlers Android shows a chooser instead of the input (WhaleOS).
        if (!liveTvPkg.isEmpty()) {
            try {
                startActivity(new Intent(view).setPackage(liveTvPkg));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
            }
        }
        try {
            startActivity(view);
            return;
        } catch (ActivityNotFoundException | SecurityException e) {
            if (inputAction.isEmpty()) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        open(new Intent(inputAction).setDataAndType(uri, "vnd.android.cursor.item/channel"));
    }

    /** Source picker: HDMI ports (with connection state), AV and Live TV. */
    void showInputs() {
        // A configured source panel and no Live TV row to offer next to it: the panel is the whole menu.
        // The BYINTEK U4 needs this, as its TvInputManager lists three HDMI ports and an AV input it doesn't have.
        List<CoocaaSources.Source> coocaa = coocaaSources ? CoocaaSources.list(this) : Collections.emptyList();
        if (coocaa.isEmpty() && !sourcePanelService.isEmpty() && liveTvIntent() == null) {
            openSourcePanel();
            return;
        }
        View anchor = quickSettings == null ? null : quickSettings.findViewById(R.id.quickInputs);
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);

        // Compact: as wide as the Inputs pill (a touch wider so "HDMI 1" fits), hanging right below it.
        int width = dp(180);
        final PopupWindow popup = glassPopup(panel, width);

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        // inputs_connected_only: ports without a connected device and the AV jacks fold behind a "More inputs" row.
        boolean connectedOnly = inputsConnectedOnly;
        List<View> folded = new ArrayList<>();
        boolean sawNonHdmi = false;
        String tunerId = null;
        boolean tunerIsHw = false;
        boolean tunerIsAnalog = false;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            // An HDMI-CEC device (an Apple TV, a soundbar) gets an input of its own whose parent is the
            // port it sits on, so the port and the device would each get a row (Vestel MT7332: "HDMI 1"
            // and "HDMI Apple TV"). The device takes its port's row instead, and a bare port is listed
            // only when nothing on it speaks CEC.
            Set<String> inputIds = new HashSet<>();
            for (TvInputInfo info : inputs) inputIds.add(info.getId());
            Map<String, List<TvInputInfo>> cecDevices = new HashMap<>();
            for (TvInputInfo info : inputs) {
                String parent = info.getParentId();
                if (parent == null || !inputIds.contains(parent)) continue;
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                List<TvInputInfo> onPort = cecDevices.get(parent);
                if (onPort == null) cecDevices.put(parent, onPort = new ArrayList<>());
                onPort.add(info);
            }
            // Some TVs (Sony) report every HDMI port as connected whether or not anything is plugged in,
            // so drop the HDMI status then. A TV with every port really in use loses it too.
            int hdmiPorts = 0, hdmiConnected = 0;
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                hdmiPorts++;
                if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) hdmiConnected++;
            }
            boolean hdmiStateBogus = hdmiPorts > 1 && hdmiConnected == hdmiPorts;
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (liveTvInputId.isEmpty() || liveTvInputId.equals(info.getId()))) {
                    // Prefer a hardware tuner: the framework names those ".../HW<n>". System apps such as
                    // AirPlay also register software inputs of type TUNER and may sort first (seen on TCL G05).
                    // Among tuners of the same kind, skip an analog input when another is present.
                    // MediaTek names them AnalogInputService and TunerInputService; alphabetical order
                    // would pick the analog one, and Live TV then opens a dead ATV source.
                    boolean hw = info.getId().matches(".*/HW\\d+$");
                    boolean analog = info.getId().toLowerCase(Locale.ROOT).contains("analog");
                    boolean better = tunerId == null
                            || (hw && !tunerIsHw)
                            || (hw == tunerIsHw && tunerIsAnalog && !analog)
                            || (hw == tunerIsHw && analog == tunerIsAnalog
                                    && info.getId().compareTo(tunerId) < 0);
                    if (better) {
                        tunerId = info.getId();
                        tunerIsHw = hw;
                        tunerIsAnalog = analog;
                    }
                }
                // Inputs hidden in the TV's Settings > Inputs stay out of the menu too.
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                // input_sources can leave out ports the board reports but the set does not have ("HW8=-").
                if (Integer.valueOf(-1).equals(mappedSource(info.getId()))) continue;
                // A CEC device's row is added with its port, below.
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase(Locale.ROOT).contains("HDMI")) label = "HDMI " + label;
                CharSequence custom = InputNames.tidy(info.loadCustomLabel(this));
                boolean named = custom != null && custom.length() > 0 && !custom.toString().equals(label);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) {
                    View line = addSeparator(rows);
                    if (connectedOnly) fold(line, folded);
                }
                if (!hdmi) sawNonHdmi = true;
                List<TvInputInfo> devices = cecDevices.get(info.getId());
                if (devices != null) {
                    // "Apple TV · HDMI 1": the device's own name (or the one given to it or to its port in
                    // Settings > Inputs), then the port. Opening the device's input also makes it the CEC
                    // active source, which wakes it.
                    for (TvInputInfo device : devices) {
                        CharSequence name = InputNames.tidy(device.loadCustomLabel(this));
                        if (name == null || name.length() == 0) name = named ? custom : device.loadLabel(this);
                        String deviceLabel = name == null || name.length() == 0 ? label : name + " \u00B7 " + label;
                        final String deviceId = device.getId();
                        int state = hdmiStateBogus ? -1 : tim.getInputState(deviceId);
                        View row = addInputRow(rows, popup, R.drawable.ic_input, deviceLabel, state, () -> openInput(deviceId));
                        if (connectedOnly && InputFold.folds(true, state)) fold(row, folded);
                    }
                    continue;
                }
                // The name given in Settings > Inputs (e.g. "MacBook Pro") goes first, the port after it.
                if (named) label = custom + " \u00B7 " + label;
                final String id = info.getId();
                // Analog AV jacks have no hotplug detection, and some TVs report them as always connected
                // (TCL Smart TV Pro G03 says "Connected" with nothing plugged in), so AV rows show no state.
                int state = !hdmi || hdmiStateBogus ? -1 : tim.getInputState(id);
                View row = addInputRow(rows, popup, hdmi ? R.drawable.ic_input : R.drawable.ic_av, label, state,
                        () -> openInput(id));
                if (connectedOnly && InputFold.folds(hdmi, state)) fold(row, folded);
            }
        }
        if (!folded.isEmpty()) {
            View more = getLayoutInflater().inflate(R.layout.item_input, rows, false);
            ((ImageView) more.findViewById(R.id.icon)).setImageResource(R.drawable.ic_input);
            ((TextView) more.findViewById(R.id.title)).setText(R.string.more_inputs);
            more.findViewById(R.id.status).setVisibility(View.GONE);
            more.findViewById(R.id.dot).setVisibility(View.GONE);
            more.setOnClickListener(v -> {
                for (View f : folded) f.setVisibility(View.VISIBLE);
                rows.removeView(more);
                for (View f : folded) {
                    if (f.isFocusable()) { f.requestFocus(); break; }
                }
            });
            rows.addView(more);
        }
        // Coocaa OS registers nothing with TvInputManager; com.skyworth.tv lists its sources instead.
        if (rows.getChildCount() == 0) {
            for (CoocaaSources.Source s : coocaa) {
                int icon = "HDMI".equals(s.name) ? R.drawable.ic_input
                        : "VOD".equals(s.name) ? R.drawable.ic_livetv : R.drawable.ic_av;
                addInputRow(rows, popup, icon, s.label, -1, () -> {
                    if (!CoocaaSources.open(this, s)) {
                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }
        // Nothing to list where there is no TvInputManager: the TV's own source panel switches inputs.
        if (rows.getChildCount() == 0 && !sourcePanelService.isEmpty()) {
            addInputRow(rows, popup, R.drawable.ic_input, getString(R.string.inputs), -1, this::openSourcePanel);
        }
        Intent liveTv = liveTvIntent();
        if (liveTv != null && tunerId != null) {
            // Tune that input only when the Live TV package itself handles the URI.
            // The unrestricted input player also resolves it (that is how HDMI opens), but on the
            // AIWA AI PONT SA that player stays black, and the Live TV package does not handle the
            // URI at all, which used to toast "Not available on this TV". Keep the leanback activity
            // then: it is the same path as the Live TV tile. Do not drop the package restriction.
            // An explicit tuner uses its channel collection (e.g. DVB-S rather than DVB-T/C).
            // Keep the legacy passthrough route for automatic selection: some OEM players need it.
            // If the configured input is absent, tunerId stays null and the app opens normally.
            boolean configured = !liveTvInputId.isEmpty();
            Intent tuned = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(configured ? TvContract.buildChannelsUriForInput(tunerId)
                                    : TvContract.buildChannelUriForPassthroughInput(tunerId),
                            configured ? TvContract.Channels.CONTENT_TYPE : TvContract.Channels.CONTENT_ITEM_TYPE)
                    .setPackage(liveTvPkg);
            if (tuned.resolveActivity(getPackageManager()) != null) liveTv = tuned;
        }
        if (liveTv != null) {
            if (rows.getChildCount() > 0) addSeparator(rows);
            final Intent liveTvIntent = liveTv;
            addInputRow(rows, popup, R.drawable.ic_livetv, getString(R.string.live_tv), -1, () -> open(liveTvIntent));
        }
        if (rows.getChildCount() == 0) {
            popup.dismiss();
            if (openPopup == popup) openPopup = null;
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            return;
        }

        // Fit the widest row: TVs that report a status on every port (Sony) would otherwise squeeze the names out.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max(width, Math.min(panel.getMeasuredWidth(), (int) (360 * density))));

        if (anchor != null) dropIn(popup, panel, anchor, Gravity.START);
        else popup.showAtLocation(root, Gravity.TOP | Gravity.END, dp(26), dp(28));
        for (int i = 0; i < rows.getChildCount(); i++) {
            View child = rows.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.isFocusable()) { child.requestFocus(); break; }
        }
    }

    private PopupWindow glassPopup(View panel, int width) {
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(() -> {
            if (openPopup == popup) openPopup = null;
        });
        openPopup = popup;
        return popup;
    }

    /** Drop in: fade and unfold from the top edge, hanging under the anchor pill. */
    private void dropIn(PopupWindow popup, View panel, View anchor, int gravity) {
        // Measure and capture before the popup exists, so the glass never captures its own rows.
        int width = popup.getWidth() > 0 ? popup.getWidth() : panel.getMeasuredWidth();
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.getHeight(), View.MeasureSpec.AT_MOST));
        int[] at = new int[2], origin = new int[2];
        anchor.getLocationOnScreen(at);
        root.getLocationOnScreen(origin);
        int left = at[0] - origin[0];
        int absolute = Gravity.getAbsoluteGravity(gravity, anchor.getLayoutDirection());
        if ((absolute & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT)
            left += anchor.getWidth() - width;
        left = Math.max(0, Math.min(root.getWidth() - width, left));
        int top = at[1] - origin[1] + anchor.getHeight() + dp(10);
        panel.setBackground(new FrostedGlassDrawable(root,
                new Rect(left, top, left + width, top + panel.getMeasuredHeight()), density, 24));
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.showAsDropDown(anchor, 0, (int) (10 * density), gravity);
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(motion(220))
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }


    private View addSeparator(LinearLayout rows) {
        View line = new View(this);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
        return line;
    }

    private View addInputRow(LinearLayout rows, PopupWindow popup, int iconRes, String title, int state, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        TextView status = row.findViewById(R.id.status);
        View dot = row.findViewById(R.id.dot);
        // This TV reports "standby" for every port whether or not something is plugged in, so only
        // definite states are shown.
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            dot.setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            dot.setVisibility(View.GONE);
        } else {
            status.setVisibility(View.GONE);
            dot.setVisibility(View.GONE);
        }
        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        rows.addView(row);
        return row;
    }

    // ---- launcher settings and module cards -------------------------------------------------------

    /** The Settings button sits at the right end, or the left end in Hebrew: its menus hang inwards. */
    private int settingsMenuGravity() {
        return rtlMenuBar ? Gravity.START : Gravity.END;
    }

    private void openLauncherSettings() {
        try {
            startActivityForResult(new Intent(this, LauncherSettingsActivity.class), LAUNCHER_SETTINGS_REQUEST);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** Hold OK on Settings: the launcher's own settings, and Module cards when cards are on. */
    private void showSettingsMenu() {
        View anchor = quickSettings == null ? null : quickSettings.findViewById(R.id.quickLauncherSettings);
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        PopupWindow popup = glassPopup(panel, (int) (200 * density));
        addSettingsMenuRow(rows, popup, R.drawable.ic_quick_launcher_settings, R.string.launcher_settings,
                this::openLauncherSettings);
        Intent vendor=SystemSettings.vendorIntent(this);
        if(vendor!=null) addSettingsMenuRow(rows,popup,R.drawable.ic_settings,R.string.native_settings,()->open(vendor));
        if(HomeKeyService.canOpenPowerMenu()) addSettingsMenuRow(rows,popup,R.drawable.ic_settings,R.string.power_menu,HomeKeyService::openPowerMenu);
        if (moduleCards) addSettingsMenuRow(rows, popup, R.drawable.ic_quick_apps, R.string.module_cards,
                this::showModuleCards);
        if (appLibraryEnabled) addSettingsMenuRow(rows, popup, R.drawable.ic_apps, R.string.app_library,
                this::onLibraryRequested);
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max((int) (200 * density), panel.getMeasuredWidth()));
        if (anchor != null) dropIn(popup, panel, anchor, settingsMenuGravity());
        else popup.showAtLocation(root, Gravity.TOP | Gravity.END, dp(26), dp(28));
        rows.getChildAt(0).requestFocus();
    }

    private void addSettingsMenuRow(LinearLayout rows, PopupWindow popup, int iconRes, int title, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.findViewById(R.id.status).setVisibility(View.GONE);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        // The OK release that ends the long press opening this menu must not activate its first row.
        final boolean[] pressed = {false};
        row.setOnKeyListener((v, code, event) -> {
            if (!isConfirm(code)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) pressed[0] = true;
                return true;
            }
            boolean activate = pressed[0] && !event.isCanceled();
            pressed[0] = false;
            if (activate) {
                popup.dismiss();
                action.run();
            }
            return true;
        });
        rows.addView(row);
    }

    // ---- module cards ----------------------------------------------------------------------------

    /**
     * Asks about the next card that has no decision for its current signing key. One prompt at a
     * time, only over a laid out grid with window focus (not under a popup or another app), and
     * the next one follows as soon as this one is answered. Nothing is shown until the owner says Show.
     */
    private void showCardPrompt() {
        if (!moduleCards || !tilesReady || promptsPaused || cardPrompt != null || !hasWindowFocus() || isFinishing()) return;
        // Not over the tile menu, a folder dialog or a move in progress; the prompt follows once they close.
        if (paused || quickSettings != null || tileMenu != null || editDialog != null || movingKey != null || savingOrderNow
                || appLibrary != null) return;
        if (cards.isEmpty() || !CardFeature.working()) return;
        CardFeature.run(() -> {
            showCardPromptNow();
            return null;
        }, null);
    }

    private void showCardPromptNow() {
        final Cards.Card card = Cards.firstPending(cards);
        if (card == null) return;

        View panel = getLayoutInflater().inflate(R.layout.dialog_card_prompt, root, false);
        ((TextView) panel.findViewById(R.id.title)).setText(getString(R.string.card_prompt_title, card.appLabel));
        ((TextView) panel.findViewById(R.id.body)).setText(card.state == Cards.State.RESIGNED
                ? getString(R.string.card_prompt_resigned, card.appLabel)
                : card.state == Cards.State.RELABELLED
                ? getString(R.string.card_prompt_relabelled, card.appLabel)
                : getString(R.string.card_prompt_body, card.appLabel));
        TextView names = panel.findViewById(R.id.names);
        if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) names.setVisibility(View.GONE);
        else names.setText(getString(R.string.card_prompt_names, card.label, card.appLabel));
        ((TextView) panel.findViewById(R.id.identity)).setText(
                getString(R.string.card_prompt_identity, card.pkg, Cards.shortDigest(card.digest)));
        TextView keep = panel.findViewById(R.id.btnKeep);
        TextView show = panel.findViewById(R.id.btnShow);

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(false);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (440 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.6f);
        }
        // One decision per prompt: the buttons and Back (cancel) all end here.
        final boolean[] decided = {false};
        View.OnClickListener choose = v -> {
            if (decided[0]) return;
            decided[0] = true;
            cardPrompt = null;
            dialog.dismiss();
            decideCard(card, v.getId() == R.id.btnShow);   // guards its own card calls; the tile reload stays outside
            // The tiles changed under the prompt; back to the same app. Window focus returning chains the next prompt.
            focusKey(lastFocusedKey, lastFocused);
        };
        keep.setOnClickListener(choose);
        show.setOnClickListener(choose);
        dialog.setOnCancelListener(d -> choose.onClick(keep));
        dialog.setOnDismissListener(d -> {
            if (cardPrompt == dialog) cardPrompt = null;
        });
        // Left and Right move between the two buttons; Up and Down stay put; the ends don't wrap.
        View.OnKeyListener keys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return v.getId() == R.id.btnKeep;
            return keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnShow;
        };
        keep.setOnKeyListener(keys);
        show.setOnKeyListener(keys);
        cardPrompt = dialog;
        dialog.show();
        keep.requestFocus();
    }

    /** Writes the owner's decision and rebuilds the tiles; focus is left where it is. */
    private void decideCard(Cards.Card card, boolean show) {
        boolean saved = CardFeature.run(() -> Cards.decide(Cards.storeFile(this), card, show), false);
        if (!saved) {
            Toast.makeText(this, R.string.card_not_saved, Toast.LENGTH_SHORT).show();
            promptsPaused = true;
        }
        reloadTiles();
    }

    /** Dropdown under the Settings pill (hold OK): every discovered card, its package and key; OK toggles Shown and Hidden. */
    private void showModuleCards() {
        if (cards.isEmpty() || !CardFeature.working()) {
            Toast.makeText(this, R.string.no_module_cards, Toast.LENGTH_SHORT).show();
            return;
        }
        CardFeature.run(() -> {
            showModuleCardsNow();
            return null;
        }, null);
    }

    private void showModuleCardsNow() {
        View anchor = quickSettings == null ? null : quickSettings.findViewById(R.id.quickLauncherSettings);
        View panel = getLayoutInflater().inflate(R.layout.popup_cards, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final PopupWindow popup = glassPopup(panel, (int) (400 * density));
        List<Cards.Card> listed = new ArrayList<>(cards);
        Collections.sort(listed, Cards::byLabel);
        for (Cards.Card card : listed) {
            View row = getLayoutInflater().inflate(R.layout.item_card_row, rows, false);
            row.setTag(card.pkg);
            ((TextView) row.findViewById(R.id.title)).setText(card.label);
            TextView app = row.findViewById(R.id.app);
            if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) app.setVisibility(View.GONE);
            else app.setText(getString(R.string.card_app_name, card.appLabel));
            ((TextView) row.findViewById(R.id.pkg)).setText(card.pkg);
            ((TextView) row.findViewById(R.id.digest)).setText(Cards.longDigest(card.digest));
            final String pkg = card.pkg;
            row.setOnClickListener(v -> CardFeature.run(() -> {
                // The list stays open; the decision is for the card as it is now, not as it was listed.
                Cards.Card now = cardFor(pkg);
                if (now == null) return null;
                decideCard(now, now.state != Cards.State.SHOWN);
                // Every row, not only this one: a toggle can move another card across the limit of 8.
                updateCardStates(rows);
                return null;
            }, null));
            rows.addView(row);
        }
        updateCardStates(rows);
        // Scroll inside the panel instead of running off the bottom of a 720p screen.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] at = new int[2];
        if (anchor != null) anchor.getLocationInWindow(at);
        int room = root.getHeight() - at[1] - (anchor == null ? 0 : anchor.getHeight()) - dp(34);
        popup.setHeight(Math.min(panel.getMeasuredHeight(), Math.max(room, (int) (120 * density))));
        if (anchor != null) dropIn(popup, panel, anchor, settingsMenuGravity());
        else popup.showAtLocation(root, Gravity.TOP | Gravity.END, dp(26), dp(28));
        rows.getChildAt(0).requestFocus();
    }

    private Cards.Card cardFor(String pkg) {
        for (Cards.Card c : cards) if (c.pkg.equals(pkg)) return c;
        return null;
    }

    /** Writes the state of every row in the Module cards list from the current card list. */
    private void updateCardStates(LinearLayout rows) {
        List<Cards.Card> drawn = Cards.shown(cards);
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            Cards.Card card = row.getTag() instanceof String ? cardFor((String) row.getTag()) : null;
            ((TextView) row.findViewById(R.id.state)).setText(card != null ? stateText(card, drawn.contains(card)) : "");
        }
    }

    /** The row's state: a card the owner set to Shown but which is beyond the eight drawn says so. */
    private String stateText(Cards.Card card, boolean drawn) {
        switch (card.state) {
            case SHOWN:
                return getString(drawn ? R.string.card_state_shown : R.string.card_state_over_limit);
            case HIDDEN:
                return getString(R.string.card_state_hidden);
            case RESIGNED:
                return getString(R.string.card_state_new_key);
            case RELABELLED:
                return getString(R.string.card_state_new_label);
            default:
                return getString(R.string.card_state_new);
        }
    }

    private void fillHero(int position, String label) {
        heroName.setText(label);
        if (!cinematic) return;
        updateHeroMeta(position);
        updateHeroDots(position);
    }

    private void setUpCinematicShelf() {
        heroName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 60f);
        heroName.setLetterSpacing(-0.025f);
        heroMeta.setVisibility(View.INVISIBLE);   // keeps its height, so the name does not jump when it fills in
        heroDots.setVisibility(integrationConfig.cinematicDots ? View.VISIBLE : View.GONE);
        heroArt.setVisibility(View.VISIBLE);
        // One stretched bitmap: apply its alpha while drawing instead of through an offscreen buffer.
        heroArt.forceHasOverlappingRendering(false);
        View scrim = findViewById(R.id.heroScrim);
        scrim.setBackground(scrimDrawable());
        scrim.setAlpha(integrationConfig.cinematicScrim/100f);
        scrim.setVisibility(View.VISIBLE);
    }

    private Drawable scrimDrawable() {
        int w = 480, h = 270;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        boolean rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
        Paint paint = new Paint();
        paint.setShader(new LinearGradient(rtl ? w : 0, 0, rtl ? 0 : w, 0,
                new int[]{0xD1060406, 0x59060406, 0x00060406}, new float[]{0f, 0.42f, 0.7f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x00060406, 0x00060406, 0xDB060406, 0xFF060406}, new float[]{0f, 0.28f, 0.58f, 0.76f},
                Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        BitmapDrawable scrim = new BitmapDrawable(getResources(), bmp);
        scrim.setGravity(Gravity.FILL);
        return scrim;
    }

    private void showHeroArt(int position) {
        String key = adapter.keyAt(position);
        if (key == null) return;
        heroArt.animate().cancel();
        if (key.equals(heroArtKey)) {
            fadeHeroArt(420);
            return;
        }
        Bitmap art = heroArtCache.get(key);
        if (art == null) {
            art = HeroArt.from(adapter.artworkAt(position));
            if (art != null) heroArtCache.put(key, art);
        }
        heroArtKey = key;
        final Bitmap next = art;
        if (!animations || reducedMotion || heroArt.getAlpha() == 0f) {
            heroArt.setImageBitmap(next);
            fadeHeroArt(600);
            return;
        }
        heroArt.animate().alpha(0f).setDuration(140).withEndAction(() -> {
            heroArt.setImageBitmap(next);
            heroArt.animate().alpha(HERO_ART_ALPHA).setDuration(420).start();
        }).start();
    }

    private void fadeHeroArt(int ms) {
        if (!animations) heroArt.setAlpha(HERO_ART_ALPHA);
        else heroArt.animate().alpha(HERO_ART_ALPHA).setDuration(reducedMotion ? Math.min(ms, 160) : ms).start();
    }

    private void updateHeroMeta(int position) {
        long when = LastOpened.get(this, adapter.packageAt(position));
        if (when <= 0) {
            heroMeta.setVisibility(View.INVISIBLE);
            return;
        }
        String rel = LastOpened.describe(this, when);
        String text = getString(R.string.last_opened, rel);
        SpannableString line = new SpannableString(text);
        int at = text.indexOf(rel);
        if (at >= 0) line.setSpan(new ForegroundColorSpan(0xFFFFFFFF), at, at + rel.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        heroMeta.setText(line);
        heroMeta.setVisibility(View.VISIBLE);
    }

    private void updateHeroDots(int position) {
        if(!integrationConfig.cinematicDots){heroDots.setVisibility(View.GONE);return;}
        int count = Math.min(adapter.appCount(), COLUMNS);
        heroDots.setVisibility(count > 1 ? View.VISIBLE : View.INVISIBLE);
        if (heroDots.getChildCount() != count) {
            heroDots.removeAllViews();
            for (int i = 0; i < count; i++) {
                View dot = new View(this);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(3 * density);
                dot.setBackground(bg);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (6 * density), (int) (6 * density));
                if (i > 0) lp.leftMargin = (int) (6 * density);
                heroDots.addView(dot, lp);
            }
        }
        for (int i = 0; i < count; i++) {
            View dot = heroDots.getChildAt(rtlAppGrid ? count - 1 - i : i);
            boolean on = i == position;
            ((GradientDrawable) dot.getBackground()).setColor(on ? 0xFFFFFFFF : 0x4DFFFFFF);
            ViewGroup.LayoutParams lp = dot.getLayoutParams();
            int w = (int) ((on ? 20 : 6) * density);
            if (lp.width != w) {
                lp.width = w;
                dot.setLayoutParams(lp);
            }
        }
    }

    private void makeIconOnly(TextView pill) {
        pill.setContentDescription(pill.getText());
        pill.setText(null);
        pill.setMaxWidth(Integer.MAX_VALUE);
        int pad = Math.round(10 * density);
        pill.setPaddingRelative(pad, 0, pad, 0);
        pill.setCompoundDrawablePadding(0);
        pill.getLayoutParams().width = Math.round(42 * density);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        IntentFilter time = new IntentFilter(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, time);
    }

    @Override public void onUserInteraction() {
        super.onUserInteraction();
        restartIdleClock();
    }

    private void restartIdleClock() {
        root.removeCallbacks(showIdleClock);
        if (!paused && idleClockMs > 0 && hasWindowFocus()) root.postDelayed(showIdleClock, idleClockMs);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        boolean due = level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_LOW
                || level == TRIM_MEMORY_RUNNING_CRITICAL;
        if (!due || started || homeAdapter == null) return;
        if (cachedQuickPanel != null) {
            cachedQuickPanel.detach();
            cachedQuickPanel = null;
        }
        if (dockDecoration != null) dockDecoration.releaseCache();
        wallpaperPlayer.releaseMemory();
        hideContinueBackdrop(false);
        ContinueWatchingArtwork.clearCache();
        if (adapter != homeAdapter) adapter.clear();
        if (preparedFolderAdapter != null) preparedFolderAdapter.clear();
        preparedFolderAdapter = null;
        homeAdapter.clear();
        for (RecyclerView tiles : new RecyclerView[]{homeGrid, folderGrid}) {
            tiles.setAdapter(null);
            tiles.getRecycledViewPool().clear();
        }
        heroArt.setImageDrawable(null);
        heroArtCache.clear();
        heroArtKey = null;
        tilesLoaded = false;
    }

    private void showGlowOnly(int position) {
        heroShown = false;
        hero.animate().cancel();
        hero.setAlpha(0f);
        heroArt.animate().cancel();
        heroArt.setAlpha(0f);
        if (!ambientEnabled) return;
        int color = adapter.ambientColorAt(position);
        if (!animations || reducedMotion) {
            stopAmbientAnimation();
            ambient.animate().cancel();
            setAmbient(color);
            ambient.setAlpha(glowAlpha);
        } else if (advancedEffects) blendAmbientTo(color);
        else fadeAmbientTo(color);
    }

    private void openIdleClock() {
        if (paused || !hasWindowFocus()) return;
        if (quickSettings != null || appLibrary != null || cardPrompt != null || openPopup != null
                || tileMenu != null || editDialog != null || movingKey != null || gridTransition) {
            restartIdleClock();
            return;
        }
        startActivity(new Intent(this, ClockActivity.class));
    }

    private List<View> headerButtons() {
        List<View> buttons=new ArrayList<>();
        ViewGroup header=findViewById(R.id.topButtons);
        for(int i=0;i<header.getChildCount();i++) {
            View child=header.getChildAt(i);
            if(child.isFocusable())buttons.add(child);
        }
        return buttons;
    }

    private View firstTopButton() {
        for (View button : headerButtons())
            if (button.getVisibility() == View.VISIBLE) return button;
        return root;
    }
}
