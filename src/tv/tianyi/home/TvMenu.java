package tv.tianyi.home;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 自绘弹窗（替代安卓自带对话框），规范见设计稿 05：
 * 遮罩黑 40%；弹窗 #1E1E1E 80% · r32 · 描边白 18%；列表行高 72（设置 76）· r20 · 图标 32 · 文字 26/500；
 * 焦点行白底 #121212 · 放大 1.04；当前项天依蓝底；卸载等危险项 #FF6B6B。
 */
public final class TvMenu {
    public interface Action { void run(); }

    public static final class Row {
        int icon;
        Drawable iconDrawable;
        String label, value;
        boolean chevron, danger, current;
        Boolean toggle;
        Action action;

        public Row(int icon, String label, Action a) { this.icon = icon; this.label = label; this.action = a; }
        public Row value(String v) { value = v; return this; }
        public Row chevron() { chevron = true; return this; }
        public Row danger() { danger = true; return this; }
        public Row current(boolean b) { current = b; return this; }
        public Row toggle(boolean on) { toggle = on; return this; }
        public Row iconDrawable(Drawable d) { iconDrawable = d; return this; }
    }

    private final Activity a;
    private final FrameLayout overlay;
    private final LinearLayout box;
    private View firstFocus;
    private boolean closeKeyDown;

    private TvMenu(Activity a, float width, float pad) {
        this.a = a;
        overlay = new FrameLayout(a);
        overlay.setBackgroundColor(0x66000000);
        overlay.setClickable(true);
        overlay.setFocusable(false);
        overlay.setOnClickListener(v -> dismiss());
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(pad), px(pad), px(pad), px(pad));
        box.setBackground(Ui.glass(a, 0xCC1E1E1E, 32));
        box.setElevation(px(40));
        box.setClipToPadding(false);
        box.setClipChildren(false);
        box.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(width), -2, Gravity.CENTER);
        overlay.addView(box, lp);
        overlay.setFocusableInTouchMode(false);
        box.setOnKeyListener(null);
    }

    private int px(float v) { return Ui.px(a, v); }

    // ---------------------------------------------------------------- 构造方式

    /** 列表菜单：可带头部（应用图标 + 名称）或标题。 */
    public static TvMenu list(Activity a, String title, Drawable headIcon, List<Row> rows, boolean settingsStyle) {
        TvMenu m = new TvMenu(a, settingsStyle ? 760 : 560, settingsStyle ? 32 : 24);
        m.header(title, headIcon, settingsStyle);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        list.setPadding(m.px(8), 0, m.px(8), 0);
        for (Row r : rows) m.addRow(list, r, settingsStyle ? 76 : 72);
        m.addScrolling(list, 760);
        return m;
    }

    /** 缩略图网格（更换海报）：宽 1176 · 每行 4 · 缩略图 256×144 · r16 · 间距 24。 */
    public interface ThumbLoader { void load(int index, ImageView into); }

    public static TvMenu grid(Activity a, String title, String subtitle, int count, int currentIndex,
                              ThumbLoader loader, final Pick pick) {
        TvMenu m = new TvMenu(a, 1176, 40);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        TextView t = Ui.text(a, 36, 600, Color.WHITE);
        t.setText(title);
        head.addView(t);
        if (subtitle != null) {
            TextView s = Ui.text(a, 26, 500, Ui.white(60));
            s.setText(subtitle);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
            sl.leftMargin = m.px(16);
            head.addView(s, sl);
        }
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.bottomMargin = m.px(28);
        m.box.addView(head, hl);

        GridLayout g = new GridLayout(a);
        g.setColumnCount(4);
        g.setClipChildren(false);
        g.setClipToPadding(false);
        g.setPadding(m.px(12), m.px(12), m.px(12), m.px(12));
        for (int i = 0; i <= count; i++) {
            final int idx = i - 1;   // -1 = 恢复默认
            FrameLayout cell = new FrameLayout(a);
            cell.setFocusable(true);
            cell.setClipToOutline(false);
            FrameLayout inner = new FrameLayout(a);
            inner.setBackground(Ui.solid(a, Ui.white(12), 16));
            Ui.round(inner, 16);
            cell.addView(inner, new FrameLayout.LayoutParams(-1, -1));
            if (idx < 0) {
                LinearLayout col = new LinearLayout(a);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setGravity(Gravity.CENTER);
                col.addView(Ui.icon(a, R.drawable.ic_restart_alt, Color.WHITE), new LinearLayout.LayoutParams(m.px(40), m.px(40)));
                TextView l = Ui.text(a, 24, 500, Color.WHITE);
                l.setText("恢复默认");
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
                ll.topMargin = m.px(10);
                col.addView(l, ll);
                inner.addView(col, new FrameLayout.LayoutParams(-1, -1));
            } else {
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                inner.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                loader.load(idx, iv);
            }
            final View ring = new View(a);
            GradientDrawable rg = new GradientDrawable();
            rg.setCornerRadius(16 * Ui.u(a));
            boolean cur = idx == currentIndex;
            rg.setStroke(m.px(cur ? 3 : 6), cur ? Ui.BLUE : Color.WHITE);
            ring.setBackground(rg);
            ring.setVisibility(cur ? View.VISIBLE : View.INVISIBLE);
            cell.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            if (cur) {
                FrameLayout badge = new FrameLayout(a);
                badge.setBackground(Ui.solid(a, Ui.BLUE, 18));
                badge.addView(Ui.icon(a, R.drawable.ic_check, Ui.ON_BLUE), new FrameLayout.LayoutParams(m.px(26), m.px(26), Gravity.CENTER));
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(m.px(36), m.px(36), Gravity.TOP | Gravity.END);
                bl.topMargin = bl.rightMargin = m.px(10);
                cell.addView(badge, bl);
            }
            final boolean isCur = cur;
            cell.setOnFocusChangeListener((v, has) -> {
                GradientDrawable d = (GradientDrawable) ring.getBackground();
                d.setStroke(m.px(has ? 6 : 3), has ? Color.WHITE : Ui.BLUE);
                ring.setVisibility(has || isCur ? View.VISIBLE : View.INVISIBLE);
                Ui.scale(v, has ? 1.05f : 1f, has ? 8 * Ui.u(a) : 0);
            });
            cell.setOnClickListener(v -> { m.dismiss(); pick.on(idx); });
            GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
            gp.width = m.px(256);
            gp.height = m.px(144);
            gp.setMargins(0, 0, (i % 4 == 3) ? 0 : m.px(24), m.px(24));
            g.addView(cell, gp);
            if (i == 0 && currentIndex < 0) m.firstFocus = cell;
            if (idx == currentIndex && currentIndex >= 0) m.firstFocus = cell;
        }
        m.addScrolling(g, 860);
        return m;
    }

    public interface Pick { void on(int index); }

    // ---------------------------------------------------------------- 组件

    private void header(String title, Drawable icon, boolean settingsStyle) {
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(8), px(settingsStyle ? 0 : 8), px(8), 0);
        if (icon != null) {
            ImageView iv = new ImageView(a);
            iv.setImageDrawable(icon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.round(iv, 18);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(64), px(64));
            il.rightMargin = px(20);
            head.addView(iv, il);
        }
        TextView t = Ui.text(a, settingsStyle ? 36 : 32, 600, Color.WHITE);
        t.setText(title);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.bottomMargin = px(settingsStyle ? 28 : 20);
        box.addView(head, hl);
    }

    private void addScrolling(View content, float maxH) {
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.setFillViewport(false);
        sv.addView(content);
        box.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        content.measure(View.MeasureSpec.makeMeasureSpec(px(1176), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
        if (content.getMeasuredHeight() > px(maxH)) sv.getLayoutParams().height = px(maxH);
    }

    private void addRow(LinearLayout list, final Row r, float h) {
        final LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(24), 0, px(24), 0);
        row.setFocusable(true);
        final int baseColor = r.current ? Ui.BLUE : 0x00000000;
        final GradientDrawable bg = Ui.solid(a, baseColor, 20);
        row.setBackground(bg);
        final int fg = r.danger ? Ui.DANGER : r.current ? Ui.ON_BLUE : Color.WHITE;
        final ImageView iv = r.iconDrawable != null ? new ImageView(a) : (r.icon != 0 ? Ui.icon(a, r.icon, fg) : null);
        if (iv != null) {
            if (r.iconDrawable != null) { iv.setImageDrawable(r.iconDrawable); Ui.round(iv, 10); }
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(px(32), px(32));
            il.rightMargin = px(20);
            row.addView(iv, il);
        }
        final TextView label = Ui.text(a, 26, 500, fg);
        label.setText(r.label);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView value = r.value != null ? Ui.text(a, 24, 400, r.current ? Ui.ON_BLUE : Ui.white(60)) : null;
        if (value != null) {
            value.setText(r.value);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-2, -2);
            vl.leftMargin = px(16);
            row.addView(value, vl);
        }
        final ImageView chev = r.chevron ? Ui.icon(a, R.drawable.ic_chevron_right, Ui.white(60)) : null;
        if (chev != null) {
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(28), px(28));
            cl.leftMargin = px(8);
            row.addView(chev, cl);
        }
        final Switch sw = r.toggle != null ? new Switch(r.toggle) : null;
        if (sw != null) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(px(64), px(36));
            sl.leftMargin = px(16);
            row.addView(sw.view, sl);
        }
        row.setOnFocusChangeListener((v, has) -> {
            bg.setColor(has ? Color.WHITE : baseColor);
            int c = has ? (r.danger ? Ui.DANGER : Ui.INK) : fg;
            label.setTextColor(c);
            if (iv != null && r.iconDrawable == null) iv.setImageTintList(ColorStateList.valueOf(c));
            if (value != null) value.setTextColor(has ? 0x99121212 : r.current ? Ui.ON_BLUE : Ui.white(60));
            if (chev != null) chev.setImageTintList(ColorStateList.valueOf(has ? 0x99121212 : Ui.white(60)));
            if (sw != null) sw.focus(has);
            Ui.scale(v, has ? 1.02f : 1f, 0);
        });
        row.setOnClickListener(v -> {
            if (sw != null) { sw.set(!sw.on); if (r.action != null) r.action.run(); return; }
            dismiss();
            if (r.action != null) r.action.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(h));
        lp.bottomMargin = px(6);
        list.addView(row, lp);
        if (firstFocus == null) firstFocus = row;
    }

    /** 开关 64×36 · 滑块 28 · 开 #66CCFF · 关 白 22%。 */
    private final class Switch {
        final FrameLayout view = new FrameLayout(a);
        final View knob = new View(a);
        final GradientDrawable track = Ui.solid(a, 0, 18);
        boolean on, focused;
        Switch(boolean on) {
            this.on = on;
            view.setBackground(track);
            GradientDrawable k = new GradientDrawable();
            k.setShape(GradientDrawable.OVAL);
            k.setColor(Color.WHITE);
            knob.setBackground(k);
            knob.setElevation(px(2));
            view.addView(knob, new FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER_VERTICAL));
            apply(false);
        }
        void set(boolean b) { on = b; apply(true); }
        void focus(boolean f) { focused = f; apply(false); }
        void apply(boolean anim) {
            track.setColor(on ? Ui.BLUE : focused ? 0x38121212 : Ui.white(22));
            float x = on ? px(64 - 28 - 4) : px(4);
            if (anim) knob.animate().translationX(x).setDuration(180).setInterpolator(Ui.EASE).start();
            else knob.setTranslationX(x);
        }
    }

    // ---------------------------------------------------------------- 显示

    public TvMenu show() {
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        // 打开：仅淡入 + 轻微放大（0.98 → 1），150ms
        overlay.setAlpha(0f);
        box.setScaleX(0.98f);
        box.setScaleY(0.98f);
        overlay.animate().alpha(1f).setDuration(150).setInterpolator(Ui.EASE).start();
        box.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(Ui.EASE).start();
        overlay.setFocusable(true);
        overlay.setOnKeyListener((v, code, ev) -> {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
                if (ev.getAction() == KeyEvent.ACTION_UP) dismiss();
                return true;
            }
            return false;
        });
        attachBack(box);
        if (firstFocus != null) firstFocus.post(() -> firstFocus.requestFocus());
        open.add(this);
        return this;
    }

    /** 让弹窗里所有可聚焦元素都能用返回键关闭弹窗。 */
    private void attachBack(View v) {
        if (v.isFocusable()) {
            View.OnKeyListener prev = null;
            v.setOnKeyListener((x, code, ev) -> {
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
                    // 只响应在弹窗里按下的键：打开弹窗的那次菜单键松开时不能把它关掉
                    if (ev.getAction() == KeyEvent.ACTION_DOWN) closeKeyDown = true;
                    else if (ev.getAction() == KeyEvent.ACTION_UP && closeKeyDown) dismiss();
                    return true;
                }
                return false;
            });
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) attachBack(g.getChildAt(i));
        }
    }

    private static final List<TvMenu> open = new ArrayList<>();

    public static boolean anyOpen() { return !open.isEmpty(); }

    public void dismiss() {
        open.remove(this);
        final ViewGroup root = (ViewGroup) overlay.getParent();
        if (root == null) return;
        overlay.animate().alpha(0f).setDuration(120).withEndAction(() -> root.removeView(overlay)).start();
    }

    /** 列表行用的应用图标缩略图（缩放到合适尺寸）。 */
    public static Drawable bitmapDrawable(Activity a, Bitmap b) {
        return new android.graphics.drawable.BitmapDrawable(a.getResources(), b);
    }
}
