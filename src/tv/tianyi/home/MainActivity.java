package tv.tianyi.home;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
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
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.GridLayout;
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

public class MainActivity extends Activity implements MusicMonitor.Listener {
    private static final int COLS = 5;
    static final String[] DEFAULT_DOCK = {"com.netease.cloudmusic.tv", "com.xiaodianshi.tv.yst",
            "org.smarttube.stable", "com.dangbeimarket"};
    private static final String[] DEFAULT_HIDDEN = {"com.android.documentsui", "cn.sunny.wallpaper",
            "com.neilturner.aerialviews", "com.sharp.settings", "ca.dstudio.atvlauncher.free", "com.cvte.tv.media",
            "io.github.besliky.airplaytv"};
    static final String[] FOLDER_PRESETS = {"影音", "工具", "游戏", "系统", "其他"};

    private float u;
    private FrameLayout root;
    private LinearLayout content, dockRow, card;
    private TextView fname, hint, mSrc, mTitle, mArtist, mCur, mDur, weather;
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
        Drawable icon, banner;
        int color;
        List<Entry> members;
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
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

    /** 偏好设置迁移：首次安装写默认值；v2 起 AirPlay 不上首页、HDMI 移到快捷面板、YouTube 进常用。 */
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

    /** 通过本机 ADB 给自己授予读取存储（壁纸、海报）权限。 */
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
        Weather.show(this, weather, px(26));
        Weather.refresh(this, false, () -> Weather.show(this, weather, px(26)));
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
        if (has && (getCurrentFocus() == null || getCurrentFocus() == card)) focusDock(0);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        applyDemo(i);
        focusDock(0);
    }

    /** 演示背景（截图用）：用天依蓝渐变代替系统壁纸。am start ... --ez demo true/false */
    static GradientDrawable demoBg() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1B2A6B, 0xFF3A7BD5, 0xFF66CCFF});
    }

    private void applyDemo(Intent i) {
        if (i == null || !i.hasExtra("demo")) return;
        boolean on = i.getBooleanExtra("demo", false);
        prefs.edit().putBoolean("demo", on).apply();
        root.setBackground(on ? demoBg() : new android.graphics.drawable.ColorDrawable(Color.BLACK));
        wall.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onBackPressed() { focusDock(0); }

    @Override
    public boolean onKeyDown(int code, KeyEvent ev) {
        if (code == KeyEvent.KEYCODE_MENU) {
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

    private TextView text(float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setShadowLayer(8 * u, 0, 2 * u, 0x66000000);
        return t;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        wall = new WallView(this);
        root.addView(wall, new FrameLayout.LayoutParams(-1, -1));

        View topShade = new View(this);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x66000000, 0x00000000}));
        root.addView(topShade, at(0, 0, ViewGroup.LayoutParams.MATCH_PARENT, 280));
        View botShade = new View(this);
        botShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0x99000000, 0x00000000}));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(560));
        bl.gravity = Gravity.BOTTOM;
        root.addView(botShade, bl);

        String name = Settings.Global.getString(getContentResolver(), "device_name");
        TextView brand = text(26, 0xD9FFFFFF, true);
        brand.setText(TextUtils.isEmpty(name) ? "天依桌面" : name);
        root.addView(brand, at(72, 44, 800, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.END);
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 64 * u);
        clock.setTextColor(Color.WHITE);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setShadowLayer(10 * u, 0, 2 * u, 0x66000000);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("M月d日 EEEE");
        date.setFormat12Hour("M月d日 EEEE");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22 * u);
        date.setTextColor(0xBFFFFFFF);
        date.setShadowLayer(8 * u, 0, 2 * u, 0x66000000);
        weather = text(22, 0xBFFFFFFF, false);
        weather.setCompoundDrawablePadding(px(8));
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        endLp.gravity = Gravity.END;
        clockBox.addView(clock, endLp);
        clockBox.addView(date, new LinearLayout.LayoutParams(endLp));
        weather.setGravity(Gravity.END);
        weather.setEllipsize(null);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.gravity = Gravity.END;
        weather.setSingleLine(true);
        clockBox.addView(weather, wl);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.gravity = Gravity.END | Gravity.TOP;
        cl.topMargin = px(36);
        cl.rightMargin = px(72);
        root.addView(clockBox, cl);

        buildCard();

        fname = text(44, Color.WHITE, true);
        root.addView(fname, at(72, 690, 1200, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        root.addView(content, at(0, 770, ViewGroup.LayoutParams.MATCH_PARENT, 4000));

        hint = text(20, 0x8CFFFFFF, false);
        hint.setGravity(Gravity.CENTER);
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.gravity = Gravity.BOTTOM;
        hl.bottomMargin = px(36);
        root.addView(hint, hl);

        root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> onFocusMoved(newF));
    }

    private void buildCard() {
        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(28), px(24), px(28), px(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x8C14141C);
        bg.setCornerRadius(28 * u);
        bg.setStroke(Math.max(1, px(1.5f)), 0x26FFFFFF);
        card.setBackground(bg);
        card.setFocusable(true);
        card.setVisibility(View.GONE);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        mCover = new ImageView(this);
        mCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mCover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF66CCFF, 0xFFFFD36E}));
        mCover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 16 * u); }
        });
        mCover.setClipToOutline(true);
        head.addView(mCover, new LinearLayout.LayoutParams(px(120), px(120)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        il.leftMargin = px(22);
        mSrc = text(18, 0x99FFFFFF, false);
        mTitle = text(34, Color.WHITE, true);
        mArtist = text(22, 0xBFFFFFFF, false);
        mBar = new Bar(this);
        LinearLayout times = new LinearLayout(this);
        mCur = text(16, 0x99FFFFFF, false);
        mDur = text(16, 0x99FFFFFF, false);
        mDur.setGravity(Gravity.END);
        times.addView(mCur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        times.addView(mDur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        info.addView(mSrc);
        info.addView(mTitle);
        info.addView(mArtist);
        LinearLayout.LayoutParams bpl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6));
        bpl.topMargin = px(14);
        info.addView(mBar, bpl);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = px(4);
        info.addView(times, tl);
        head.addView(info, il);
        card.addView(head);

        lyrics = new LyricsView(this, u);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(176));
        ll.topMargin = px(16);
        card.addView(lyrics, ll);

        card.setOnFocusChangeListener((v, has) -> {
            GradientDrawable g = (GradientDrawable) card.getBackground();
            g.setStroke(has ? px(3) : Math.max(1, px(1.5f)), has ? 0xE6FFFFFF : 0x26FFFFFF);
            if (has) fname.setText(now != null ? now.title : "");
        });
        card.setOnClickListener(v -> startActivity(new Intent(this, LyricsActivity.class)));
        card.setOnLongClickListener(v -> { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return true; });
        card.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { MusicMonitor.get(this).media(KeyEvent.KEYCODE_MEDIA_NEXT); return true; }
            return false;
        });
        root.addView(card, at(72, 140, 760, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** 进度条 */
    static final class Bar extends View {
        float frac;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        Bar(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setColor(0x2EFFFFFF);
            r.set(0, 0, w, h);
            c.drawRoundRect(r, h / 2, h / 2, p);
            p.setColor(Color.WHITE);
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

    /** 扫描已安装应用（电视版入口优先），供桌面和快捷面板共用。 */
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
                if (Intent.CATEGORY_LEANBACK_LAUNCHER.equals(cat)) e.banner = ri.activityInfo.loadBanner(pm);
                e.icon = ri.loadIcon(pm);
                e.color = tint(e.icon);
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
            e.color = 0xFF3F4A5C;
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

    /** 从图标取主色并压暗，作为磁贴底色。 */
    static int tint(Drawable d) {
        try {
            Bitmap b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, 24, 24);
            d.draw(c);
            long r = 0, g = 0, bl = 0, n = 0;
            for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
                int px = b.getPixel(x, y);
                if (Color.alpha(px) < 200) continue;
                r += Color.red(px); g += Color.green(px); bl += Color.blue(px); n++;
            }
            if (n == 0) return 0xFF3A3A44;
            float[] hsv = new float[3];
            Color.RGBToHSV((int) (r / n), (int) (g / n), (int) (bl / n), hsv);
            hsv[1] = Math.min(hsv[1], 0.7f);
            hsv[2] = Math.min(Math.max(hsv[2], 0.35f), 0.62f);
            return Color.HSVToColor(hsv);
        } catch (Exception e) {
            return 0xFF3A3A44;
        }
    }

    private void reload() {
        View f = getCurrentFocus();
        Object focusedKey = f == null ? null : f.getTag();
        loadEntries();
        Set<String> hid = hidden(), inF = inFolders();
        content.removeAllViews();
        dockTiles.clear();

        dockRow = row();
        List<String> dock = new ArrayList<>();
        for (String k : list("dock")) if (entries.containsKey(k) && !inF.contains(k)) dock.add(k);
        for (String k : dock) dockTiles.add(addTile(dockRow, entries.get(k)));
        content.addView(dockRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(200)));

        TextView title = text(28, 0xD9FFFFFF, true);
        title.setText("全部应用");
        title.setPadding(px(72), px(150), 0, px(18));
        content.addView(title);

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
            h.color = 0xFF3A3A44;
            grid.add(h);
        }
        LinearLayout r = null;
        for (int i = 0; i < grid.size(); i++) {
            if (i % COLS == 0) {
                r = row();
                content.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(204)));
            }
            addTile(r, grid.get(i));
        }

        View target = focusedKey == null ? null : content.findViewWithTag(focusedKey);
        if (target != null) target.requestFocus();
        else if (!dockTiles.isEmpty()) dockTiles.get(0).requestFocus();
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(px(72), 0, px(72), 0);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        return r;
    }

    private Bitmap poster(String key) {
        String path = prefs.getString("poster:" + key, null);
        if (path == null || !new File(path).exists()) return null;
        Bitmap b = posterCache.get(path);
        if (b == null) {
            b = Wallpapers.decode(path, px(300) * 2, px(170) * 2);
            if (b != null) posterCache.put(path, b);
        }
        return b;
    }

    private View addTile(LinearLayout parent, final Entry e) {
        FrameLayout t = new FrameLayout(this);
        t.setTag(e.key);
        t.setFocusable(true);
        t.setClipToOutline(true);
        t.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 22 * u); }
        });
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{lighten(e.color), e.color});
        bg.setCornerRadius(22 * u);
        t.setBackground(bg);
        Bitmap post = poster(e.key);
        if (post != null) {
            ImageView pv = new ImageView(this);
            pv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            pv.setImageBitmap(post);
            t.addView(pv, new FrameLayout.LayoutParams(-1, -1));
            View sh = new View(this);
            sh.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000}));
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-1, px(110));
            sp.gravity = Gravity.BOTTOM;
            t.addView(sh, sp);
            LinearLayout lab = new LinearLayout(this);
            lab.setGravity(Gravity.CENTER_VERTICAL);
            if (e.icon != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(e.icon);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                round(iv, 0.22f);
                lab.addView(iv, new LinearLayout.LayoutParams(px(44), px(44)));
            }
            TextView tv = text(22, Color.WHITE, true);
            tv.setText(e.label);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.leftMargin = px(10);
            lab.addView(tv, tp);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
            lp.gravity = Gravity.BOTTOM;
            lp.leftMargin = px(16);
            lp.bottomMargin = px(14);
            t.addView(lab, lp);
        } else {
            // 图标与文字作为整体，在磁贴内水平、垂直居中
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            if (e.members != null) {
                LinearLayout icons = new LinearLayout(this);
                icons.setGravity(Gravity.CENTER);
                for (int i = 0; i < Math.min(4, e.members.size()); i++) {
                    ImageView iv = new ImageView(this);
                    iv.setImageDrawable(e.members.get(i).icon);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    round(iv, 0.22f);
                    LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px(52), px(52));
                    ip.leftMargin = ip.rightMargin = px(5);
                    icons.addView(iv, ip);
                }
                col.addView(icons, new LinearLayout.LayoutParams(-2, px(84)));
            } else if (e.icon != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(e.icon);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                round(iv, 0.22f);
                col.addView(iv, new LinearLayout.LayoutParams(px(84), px(84)));
            } else {
                ImageView g = new ImageView(this);
                g.setImageResource("#hidden".equals(e.key) ? R.drawable.ic_more_horiz : R.drawable.ic_folder);
                g.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
                col.addView(g, new LinearLayout.LayoutParams(px(84), px(84)));
            }
            TextView lab = text(22, Color.WHITE, true);
            lab.setText(e.members != null ? e.label + "（" + e.members.size() + "）" : e.label);
            lab.setGravity(Gravity.CENTER);
            lab.setIncludeFontPadding(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = px(12);
            lp.leftMargin = lp.rightMargin = px(12);
            col.addView(lab, lp);
            t.addView(col, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        }
        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(22 * u);
        ring.setStroke(px(4), Color.WHITE);
        t.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.12f : 1f).scaleY(has ? 1.12f : 1f).translationZ(has ? 24 * u : 0).setDuration(180).start();
            ((FrameLayout) v).setForeground(has ? ring : null);
            if (has) fname.setText(e.label);
        });
        t.setOnClickListener(v -> open(e));
        t.setOnLongClickListener(v -> { menu(e); return true; });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(300), px(170));
        lp.rightMargin = px(34);
        parent.addView(t, lp);
        return t;
    }

    /** 给图标加圆角（半径约为边长的 22%，接近手机 App 图标）。 */
    static void round(View v, final float ratio) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) {
                o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), Math.min(x.getWidth(), x.getHeight()) * ratio);
            }
        });
        v.setClipToOutline(true);
    }

    private static int lighten(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[2] = Math.min(1f, hsv[2] + 0.12f);
        return Color.HSVToColor(hsv);
    }

    private void open(Entry e) {
        if ("#hidden".equals(e.key)) { showHidden(); return; }
        if (e.folder != null) { openFolder(e); return; }
        try { startActivity(e.launch); } catch (Exception ex) { reload(); }
    }

    private void openFolder(final Entry f) {
        final List<String> items = new ArrayList<>();
        for (Entry m : f.members) items.add(m.label);
        for (Entry m : f.members) items.add("移出文件夹：" + m.label);
        if (items.isEmpty()) items.add("（空文件夹，长按应用选择「移入文件夹」）");
        dialog(f.label, items, which -> {
            if (f.members.isEmpty()) return;
            if (which < f.members.size()) { open(f.members.get(which)); return; }
            Entry m = f.members.get(which - f.members.size());
            List<String> l = list("f:" + f.folder);
            l.remove(m.key);
            putList("f:" + f.folder, l);
            reload();
        });
    }

    private void menu(final Entry e) {
        if ("#hidden".equals(e.key)) { showHidden(); return; }
        final List<String> dock = list("dock");
        final boolean inDock = dock.contains(e.key);
        final List<String> items = new ArrayList<>();
        items.add(inDock ? "移出常用" : "加入常用");
        items.add("向前移动");
        items.add("向后移动");
        if (e.folder != null) {
            items.add("解散文件夹");
        } else {
            items.add("移入文件夹…");
            items.add("更换海报…");
            items.add("从桌面隐藏");
            items.add("卸载");
            items.add("应用信息");
        }
        items.add("桌面设置");
        dialog(e.label, items, which -> {
            String it = items.get(which);
            List<String> order = list("order");
            switch (it) {
                case "移出常用": dock.remove(e.key); putList("dock", dock); order.add(0, e.key); putList("order", order); break;
                case "加入常用": dock.add(e.key); putList("dock", dock); break;
                case "向前移动": case "向后移动": {
                    List<String> l = inDock ? dock : order;
                    int i = l.indexOf(e.key), j = it.equals("向前移动") ? i - 1 : i + 1;
                    if (i >= 0 && j >= 0 && j < l.size()) { Collections.swap(l, i, j); putList(inDock ? "dock" : "order", l); }
                    break;
                }
                case "解散文件夹": {
                    List<String> fs = list("folders");
                    fs.remove(e.folder);
                    putList("folders", fs);
                    prefs.edit().remove("f:" + e.folder).apply();
                    dock.remove(e.key); putList("dock", dock);
                    break;
                }
                case "移入文件夹…": chooseFolder(e); return;
                case "更换海报…": choosePoster(e); return;
                case "从桌面隐藏": {
                    Set<String> h = hidden(); h.add(e.key);
                    dock.remove(e.key); putList("dock", dock);
                    prefs.edit().putStringSet("hidden", h).apply();
                    break;
                }
                case "卸载": startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + e.pkg))); return;
                case "应用信息": startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + e.pkg))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return;
                case "桌面设置": settings(); return;
            }
            reload();
        });
    }

    private void chooseFolder(final Entry e) {
        final List<String> fs = list("folders");
        final List<String> names = new ArrayList<>(fs);
        for (String p : FOLDER_PRESETS) if (!names.contains(p)) names.add(p);
        List<String> labels = new ArrayList<>();
        for (String n : names) labels.add(fs.contains(n) ? n : "新建「" + n + "」");
        dialog("移入文件夹", labels, which -> {
            String n = names.get(which);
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
        });
    }

    /** 海报选择：缩略图网格，可直接预览；第一格为「恢复默认」。 */
    private void choosePoster(final Entry e) {
        final List<File> files = Wallpapers.list();
        final android.widget.GridView grid = new android.widget.GridView(this);
        grid.setNumColumns(4);
        grid.setHorizontalSpacing(px(20));
        grid.setVerticalSpacing(px(20));
        grid.setPadding(px(30), px(20), px(30), px(30));
        grid.setClipToPadding(false);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setDrawSelectorOnTop(true);
        final Map<String, Bitmap> thumbs = new HashMap<>();
        final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        final int tw = px(320), th = px(180);
        grid.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return files.size() + 1; }
            @Override public Object getItem(int i) { return i; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                FrameLayout f = (FrameLayout) cv;
                ImageView iv;
                TextView tv;
                if (f == null) {
                    f = new FrameLayout(MainActivity.this);
                    f.setLayoutParams(new android.widget.AbsListView.LayoutParams(tw, th));
                    f.setClipToOutline(true);
                    f.setOutlineProvider(new ViewOutlineProvider() {
                        @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 14 * u); }
                    });
                    GradientDrawable bg = new GradientDrawable();
                    bg.setColor(0xFF2A2A33);
                    f.setBackground(bg);
                    iv = new ImageView(MainActivity.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                    tv = text(24, Color.WHITE, true);
                    tv.setGravity(Gravity.CENTER);
                    f.addView(tv, new FrameLayout.LayoutParams(-1, -1));
                } else {
                    iv = (ImageView) f.getChildAt(0);
                    tv = (TextView) f.getChildAt(1);
                }
                if (i == 0) { iv.setImageDrawable(null); tv.setText("恢复默认"); return f; }
                tv.setText("");
                final String path = files.get(i - 1).getPath();
                iv.setTag(path);
                Bitmap b = thumbs.get(path);
                iv.setImageBitmap(b);
                if (b == null) {
                    final ImageView target = iv;
                    pool.execute(() -> {
                        Bitmap bm = Wallpapers.decode(path, tw, th);
                        ui.post(() -> {
                            if (bm != null) thumbs.put(path, bm);
                            if (path.equals(target.getTag())) target.setImageBitmap(bm);
                        });
                    });
                }
                return f;
            }
        });
        final GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(14 * u);
        ring.setStroke(px(5), Color.WHITE);
        grid.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int i, long id) {
                if (last != null) { ((FrameLayout) last).setForeground(null); last.animate().scaleX(1f).scaleY(1f).setDuration(120).start(); }
                ((FrameLayout) v).setForeground(ring);
                v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start();
                last = v;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        final AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("为「" + e.label + "」选择海报").setView(grid).create();
        grid.setOnItemClickListener((p, v, i, id) -> {
            if (i == 0) prefs.edit().remove("poster:" + e.key).apply();
            else prefs.edit().putString("poster:" + e.key, files.get(i - 1).getPath()).apply();
            d.dismiss();
            reload();
        });
        d.setOnDismissListener(x -> pool.shutdownNow());
        d.show();
        if (d.getWindow() != null) d.getWindow().setLayout(px(1520), px(900));
    }

    private void showHidden() {
        final List<String> keys = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (String k : hidden()) {
            Entry e = entries.get(k);
            if (e != null) { keys.add(k); labels.add("打开：" + e.label); }
        }
        for (String k : new ArrayList<>(keys)) labels.add("取消隐藏：" + entries.get(k).label);
        dialog("已隐藏的应用", labels, which -> {
            if (which < keys.size()) { open(entries.get(keys.get(which))); return; }
            Set<String> h = hidden();
            h.remove(keys.get(which - keys.size()));
            prefs.edit().putStringSet("hidden", h).apply();
            reload();
        });
    }

    static final int[] SAVER_STEPS = {0, 2, 5, 10, 15, 30};

    /** 供快捷面板调用：下一张 / 不再显示这张。 */
    static void wallNext(boolean exclude) {
        MainActivity a = current == null ? null : current.get();
        if (a == null) return;
        if (exclude) a.wall.excludeCurrent(); else a.wall.advance();
    }

    /** 壁纸设置。 */
    static void wallSettings(final Activity a) {
        final WallEngine e = new WallEngine(a);
        final int n = e.pool().size();
        List<String> items = Arrays.asList(
                "切换间隔：" + fmtMin(e.intervalMin()),
                (e.onHome() ? "✓ " : "　 ") + "每次回到桌面换一张",
                (e.kenBurns() ? "✓ " : "　 ") + "缓慢推拉动效",
                "壁纸库：" + n + " 张（/sdcard/Pictures/Wallpapers）",
                "恢复已隐藏的壁纸（" + e.excludedCount() + "）");
        dialog(a, "壁纸", items, w -> {
            switch (w) {
                case 0: {
                    int i = 0;
                    for (int k = 0; k < WallEngine.INTERVALS.length; k++) if (WallEngine.INTERVALS[k] == e.intervalMin()) i = k;
                    e.setInterval(WallEngine.INTERVALS[(i + 1) % WallEngine.INTERVALS.length]);
                    break;
                }
                case 1: e.setOnHome(!e.onHome()); break;
                case 2: e.setKenBurns(!e.kenBurns()); break;
                case 4: e.clearExcluded(); break;
                default: return;
            }
            wallSettings(a);
        });
    }

    static String fmtMin(int m) { return m < 60 ? m + " 分钟" : (m / 60) + " 小时"; }

    void settings() { settings(this, () -> Weather.show(this, weather, px(26))); }

    /** 桌面设置（桌面与快捷面板共用）。 */
    static void settings(final Activity a, final Runnable weatherChanged) {
        final SharedPreferences p = a.getSharedPreferences("home", MODE_PRIVATE);
        final boolean auto = p.getBoolean("auto_hdmi", true), boot = p.getBoolean("boot_hdmi", false),
                air = p.getBoolean("airplay_auto", true);
        final int saver = p.getInt("saver_min", 5);
        List<String> items = Arrays.asList(
                (auto ? "✓ " : "　 ") + "HDMI 有信号时自动切换",
                (boot ? "✓ " : "　 ") + "开机时切到已连接的 HDMI",
                (air ? "✓ " : "　 ") + "AirPlay 接收端保持开启",
                "屏保：" + (saver == 0 ? "关闭" : "闲置 " + saver + " 分钟后"),
                "天气城市：" + Weather.city(a),
                "壁纸…",
                "立即启动屏保",
                "ADB 状态：" + Adb.get(a).status);
        dialog(a, "桌面设置", items, which -> {
            switch (which) {
                case 0: p.edit().putBoolean("auto_hdmi", !auto).apply(); break;
                case 1: p.edit().putBoolean("boot_hdmi", !boot).apply(); break;
                case 2: p.edit().putBoolean("airplay_auto", !air).apply(); break;
                case 3: {
                    int i = 0;
                    for (int k = 0; k < SAVER_STEPS.length; k++) if (SAVER_STEPS[k] == saver) i = k;
                    p.edit().putInt("saver_min", SAVER_STEPS[(i + 1) % SAVER_STEPS.length]).apply();
                    break;
                }
                case 4: {
                    final List<String> cs = new ArrayList<>();
                    cs.add("自动");
                    for (String[] c : Weather.CITIES) cs.add(c[0]);
                    dialog(a, "天气城市", cs, w -> {
                        p.edit().putString("city", cs.get(w)).apply();
                        Weather.refresh(a, true, weatherChanged);
                        settings(a, weatherChanged);
                    });
                    return;
                }
                case 5: wallSettings(a); return;
                case 6: a.startActivity(new Intent(a, SaverActivity.class)); return;
                default: return;
            }
            settings(a, weatherChanged);
        });
    }

    interface Pick { void on(int which); }

    private void dialog(String title, List<String> items, Pick pick) { dialog(this, title, items, pick); }

    static void dialog(Activity a, String title, List<String> items, final Pick pick) {
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setItems(items.toArray(new String[0]), (d, w) -> pick.on(w))
                .show();
    }

    // ---------------------------------------------------------------- 焦点与滚动

    private void focusDock(int i) {
        if (dockTiles.isEmpty()) return;
        dockTiles.get(Math.min(i, dockTiles.size() - 1)).requestFocus();
    }

    private void onFocusMoved(View v) {
        if (v == null) return;
        boolean inGrid = false;
        float ty = 0;
        if (v.getParent() instanceof LinearLayout && v.getParent() != dockRow && ((View) v.getParent()).getParent() == content) {
            View rowV = (View) v.getParent();
            inGrid = true;
            ty = 330 * u - (content.getTop() + rowV.getTop());
        }
        content.animate().translationY(ty).setDuration(320).start();
        float a = inGrid ? 0f : 1f;
        if (dockRow != null) dockRow.animate().alpha(a).setDuration(250).start();
        card.animate().alpha(a).setDuration(250).start();
        card.setFocusable(!inGrid && card.getVisibility() == View.VISIBLE);
        fname.animate().alpha(a).setDuration(200).start();
        hint.animate().alpha(a).setDuration(200).start();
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
                lyrics.setData(null, "授权后这里会显示正在播放的歌曲和实时歌词");
            } else {
                card.setVisibility(View.GONE);
            }
            return;
        }
        if (card.getVisibility() != View.VISIBLE) { card.setVisibility(View.VISIBLE); card.setFocusable(true); }
        mSrc.setText(appLabel(n.pkg) + " · " + (n.state == 2 ? "已暂停" : n.state == 3 ? "正在播放" : "正在缓冲…"));
        mTitle.setText(n.title);
        mArtist.setText(n.artist);
    }

    @Override
    public void onSong(Music.Song s) {
        song = s;
        if (s == null) { lyrics.setData(null, "正在获取歌词…"); mCover.setImageDrawable(null); return; }
        mCover.setImageBitmap(s.cover);
        lyrics.setData(s.lines, s.failed ? "正在获取歌词…" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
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
            Weather.refresh(MainActivity.this, false, () -> Weather.show(MainActivity.this, weather, px(26)));
            ui.postDelayed(this, 500);
        }
    };

    static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }
}
