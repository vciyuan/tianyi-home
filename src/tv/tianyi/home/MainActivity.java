package tv.tianyi.home;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 桌面首页（设计稿 01）：设备名、时钟天气、正在播放卡片、常用磁贴排；按下进入全部应用网格。
 * 所有尺寸为 1920 画布 px（经 px() 换算）。
 */
public class MainActivity extends Activity implements MusicMonitor.Listener {
    private static final int COLS = 5;
    static final String[] DEFAULT_DOCK = {"com.netease.cloudmusic.tv", "com.xiaodianshi.tv.yst",
            "org.smarttube.stable", "com.dangbeimarket"};
    private static final String[] DEFAULT_HIDDEN = {"com.android.documentsui", "cn.sunny.wallpaper",
            "com.neilturner.aerialviews", "com.sharp.settings", "ca.dstudio.atvlauncher.free", "com.cvte.tv.media",
            "io.github.besliky.airplaytv"};
    static final String[] FOLDER_PRESETS = {"影音", "工具", "游戏", "系统", "其他"};

    // 设计稿尺寸
    private static final float SIDE = 72, DOCK_W = 300, DOCK_H = 170, DOCK_GAP = 28;
    private static final float GRID_W = 318, GRID_H = 179, GRID_GAP_X = 40, GRID_GAP_Y = 48;

    private float u;
    private FrameLayout root, gridDim;
    private LinearLayout content, dockRow, card;
    private TextView fname, mSrc, mTitle, mArtist, mCur, mDur, weather, gridTitle;
    private ImageView mCover;
    private Bar mBar;
    private LyricsView lyrics;
    private SharedPreferences prefs;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Bitmap> posterCache = new HashMap<>();
    private final List<View> dockTiles = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Music.Now now;
    private Music.Song song;
    private WallView wall;
    static java.lang.ref.WeakReference<MainActivity> current;

    static final class Entry {
        String key, label, pkg, folder;
        Intent launch;
        Drawable icon;
        int color;
        List<Entry> members;
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        u = Ui.u(this);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        migrate();
        buildUi();
        if (prefs.getBoolean("demo", false)) { root.setBackground(demoBg()); wall.setVisibility(View.GONE); }
        applyDemo(getIntent());
        reload();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
        try { startForegroundService(new Intent(this, WatchService.class)); } catch (Exception ignored) { }
        selfGrant();
    }

    private void migrate() {
        int ver = prefs.getInt("ver", 0);
        if (!prefs.contains("dock")) {
            prefs.edit().putString("dock", TextUtils.join(",", DEFAULT_DOCK))
                    .putStringSet("hidden", new HashSet<>(Arrays.asList(DEFAULT_HIDDEN))).putInt("ver", 2).apply();
            return;
        }
        if (ver < 2) {
            List<String> dock = list("dock");
            int i = dock.indexOf("io.github.besliky.airplaytv");
            if (i >= 0) dock.set(i, "org.smarttube.stable"); else if (!dock.contains("org.smarttube.stable")) dock.add("org.smarttube.stable");
            dock.remove("hdmi:1");
            Set<String> h = hidden();
            h.add("io.github.besliky.airplaytv");
            prefs.edit().putString("dock", TextUtils.join(",", dock)).putStringSet("hidden", h).putInt("ver", 2).apply();
        }
    }

    private void selfGrant() {
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return;
        new Thread(() -> {
            try {
                Adb.get(this).shell("pm grant " + getPackageName() + " android.permission.READ_EXTERNAL_STORAGE");
                ui.post(this::reload);
            } catch (Exception ignored) { }
        }).start();
    }

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { reload(); }
    };

    @Override
    protected void onResume() {
        super.onResume();
        MusicMonitor.get(this).add(this);
        current = new java.lang.ref.WeakReference<>(this);
        wall.resume();
        ui.post(tick);
        Weather.show(this, weather, px(32));
        Weather.refresh(this, false, () -> Weather.show(this, weather, px(32)));
    }

    @Override
    protected void onPause() {
        super.onPause();
        MusicMonitor.get(this).remove(this);
        wall.pause();
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(pkgReceiver);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && !TvMenu.anyOpen() && (getCurrentFocus() == null || getCurrentFocus() == card)) focusDock(0);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        applyDemo(i);
        if (!TvMenu.anyOpen()) focusDock(0);
    }

    static GradientDrawable demoBg() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1B2A6B, 0xFF3A7BD5, 0xFF66CCFF});
    }

    private void applyDemo(Intent i) {
        if (i == null || !i.hasExtra("demo")) return;
        boolean on = i.getBooleanExtra("demo", false);
        prefs.edit().putBoolean("demo", on).apply();
        root.setBackground(on ? demoBg() : new ColorDrawable(Color.BLACK));
        wall.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onBackPressed() { focusDock(0); }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        return super.dispatchKeyEvent(ev);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent ev) {
        if (code == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            Object k = f == null ? null : f.getTag();
            if (k instanceof String && entries.containsKey(k)) { menu(entries.get(k)); return true; }
            startActivity(new Intent(this, PanelActivity.class));
            return true;
        }
        return super.onKeyDown(code, ev);
    }

    // ---------------------------------------------------------------- 界面搭建

    int px(float v) { return Math.round(v * u); }

    private FrameLayout.LayoutParams at(float x, float y, float w, float h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w < 0 ? (int) w : px(w), h < 0 ? (int) h : px(h));
        lp.leftMargin = px(x);
        lp.topMargin = px(y);
        return lp;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        wall = new WallView(this);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));

        // 压暗：顶部高 300 黑 42% → 0；底部高 460 黑 55% → 0
        View topShade = new View(this);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x6B000000, 0x00000000}));
        root.addView(topShade, at(0, 0, -1, 300));
        View botShade = new View(this);
        botShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x8C000000, 0x00000000}));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, px(460));
        bl.gravity = Gravity.BOTTOM;
        root.addView(botShade, bl);
        // 全部应用：整屏压暗黑 24%
        gridDim = new FrameLayout(this);
        gridDim.setBackgroundColor(0x3D000000);
        gridDim.setAlpha(0f);
        root.addView(gridDim, new FrameLayout.LayoutParams(-1, -1));

        String name = Settings.Global.getString(getContentResolver(), "device_name");
        TextView brand = Ui.shadow(Ui.text(this, 28, 500, Color.WHITE));
        brand.setText(TextUtils.isEmpty(name) ? "天依桌面" : name);
        root.addView(brand, at(SIDE, 72, 800, -2));

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.END);
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 104 * u);
        clock.setTextColor(Color.WHITE);
        clock.setTypeface(Ui.weight(300));
        clock.setIncludeFontPadding(false);
        clock.setShadowLayer(16 * u, 0, 2 * u, 0x66000000);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("M月d日 EEEE");
        date.setFormat12Hour("M月d日 EEEE");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28 * u);
        date.setTypeface(Ui.weight(500));
        date.setTextColor(Color.WHITE);
        date.setShadowLayer(16 * u, 0, 2 * u, 0x66000000);
        weather = Ui.shadow(Ui.text(this, 26, 500, 0xC7FFFFFF));
        weather.setCompoundDrawablePadding(px(10));
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
        end.gravity = Gravity.END;
        clockBox.addView(clock, end);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(end);
        dl.topMargin = px(28);
        clockBox.addView(date, dl);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(end);
        wl.topMargin = px(12);
        clockBox.addView(weather, wl);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.TOP);
        cl.topMargin = px(52);
        cl.rightMargin = px(SIDE);
        root.addView(clockBox, cl);

        buildCard();

        fname = Ui.shadow(Ui.text(this, 48, 600, Color.WHITE));
        root.addView(fname, at(SIDE, 738 - 48, 1400, -2));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        root.addView(content, at(0, 826, -1, 4000));

        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> onFocusMoved(newF));
    }

    /** 音乐卡片：宽 760 · 左 72 上 196 · 内边距 32 · r28 · #121212 52%。 */
    private void buildCard() {
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(32), px(32), px(32), px(24));
        card.setBackground(Ui.glass(this, 0x85121212, 28));
        card.setElevation(px(16));
        card.setFocusable(true);
        card.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        mCover = new ImageView(this);
        mCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mCover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF9BE8DC, Ui.BLUE, 0xFFF7BFDC}));
        Ui.round(mCover, 20);
        head.addView(mCover, new LinearLayout.LayoutParams(px(120), px(120)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, -2, 1);
        il.leftMargin = px(28);
        mSrc = Ui.text(this, 24, 500, Ui.white(72));
        mTitle = Ui.text(this, 36, 600, Color.WHITE);
        mArtist = Ui.text(this, 26, 500, Ui.white(72));
        mBar = new Bar(this);
        LinearLayout times = new LinearLayout(this);
        mCur = Ui.text(this, 24, 400, Ui.white(72));
        mDur = Ui.text(this, 24, 400, Ui.white(72));
        mDur.setGravity(Gravity.END);
        times.addView(mCur, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(mDur, new LinearLayout.LayoutParams(0, -2, 1));
        info.addView(mSrc);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = px(8);
        info.addView(mTitle, tl);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.topMargin = px(6);
        info.addView(mArtist, al);
        LinearLayout.LayoutParams bpl = new LinearLayout.LayoutParams(-1, px(6));
        bpl.topMargin = px(16);
        info.addView(mBar, bpl);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(-1, -2);
        xl.topMargin = px(8);
        info.addView(times, xl);
        head.addView(info, il);
        card.addView(head);

        lyrics = new LyricsView(this, new LyricsView.Style().sizes(32, 26, 24).gap(16).fade(55, 30, 15).edge(0.2f));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, px(190));
        ll.topMargin = px(16);
        card.addView(lyrics, ll);

        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(28 * u);
        ring.setStroke(px(6), Color.WHITE);
        card.setOnFocusChangeListener((v, has) -> {
            card.setForeground(has ? ring : null);
            Ui.scale(card, has ? 1.02f : 1f, has ? 28 * u : 0);
            if (has) fname.setText(now != null ? now.title : "");
        });
        card.setPivotX(0);
        card.setOnClickListener(v -> startActivity(new Intent(this, LyricsActivity.class)));
        card.setOnLongClickListener(v -> { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return true; });
        card.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_NEXT); return true; }
            return false;
        });
        root.addView(card, at(SIDE, 196, 760, -2));
    }

    /** 进度条：高 6 · 轨道白 22% · 进度天依蓝。 */
    static final class Bar extends View {
        float frac;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        Bar(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setColor(Ui.white(22));
            r.set(0, 0, w, h);
            c.drawRoundRect(r, h / 2, h / 2, p);
            p.setColor(Ui.BLUE);
            r.set(0, 0, Math.max(h, w * Math.min(1f, Math.max(0f, frac))), h);
            c.drawRoundRect(r, h / 2, h / 2, p);
        }
    }

    // ---------------------------------------------------------------- 应用、文件夹

    private List<String> list(String key) {
        String s = prefs.getString(key, "");
        List<String> l = new ArrayList<>();
        for (String x : s.split(",")) if (!x.isEmpty()) l.add(x);
        return l;
    }

    private void putList(String key, List<String> l) { prefs.edit().putString(key, TextUtils.join(",", l)).apply(); }

    private Set<String> hidden() { return new HashSet<>(prefs.getStringSet("hidden", Collections.<String>emptySet())); }

    static Map<String, Entry> scanApps(Context c) {
        Map<String, Entry> m = new LinkedHashMap<>();
        PackageManager pm = c.getPackageManager();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(c.getPackageName()) || m.containsKey(pkg)) continue;
                Entry e = new Entry();
                e.key = pkg;
                e.pkg = pkg;
                e.label = String.valueOf(ri.loadLabel(pm));
                e.launch = new Intent(Intent.ACTION_MAIN).addCategory(cat)
                        .setComponent(new ComponentName(pkg, ri.activityInfo.name))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                e.icon = ri.loadIcon(pm);
                m.put(pkg, e);
            }
        }
        return m;
    }

    private void loadEntries() {
        entries.clear();
        entries.putAll(scanApps(this));
        for (String f : list("folders")) {
            Entry e = new Entry();
            e.key = "folder:" + f;
            e.label = f;
            e.folder = f;
            e.members = new ArrayList<>();
            for (String k : list("f:" + f)) if (entries.containsKey(k)) e.members.add(entries.get(k));
            entries.put(e.key, e);
        }
    }

    private Set<String> inFolders() {
        Set<String> s = new HashSet<>();
        for (String f : list("folders")) s.addAll(list("f:" + f));
        return s;
    }

    private void reload() {
        View f = getCurrentFocus();
        Object focusedKey = f == null ? null : f.getTag();
        loadEntries();
        Set<String> hid = hidden(), inF = inFolders();
        content.removeAllViews();
        dockTiles.clear();

        dockRow = row(DOCK_GAP);
        List<String> dock = new ArrayList<>();
        for (String k : list("dock")) if (entries.containsKey(k) && !inF.contains(k)) dock.add(k);
        for (String k : dock) dockTiles.add(addTile(dockRow, entries.get(k), DOCK_W, DOCK_H, DOCK_GAP));
        if (!dockTiles.isEmpty()) dockTiles.get(0).setPivotX(0);   // 行首磁贴以左缘为缩放原点，不越出安全区
        content.addView(dockRow, new LinearLayout.LayoutParams(-1, px(DOCK_H)));

        // 全部应用：标题距网格 58（204 → 262）
        gridTitle = Ui.shadow(Ui.text(this, 28, 500, Ui.white(85)));
        gridTitle.setText("全部应用");
        gridTitle.setPadding(px(SIDE), px(260), 0, px(30));
        content.addView(gridTitle);

        List<String> rest = new ArrayList<>();
        for (String k : list("order")) if (entries.containsKey(k) && !dock.contains(k) && !hid.contains(k) && !inF.contains(k)) rest.add(k);
        boolean changed = false;
        for (String k : entries.keySet())
            if (!rest.contains(k) && !dock.contains(k) && !hid.contains(k) && !inF.contains(k)) { rest.add(k); changed = true; }
        if (changed) putList("order", rest);

        List<Entry> grid = new ArrayList<>();
        for (String k : rest) grid.add(entries.get(k));
        int hiddenCount = 0;
        for (String k : hid) if (entries.containsKey(k)) hiddenCount++;
        if (hiddenCount > 0) {
            Entry h = new Entry();
            h.key = "#hidden";
            h.label = "已隐藏（" + hiddenCount + "）";
            grid.add(h);
        }
        LinearLayout r = null;
        for (int i = 0; i < grid.size(); i++) {
            if (i % COLS == 0) {
                r = row(GRID_GAP_X);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(GRID_H));
                lp.bottomMargin = px(GRID_GAP_Y);
                content.addView(r, lp);
            }
            View t = addTile(r, grid.get(i), GRID_W, GRID_H, GRID_GAP_X);
            if (i % COLS == 0) t.setPivotX(0);
        }

        View target = focusedKey == null ? null : content.findViewWithTag(focusedKey);
        if (target != null) target.requestFocus();
        else if (!dockTiles.isEmpty()) dockTiles.get(0).requestFocus();
    }

    private LinearLayout row(float gap) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(SIDE), 0, px(SIDE), 0);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        return r;
    }

    private Bitmap poster(String key) {
        String path = prefs.getString("poster:" + key, null);
        if (path == null || !new File(path).exists()) return null;
        Bitmap b = posterCache.get(path);
        if (b == null) {
            b = Wallpapers.decode(path, px(DOCK_W) * 2, px(DOCK_H) * 2);
            if (b != null) posterCache.put(path, b);
        }
        return b;
    }

    /**
     * 磁贴：#121212 48% 玻璃 · r24。图标磁贴：图标 72 r20 + 名称 24/500 间距 14；
     * 海报磁贴：底部压暗 104 黑 62% + 左下小图标 40 r12 + 名称；文件夹：2×2 小图标 34 r10；已隐藏：#121212 32%。
     * 焦点：放大 1.1 · 描边 6 白 · 天依蓝光晕 + 投影。
     */
    private View addTile(LinearLayout parent, final Entry e, float w, float h, float gap) {
        final FrameLayout t = new FrameLayout(this);
        t.setTag(e.key);
        t.setFocusable(true);
        boolean isHidden = "#hidden".equals(e.key);
        t.setBackground(Ui.glass(this, isHidden ? 0x52121212 : 0x7A121212, 24));
        Ui.round(t, 24);
        Bitmap post = e.pkg != null ? poster(e.key) : null;
        if (post != null) {
            ImageView pv = new ImageView(this);
            pv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pv.setImageBitmap(post);
            t.addView(pv, new FrameLayout.LayoutParams(-1, -1));
            View sh = new View(this);
            sh.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x9E000000, 0x00000000}));
            t.addView(sh, new FrameLayout.LayoutParams(-1, px(104), Gravity.BOTTOM));
            LinearLayout lab = new LinearLayout(this);
            lab.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(e.icon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.round(iv, 12);
            lab.addView(iv, new LinearLayout.LayoutParams(px(40), px(40)));
            TextView tv = Ui.text(this, 24, 500, Color.WHITE);
            tv.setText(e.label);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = px(12);
            lab.addView(tv, tp);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            lp.leftMargin = px(18);
            lp.bottomMargin = px(16);
            t.addView(lab, lp);
        } else {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            if (e.members != null) {
                LinearLayout g = new LinearLayout(this);
                g.setOrientation(LinearLayout.VERTICAL);
                for (int rr = 0; rr < 2; rr++) {
                    LinearLayout line = new LinearLayout(this);
                    for (int cc = 0; cc < 2; cc++) {
                        int idx = rr * 2 + cc;
                        View iv;
                        if (idx < e.members.size()) {
                            ImageView im = new ImageView(this);
                            im.setImageDrawable(e.members.get(idx).icon);
                            im.setScaleType(ImageView.ScaleType.CENTER_CROP);
                            iv = im;
                        } else {
                            iv = new View(this);
                            iv.setBackground(Ui.solid(this, Ui.white(12), 10));
                        }
                        Ui.round(iv, 10);
                        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px(34), px(34));
                        ip.setMargins(px(3), px(3), px(3), px(3));
                        line.addView(iv, ip);
                    }
                    g.addView(line);
                }
                col.addView(g, new LinearLayout.LayoutParams(-2, px(80)));
            } else if (isHidden) {
                col.addView(Ui.icon(this, R.drawable.ic_visibility_off, Ui.white(78)), new LinearLayout.LayoutParams(px(56), px(56)));
            } else if (e.icon != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(e.icon);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Ui.round(iv, 20);
                col.addView(iv, new LinearLayout.LayoutParams(px(72), px(72)));
            }
            TextView lab = Ui.text(this, 24, 500, isHidden ? Ui.white(78) : Color.WHITE);
            lab.setText(e.members != null ? e.label + "（" + e.members.size() + "）" : e.label);
            lab.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = px(14);
            lp.leftMargin = lp.rightMargin = px(12);
            col.addView(lab, lp);
            t.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }
        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(24 * u);
        ring.setStroke(px(6), Color.WHITE);
        t.setOutlineAmbientShadowColor(Ui.BLUE);
        t.setOutlineSpotShadowColor(Ui.BLUE);
        t.setOnFocusChangeListener((v, has) -> {
            t.setForeground(has ? ring : null);
            Ui.scale(v, has ? 1.1f : 1f, has ? 44 * u : 0);
            if (has) fname.setText(e.label);
        });
        t.setOnClickListener(v -> open(e));
        t.setOnLongClickListener(v -> { menu(e); return true; });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(w), px(h));
        lp.rightMargin = px(gap);
        parent.addView(t, lp);
        return t;
    }

    private void open(Entry e) {
        if ("#hidden".equals(e.key)) { showHidden(); return; }
        if (e.folder != null) { openFolder(e); return; }
        try { startActivity(e.launch); } catch (Exception ex) { reload(); }
    }

    // ---------------------------------------------------------------- 弹窗（自绘，见 TvMenu）

    private void openFolder(final Entry f) {
        List<TvMenu.Row> rows = new ArrayList<>();
        for (final Entry m : f.members) rows.add(new TvMenu.Row(0, m.label, () -> open(m)).iconDrawable(m.icon));
        for (final Entry m : f.members) rows.add(new TvMenu.Row(R.drawable.ic_drive_file_move, "移出：" + m.label, () -> {
            List<String> l = list("f:" + f.folder);
            l.remove(m.key);
            putList("f:" + f.folder, l);
            reload();
        }));
        if (rows.isEmpty()) rows.add(new TvMenu.Row(R.drawable.ic_info, "空文件夹", null));
        TvMenu.list(this, f.label, null, rows, false).show();
    }

    /** 应用菜单（设计稿 05）：头部图标 64 + 名称；常用 / 移动 / 移入文件夹 / 更换海报 / 隐藏 / 卸载。 */
    private void menu(final Entry e) {
        if ("#hidden".equals(e.key)) { showHidden(); return; }
        final List<String> dock = list("dock");
        final boolean inDock = dock.contains(e.key);
        List<TvMenu.Row> rows = new ArrayList<>();
        rows.add(new TvMenu.Row(R.drawable.ic_star, inDock ? "取消常用" : "加入常用", () -> {
            List<String> order = list("order");
            if (inDock) { dock.remove(e.key); order.add(0, e.key); putList("order", order); } else dock.add(e.key);
            putList("dock", dock);
            reload();
        }));
        rows.add(new TvMenu.Row(R.drawable.ic_arrow_back, "向前移动", () -> move(e, -1)));
        rows.add(new TvMenu.Row(R.drawable.ic_arrow_forward, "向后移动", () -> move(e, 1)));
        if (e.folder != null) {
            rows.add(new TvMenu.Row(R.drawable.ic_folder_open, "解散文件夹", () -> {
                List<String> fs = list("folders");
                fs.remove(e.folder);
                putList("folders", fs);
                prefs.edit().remove("f:" + e.folder).apply();
                dock.remove(e.key);
                putList("dock", dock);
                reload();
            }));
        } else {
            rows.add(new TvMenu.Row(R.drawable.ic_drive_file_move, "移入文件夹", () -> chooseFolder(e)).chevron());
            rows.add(new TvMenu.Row(R.drawable.ic_image, "更换海报", () -> choosePoster(e)).chevron());
            rows.add(new TvMenu.Row(R.drawable.ic_visibility_off, "隐藏", () -> {
                Set<String> h = hidden();
                h.add(e.key);
                dock.remove(e.key);
                putList("dock", dock);
                prefs.edit().putStringSet("hidden", h).apply();
                reload();
            }));
            rows.add(new TvMenu.Row(R.drawable.ic_info, "应用信息", () -> startActivity(
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + e.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))));
            rows.add(new TvMenu.Row(R.drawable.ic_delete, "卸载", () ->
                    startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + e.pkg)))).danger());
        }
        Drawable head = e.icon;
        TvMenu.list(this, e.label, head, rows, false).show();
    }

    private void move(Entry e, int dir) {
        List<String> dock = list("dock");
        boolean inDock = dock.contains(e.key);
        List<String> l = inDock ? dock : list("order");
        int i = l.indexOf(e.key), j = i + dir;
        if (i >= 0 && j >= 0 && j < l.size()) { Collections.swap(l, i, j); putList(inDock ? "dock" : "order", l); }
        reload();
    }

    private void chooseFolder(final Entry e) {
        final List<String> fs = list("folders");
        final List<String> names = new ArrayList<>(fs);
        for (String p : FOLDER_PRESETS) if (!names.contains(p)) names.add(p);
        List<TvMenu.Row> rows = new ArrayList<>();
        for (final String n : names) {
            rows.add(new TvMenu.Row(R.drawable.ic_folder, fs.contains(n) ? n : "新建「" + n + "」", () -> {
                if (!fs.contains(n)) { fs.add(n); putList("folders", fs); }
                List<String> m = list("f:" + n);
                if (!m.contains(e.key)) m.add(e.key);
                putList("f:" + n, m);
                List<String> dock = list("dock");
                dock.remove(e.key);
                putList("dock", dock);
                List<String> order = list("order");
                if (!order.contains("folder:" + n)) { order.add("folder:" + n); putList("order", order); }
                reload();
            }));
        }
        TvMenu.list(this, "移入文件夹", e.icon, rows, false).show();
    }

    /** 更换海报：缩略图网格，当前使用的一张带天依蓝描边与角标。 */
    private void choosePoster(final Entry e) {
        final List<File> files = Wallpapers.list();
        String cur = prefs.getString("poster:" + e.key, null);
        int curIdx = -1;
        for (int i = 0; i < files.size(); i++) if (files.get(i).getPath().equals(cur)) curIdx = i;
        final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        final int tw = px(256), th = px(144);
        TvMenu.grid(this, "更换海报", e.label, files.size(), curIdx, (idx, into) -> {
            final String path = files.get(idx).getPath();
            into.setTag(path);
            pool.execute(() -> {
                Bitmap bm = Wallpapers.decode(path, tw, th);
                ui.post(() -> { if (path.equals(into.getTag())) into.setImageBitmap(bm); });
            });
        }, idx -> {
            pool.shutdownNow();
            if (idx < 0) prefs.edit().remove("poster:" + e.key).apply();
            else prefs.edit().putString("poster:" + e.key, files.get(idx).getPath()).apply();
            posterCache.clear();
            reload();
        }).show();
    }

    private void showHidden() {
        List<TvMenu.Row> rows = new ArrayList<>();
        for (final String k : hidden()) {
            final Entry e = entries.get(k);
            if (e == null) continue;
            rows.add(new TvMenu.Row(0, e.label, () -> open(e)).iconDrawable(e.icon));
        }
        for (final String k : hidden()) {
            final Entry e = entries.get(k);
            if (e == null) continue;
            rows.add(new TvMenu.Row(R.drawable.ic_visibility, "取消隐藏：" + e.label, () -> {
                Set<String> h = hidden();
                h.remove(k);
                prefs.edit().putStringSet("hidden", h).apply();
                reload();
            }));
        }
        TvMenu.list(this, "已隐藏的应用", null, rows, true).show();
    }

    // ---------------------------------------------------------------- 桌面设置（快捷面板也调用）

    static final int[] SAVER_STEPS = {0, 2, 5, 10, 15, 30};

    static void wallNext(boolean exclude) {
        MainActivity a = current == null ? null : current.get();
        if (a == null) return;
        if (exclude) a.wall.excludeCurrent(); else a.wall.advance();
    }

    static String fmtMin(int m) { return m < 60 ? m + " 分钟" : (m / 60) + " 小时"; }

    static int nextStep(int[] steps, int cur) {
        int i = 0;
        for (int k = 0; k < steps.length; k++) if (steps[k] == cur) i = k;
        return steps[(i + 1) % steps.length];
    }

    /** 桌面设置（设计稿 05）：宽 760 · 行高 76 · 开关与取值。 */
    static void settings(final Activity a, final Runnable changed) {
        final SharedPreferences p = a.getSharedPreferences("home", MODE_PRIVATE);
        final WallEngine w = new WallEngine(a);
        List<TvMenu.Row> rows = new ArrayList<>();
        rows.add(new TvMenu.Row(R.drawable.ic_wallpaper, "壁纸轮换", () -> {
            w.setInterval(nextStep(WallEngine.INTERVALS, w.intervalMin()));
            settings(a, changed);
        }).value(fmtMin(w.intervalMin())).chevron());
        rows.add(new TvMenu.Row(R.drawable.ic_zoom_out_map, "壁纸推拉效果", () -> w.setKenBurns(!w.kenBurns())).toggle(w.kenBurns()));
        rows.add(new TvMenu.Row(R.drawable.ic_home, "每次回到桌面换壁纸", () -> w.setOnHome(!w.onHome())).toggle(w.onHome()));
        rows.add(new TvMenu.Row(R.drawable.ic_translate, "歌词翻译", () ->
                p.edit().putBoolean("lyric_trans", !p.getBoolean("lyric_trans", true)).apply()).toggle(p.getBoolean("lyric_trans", true)));
        final int saver = p.getInt("saver_min", 5);
        rows.add(new TvMenu.Row(R.drawable.ic_bedtime, "屏保", () -> {
            p.edit().putInt("saver_min", nextStep(SAVER_STEPS, saver)).apply();
            settings(a, changed);
        }).value(saver == 0 ? "关闭" : saver + " 分钟后").chevron());
        rows.add(new TvMenu.Row(R.drawable.ic_settings_input_hdmi, "HDMI 自动切换", () ->
                p.edit().putBoolean("auto_hdmi", !p.getBoolean("auto_hdmi", true)).apply()).toggle(p.getBoolean("auto_hdmi", true)));
        rows.add(new TvMenu.Row(R.drawable.ic_settings_input_hdmi, "开机切到已连接的 HDMI", () ->
                p.edit().putBoolean("boot_hdmi", !p.getBoolean("boot_hdmi", false)).apply()).toggle(p.getBoolean("boot_hdmi", false)));
        rows.add(new TvMenu.Row(R.drawable.ic_lyrics, "AirPlay 保持开启", () ->
                p.edit().putBoolean("airplay_auto", !p.getBoolean("airplay_auto", true)).apply()).toggle(p.getBoolean("airplay_auto", true)));
        rows.add(new TvMenu.Row(R.drawable.ic_partly_cloudy_day, "天气城市", () -> cities(a, changed)).value(Weather.city(a)).chevron());
        rows.add(new TvMenu.Row(R.drawable.ic_hide_image, "恢复已隐藏的壁纸", () -> { w.clearExcluded(); settings(a, changed); })
                .value(String.valueOf(w.excludedCount())));
        TvMenu.list(a, "桌面设置", null, rows, true).show();
    }

    private static void cities(final Activity a, final Runnable changed) {
        final SharedPreferences p = a.getSharedPreferences("home", MODE_PRIVATE);
        String cur = Weather.city(a);
        List<TvMenu.Row> rows = new ArrayList<>();
        List<String> cs = new ArrayList<>();
        cs.add("自动");
        for (String[] c : Weather.CITIES) cs.add(c[0]);
        for (final String c : cs) rows.add(new TvMenu.Row(c.equals("自动") ? R.drawable.ic_home : 0, c, () -> {
            p.edit().putString("city", c).apply();
            Weather.refresh(a, true, changed);
            settings(a, changed);
        }).current(c.equals(cur)));
        TvMenu.list(a, "天气城市", null, rows, true).show();
    }

    void settings() { settings(this, () -> Weather.show(this, weather, px(32))); }

    // ---------------------------------------------------------------- 焦点与滚动

    private void focusDock(int i) {
        if (dockTiles.isEmpty()) return;
        dockTiles.get(Math.min(i, dockTiles.size() - 1)).requestFocus();
    }

    private boolean inGridNow;

    /** 进入全部应用：常用排与音乐卡片 180ms 淡出，网格 250ms 上移；整屏压暗 24%。 */
    private void onFocusMoved(View v) {
        if (v == null || TvMenu.anyOpen()) return;
        boolean inGrid = false;
        float ty = 0;
        if (v.getParent() instanceof LinearLayout && v.getParent() != dockRow && ((View) v.getParent()).getParent() == content) {
            View rowV = (View) v.getParent();
            inGrid = true;
            ty = 262 * u - (content.getTop() + rowV.getTop());
        }
        content.animate().translationY(ty).setDuration(250).setInterpolator(Ui.EASE).start();
        if (inGrid == inGridNow) return;
        inGridNow = inGrid;
        float a = inGrid ? 0f : 1f;
        if (dockRow != null) dockRow.animate().alpha(a).setDuration(180).start();
        card.animate().alpha(a).setDuration(180).start();
        card.setFocusable(!inGrid && card.getVisibility() == View.VISIBLE);
        fname.animate().alpha(a).setDuration(180).start();
        gridDim.animate().alpha(inGrid ? 1f : 0f).setDuration(250).start();
    }

    // ---------------------------------------------------------------- 正在播放

    @Override
    public void onNow(Music.Now n, String status) {
        now = n;
        lyrics.setNow(n);
        if (n == null) {
            if (status.startsWith("请在")) {
                card.setVisibility(View.VISIBLE);
                mSrc.setText("首次使用");
                mTitle.setText("需要授权一次");
                mArtist.setText(status);
                lyrics.setData(null, "");
            } else {
                card.setVisibility(View.GONE);
            }
            return;
        }
        if (card.getVisibility() != View.VISIBLE) { card.setVisibility(View.VISIBLE); card.setFocusable(!inGridNow); }
        mSrc.setText(appLabel(n.pkg) + " · " + (n.state == 2 ? "已暂停" : n.state == 3 ? "正在播放" : "正在缓冲"));
        mTitle.setText(n.title);
        mArtist.setText(n.artist);
    }

    @Override
    public void onSong(Music.Song s) {
        song = s;
        if (s == null) { lyrics.setData(null, ""); mCover.setImageDrawable(null); return; }
        mCover.setImageBitmap(s.cover);
        lyrics.setData(s.lines, s.failed ? "" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
    }

    private String appLabel(String pkg) {
        Entry e = entries.get(pkg);
        return e != null ? e.label : pkg;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (now != null) {
                long pos = now.positionNow();
                long dur = song != null ? song.duration : 0;
                mCur.setText(fmt(pos));
                mDur.setText(dur > 0 ? fmt(dur) : "");
                mBar.frac = dur > 0 ? pos / (float) dur : 0;
                mBar.invalidate();
            }
            Weather.refresh(MainActivity.this, false, () -> Weather.show(MainActivity.this, weather, px(32)));
            ui.postDelayed(this, 500);
        }
    };

    static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    // 兼容旧调用
    static void dialog(Activity a, String title, List<String> items, final Pick pick) {
        List<TvMenu.Row> rows = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) { final int w = i; rows.add(new TvMenu.Row(0, items.get(i), () -> pick.on(w))); }
        TvMenu.list(a, title, null, rows, true).show();
    }

    interface Pick { void on(int which); }

    static void round(View v, float ratio) {
        final float r = ratio;
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View x, android.graphics.Outline o) {
                o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), Math.min(x.getWidth(), x.getHeight()) * r);
            }
        });
        v.setClipToOutline(true);
    }
}
