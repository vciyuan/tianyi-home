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

    public static void switchTo(final Context ctx, final int port, final boolean toast) {
        final Context app = ctx.getApplicationContext();
        if (toast) {
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(app, "检测到 HDMI " + port + " 有信号，正在切换…", Toast.LENGTH_SHORT).show());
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
