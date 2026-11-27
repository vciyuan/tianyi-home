package tv.tianyi.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** HDMI 信号源切换：调用夏普/CVTE 自带的「便捷信号源」服务。HDMI1~3 对应 1~3。 */
public final class Hdmi {
    public static String currentSource() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class).invoke(null, "sys.current.source.name");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 自绘提示（设计稿 06）：上 72 居中 · 高 72 · r36 · #1E1E1E 80% 玻璃 · 绿点 14 + 文字 26/500；
     * 下移 24 + 淡入 250ms，约 2.5 秒后淡出。不抢焦点。需要悬浮窗权限，没有时退回系统 Toast。
     */
    static void showToast(Context c, String msg) {
        try {
            final android.view.WindowManager wm = (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            final android.widget.LinearLayout v = new android.widget.LinearLayout(c);
            v.setGravity(android.view.Gravity.CENTER_VERTICAL);
            v.setPadding(Ui.px(c, 28), 0, Ui.px(c, 36), 0);
            v.setBackground(Ui.glass(c, 0xCC1E1E1E, 36));
            android.view.View dot = new android.view.View(c);
            android.graphics.drawable.GradientDrawable dg = new android.graphics.drawable.GradientDrawable();
            dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dg.setColor(Ui.OK);
            dot.setBackground(dg);
            v.addView(dot, new android.widget.LinearLayout.LayoutParams(Ui.px(c, 14), Ui.px(c, 14)));
            android.widget.TextView t = Ui.text(c, 26, 500, android.graphics.Color.WHITE);
            t.setText(msg);
            android.widget.LinearLayout.LayoutParams tl = new android.widget.LinearLayout.LayoutParams(-2, -2);
            tl.leftMargin = Ui.px(c, 16);
            v.addView(t, tl);
            android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                    -2, Ui.px(c, 72), android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
            lp.y = Ui.px(c, 72);
            wm.addView(v, lp);
            v.setAlpha(0f);
            v.setTranslationY(-Ui.px(c, 24));
            v.animate().alpha(1f).translationY(0).setDuration(250).setInterpolator(Ui.EASE).start();
            v.postDelayed(() -> v.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                try { wm.removeView(v); } catch (Exception ignored) { }
            }).start(), 2500);
        } catch (Exception e) {
            Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
        }
    }

    public static void switchTo(final Context ctx, final int port, final boolean toast) {
        final Context app = ctx.getApplicationContext();
        if (toast) {
            new Handler(Looper.getMainLooper()).post(() -> showToast(app, "检测到 HDMI " + port + " 有信号，正在切换…"));
        }
        new Thread(() -> {
            try {
                Adb.get(app).shell("setprop persist.convenient.source " + port
                        + "; am startservice -n com.cvte.tv.api.impl/com.cvte.tv.api.customers.sharp.SharpService --es key force");
            } catch (Exception e) {
                // ADB 不可用时退而求其次：直接启动服务，切到上次设置的便捷信号源
                try {
                    Intent i = new Intent();
                    i.setComponent(new ComponentName("com.cvte.tv.api.impl", "com.cvte.tv.api.customers.sharp.SharpService"));
                    i.putExtra("key", "force");
                    app.startService(i);
                } catch (Exception ignored) { }
            }
        }).start();
    }
}
