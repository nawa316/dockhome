package id.tabdock.docklauncher;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQUEST_FOLDER = 2001;
    private static final long WEATHER_REFRESH_MS = 15L * 60L * 1000L;

    private static final String PREFS = "dockhome_prefs";
    private static final String KEY_PINNED = "pinned_pkgs";
    private static final String KEY_STAY_AWAKE = "stay_awake";
    private static final String KEY_NIGHT_DIM = "night_dim";
    private static final String KEY_CITY = "weather_city";
    private static final String KEY_PLACE = "weather_place";
    private static final String KEY_LAT = "weather_lat";
    private static final String KEY_LON = "weather_lon";
    private static final String KEY_SUNRISE = "sunrise_min";
    private static final String KEY_SUNSET = "sunset_min";
    private static final String KEY_LAST_WEATHER = "last_weather_ts";
    private static final String KEY_TREE_URI = "gallery_tree_uri";
    private static final String KEY_INTERVAL = "gallery_interval_sec";

    private static final String BATTGUARD_PKG = "id.tabdock.battguard";
    private static final String BTAUDIORX_PKG = "id.tabdock.btaudiorx";
    private static final String SHARED_STATE_PATH = "/data/local/tmp/battguard_state.json";
    private static final String BTRX_STATE_PATH = "/data/local/tmp/btaudiorx_state.json";

    private SharedPreferences sp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<AppItem> allApps = new ArrayList<>();
    private final Set<String> pinnedPackages = new HashSet<>();

    private TextView tvClock, tvDate, tvBattPct, tvBattStatus, tvBattMeta;
    private TextView tvBarNet, tvBarFlags, tvBarCenter, tvBarWeather, tvBarTemp, tvBarBatt;
    private TextView tvWeatherIcon, tvWeatherTemp, tvWeatherCond, tvWeatherDetail;
    private View weatherForecastDivider;
    private LinearLayout weatherForecastRow;
    private TextView tvGalleryHint, tvGalleryCount;
    private LinearLayout mediaCard;
    private ImageView ivMediaArt;
    private TextView tvMediaTitle, tvMediaArtist;
    private ImageButton btnMediaPlayPause;
    private AudioVisualizerView audioVisualizer;
    private MediaController activeMediaController;
    private DockMediaListenerService.NotifMedia activeKdeNotif;
    private CelestialView celestialView;
    private GallerySlider gallerySlider;
    private Button btnAwake, btnDim;
    private GridView pinnedGrid, drawerGrid;
    private AppGridAdapter pinnedAdapter, drawerAdapter;
    private LinearLayout drawerOverlay;
    private View dimOverlay;
    private EditText etSearch;

    private boolean stayAwake = true;
    private boolean nightDim = false;
    private int burnInTick = 0;
    private int weatherGen = 0;
    private long lastWeatherAttempt = 0L;

    private final Locale idLocale = new Locale("id", "ID");
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMM yyyy", idLocale);
    private final SimpleDateFormat shortDateFmt = new SimpleDateFormat("EEE, d MMM", idLocale);

    private final Runnable clockAndBatteryTicker = new Runnable() {
        @Override
        public void run() {
            updateClockAndBattery();
            handler.postDelayed(this, 5000);
        }
    };

    private final Runnable weatherTicker = new Runnable() {
        @Override
        public void run() {
            refreshWeather(false);
        }
    };

    private final Runnable mediaTicker = new Runnable() {
        @Override
        public void run() {
            updateMediaPanel();
            handler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        stayAwake = sp.getBoolean(KEY_STAY_AWAKE, true);
        nightDim = sp.getBoolean(KEY_NIGHT_DIM, false);

        loadApps();
        loadPinned();
        buildUi();
        applyDockWindowFlags();
        hideSystemStatusBar();
        updateClockAndBattery();
        reloadGallery(true);
        refreshWeather(!sp.contains(KEY_LAT));
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
        refreshPinnedGrid();
        applyDockWindowFlags();
        hideSystemStatusBar();
        if (celestialView != null) celestialView.startAnimation();
        if (gallerySlider != null && gallerySlider.size() > 0) gallerySlider.start();

        handler.removeCallbacks(clockAndBatteryTicker);
        handler.post(clockAndBatteryTicker);
        handler.removeCallbacks(mediaTicker);
        handler.post(mediaTicker);

        long now = System.currentTimeMillis();
        long last = sp.getLong(KEY_LAST_WEATHER, 0L);
        if (now - last > WEATHER_REFRESH_MS - 60_000L && now - lastWeatherAttempt > 30_000L) {
            refreshWeather(!sp.contains(KEY_LAT));
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockAndBatteryTicker);
        handler.removeCallbacks(weatherTicker);
        handler.removeCallbacks(mediaTicker);
        if (celestialView != null) celestialView.stopAnimation();
        if (gallerySlider != null) gallerySlider.stop();
        if (audioVisualizer != null) audioVisualizer.stopCapture();
    }

    @Override
    protected void onDestroy() {
        if (gallerySlider != null) gallerySlider.release();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemStatusBar();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean wasDrawerOpen = drawerOverlay != null && drawerOverlay.getVisibility() == View.VISIBLE;
        if (gallerySlider != null) gallerySlider.release();
        buildUi();
        applyDockWindowFlags();
        hideSystemStatusBar();
        updateClockAndBattery();
        reloadGallery(true);
        if (celestialView != null) celestialView.startAnimation();
        if (wasDrawerOpen && drawerOverlay != null) {
            drawerOverlay.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onBackPressed() {
        if (drawerOverlay != null && drawerOverlay.getVisibility() == View.VISIBLE) {
            drawerOverlay.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            sp.edit().putString(KEY_TREE_URI, tree.toString()).apply();
            reloadGallery(true);
            Toast.makeText(this, "Folder galeri disimpan", Toast.LENGTH_SHORT).show();
        }
    }

    private void hideSystemStatusBar() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable cardBg(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable cardBgBorder(int color, int radiusDp, int borderColor) {
        GradientDrawable d = cardBg(color, radiusDp);
        d.setStroke(dp(1), borderColor);
        return d;
    }

    private void loadApps() {
        allApps.clear();
        PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN, null);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(i, 0);
        for (ResolveInfo ri : resolved) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            CharSequence label = ri.loadLabel(pm);
            allApps.add(new AppItem(label != null ? label.toString() : pkg, pkg, ri.loadIcon(pm)));
        }
        Collections.sort(allApps, (a, b) -> a.label.compareToIgnoreCase(b.label));
    }

    private void loadPinned() {
        pinnedPackages.clear();
        Set<String> saved = sp.getStringSet(KEY_PINNED, null);
        if (saved != null && !saved.isEmpty()) {
            pinnedPackages.addAll(saved);
        } else {
            String[] defaults = {
                BATTGUARD_PKG, BTAUDIORX_PKG, "com.topjohnwu.magisk", "com.android.settings",
                "mark.via.gp", "com.adilhanney.saber", "com.limelight",
                "org.kde.kdeconnect_tp", "com.termux"
            };
            for (String d : defaults) {
                for (AppItem a : allApps) {
                    if (a.packageName.equals(d)) {
                        pinnedPackages.add(d);
                        break;
                    }
                }
            }
            if (pinnedPackages.isEmpty()) {
                for (int idx = 0; idx < Math.min(8, allApps.size()); idx++) {
                    pinnedPackages.add(allApps.get(idx).packageName);
                }
            }
            sp.edit().putStringSet(KEY_PINNED, new HashSet<>(pinnedPackages)).apply();
        }
    }

    private void savePinned() {
        sp.edit().putStringSet(KEY_PINNED, new HashSet<>(pinnedPackages)).apply();
    }

    private void buildUi() {
        boolean isLand = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.parseColor("#070D19"));

        LinearLayout rootCol = new LinearLayout(this);
        rootCol.setOrientation(LinearLayout.VERTICAL);

        // 1. CUSTOM TOP STATUS BAR
        LinearLayout statusBar = new LinearLayout(this);
        statusBar.setOrientation(LinearLayout.HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setBackgroundColor(Color.parseColor("#0D1526"));
        statusBar.setPadding(dp(14), dp(5), dp(14), dp(5));

        tvBarNet = new TextView(this);
        tvBarNet.setText("Wi-Fi");
        tvBarNet.setTextColor(Color.parseColor("#CBD5E1"));
        tvBarNet.setTextSize(12);
        tvBarNet.setTypeface(null, Typeface.BOLD);
        tvBarNet.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); } catch (Exception ignored) {}
        });
        statusBar.addView(tvBarNet);

        tvBarFlags = new TextView(this);
        tvBarFlags.setText("  •  AWAKE");
        tvBarFlags.setTextColor(Color.parseColor("#10B981"));
        tvBarFlags.setTextSize(11);
        statusBar.addView(tvBarFlags);

        tvBarCenter = new TextView(this);
        tvBarCenter.setText("00:00");
        tvBarCenter.setTextColor(Color.parseColor("#94A3B8"));
        tvBarCenter.setTextSize(12);
        tvBarCenter.setGravity(Gravity.CENTER);
        statusBar.addView(tvBarCenter, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvBarWeather = new TextView(this);
        tvBarWeather.setText("--°");
        tvBarWeather.setTextColor(Color.parseColor("#E2E8F0"));
        tvBarWeather.setTextSize(12);
        LinearLayout.LayoutParams bwLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bwLp.rightMargin = dp(10);
        tvBarWeather.setOnClickListener(v -> refreshWeather(true));
        statusBar.addView(tvBarWeather, bwLp);

        tvBarTemp = new TextView(this);
        tvBarTemp.setText("--°C");
        tvBarTemp.setTextColor(Color.parseColor("#94A3B8"));
        tvBarTemp.setTextSize(12);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.rightMargin = dp(10);
        statusBar.addView(tvBarTemp, btLp);

        tvBarBatt = new TextView(this);
        tvBarBatt.setText("--%");
        tvBarBatt.setTextColor(Color.parseColor("#10B981"));
        tvBarBatt.setTextSize(12);
        tvBarBatt.setTypeface(null, Typeface.BOLD);
        tvBarBatt.setPadding(dp(8), dp(2), dp(8), dp(2));
        tvBarBatt.setBackground(cardBg(Color.parseColor("#1E293B"), 8));
        tvBarBatt.setOnClickListener(v -> launchPackage(BATTGUARD_PKG));
        statusBar.addView(tvBarBatt);

        TextView btnDockSettings = new TextView(this);
        btnDockSettings.setText("⚙");
        btnDockSettings.setTextColor(Color.parseColor("#CBD5E1"));
        btnDockSettings.setTextSize(16);
        btnDockSettings.setPadding(dp(10), 0, dp(2), 0);
        btnDockSettings.setOnClickListener(v -> showDockSettingsDialog());
        statusBar.addView(btnDockSettings);

        rootCol.addView(statusBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        View barDivider = new View(this);
        barDivider.setBackgroundColor(Color.parseColor("#1E293B"));
        rootCol.addView(barDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // 2. MAIN CONTENT
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(isLand ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        main.setPadding(dp(14), dp(12), dp(14), dp(12));

        // LEFT / TOP INFO COLUMN
        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        // Clock + Celestial Arc Card
        LinearLayout clockCard = new LinearLayout(this);
        clockCard.setOrientation(isLand ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        clockCard.setGravity(Gravity.CENTER_VERTICAL);
        clockCard.setBackground(cardBgBorder(Color.parseColor("#0F172A"), 16, Color.parseColor("#1E293B")));
        clockCard.setPadding(dp(14), dp(10), dp(14), dp(10));

        celestialView = new CelestialView(this);
        celestialView.setSunTimes(sp.getInt(KEY_SUNRISE, 6 * 60), sp.getInt(KEY_SUNSET, 18 * 60));

        LinearLayout clockTextBox = new LinearLayout(this);
        clockTextBox.setOrientation(LinearLayout.VERTICAL);
        tvClock = new TextView(this);
        tvClock.setText("00:00");
        tvClock.setTextColor(Color.WHITE);
        tvClock.setTextSize(isLand ? 50 : 40);
        tvClock.setTypeface(null, Typeface.BOLD);
        tvClock.setIncludeFontPadding(false);
        clockTextBox.addView(tvClock);

        tvDate = new TextView(this);
        tvDate.setText("...");
        tvDate.setTextColor(Color.parseColor("#94A3B8"));
        tvDate.setTextSize(isLand ? 14 : 12);
        clockTextBox.addView(tvDate);

        if (isLand) {
            LinearLayout.LayoutParams celLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(88));
            clockCard.addView(celestialView, celLp);
            clockCard.addView(clockTextBox);
        } else {
            clockCard.addView(clockTextBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            clockCard.addView(celestialView, new LinearLayout.LayoutParams(dp(165), dp(74)));
        }
        infoCol.addView(clockCard);

        // Weather Card (Open-Meteo: current + 5-day forecast)
        LinearLayout weatherCard = new LinearLayout(this);
        weatherCard.setOrientation(LinearLayout.VERTICAL);
        weatherCard.setBackground(cardBgBorder(Color.parseColor("#0F172A"), 16, Color.parseColor("#1E293B")));
        weatherCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        weatherCard.setOnClickListener(v -> {
            Toast.makeText(this, "Memperbarui cuaca...", Toast.LENGTH_SHORT).show();
            refreshWeather(true);
        });
        weatherCard.setOnLongClickListener(v -> {
            showDockSettingsDialog();
            return true;
        });

        LinearLayout weatherCurrentRow = new LinearLayout(this);
        weatherCurrentRow.setOrientation(LinearLayout.HORIZONTAL);
        weatherCurrentRow.setGravity(Gravity.CENTER_VERTICAL);

        tvWeatherIcon = new TextView(this);
        tvWeatherIcon.setText("\u23F3");
        tvWeatherIcon.setTextSize(28);
        LinearLayout.LayoutParams wiLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wiLp.rightMargin = dp(10);
        weatherCurrentRow.addView(tvWeatherIcon, wiLp);

        LinearLayout wText = new LinearLayout(this);
        wText.setOrientation(LinearLayout.VERTICAL);

        LinearLayout wTop = new LinearLayout(this);
        wTop.setOrientation(LinearLayout.HORIZONTAL);
        wTop.setGravity(Gravity.CENTER_VERTICAL);

        tvWeatherTemp = new TextView(this);
        tvWeatherTemp.setText("--°");
        tvWeatherTemp.setTextColor(Color.WHITE);
        tvWeatherTemp.setTextSize(22);
        tvWeatherTemp.setTypeface(null, Typeface.BOLD);
        wTop.addView(tvWeatherTemp);

        tvWeatherCond = new TextView(this);
        tvWeatherCond.setText("Memuat cuaca...");
        tvWeatherCond.setTextColor(Color.parseColor("#CBD5E1"));
        tvWeatherCond.setTextSize(13);
        tvWeatherCond.setSingleLine(true);
        tvWeatherCond.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams wcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wcLp.leftMargin = dp(8);
        wTop.addView(tvWeatherCond, wcLp);
        wText.addView(wTop);

        tvWeatherDetail = new TextView(this);
        tvWeatherDetail.setText(sp.getString(KEY_PLACE, sp.getString(KEY_CITY, "Jakarta")) + " • Ketuk untuk refresh");
        tvWeatherDetail.setTextColor(Color.parseColor("#94A3B8"));
        tvWeatherDetail.setTextSize(11);
        tvWeatherDetail.setSingleLine(true);
        tvWeatherDetail.setEllipsize(TextUtils.TruncateAt.END);
        wText.addView(tvWeatherDetail);

        weatherCurrentRow.addView(wText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        weatherCard.addView(weatherCurrentRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        weatherForecastDivider = new View(this);
        weatherForecastDivider.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(8);
        divLp.bottomMargin = dp(6);
        weatherForecastDivider.setVisibility(View.GONE);
        weatherCard.addView(weatherForecastDivider, divLp);

        weatherForecastRow = new LinearLayout(this);
        weatherForecastRow.setOrientation(LinearLayout.HORIZONTAL);
        weatherForecastRow.setGravity(Gravity.CENTER);
        weatherForecastRow.setVisibility(View.GONE);
        weatherCard.addView(weatherForecastRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams wCardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wCardLp.topMargin = dp(10);
        infoCol.addView(weatherCard, wCardLp);

        // DYNAMIC MEDIA PLAYER + REAL FFT EQUALIZER CARD (VISIBLE ONLY WHEN PLAYING)
        mediaCard = new LinearLayout(this);
        mediaCard.setOrientation(LinearLayout.VERTICAL);
        mediaCard.setBackground(cardBgBorder(Color.parseColor("#0F172A"), 16, Color.parseColor("#38BDF8")));
        mediaCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        mediaCard.setVisibility(View.GONE);

        LinearLayout mediaTop = new LinearLayout(this);
        mediaTop.setOrientation(LinearLayout.HORIZONTAL);
        mediaTop.setGravity(Gravity.CENTER_VERTICAL);

        ivMediaArt = new ImageView(this);
        ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivMediaArt.setBackground(cardBg(Color.parseColor("#1E293B"), 8));
        ivMediaArt.setClipToOutline(true);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        artLp.rightMargin = dp(10);
        mediaTop.addView(ivMediaArt, artLp);

        LinearLayout mediaText = new LinearLayout(this);
        mediaText.setOrientation(LinearLayout.VERTICAL);
        tvMediaTitle = new TextView(this);
        tvMediaTitle.setText("Sedang Memutar");
        tvMediaTitle.setTextColor(Color.WHITE);
        tvMediaTitle.setTextSize(13);
        tvMediaTitle.setTypeface(null, Typeface.BOLD);
        tvMediaTitle.setSingleLine(true);
        tvMediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        mediaText.addView(tvMediaTitle);

        tvMediaArtist = new TextView(this);
        tvMediaArtist.setText("");
        tvMediaArtist.setTextColor(Color.parseColor("#94A3B8"));
        tvMediaArtist.setTextSize(11);
        tvMediaArtist.setSingleLine(true);
        tvMediaArtist.setEllipsize(TextUtils.TruncateAt.END);
        mediaText.addView(tvMediaArtist);
        mediaTop.addView(mediaText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton btnPrev = makeMediaIconBtn(R.drawable.ic_media_prev, 34, "#1E293B", v -> sendMediaAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        btnMediaPlayPause = makeMediaIconBtn(R.drawable.ic_media_pause, 38, "#38BDF8", v -> sendMediaAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        ImageButton btnNext = makeMediaIconBtn(R.drawable.ic_media_next, 34, "#1E293B", v -> sendMediaAction(KeyEvent.KEYCODE_MEDIA_NEXT));
        mediaTop.addView(btnPrev);
        mediaTop.addView(btnMediaPlayPause);
        mediaTop.addView(btnNext);
        mediaCard.addView(mediaTop);

        audioVisualizer = new AudioVisualizerView(this);
        LinearLayout.LayoutParams vizLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68));
        vizLp.topMargin = dp(10);
        mediaCard.addView(audioVisualizer, vizLp);

        LinearLayout.LayoutParams mCardLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mCardLp.topMargin = dp(10);
        infoCol.addView(mediaCard, mCardLp);

        // Battery Card (tap to open BattGuard)
        LinearLayout battCard = new LinearLayout(this);
        battCard.setOrientation(LinearLayout.VERTICAL);
        battCard.setBackground(cardBgBorder(Color.parseColor("#0F172A"), 16, Color.parseColor("#1E293B")));
        battCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        battCard.setOnClickListener(v -> launchPackage(BATTGUARD_PKG));

        LinearLayout battTop = new LinearLayout(this);
        battTop.setOrientation(LinearLayout.HORIZONTAL);
        battTop.setGravity(Gravity.CENTER_VERTICAL);

        tvBattPct = new TextView(this);
        tvBattPct.setText("--%");
        tvBattPct.setTextColor(Color.parseColor("#10B981"));
        tvBattPct.setTextSize(22);
        tvBattPct.setTypeface(null, Typeface.BOLD);
        battTop.addView(tvBattPct);

        tvBattStatus = new TextView(this);
        tvBattStatus.setText("Membaca baterai...");
        tvBattStatus.setTextColor(Color.WHITE);
        tvBattStatus.setTextSize(12);
        tvBattStatus.setSingleLine(true);
        tvBattStatus.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = dp(10);
        battTop.addView(tvBattStatus, stLp);
        battCard.addView(battTop);

        tvBattMeta = new TextView(this);
        tvBattMeta.setText("Ketuk untuk buka BattGuard");
        tvBattMeta.setTextColor(Color.parseColor("#94A3B8"));
        tvBattMeta.setTextSize(11);
        battCard.addView(tvBattMeta);

        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bcLp.topMargin = dp(10);
        infoCol.addView(battCard, bcLp);

        // Quick Controls Row
        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(10);

        btnAwake = new Button(this);
        btnAwake.setTextSize(11);
        btnAwake.setAllCaps(false);
        btnAwake.setOnClickListener(v -> {
            stayAwake = !stayAwake;
            sp.edit().putBoolean(KEY_STAY_AWAKE, stayAwake).apply();
            applyDockWindowFlags();
        });

        btnDim = new Button(this);
        btnDim.setTextSize(11);
        btnDim.setAllCaps(false);
        btnDim.setOnClickListener(v -> {
            nightDim = !nightDim;
            sp.edit().putBoolean(KEY_NIGHT_DIM, nightDim).apply();
            applyDockWindowFlags();
        });

        Button btnAllApps = new Button(this);
        btnAllApps.setText("Semua App");
        btnAllApps.setTextSize(11);
        btnAllApps.setAllCaps(false);
        btnAllApps.setTextColor(Color.parseColor("#0B1220"));
        btnAllApps.setBackground(cardBg(Color.parseColor("#38BDF8"), 10));
        btnAllApps.setOnClickListener(v -> openDrawer());

        LinearLayout.LayoutParams bLp1 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        bLp1.rightMargin = dp(6);
        LinearLayout.LayoutParams bLp2 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        bLp2.rightMargin = dp(6);
        LinearLayout.LayoutParams bLp3 = new LinearLayout.LayoutParams(0, dp(38), 1f);
        ctrlRow.addView(btnAwake, bLp1);
        ctrlRow.addView(btnDim, bLp2);
        ctrlRow.addView(btnAllApps, bLp3);
        infoCol.addView(ctrlRow, crLp);

        // RIGHT / BOTTOM COLUMN: Gallery Slider + Pinned Apps
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        // GALLERY IMAGE SLIDER CARD (FIT_CENTER optimal aspect ratio)
        FrameLayout galleryCard = new FrameLayout(this);
        galleryCard.setBackground(cardBgBorder(Color.parseColor("#0B1220"), 16, Color.parseColor("#1E293B")));
        galleryCard.setClipToOutline(true);

        ImageView photoA = new ImageView(this);
        ImageView photoB = new ImageView(this);
        galleryCard.addView(photoA, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        galleryCard.addView(photoB, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tvGalleryHint = new TextView(this);
        tvGalleryHint.setText("Galeri Foto\nKetuk untuk memilih folder gambar");
        tvGalleryHint.setTextColor(Color.parseColor("#94A3B8"));
        tvGalleryHint.setTextSize(14);
        tvGalleryHint.setGravity(Gravity.CENTER);
        tvGalleryHint.setPadding(dp(16), dp(16), dp(16), dp(16));
        galleryCard.addView(tvGalleryHint, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top-right small controls inside Gallery Card
        LinearLayout galOverlay = new LinearLayout(this);
        galOverlay.setOrientation(LinearLayout.HORIZONTAL);
        galOverlay.setGravity(Gravity.CENTER_VERTICAL);
        galOverlay.setPadding(dp(8), dp(4), dp(8), dp(4));
        galOverlay.setBackground(cardBg(0xAA070D19, 10));

        tvGalleryCount = new TextView(this);
        tvGalleryCount.setText("0 foto");
        tvGalleryCount.setTextColor(Color.parseColor("#CBD5E1"));
        tvGalleryCount.setTextSize(11);
        galOverlay.addView(tvGalleryCount);

        TextView btnPickFolder = new TextView(this);
        btnPickFolder.setText("  •  Pilih Folder");
        btnPickFolder.setTextColor(Color.parseColor("#38BDF8"));
        btnPickFolder.setTextSize(11);
        btnPickFolder.setTypeface(null, Typeface.BOLD);
        btnPickFolder.setOnClickListener(v -> pickGalleryFolder());
        galOverlay.addView(btnPickFolder);

        FrameLayout.LayoutParams goLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        goLp.topMargin = dp(8);
        goLp.rightMargin = dp(8);
        galleryCard.addView(galOverlay, goLp);

        galleryCard.setOnClickListener(v -> {
            if (gallerySlider != null && gallerySlider.size() > 0) {
                gallerySlider.nextNow();
            } else {
                pickGalleryFolder();
            }
        });

        gallerySlider = new GallerySlider(this, photoA, photoB, new GallerySlider.Listener() {
            @Override
            public void onEmpty() {
                tvGalleryHint.setVisibility(View.VISIBLE);
                tvGalleryCount.setText("0 foto");
            }
            @Override
            public void onPhotoShown(int index, int total) {
                tvGalleryHint.setVisibility(View.GONE);
                tvGalleryCount.setText(index + "/" + total);
            }
        });

        if (isLand) {
            rightCol.addView(galleryCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.56f));
        } else {
            rightCol.addView(galleryCard, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210)));
        }

        // Pinned Apps Grid
        pinnedGrid = new GridView(this);
        pinnedGrid.setNumColumns(isLand ? 4 : 3);
        pinnedGrid.setHorizontalSpacing(dp(8));
        pinnedGrid.setVerticalSpacing(dp(8));
        pinnedGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        pinnedAdapter = new AppGridAdapter(this, true);
        pinnedGrid.setAdapter(pinnedAdapter);
        pinnedGrid.setOnItemClickListener((parent, view, position, id) -> launchPackage(pinnedAdapter.getItem(position).packageName));
        pinnedGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            AppItem item = pinnedAdapter.getItem(position);
            pinnedPackages.remove(item.packageName);
            savePinned();
            refreshPinnedGrid();
            Toast.makeText(this, item.label + " dilepas dari Dock", Toast.LENGTH_SHORT).show();
            return true;
        });

        LinearLayout.LayoutParams pgLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, isLand ? 0.44f : 1f);
        pgLp.topMargin = dp(10);
        rightCol.addView(pinnedGrid, pgLp);

        if (isLand) {
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.41f);
            infoLp.rightMargin = dp(12);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.59f);
            main.addView(infoCol, infoLp);
            main.addView(rightCol, rightLp);
        } else {
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            rightLp.topMargin = dp(10);
            main.addView(infoCol, infoLp);
            main.addView(rightCol, rightLp);
        }

        rootCol.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(rootCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 3. APP DRAWER OVERLAY
        drawerOverlay = new LinearLayout(this);
        drawerOverlay.setOrientation(LinearLayout.VERTICAL);
        drawerOverlay.setBackgroundColor(Color.parseColor("#F5070D19"));
        drawerOverlay.setPadding(dp(20), dp(18), dp(20), dp(18));
        drawerOverlay.setVisibility(View.GONE);

        LinearLayout dHeader = new LinearLayout(this);
        dHeader.setOrientation(LinearLayout.HORIZONTAL);
        dHeader.setGravity(Gravity.CENTER_VERTICAL);

        etSearch = new EditText(this);
        etSearch.setHint("Cari aplikasi... (tahan lama untuk Pin ke Dock)");
        etSearch.setHintTextColor(Color.parseColor("#64748B"));
        etSearch.setTextColor(Color.WHITE);
        etSearch.setBackground(cardBg(Color.parseColor("#1E293B"), 12));
        etSearch.setPadding(dp(14), dp(10), dp(14), dp(10));
        etSearch.setSingleLine(true);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filterDrawer(s.toString()); }
            @Override public void afterTextChanged(Editable s) {}
        });
        dHeader.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnClose = new Button(this);
        btnClose.setText("Tutup");
        btnClose.setAllCaps(false);
        btnClose.setTextColor(Color.WHITE);
        btnClose.setBackground(cardBg(Color.parseColor("#334155"), 12));
        btnClose.setOnClickListener(v -> drawerOverlay.setVisibility(View.GONE));
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        clLp.leftMargin = dp(10);
        dHeader.addView(btnClose, clLp);
        drawerOverlay.addView(dHeader);

        drawerGrid = new GridView(this);
        drawerGrid.setNumColumns(isLand ? 5 : 3);
        drawerGrid.setHorizontalSpacing(dp(10));
        drawerGrid.setVerticalSpacing(dp(10));
        drawerGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        drawerAdapter = new AppGridAdapter(this, true);
        drawerGrid.setAdapter(drawerAdapter);
        drawerGrid.setOnItemClickListener((parent, view, position, id) -> {
            drawerOverlay.setVisibility(View.GONE);
            launchPackage(drawerAdapter.getItem(position).packageName);
        });
        drawerGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            AppItem item = drawerAdapter.getItem(position);
            if (pinnedPackages.contains(item.packageName)) {
                pinnedPackages.remove(item.packageName);
                Toast.makeText(this, item.label + " dilepas dari Dock", Toast.LENGTH_SHORT).show();
            } else {
                pinnedPackages.add(item.packageName);
                Toast.makeText(this, item.label + " di-pin ke Dock!", Toast.LENGTH_SHORT).show();
            }
            savePinned();
            refreshPinnedGrid();
            return true;
        });

        LinearLayout.LayoutParams dgLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        dgLp.topMargin = dp(14);
        drawerOverlay.addView(drawerGrid, dgLp);

        frame.addView(drawerOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 4. NIGHT DIM OVERLAY
        dimOverlay = new View(this);
        dimOverlay.setBackgroundColor(Color.parseColor("#88000000"));
        dimOverlay.setVisibility(View.GONE);
        frame.addView(dimOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);
        refreshPinnedGrid();
    }

    private ImageButton makeMediaIconBtn(int drawableRes, int sizeDp, String bgHex, View.OnClickListener listener) {
        ImageButton btn = new ImageButton(this);
        btn.setImageResource(drawableRes);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = dp(sizeDp >= 38 ? 8 : 7);
        btn.setPadding(pad, pad, pad, pad);
        btn.setBackground(cardBg(Color.parseColor(bgHex), sizeDp / 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.leftMargin = dp(6);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(listener);
        return btn;
    }

    private void sendMediaAction(int keyCode) {
        try {
            if (activeMediaController != null) {
                MediaController.TransportControls tc = activeMediaController.getTransportControls();
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { tc.skipToPrevious(); return; }
                if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) { tc.skipToNext(); return; }
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    PlaybackState ps = activeMediaController.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) {
                        tc.pause();
                    } else {
                        tc.play();
                    }
                    return;
                }
            }
        } catch (Exception ignored) {}
        try {
            if (activeKdeNotif != null) {
                android.app.Notification.Action act = null;
                if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) act = activeKdeNotif.prevAction;
                else if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) act = activeKdeNotif.playPauseAction;
                else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) act = activeKdeNotif.nextAction;
                if (act != null && act.actionIntent != null) {
                    act.actionIntent.send();
                    return;
                }
            }
        } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
                am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
            }
        } catch (Exception ignored) {}
    }

    private void updateMediaPanel() {
        if (mediaCard == null) return;
        MediaController playingCtrl = null;
        DockMediaListenerService.NotifMedia kdeNotif = null;
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                ComponentName cn = new ComponentName(this, DockMediaListenerService.class);
                List<MediaController> controllers = msm.getActiveSessions(cn);
                for (MediaController mc : controllers) {
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                            || ps.getState() == PlaybackState.STATE_BUFFERING)) {
                        playingCtrl = mc;
                        break;
                    }
                }
            }
        } catch (SecurityException ignored) {
            // Notification listener permission not granted yet
        } catch (Exception ignored) {}

        // Check KDE Connect MPRIS notification (works even when MediaSessionManager has no active session)
        if (playingCtrl == null) {
            kdeNotif = DockMediaListenerService.findKdeConnectNotification();
            if (kdeNotif != null && kdeNotif.token != null) {
                try {
                    MediaController mc = new MediaController(this, kdeNotif.token);
                    PlaybackState ps = mc.getPlaybackState();
                    if (ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                            || ps.getState() == PlaybackState.STATE_BUFFERING)) {
                        playingCtrl = mc;
                    }
                } catch (Exception ignored) {}
            }
        }

        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        boolean localAudioActive = (am != null && am.isMusicActive());

        // Check BT Audio Rx (A2DP Sink) shared state
        boolean btRxEnabled = false;
        boolean btRxPlaying = false;
        String btRxDevice = "";
        try {
            File bf = new File(BTRX_STATE_PATH);
            if (bf.exists() && bf.canRead()) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new FileReader(bf))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject bobj = new JSONObject(sb.toString());
                btRxEnabled = bobj.optBoolean("enabled", false);
                btRxPlaying = btRxEnabled && bobj.optBoolean("playing", false);
                btRxDevice = bobj.optString("device", "");
            }
        } catch (Exception ignored) {}

        boolean anyPlaying = (playingCtrl != null) || (kdeNotif != null) || localAudioActive || btRxPlaying;

        activeMediaController = playingCtrl;
        activeKdeNotif = kdeNotif;

        if (!anyPlaying) {
            if (mediaCard.getVisibility() != View.GONE) {
                mediaCard.setVisibility(View.GONE);
            }
            if (audioVisualizer != null) {
                audioVisualizer.stopCapture();
            }
            return;
        }

        boolean isPlayingNow = true;
        if (playingCtrl != null) {
            MediaMetadata meta = playingCtrl.getMetadata();
            String title = meta != null ? meta.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
            String artist = meta != null ? meta.getString(MediaMetadata.METADATA_KEY_ARTIST) : null;
            Bitmap art = null;
            if (meta != null) {
                art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            boolean isKde = "org.kde.kdeconnect_tp".equals(playingCtrl.getPackageName());
            tvMediaTitle.setText((title != null && !title.isEmpty()) ? title : (isKde ? "KDE Connect" : "Sedang Memutar"));
            String sub = (artist != null && !artist.isEmpty()) ? artist : playingCtrl.getPackageName();
            tvMediaArtist.setText(isKde ? ((btRxEnabled ? "BT Audio • " : "KDE Connect • ") + sub) : sub);
            if (art != null) {
                ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivMediaArt.setPadding(0, 0, 0, 0);
                ivMediaArt.setImageBitmap(art);
            } else {
                ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                ivMediaArt.setPadding(dp(8), dp(8), dp(8), dp(8));
                ivMediaArt.setImageResource(R.drawable.ic_music_note);
            }
        } else if (kdeNotif != null) {
            isPlayingNow = kdeNotif.isPlaying || btRxPlaying || localAudioActive;
            tvMediaTitle.setText(kdeNotif.title);
            String prefix = btRxEnabled ? "BT Audio" : kdeNotif.device;
            String sub = !kdeNotif.artist.isEmpty() ? (prefix + " • " + kdeNotif.artist) : prefix;
            tvMediaArtist.setText(sub);
            if (kdeNotif.art != null) {
                ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                ivMediaArt.setPadding(0, 0, 0, 0);
                ivMediaArt.setImageBitmap(kdeNotif.art);
            } else {
                ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                ivMediaArt.setPadding(dp(8), dp(8), dp(8), dp(8));
                ivMediaArt.setImageResource(R.drawable.ic_music_note);
            }
        } else if (btRxPlaying) {
            tvMediaTitle.setText(!btRxDevice.isEmpty() ? btRxDevice : "Bluetooth Audio");
            tvMediaArtist.setText("BT Audio Receiver (A2DP Sink)");
            ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            ivMediaArt.setPadding(dp(8), dp(8), dp(8), dp(8));
            ivMediaArt.setImageResource(R.drawable.ic_music_note);
        } else {
            tvMediaTitle.setText("Audio Sedang Diputar");
            tvMediaArtist.setText("Real-time Equalizer");
            ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            ivMediaArt.setPadding(dp(8), dp(8), dp(8), dp(8));
            ivMediaArt.setImageResource(R.drawable.ic_music_note);
        }

        if (btnMediaPlayPause != null) {
            btnMediaPlayPause.setImageResource(isPlayingNow ? R.drawable.ic_media_pause : R.drawable.ic_media_play);
        }

        if (mediaCard.getVisibility() != View.VISIBLE) {
            mediaCard.setVisibility(View.VISIBLE);
        }
        if (audioVisualizer != null) {
            // Show real-time FFT Equalizer whenever audio is playing out of tablet speakers
            // (local playback OR incoming Bluetooth A2DP Sink audio!)
            if (localAudioActive || btRxPlaying || (btRxEnabled && isPlayingNow)) {
                audioVisualizer.setVisibility(View.VISIBLE);
                audioVisualizer.startCapture();
            } else {
                audioVisualizer.stopCapture();
                audioVisualizer.setVisibility(View.GONE);
            }
        }
    }

    private void pickGalleryFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_FOLDER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Pemilih folder tidak tersedia di perangkat", Toast.LENGTH_LONG).show();
        }
    }

    private void reloadGallery(boolean startNow) {
        if (gallerySlider == null) return;
        String uriStr = sp.getString(KEY_TREE_URI, null);
        int sec = Math.max(3, sp.getInt(KEY_INTERVAL, 12));
        new Thread(() -> {
            List<Uri> imgs = new ArrayList<>();
            if (uriStr != null) {
                try {
                    imgs = PhotoStore.listImages(this, Uri.parse(uriStr));
                } catch (Exception ignored) {}
            }
            final List<Uri> finalImgs = imgs;
            handler.post(() -> {
                if (gallerySlider == null) return;
                gallerySlider.stop();
                gallerySlider.setPhotos(finalImgs, sec * 1000L);
                if (startNow) gallerySlider.start();
            });
        }, "dock-gallery-scan").start();
    }

    private void refreshWeather(boolean resolveLocation) {
        lastWeatherAttempt = System.currentTimeMillis();
        final String city = sp.getString(KEY_CITY, "Jakarta");
        final int gen = ++weatherGen;
        handler.removeCallbacks(weatherTicker);

        if (!resolveLocation && sp.contains(KEY_LAT) && sp.contains(KEY_LON)) {
            try {
                double lat = Double.parseDouble(sp.getString(KEY_LAT, "0"));
                double lon = Double.parseDouble(sp.getString(KEY_LON, "0"));
                fetchWeather(lat, lon, gen);
                return;
            } catch (NumberFormatException ignored) {}
        }

        WeatherService.geocode(city, (place, lat, lon, error) -> handler.post(() -> {
            if (gen != weatherGen) return;
            if (error != null) {
                showWeatherError(error);
                handler.postDelayed(weatherTicker, 60_000L);
                return;
            }
            sp.edit()
                .putString(KEY_LAT, String.valueOf(lat))
                .putString(KEY_LON, String.valueOf(lon))
                .putString(KEY_PLACE, place)
                .apply();
            fetchWeather(lat, lon, gen);
        }));
    }

    private void fetchWeather(double lat, double lon, int gen) {
        WeatherService.fetch(lat, lon, (weather, error) -> handler.post(() -> {
            if (gen != weatherGen) return;
            if (weather == null) {
                showWeatherError(error);
                handler.postDelayed(weatherTicker, 60_000L);
                return;
            }
            bindWeather(weather);
            handler.postDelayed(weatherTicker, WEATHER_REFRESH_MS);
        }));
    }

    private void bindWeather(Weather w) {
        String emoji = WeatherCodes.emoji(w.code, w.isDay);
        String tempStr = Math.round(w.temperature) + "°";
        if (tvWeatherIcon != null) tvWeatherIcon.setText(emoji);
        if (tvWeatherTemp != null) tvWeatherTemp.setText(tempStr);
        if (tvWeatherCond != null) tvWeatherCond.setText(WeatherCodes.label(w.code));
        if (tvBarWeather != null) tvBarWeather.setText(emoji + " " + tempStr);

        String place = sp.getString(KEY_PLACE, sp.getString(KEY_CITY, "Jakarta"));
        String detail = place + " • Terasa " + Math.round(w.apparent) + "°"
                + (w.humidity >= 0 ? (" • " + w.humidity + "%") : "")
                + String.format(Locale.US, " • %.0f km/j", w.wind);
        if (tvWeatherDetail != null) tvWeatherDetail.setText(detail);

        bindForecast(w);

        int sr = parseTimeOfDay(w.sunrise, sp.getInt(KEY_SUNRISE, 6 * 60));
        int ss = parseTimeOfDay(w.sunset, sp.getInt(KEY_SUNSET, 18 * 60));
        SharedPreferences.Editor ed = sp.edit().putLong(KEY_LAST_WEATHER, w.fetchedAt);
        if (sr != ss) {
            ed.putInt(KEY_SUNRISE, sr).putInt(KEY_SUNSET, ss);
            if (celestialView != null) celestialView.setSunTimes(sr, ss);
        }
        ed.apply();
    }

    private void bindForecast(Weather w) {
        if (weatherForecastRow == null || weatherForecastDivider == null) return;
        weatherForecastRow.removeAllViews();
        if (w == null || w.forecast == null || w.forecast.isEmpty()) {
            weatherForecastDivider.setVisibility(View.GONE);
            weatherForecastRow.setVisibility(View.GONE);
            return;
        }
        weatherForecastDivider.setVisibility(View.VISIBLE);
        weatherForecastRow.setVisibility(View.VISIBLE);

        int count = Math.min(5, w.forecast.size());
        for (int i = 0; i < count; i++) {
            Weather.DailyForecast df = w.forecast.get(i);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(2), dp(2), dp(2), dp(2));

            TextView tvDay = new TextView(this);
            tvDay.setText(formatForecastDay(df.date, i));
            tvDay.setTextColor(Color.parseColor("#94A3B8"));
            tvDay.setTextSize(10);
            tvDay.setTypeface(null, Typeface.BOLD);
            tvDay.setGravity(Gravity.CENTER);
            col.addView(tvDay);

            TextView tvIcon = new TextView(this);
            tvIcon.setText(WeatherCodes.emoji(df.code, true));
            tvIcon.setTextSize(16);
            tvIcon.setGravity(Gravity.CENTER);
            col.addView(tvIcon);

            TextView tvTemp = new TextView(this);
            tvTemp.setText(Math.round(df.tempMax) + "°/" + Math.round(df.tempMin) + "°");
            tvTemp.setTextColor(Color.parseColor("#E2E8F0"));
            tvTemp.setTextSize(10);
            tvTemp.setTypeface(null, Typeface.BOLD);
            tvTemp.setGravity(Gravity.CENTER);
            col.addView(tvTemp);

            if (df.rainProb > 0) {
                TextView tvRain = new TextView(this);
                tvRain.setText("\uD83D\uDCA7" + df.rainProb + "%");
                tvRain.setTextColor(Color.parseColor("#38BDF8"));
                tvRain.setTextSize(9);
                tvRain.setGravity(Gravity.CENTER);
                col.addView(tvRain);
            }

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            weatherForecastRow.addView(col, colLp);
        }
    }

    private String formatForecastDay(String yyyyMmDd, int idx) {
        if (idx == 0) return "Besok";
        try {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
            java.util.Date d = sdf.parse(yyyyMmDd);
            if (d != null) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTime(d);
                String[] days = {"Min", "Sen", "Sel", "Rab", "Kam", "Jum", "Sab"};
                return days[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1];
            }
        } catch (Exception ignored) {}
        return "+" + (idx + 1) + "h";
    }

    private void showWeatherError(String err) {
        if (tvWeatherIcon != null) tvWeatherIcon.setText("\u26A0\uFE0F");
        if (tvWeatherCond != null) tvWeatherCond.setText("Cuaca: " + (err != null ? err : "Gagal"));
    }

    private static int parseTimeOfDay(String iso, int fallback) {
        if (iso == null) return fallback;
        int t = iso.indexOf('T');
        if (t < 0 || iso.length() < t + 6) return fallback;
        try {
            int h = Integer.parseInt(iso.substring(t + 1, t + 3));
            int m = Integer.parseInt(iso.substring(t + 4, t + 6));
            return h * 60 + m;
        } catch (Exception e) {
            return fallback;
        }
    }

    private void showDockSettingsDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(20));
        box.setBackground(cardBgBorder(0xF50F172A, 18, 0x44FFFFFF));

        TextView title = new TextView(this);
        title.setText("Pengaturan DockHome");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        box.addView(title);

        TextView lCity = new TextView(this);
        lCity.setText("Kota untuk Cuaca & Matahari/Bulan");
        lCity.setTextColor(Color.parseColor("#94A3B8"));
        lCity.setTextSize(12);
        lCity.setPadding(0, dp(14), 0, dp(4));
        box.addView(lCity);

        final EditText etCity = new EditText(this);
        etCity.setText(sp.getString(KEY_CITY, "Jakarta"));
        etCity.setTextColor(Color.WHITE);
        etCity.setSingleLine(true);
        etCity.setBackground(cardBg(Color.parseColor("#1E293B"), 10));
        etCity.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(etCity);

        TextView lInt = new TextView(this);
        lInt.setText("Interval Slider Foto (detik)");
        lInt.setTextColor(Color.parseColor("#94A3B8"));
        lInt.setTextSize(12);
        lInt.setPadding(0, dp(12), 0, dp(4));
        box.addView(lInt);

        final EditText etInt = new EditText(this);
        etInt.setText(String.valueOf(sp.getInt(KEY_INTERVAL, 12)));
        etInt.setTextColor(Color.WHITE);
        etInt.setSingleLine(true);
        etInt.setInputType(InputType.TYPE_CLASS_NUMBER);
        etInt.setBackground(cardBg(Color.parseColor("#1E293B"), 10));
        etInt.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(etInt);

        Button btnFolder = new Button(this);
        btnFolder.setText(sp.contains(KEY_TREE_URI) ? "Ganti Folder Galeri Foto" : "Pilih Folder Galeri Foto");
        btnFolder.setAllCaps(false);
        btnFolder.setTextColor(Color.WHITE);
        btnFolder.setBackground(cardBg(Color.parseColor("#1E293B"), 10));
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        fLp.topMargin = dp(14);
        btnFolder.setOnClickListener(v -> {
            dialog.dismiss();
            pickGalleryFolder();
        });
        box.addView(btnFolder, fLp);

        Button btnSysSettings = new Button(this);
        btnSysSettings.setText("Buka Pengaturan Android");
        btnSysSettings.setAllCaps(false);
        btnSysSettings.setTextColor(Color.parseColor("#38BDF8"));
        btnSysSettings.setBackground(cardBg(Color.parseColor("#1E293B"), 10));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        sLp.topMargin = dp(8);
        btnSysSettings.setOnClickListener(v -> {
            dialog.dismiss();
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
        });
        box.addView(btnSysSettings, sLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(16), 0, 0);

        Button btnCancel = new Button(this);
        btnCancel.setText("Batal");
        btnCancel.setAllCaps(false);
        btnCancel.setTextColor(Color.WHITE);
        btnCancel.setBackground(cardBg(Color.parseColor("#334155"), 10));
        btnCancel.setOnClickListener(v -> dialog.dismiss());

        Button btnSave = new Button(this);
        btnSave.setText("Simpan");
        btnSave.setAllCaps(false);
        btnSave.setTextColor(Color.parseColor("#0B1220"));
        btnSave.setBackground(cardBg(Color.parseColor("#10B981"), 10));
        btnSave.setOnClickListener(v -> {
            String city = etCity.getText().toString().trim();
            if (city.isEmpty()) city = "Jakarta";
            int sec = 12;
            try { sec = Integer.parseInt(etInt.getText().toString().trim()); } catch (Exception ignored) {}
            sec = Math.max(3, Math.min(600, sec));
            sp.edit()
                .putString(KEY_CITY, city)
                .putInt(KEY_INTERVAL, sec)
                .remove(KEY_LAT)
                .remove(KEY_LON)
                .apply();
            dialog.dismiss();
            reloadGallery(true);
            refreshWeather(true);
            Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show();
        });

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        cLp.rightMargin = dp(8);
        actions.addView(btnCancel, cLp);
        actions.addView(btnSave, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        box.addView(actions);

        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dialog.show();
        if (w != null) {
            int maxW = Math.min(dp(440), (int) (getResources().getDisplayMetrics().widthPixels * 0.88f));
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void applyDockWindowFlags() {
        if (stayAwake) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = nightDim ? 0.05f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);

        if (dimOverlay != null) dimOverlay.setVisibility(nightDim ? View.VISIBLE : View.GONE);
        if (btnAwake != null) {
            btnAwake.setText(stayAwake ? "Awake: ON" : "Awake: OFF");
            btnAwake.setTextColor(stayAwake ? Color.parseColor("#0B1220") : Color.WHITE);
            btnAwake.setBackground(cardBg(Color.parseColor(stayAwake ? "#10B981" : "#1E293B"), 10));
        }
        if (btnDim != null) {
            btnDim.setText(nightDim ? "Redup: ON" : "Redup: OFF");
            btnDim.setTextColor(nightDim ? Color.parseColor("#0B1220") : Color.WHITE);
            btnDim.setBackground(cardBg(Color.parseColor(nightDim ? "#F59E0B" : "#1E293B"), 10));
        }
        if (tvBarFlags != null) {
            StringBuilder sb = new StringBuilder();
            if (stayAwake) sb.append("  •  AWAKE");
            if (nightDim) sb.append("  •  DIM");
            tvBarFlags.setText(sb.toString());
            tvBarFlags.setTextColor(Color.parseColor(nightDim ? "#F59E0B" : "#10B981"));
        }
    }

    private void openDrawer() {
        loadApps();
        etSearch.setText("");
        drawerAdapter.setItems(allApps);
        drawerOverlay.setVisibility(View.VISIBLE);
    }

    private void filterDrawer(String q) {
        String query = q.trim().toLowerCase(Locale.getDefault());
        if (query.isEmpty()) {
            drawerAdapter.setItems(allApps);
            return;
        }
        List<AppItem> filtered = new ArrayList<>();
        for (AppItem a : allApps) {
            if (a.label.toLowerCase(Locale.getDefault()).contains(query)) filtered.add(a);
        }
        drawerAdapter.setItems(filtered);
    }

    private void refreshPinnedGrid() {
        if (pinnedAdapter == null) return;
        List<AppItem> list = new ArrayList<>();
        for (AppItem a : allApps) {
            if (pinnedPackages.contains(a.packageName)) list.add(a);
        }
        pinnedAdapter.setItems(list);
    }

    private void launchPackage(String pkg) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } else {
            Toast.makeText(this, "Aplikasi tidak ditemukan: " + pkg, Toast.LENGTH_SHORT).show();
        }
    }

    private String readNetworkLabel() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                if (ni != null && ni.isConnected()) {
                    if (ni.getType() == ConnectivityManager.TYPE_WIFI) {
                        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                        if (wm != null) {
                            WifiInfo wi = wm.getConnectionInfo();
                            int level = WifiManager.calculateSignalLevel(wi.getRssi(), 4);
                            String ssid = wi.getSSID();
                            if (ssid != null && !ssid.equals("<unknown ssid>")) {
                                return "Wi-Fi " + ssid.replace("\"", "") + " (" + (level + 1) + "/4)";
                            }
                            return "Wi-Fi (" + (level + 1) + "/4)";
                        }
                        return "Wi-Fi";
                    } else if (ni.getType() == ConnectivityManager.TYPE_MOBILE) {
                        return "Seluler";
                    }
                    return ni.getTypeName();
                }
            }
        } catch (Exception ignored) {}
        return "Offline";
    }

    private void updateClockAndBattery() {
        Date now = new Date();
        String tStr = timeFmt.format(now);
        tvClock.setText(tStr);
        tvDate.setText(dateFmt.format(now));
        if (tvBarCenter != null) tvBarCenter.setText(tStr + "  •  " + shortDateFmt.format(now));
        if (tvBarNet != null) {
            String net = readNetworkLabel();
            tvBarNet.setText(net);
            tvBarNet.setTextColor(Color.parseColor("Offline".equals(net) ? "#64748B" : "#38BDF8"));
        }

        burnInTick++;
        if (burnInTick % 12 == 0) {
            int shift = ((burnInTick / 12) % 3) - 1;
            tvClock.setTranslationX(dp(shift * 2));
        }

        boolean loadedFromBattGuard = false;
        try {
            File f = new File(SHARED_STATE_PATH);
            if (f.exists() && f.canRead()) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject obj = new JSONObject(sb.toString());
                long ts = obj.optLong("ts", 0);
                if (System.currentTimeMillis() - ts < 60_000) {
                    int cap = obj.optInt("capacity", -1);
                    int slate = obj.optInt("slateMode", 0);
                    boolean plugged = obj.optBoolean("plugged", false);
                    double tempC = obj.optDouble("tempC", 0);
                    int voltMv = obj.optInt("voltageMv", 0);
                    int upper = obj.optInt("upper", 80);
                    int lower = obj.optInt("lower", 40);
                    String label = obj.optString("stateLabel", "");

                    int battCol = Color.parseColor(slate == 1 ? "#F59E0B" : (plugged ? "#10B981" : "#38BDF8"));
                    tvBattPct.setText(cap + "%");
                    tvBattPct.setTextColor(battCol);
                    tvBattStatus.setText(label);
                    tvBattMeta.setText(String.format(Locale.US, "%.1f°C • %d mV • Batas %d%%-%d%%", tempC, voltMv, lower, upper));
                    if (tvBarTemp != null) tvBarTemp.setText(String.format(Locale.US, "%.1f°C", tempC));
                    if (tvBarBatt != null) {
                        tvBarBatt.setText((slate == 1 ? "HOLD " : (plugged ? "CHG " : "BAT ")) + cap + "%");
                        tvBarBatt.setTextColor(battCol);
                    }
                    loadedFromBattGuard = true;
                }
            }
        } catch (Exception ignored) {}

        if (!loadedFromBattGuard) {
            Intent batt = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batt != null) {
                int level = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int pct = (level >= 0 && scale > 0) ? (int) ((level * 100f) / scale) : -1;
                int plugged = batt.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                float tempC = batt.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
                int volt = batt.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);

                int battCol = Color.parseColor(plugged != 0 ? "#10B981" : "#38BDF8");
                tvBattPct.setText(pct + "%");
                tvBattPct.setTextColor(battCol);
                tvBattStatus.setText(plugged != 0 ? "Terhubung Charger" : "Tidak Terhubung Charger");
                tvBattMeta.setText(String.format(Locale.US, "%.1f°C • %d mV • Ketuk buka BattGuard", tempC, volt));
                if (tvBarTemp != null) tvBarTemp.setText(String.format(Locale.US, "%.1f°C", tempC));
                if (tvBarBatt != null) {
                    tvBarBatt.setText((plugged != 0 ? "CHG " : "BAT ") + pct + "%");
                    tvBarBatt.setTextColor(battCol);
                }
            }
        }
    }
}
