package tv.tianyi.home;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * 设计规范（天依桌面.dc.html）的公共样式：画布 1920 基准，所有数值按画布 px 传入。
 * 安卓 9 不支持背景实时模糊，玻璃用半透明深色 + 高光渐变 + 1px 白描边近似。
 */
public final class Ui {
    public static final int BLUE = 0xFF66CCFF;          // 天依蓝
    public static final int ON_BLUE = 0xFF06283A;       // 天依蓝底上的文字
    public static final int INK = 0xFF121212;           // 焦点白底上的文字
    public static final int OK = 0xFF4CAF50, WAIT = 0xFFFFA726, OFF = 0xFF9E9E9E, DANGER = 0xFFFF6B6B;
    public static final PathInterpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);

    public static float u(Context c) { init(c); return c.getResources().getDisplayMetrics().widthPixels / 1920f; }

    public static int px(Context c, float v) { return Math.round(v * u(c)); }

    /** 白色按百分比透明度。 */
    public static int white(int pct) { return Color.argb(Math.round(pct * 2.55f), 255, 255, 255); }

    /**
     * 磨砂玻璃：底色 base（含透明度）+ 135° 高光（白 10% → 0 → 5%）+ 内描边 1px 白 18%。
     */
    public static LayerDrawable glass(Context c, int base, float radius) {
        float r = radius * u(c);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(base);
        fill.setCornerRadius(r);
        GradientDrawable hi = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{white(10), 0x00FFFFFF, white(5)});
        hi.setCornerRadius(r);
        GradientDrawable line = new GradientDrawable();
        line.setColor(0);
        line.setCornerRadius(r);
        line.setStroke(Math.max(1, px(c, 1)), white(18));
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{fill, hi, line});
    }

    public static GradientDrawable solid(Context c, int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius * u(c));
        return g;
    }

    private static final java.util.Map<Integer, Typeface> FACES = new java.util.HashMap<>();
    private static android.content.res.AssetManager assets;

    public static void init(Context c) { if (assets == null) assets = c.getApplicationContext().getAssets(); }

    /**
     * 字重（200～700）：使用内置的思源黑体 / Noto Sans SC 可变字体（SIL OFL，与苹方观感接近、可自由分发），
     * 按 wght 轴取任意粗细；加载失败时退回系统字体。
     */
    public static Typeface weight(int w) {
        Typeface t = FACES.get(w);
        if (t != null) return t;
        try {
            if (assets != null) {
                t = new Typeface.Builder(assets, "fonts/NotoSansSC-VF.ttf")
                        .setFontVariationSettings("'wght' " + w).setWeight(w).build();
            }
        } catch (Exception ignored) { }
        if (t == null) t = Typeface.create(Typeface.SANS_SERIF, w >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        FACES.put(w, t);
        return t;
    }

    public static TextView text(Context c, float size, int weight, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u(c));
        t.setTypeface(weight(weight));
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** 文字投影 0 2 16 黑 40%（壁纸上的文字）。 */
    public static TextView shadow(TextView t) {
        float u = u(t.getContext());
        t.setShadowLayer(16 * u, 0, 2 * u, 0x66000000);
        return t;
    }

    public static ImageView icon(Context c, int res, int color) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(color));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    public static void round(View v, final float radiusCanvasPx) {
        final float r = radiusCanvasPx * u(v.getContext());
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), r); }
        });
        v.setClipToOutline(true);
    }

    /** 焦点缩放动画：180ms · cubic-bezier(.2,0,0,1)。 */
    public static void scale(View v, float s, float z) {
        v.animate().scaleX(s).scaleY(s).translationZ(z).setDuration(150).setInterpolator(EASE).start();
    }
}
