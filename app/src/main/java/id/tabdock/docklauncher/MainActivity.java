package id.tabdock.docklauncher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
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

    private static final String PREFS = "dockhome_prefs";
    private static final String KEY_PINNED = "pinned_pkgs";
    private static final String KEY_STAY_AWAKE = "stay_awake";
    private static final String KEY_NIGHT_DIM = "night_dim";
    private static final String BATTGUARD_PKG = "id.tabdock.battguard";
    private static final String SHARED_STATE_PATH = "/data/local/tmp/battguard_state.json";

    private SharedPreferences sp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<AppItem> allApps = new ArrayList<>();
    private final Set<String> pinnedPackages = new HashSet<>();

    private TextView tvClock, tvDate, tvBattPct, tvBattStatus, tvBattMeta;
    private TextView tvBarNet, tvBarFlags, tvBarCenter, tvBarTemp, tvBarBatt;
    private Button btnAwake, btnDim;
    private GridView pinnedGrid, drawerGrid;
    private AppGridAdapter pinnedAdapter, drawerAdapter;
    private LinearLayout drawerOverlay;
    private View dimOverlay;
    private EditText etSearch;

    private boolean stayAwake = true;
    private boolean nightDim = false;
    private int burnInTick = 0;

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMM yyyy", new Locale("id", "ID"));
    private final SimpleDateFormat shortDateFmt = new SimpleDateFormat("EEE, d MMM", new Locale("id", "ID"));

    private final Runnable clockAndBatteryTicker = new Runnable() {
        @Override
        public void run() {
            updateClockAndBattery();
            handler.postDelayed(this, 5000);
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
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
        refreshPinnedGrid();
        applyDockWindowFlags();
        hideSystemStatusBar();
        handler.removeCallbacks(clockAndBatteryTicker);
        handler.post(clockAndBatteryTicker);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemStatusBar();
        }
    }

    private void hideSystemStatusBar() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockAndBatteryTicker);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean wasDrawerOpen = drawerOverlay != null && drawerOverlay.getVisibility() == View.VISIBLE;
        buildUi();
        applyDockWindowFlags();
        hideSystemStatusBar();
        updateClockAndBattery();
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

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable cardBg(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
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
            // Sensible defaults for docked tablet
            String[] defaults = {
                BATTGUARD_PKG,
                "com.topjohnwu.magisk",
                "com.android.settings",
                "com.android.chrome",
                "com.google.android.youtube",
                "com.sec.android.app.clockpackage",
                "com.sec.android.app.sbrowser",
                "com.android.vending"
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

        // CUSTOM TOP STATUS BAR
        LinearLayout statusBar = new LinearLayout(this);
        statusBar.setOrientation(LinearLayout.HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setBackgroundColor(Color.parseColor("#0D1526"));
        statusBar.setPadding(dp(16), dp(6), dp(16), dp(6));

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

        tvBarTemp = new TextView(this);
        tvBarTemp.setText("--°C");
        tvBarTemp.setTextColor(Color.parseColor("#94A3B8"));
        tvBarTemp.setTextSize(12);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.rightMargin = dp(12);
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

        TextView btnSettingsIcon = new TextView(this);
        btnSettingsIcon.setText("⚙");
        btnSettingsIcon.setTextColor(Color.parseColor("#94A3B8"));
        btnSettingsIcon.setTextSize(15);
        btnSettingsIcon.setPadding(dp(10), 0, dp(2), 0);
        btnSettingsIcon.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
        });
        statusBar.addView(btnSettingsIcon);

        rootCol.addView(statusBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        View barDivider = new View(this);
        barDivider.setBackgroundColor(Color.parseColor("#1E293B"));
        rootCol.addView(barDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(isLand ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        main.setPadding(dp(18), dp(14), dp(18), dp(14));

        // SIDE / TOP INFO PANEL
        LinearLayout infoPanel = new LinearLayout(this);
        infoPanel.setOrientation(LinearLayout.VERTICAL);

        // Clock & Date
        LinearLayout clockCard = new LinearLayout(this);
        clockCard.setOrientation(LinearLayout.VERTICAL);
        clockCard.setBackground(cardBg(Color.parseColor("#0F172A"), 18));
        clockCard.setPadding(dp(18), dp(isLand ? 20 : 14), dp(18), dp(isLand ? 20 : 14));

        tvClock = new TextView(this);
        tvClock.setText("00:00");
        tvClock.setTextColor(Color.WHITE);
        tvClock.setTextSize(isLand ? 62 : 48);
        tvClock.setTypeface(null, Typeface.BOLD);
        clockCard.addView(tvClock);

        tvDate = new TextView(this);
        tvDate.setText("...");
        tvDate.setTextColor(Color.parseColor("#94A3B8"));
        tvDate.setTextSize(isLand ? 16 : 14);
        clockCard.addView(tvDate);

        infoPanel.addView(clockCard);

        // Live Battery Card (tap to open BattGuard)
        LinearLayout battCard = new LinearLayout(this);
        battCard.setOrientation(LinearLayout.VERTICAL);
        battCard.setBackground(cardBg(Color.parseColor("#0F172A"), 18));
        battCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        battCard.setOnClickListener(v -> launchPackage(BATTGUARD_PKG));

        LinearLayout battTop = new LinearLayout(this);
        battTop.setOrientation(LinearLayout.HORIZONTAL);
        battTop.setGravity(Gravity.CENTER_VERTICAL);

        tvBattPct = new TextView(this);
        tvBattPct.setText("--%");
        tvBattPct.setTextColor(Color.parseColor("#10B981"));
        tvBattPct.setTextSize(28);
        tvBattPct.setTypeface(null, Typeface.BOLD);
        battTop.addView(tvBattPct);

        tvBattStatus = new TextView(this);
        tvBattStatus.setText("Membaca baterai...");
        tvBattStatus.setTextColor(Color.WHITE);
        tvBattStatus.setTextSize(13);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = dp(12);
        battTop.addView(tvBattStatus, stLp);
        battCard.addView(battTop);

        tvBattMeta = new TextView(this);
        tvBattMeta.setText("Ketuk untuk buka BattGuard");
        tvBattMeta.setTextColor(Color.parseColor("#94A3B8"));
        tvBattMeta.setTextSize(12);
        LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bmLp.topMargin = dp(4);
        battCard.addView(tvBattMeta, bmLp);

        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bcLp.topMargin = dp(12);
        infoPanel.addView(battCard, bcLp);

        // Quick Dock Controls
        LinearLayout ctrlRow = new LinearLayout(this);
        ctrlRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crLp.topMargin = dp(12);

        btnAwake = new Button(this);
        btnAwake.setTextSize(12);
        btnAwake.setAllCaps(false);
        btnAwake.setOnClickListener(v -> {
            stayAwake = !stayAwake;
            sp.edit().putBoolean(KEY_STAY_AWAKE, stayAwake).apply();
            applyDockWindowFlags();
        });

        btnDim = new Button(this);
        btnDim.setTextSize(12);
        btnDim.setAllCaps(false);
        btnDim.setOnClickListener(v -> {
            nightDim = !nightDim;
            sp.edit().putBoolean(KEY_NIGHT_DIM, nightDim).apply();
            applyDockWindowFlags();
        });

        Button btnAllApps = new Button(this);
        btnAllApps.setText("Semua App");
        btnAllApps.setTextSize(12);
        btnAllApps.setAllCaps(false);
        btnAllApps.setTextColor(Color.parseColor("#0B1220"));
        btnAllApps.setBackground(cardBg(Color.parseColor("#38BDF8"), 12));
        btnAllApps.setOnClickListener(v -> openDrawer());

        LinearLayout.LayoutParams bLp1 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        bLp1.rightMargin = dp(6);
        LinearLayout.LayoutParams bLp2 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        bLp2.rightMargin = dp(6);
        LinearLayout.LayoutParams bLp3 = new LinearLayout.LayoutParams(0, dp(42), 1f);

        ctrlRow.addView(btnAwake, bLp1);
        ctrlRow.addView(btnDim, bLp2);
        ctrlRow.addView(btnAllApps, bLp3);
        infoPanel.addView(ctrlRow, crLp);

        // PINNED APPS GRID PANEL
        LinearLayout appsPanel = new LinearLayout(this);
        appsPanel.setOrientation(LinearLayout.VERTICAL);

        TextView appsTitle = new TextView(this);
        appsTitle.setText("Aplikasi Dock (tahan lama untuk lepas)");
        appsTitle.setTextColor(Color.parseColor("#94A3B8"));
        appsTitle.setTextSize(12);
        appsPanel.addView(appsTitle);

        pinnedGrid = new GridView(this);
        pinnedGrid.setNumColumns(isLand ? 4 : 3);
        pinnedGrid.setHorizontalSpacing(dp(10));
        pinnedGrid.setVerticalSpacing(dp(10));
        pinnedGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        pinnedAdapter = new AppGridAdapter(this, !isLand);
        pinnedGrid.setAdapter(pinnedAdapter);
        pinnedGrid.setOnItemClickListener((parent, view, position, id) -> {
            AppItem item = pinnedAdapter.getItem(position);
            launchPackage(item.packageName);
        });
        pinnedGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            AppItem item = pinnedAdapter.getItem(position);
            pinnedPackages.remove(item.packageName);
            savePinned();
            refreshPinnedGrid();
            Toast.makeText(this, item.label + " dilepas dari Dock", Toast.LENGTH_SHORT).show();
            return true;
        });

        LinearLayout.LayoutParams pgLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        pgLp.topMargin = dp(10);
        appsPanel.addView(pinnedGrid, pgLp);

        if (isLand) {
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.39f);
            infoLp.rightMargin = dp(16);
            LinearLayout.LayoutParams appsLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.61f);
            main.addView(infoPanel, infoLp);
            main.addView(appsPanel, appsLp);
        } else {
            LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            LinearLayout.LayoutParams appsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            appsLp.topMargin = dp(14);
            main.addView(infoPanel, infoLp);
            main.addView(appsPanel, appsLp);
        }

        rootCol.addView(main, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(rootCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // APP DRAWER OVERLAY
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
            AppItem item = drawerAdapter.getItem(position);
            drawerOverlay.setVisibility(View.GONE);
            launchPackage(item.packageName);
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

        // NIGHT DIM OVERLAY (non-intercepting)
        dimOverlay = new View(this);
        dimOverlay.setBackgroundColor(Color.parseColor("#88000000"));
        dimOverlay.setVisibility(View.GONE);
        frame.addView(dimOverlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frame);
        refreshPinnedGrid();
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

        if (dimOverlay != null) {
            dimOverlay.setVisibility(nightDim ? View.VISIBLE : View.GONE);
        }
        if (btnAwake != null) {
            btnAwake.setText(stayAwake ? "Awake: ON" : "Awake: OFF");
            btnAwake.setTextColor(stayAwake ? Color.parseColor("#0B1220") : Color.WHITE);
            btnAwake.setBackground(cardBg(Color.parseColor(stayAwake ? "#10B981" : "#1E293B"), 12));
        }
        if (btnDim != null) {
            btnDim.setText(nightDim ? "Redup: ON" : "Redup: OFF");
            btnDim.setTextColor(nightDim ? Color.parseColor("#0B1220") : Color.WHITE);
            btnDim.setBackground(cardBg(Color.parseColor(nightDim ? "#F59E0B" : "#1E293B"), 12));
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
            if (a.label.toLowerCase(Locale.getDefault()).contains(query)) {
                filtered.add(a);
            }
        }
        drawerAdapter.setItems(filtered);
    }

    private void refreshPinnedGrid() {
        if (pinnedAdapter == null) return;
        List<AppItem> list = new ArrayList<>();
        for (AppItem a : allApps) {
            if (pinnedPackages.contains(a.packageName)) {
                list.add(a);
            }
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
                                ssid = ssid.replace("\"", "");
                                return "Wi-Fi " + ssid + " (" + (level + 1) + "/4)";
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
        if (tvBarCenter != null) {
            tvBarCenter.setText(tStr + "  •  " + shortDateFmt.format(now));
        }
        if (tvBarNet != null) {
            String net = readNetworkLabel();
            tvBarNet.setText(net);
            tvBarNet.setTextColor(Color.parseColor("Offline".equals(net) ? "#64748B" : "#38BDF8"));
        }

        // Subtle anti-burn-in shift every minute
        burnInTick++;
        if (burnInTick % 12 == 0) {
            int shift = ((burnInTick / 12) % 3) - 1; // -1, 0, +1
            tvClock.setTranslationX(dp(shift * 2));
        }

        // Try reading BattGuard shared JSON first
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

                    tvBattPct.setText(cap + "%");
                    int battCol = Color.parseColor(slate == 1 ? "#F59E0B" : (plugged ? "#10B981" : "#38BDF8"));
                    tvBattPct.setTextColor(battCol);
                    tvBattStatus.setText(label);
                    tvBattMeta.setText(String.format(Locale.US, "%.1f°C • %d mV • Batas %d%%-%d%%", tempC, voltMv, lower, upper));
                    if (tvBarTemp != null) tvBarTemp.setText(String.format(Locale.US, "%.1f°C", tempC));
                    if (tvBarBatt != null) {
                        String icon = slate == 1 ? "HOLD " : (plugged ? "CHG " : "BAT ");
                        tvBarBatt.setText(icon + cap + "%");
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

                tvBattPct.setText(pct + "%");
                int battCol = Color.parseColor(plugged != 0 ? "#10B981" : "#38BDF8");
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
