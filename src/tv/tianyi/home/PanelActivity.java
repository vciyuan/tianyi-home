package tv.tianyi.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 快捷面板（设计稿 02）：左右 72 · 下 40 · r40 · 内边距 32/36 · #121212 58% 玻璃 · 无全屏遮罩；
 * 最近使用胶囊（高 64 · r32 · 图标 40 r12）、信号源胶囊（状态点 12）、快捷操作格（156×116 · r24 · 图标 36 · 名称 22）。
 * 默认填充白 12%；焦点白底 #121212 · 放大 1.05；当前信号源天依蓝底。浮出 250ms 上移 48 + 淡入。
 */
public class PanelActivity extends Activity {
    private float u;
    private LinearLayout panel, recentRow, srcRow, actRow;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<View> skeletons = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = Ui.u(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(v -> finish());
        setContentView(root);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(36), px(32), px(36), px(32));
        panel.setBackground(Ui.glass(this, 0x94121212, 40));
        panel.setElevation(px(32));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);

        recentRow = section("最近使用", true);
        srcRow = section("信号源", false);
        actRow = section("快捷操作", false);

        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        pl.leftMargin = pl.rightMargin = px(72);
        pl.bottomMargin = px(40);
        root.addView(panel, pl);

        addSkeletons();
        buildSources();
        buildActions();
        new Thread(this::loadRecents).start();

        panel.setAlpha(0f);
        panel.setTranslationY(px(48));
        panel.animate().alpha(1f).translationY(0).setDuration(250).setInterpolator(Ui.EASE).start();
    }

    private int px(float v) { return Math.round(v * u); }

    private LinearLayout section(String title, boolean first) {
        TextView t = Ui.text(this, 24, 500, Ui.white(60));
        t.setText(title);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = first ? 0 : px(24);
        tl.leftMargin = px(4);
        panel.addView(t, tl);
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setPadding(px(4), px(12), px(4), px(4));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        sv.addView(row);
        panel.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** 胶囊：最近使用 / 信号源。 */
    private View pill(LinearLayout row, Drawable appIcon, int glyph, String label, int dot, boolean current, Runnable action) {
        final LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(appIcon != null ? 12 : 24), 0, px(28), 0);
        v.setFocusable(true);
        final int base = current ? Ui.BLUE : Ui.white(12);
        final int fg = current ? Ui.ON_BLUE : Color.WHITE;
        final GradientDrawable bg = Ui.solid(this, base, 32);
        v.setBackground(bg);
        final ImageView gv;
        if (appIcon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(appIcon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.round(iv, 12);
            v.addView(iv, new LinearLayout.LayoutParams(px(40), px(40)));
            gv = null;
        } else {
            gv = Ui.icon(this, glyph, fg);
            v.addView(gv, new LinearLayout.LayoutParams(px(28), px(28)));
        }
        final TextView t = Ui.text(this, 24, 500, fg);
        t.setText(label);
        t.setMaxWidth(px(280));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.leftMargin = px(appIcon != null ? 16 : 12);
        v.addView(t, tl);
        if (dot != 0) {
            View d = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(dot);
            dg.setStroke(px(3), 0x29000000);
            d.setBackground(dg);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(14), px(14));
            dl.leftMargin = px(14);
            v.addView(d, dl);
        }
        v.setOnFocusChangeListener((x, has) -> {
            bg.setColor(has ? Color.WHITE : base);
            int c = has ? Ui.INK : fg;
            t.setTextColor(c);
            if (gv != null) gv.setImageTintList(ColorStateList.valueOf(c));
            Ui.scale(x, has ? 1.05f : 1f, has ? 16 * u : 0);
        });
        v.setOnClickListener(x -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(64));
        lp.rightMargin = px(16);
        row.addView(v, lp);
        return v;
    }

    /** 快捷操作格：156×116 · r24 · 图标 36 · 名称 22（取 24）。 */
    private View cell(int glyph, String label, Runnable action) {
        final LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setFocusable(true);
        final GradientDrawable bg = Ui.solid(this, Ui.white(12), 24);
        v.setBackground(bg);
        final ImageView iv = Ui.icon(this, glyph, Color.WHITE);
        v.addView(iv, new LinearLayout.LayoutParams(px(36), px(36)));
        final TextView t = Ui.text(this, 22, 500, Color.WHITE);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = px(12);
        tl.leftMargin = tl.rightMargin = px(6);
        v.addView(t, tl);
        v.setOnFocusChangeListener((x, has) -> {
            bg.setColor(has ? Color.WHITE : Ui.white(12));
            int c = has ? Ui.INK : Color.WHITE;
            t.setTextColor(c);
            iv.setImageTintList(ColorStateList.valueOf(c));
            Ui.scale(x, has ? 1.06f : 1f, has ? 16 * u : 0);
        });
        v.setOnClickListener(x -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(156), px(116));
        lp.rightMargin = px(16);
        actRow.addView(v, lp);
        return v;
    }

    /** 骨架：与胶囊同尺寸 · 底白 10% · 色块白 16% · 微光 1.2s 往复。 */
    private void addSkeletons() {
        int[] bars = {120, 96, 54, 96, 72};
        for (int w : bars) {
            LinearLayout sk = new LinearLayout(this);
            sk.setGravity(Gravity.CENTER_VERTICAL);
            sk.setPadding(px(12), 0, px(12), 0);
            sk.setBackground(Ui.solid(this, Ui.white(10), 32));
            View ic = new View(this);
            ic.setBackground(Ui.solid(this, Ui.white(16), 12));
            sk.addView(ic, new LinearLayout.LayoutParams(px(40), px(40)));
            View bar = new View(this);
            bar.setBackground(Ui.solid(this, Ui.white(16), 9));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(w), px(18));
            bl.leftMargin = px(14);
            sk.addView(bar, bl);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(94 + w), px(64));
            lp.rightMargin = px(16);
            recentRow.addView(sk, lp);
            skeletons.add(sk);
            ObjectAnimator a = ObjectAnimator.ofFloat(sk, "alpha", 1f, 0.5f);
            a.setDuration(600);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.start();
        }
    }

    private void buildSources() {
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        String cur = Hdmi.currentSource();
        boolean any = false;
        if (tim != null) {
            TreeMap<Integer, Integer> best = new TreeMap<>();
            for (TvInputInfo info : tim.getTvInputList()) {
                int p = WatchService.port(info.getId());
                if (p == 0 || p > 3 || p == 2) continue;   // HDMI 2 是音响（ARC）
                int st = tim.getInputState(info.getId());
                Integer old = best.get(p);
                if (old == null || st < old) best.put(p, st);
            }
            for (Map.Entry<Integer, Integer> en : best.entrySet()) {
                final int p = en.getKey();
                int st = en.getValue();
                int dot = st == TvInputManager.INPUT_STATE_CONNECTED ? Ui.OK
                        : st == TvInputManager.INPUT_STATE_CONNECTED_STANDBY ? Ui.WAIT : Ui.OFF;
                String label = "HDMI " + p + (p == 1 ? " · Switch 2" : "");
                pill(srcRow, null, R.drawable.ic_settings_input_hdmi, label, dot, ("HDMI" + p).equalsIgnoreCase(cur),
                        () -> { Hdmi.switchTo(this, p, false); finish(); });
                any = true;
            }
        }
        if (!any) for (int p = 1; p <= 3; p += 2) {
            final int fp = p;
            pill(srcRow, null, R.drawable.ic_settings_input_hdmi, "HDMI " + p, Ui.OFF, false, () -> { Hdmi.switchTo(this, fp, false); finish(); });
        }
    }

    private void buildActions() {
        MusicMonitor m = MusicMonitor.get(this);
        cell(R.drawable.ic_lyrics, "全屏歌词", () -> { startActivity(new Intent(this, LyricsActivity.class)); finish(); });
        cell(R.drawable.ic_play_pause, "播放/暂停", () -> m.media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        cell(R.drawable.ic_skip_next, "下一首", () -> m.media(KeyEvent.KEYCODE_MEDIA_NEXT));
        cell(R.drawable.ic_wallpaper, "下一张壁纸", () -> MainActivity.wallNext(false));
        cell(R.drawable.ic_hide_image, "不再显示这张", () -> MainActivity.wallNext(true));
        cell(R.drawable.ic_bedtime, "屏保", () -> { startActivity(new Intent(this, SaverActivity.class)); finish(); });
        cell(R.drawable.ic_home, "回到桌面", () -> {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
        cell(R.drawable.ic_apps, "应用菜单", () -> { finish(); ui.postDelayed(() -> KeyService.sendOriginalMenu(getApplicationContext()), 350); });
        cell(R.drawable.ic_tune, "桌面设置", () -> MainActivity.settings(this, null));
        cell(R.drawable.ic_settings, "系统设置", () -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.sharp.settings");
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
    }

    private static final Pattern REAL = Pattern.compile("realActivity=\\{?([\\w.]+)/");

    private void loadRecents() {
        Map<String, MainActivity.Entry> apps = MainActivity.scanApps(this);
        final List<MainActivity.Entry> out = new ArrayList<>();
        try {
            String dump = Adb.get(this).shell("dumpsys activity recents | grep realActivity=");
            Matcher mt = REAL.matcher(dump);
            while (mt.find() && out.size() < 8) {
                MainActivity.Entry e = apps.get(mt.group(1));
                if (e == null || out.contains(e)) continue;
                out.add(e);
            }
        } catch (Exception ignored) { }
        ui.post(() -> {
            for (View sk : skeletons) { sk.animate().cancel(); recentRow.removeView(sk); }
            skeletons.clear();
            if (out.isEmpty()) {
                TextView t = Ui.text(this, 24, 500, Ui.white(55));
                t.setText("暂无");
                t.setGravity(Gravity.CENTER_VERTICAL);
                recentRow.addView(t, new LinearLayout.LayoutParams(-2, px(64)));
                return;
            }
            View first = null;
            for (final MainActivity.Entry e : out) {
                View v = pill(recentRow, e.icon, 0, e.label, 0, false, () -> { startActivity(e.launch); finish(); });
                if (first == null) first = v;
            }
            if (!TvMenu.anyOpen()) first.requestFocus();
        });
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent ev) {
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        return super.onKeyDown(code, ev);
    }
}
