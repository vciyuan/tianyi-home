package tv.tianyi.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 快捷面板（菜单键呼出，可浮在任何应用上）：
 * 最近使用的应用、HDMI 信号源（绿点=有信号）、常用操作。
 */
public class PanelActivity extends Activity {
    private float u;
    private LinearLayout recentRow, srcRow, actRow;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Map<String, MainActivity.Entry> apps;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(v -> finish());
        setContentView(root);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(40), px(30), px(40), px(30));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD91C1C24);
        bg.setCornerRadius(32 * u);
        bg.setStroke(Math.max(1, px(1.5f)), 0x33FFFFFF);
        panel.setBackground(bg);
        panel.setClipChildren(false);

        recentRow = section(panel, "最近使用");
        srcRow = section(panel, "信号源");
        actRow = section(panel, "快捷操作");

        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -2);
        pl.gravity = Gravity.BOTTOM;
        pl.leftMargin = pl.rightMargin = px(60);
        pl.bottomMargin = px(50);
        root.addView(panel, pl);

        addSkeletons();
        buildSources();
        buildActions();
        new Thread(this::loadRecents).start();
    }

    private int px(float v) { return Math.round(v * u); }

    private LinearLayout section(LinearLayout parent, String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22 * u);
        t.setTextColor(0x99FFFFFF);
        t.setPadding(px(8), px(8), 0, px(10));
        parent.addView(t);
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setPadding(px(8), px(10), px(8), px(14));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        sv.addView(row);
        parent.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** 一个可选中的胶囊按钮：图标/符号 + 文字 + 可选状态点。 */
    private View item(LinearLayout row, Drawable icon, int glyph, String label, int dot, boolean current, Runnable action) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(px(14), px(10), px(18), px(10));
        v.setFocusable(true);
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(20 * u);
        bg.setColor(current ? 0x4D66CCFF : 0x1FFFFFFF);
        v.setBackground(bg);
        if (icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(icon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            MainActivity.round(iv, 0.22f);
            v.addView(iv, new LinearLayout.LayoutParams(px(56), px(56)));
        }
        final ImageView gv = glyph != 0 && icon == null ? new ImageView(this) : null;
        if (gv != null) {
            gv.setImageResource(glyph);
            gv.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            gv.setPadding(px(10), px(10), px(10), px(10));
            v.addView(gv, new LinearLayout.LayoutParams(px(56), px(56)));
        }
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * u);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(px(240));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.leftMargin = px(12);
        v.addView(t, tl);
        if (dot != 0) {
            View d = new View(this);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(dot);
            d.setBackground(dg);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(14), px(14));
            dl.leftMargin = px(12);
            v.addView(d, dl);
        }
        v.setOnFocusChangeListener((x, has) -> {
            bg.setColor(has ? 0xF2FFFFFF : current ? 0x4D66CCFF : 0x1FFFFFFF);
            t.setTextColor(has ? 0xFF111111 : Color.WHITE);
            if (gv != null) gv.setImageTintList(android.content.res.ColorStateList.valueOf(has ? 0xFF111111 : Color.WHITE));
            x.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f).setDuration(150).start();
        });
        v.setOnClickListener(x -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(80));
        lp.rightMargin = px(14);
        row.addView(v, lp);
        return v;
    }

    private final List<View> skeletons = new ArrayList<>();

    /** 最近使用加载前的骨架占位，尺寸与真实条目一致，避免加载后布局跳动。 */
    private void addSkeletons() {
        int[] widths = {240, 200, 260, 220, 200};
        for (int w : widths) {
            View sk = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(20 * u);
            g.setColor(0x1FFFFFFF);
            sk.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(w), px(80));
            lp.rightMargin = px(14);
            recentRow.addView(sk, lp);
            skeletons.add(sk);
            android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(sk, "alpha", 1f, 0.45f);
            a.setDuration(700);
            a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            a.start();
        }
    }

    private void buildSources() {
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        String cur = Hdmi.currentSource();
        boolean any = false;
        if (tim != null) {
            List<TvInputInfo> list = new ArrayList<>(tim.getTvInputList());
            list.sort((a, c) -> Integer.compare(WatchService.port(a.getId()), WatchService.port(c.getId())));
            // 同一接口可能有多个输入（硬件口 + CEC 设备），合并为一个，取最好的状态
            java.util.TreeMap<Integer, Integer> best = new java.util.TreeMap<>();
            for (TvInputInfo info : list) {
                int p = WatchService.port(info.getId());
                if (p == 0 || p > 3 || p == 2) continue;   // HDMI 2 接的是音响（ARC），不作为信号源
                int st = tim.getInputState(info.getId());
                Integer old = best.get(p);
                if (old == null || st < old) best.put(p, st);
            }
            for (java.util.Map.Entry<Integer, Integer> en : best.entrySet()) {
                final int p = en.getKey();
                int st = en.getValue();
                int dot = st == TvInputManager.INPUT_STATE_CONNECTED ? 0xFF34C759
                        : st == TvInputManager.INPUT_STATE_CONNECTED_STANDBY ? 0xFFFFB020 : 0xFF6B6B70;
                String label = "HDMI " + p + (p == 1 ? " · Switch 2" : "");
                item(srcRow, null, R.drawable.ic_settings_input_hdmi, label, dot, ("HDMI" + p).equalsIgnoreCase(cur), () -> { Hdmi.switchTo(this, p, false); finish(); });
                any = true;
            }
        }
        if (!any) for (int p = 1; p <= 3; p += 2) {
            final int fp = p;
            item(srcRow, null, R.drawable.ic_settings_input_hdmi, "HDMI " + p, 0, false, () -> { Hdmi.switchTo(this, fp, false); finish(); });
        }
    }

    private void buildActions() {
        MusicMonitor m = MusicMonitor.get(this);
        item(actRow, null, R.drawable.ic_lyrics, "全屏歌词", 0, false, () -> { startActivity(new Intent(this, LyricsActivity.class)); finish(); });
        item(actRow, null, R.drawable.ic_play_pause, "播放/暂停", 0, false, () -> m.media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        item(actRow, null, R.drawable.ic_skip_next, "下一首", 0, false, () -> m.media(KeyEvent.KEYCODE_MEDIA_NEXT));
        item(actRow, null, R.drawable.ic_wallpaper, "下一张壁纸", 0, false, () -> MainActivity.wallNext(false));
        item(actRow, null, R.drawable.ic_hide_image, "不再显示这张", 0, false, () -> MainActivity.wallNext(true));
        item(actRow, null, R.drawable.ic_bedtime, "屏保", 0, false, () -> { startActivity(new Intent(this, SaverActivity.class)); finish(); });
        item(actRow, null, R.drawable.ic_home, "回到桌面", 0, false, () -> {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
        item(actRow, null, R.drawable.ic_menu, "应用菜单", 0, false, () -> { finish(); ui.postDelayed(() -> KeyService.sendOriginalMenu(getApplicationContext()), 350); });
        item(actRow, null, R.drawable.ic_tune, "桌面设置", 0, false, () -> MainActivity.settings(this, null));
        item(actRow, null, R.drawable.ic_settings, "系统设置", 0, false, () -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.sharp.settings");
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
        });
    }

    private static final Pattern REAL = Pattern.compile("realActivity=\\{?([\\w.]+)/");

    /** 通过 ADB 读取最近任务列表（新到旧），排除桌面和本应用。 */
    private void loadRecents() {
        apps = MainActivity.scanApps(this);
        final List<MainActivity.Entry> out = new ArrayList<>();
        try {
            String dump = Adb.get(this).shell("dumpsys activity recents | grep realActivity=");
            Matcher mt = REAL.matcher(dump);
            while (mt.find() && out.size() < 8) {
                String pkg = mt.group(1);
                MainActivity.Entry e = apps.get(pkg);
                if (e == null || out.contains(e) || pkg.equals("ca.dstudio.atvlauncher.free")) continue;
                out.add(e);
            }
        } catch (Exception ignored) { }
        ui.post(() -> {
            for (View sk : skeletons) { sk.animate().cancel(); recentRow.removeView(sk); }
            skeletons.clear();
            if (out.isEmpty()) {
                TextView t = new TextView(this);
                t.setText("暂无");
                t.setTextColor(0x80FFFFFF);
                t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22 * u);
                recentRow.addView(t, new LinearLayout.LayoutParams(-2, px(80)));
                return;
            }
            View first = null;
            for (MainActivity.Entry e : out) {
                View v = item(recentRow, e.icon, 0, e.label, 0, false, () -> { startActivity(e.launch); finish(); });
                if (first == null) first = v;
            }
            first.requestFocus();
        });
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent ev) {
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        return super.onKeyDown(code, ev);
    }
}
