package tv.tianyi.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 后台监视 HDMI 信号：某个 HDMI 口从「无信号/待机」变为「已连接」时自动切换过去。
 * 开机时若有 HDMI 已连接，也会切换（可在设置里关闭）。所有状态变化记录到 hdmi.log 便于排查。
 */
public class WatchService extends Service {
    private final Handler h = new Handler(Looper.getMainLooper());
    private TvInputManager tim;
    private final Map<String, Integer> last = new HashMap<>();
    private String lastExt = null;
    private long started;
    private android.os.Handler bg;
    private long lastAirplayCheck;

    /**
     * 闲置检测：读取系统「最后一次用户操作」距今多久；超过设定分钟数、且没有应用持有屏幕常亮锁
     * （播视频时会持有）、前台也不是 HDMI/电视画面或投屏时，启动屏保。
     */
    private final Runnable idle = new Runnable() {
        @Override public void run() {
            try { checkIdle(); } catch (Exception ignored) { }
            try { keepAirplay(); } catch (Exception ignored) { }
            bg.postDelayed(this, 20_000);
        }
    };

    private static final java.util.regex.Pattern AGO = java.util.regex.Pattern.compile("mLastUserActivityTime=\\d+ \\((\\d+) ms ago\\)");

    private void checkIdle() throws Exception {
        int min = prefs().getInt("saver_min", 5);
        if (min <= 0 || SaverActivity.showing) return;
        String out = Adb.get(this).shell("dumpsys power | grep -E 'mLastUserActivityTime=|_WAKE_LOCK'; dumpsys activity activities | grep mResumedActivity");
        java.util.regex.Matcher m = AGO.matcher(out);
        if (!m.find()) return;
        long ago = Long.parseLong(m.group(1));
        if (ago < min * 60_000L) return;
        if (out.contains("SCREEN_BRIGHT_WAKE_LOCK") || out.contains("SCREEN_DIM_WAKE_LOCK") || out.contains("FULL_WAKE_LOCK")) return;
        for (String skip : new String[]{"com.cvte.tv.sharp.livetv", "io.github.besliky.airplaytv", "com.sharp.fxc.fxcscreensaver",
                "org.smarttube", "com.xiaodianshi.tv.yst", "tv.tianyi.home/.SaverActivity", "UsbDebuggingActivity"}) {
            if (out.contains(skip)) return;
        }
        startActivity(new Intent(this, SaverActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    /** 开机后若系统时间不对（年份过早）或关闭了网络时间，重新打开网络对时。时间错误会导致歌词、天气的 HTTPS 请求失败。 */
    private void fixTime() {
        try {
            int year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
            String auto = android.provider.Settings.Global.getString(getContentResolver(), "auto_time");
            if (year < 2024 || !"1".equals(auto)) {
                log("fix time: year=" + year + " auto_time=" + auto);
                Adb.get(this).shell("settings put global auto_time 1; settings put global auto_time_zone 1");
            }
        } catch (Exception ignored) { }
    }

    /**
     * AirPlay 接收端保活。它自带开机自启（后台服务，不弹界面），所以开机后 5 分钟内不干预；
     * 之后若它确实没在运行（被系统回收等），才通过打开它的界面拉起，并在 1.5 秒后立即回到原来的界面。
     */
    private void keepAirplay() throws Exception {
        if (android.os.SystemClock.elapsedRealtime() < 5 * 60_000L) return;
        if (System.currentTimeMillis() - lastAirplayCheck < 120_000) return;
        lastAirplayCheck = System.currentTimeMillis();
        if (!prefs().getBoolean("airplay_auto", true)) return;
        Adb adb = Adb.get(this);
        if (!adb.shell("pidof io.github.besliky.airplaytv").trim().isEmpty()) return;
        String fg = adb.shell("dumpsys activity activities | grep mResumedActivity");
        if (!fg.contains("tv.tianyi.home/.MainActivity")) return;   // 只在停留在桌面时拉起，避免打断正在用的应用
        log("airplay not running, relaunch");
        adb.shell("am start -n io.github.besliky.airplaytv/.ui.MainActivity && sleep 1.5 && am start -n tv.tianyi.home/.MainActivity");
    }

    private final TvInputManager.TvInputCallback cb = new TvInputManager.TvInputCallback() {
        @Override public void onInputStateChanged(String id, int state) { onState(id, state, "callback"); }
        @Override public void onInputAdded(String id) {
            // HDMI-CEC 设备开机上线时，系统会为它新增一个输入源（如 .../HDMI100004）
            int p = port(id);
            log("input added " + id);
            if (p == 1 || p == 3) trigger(p, "cec-added");
        }
    };

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            check("poll");
            h.postDelayed(this, 2000);
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        started = System.currentTimeMillis();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("watch", "HDMI 监视", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "watch").setContentTitle("天依桌面").setContentText("HDMI 自动切换已开启")
                .setSmallIcon(android.R.drawable.ic_menu_view).build();
        startForeground(1, n);
        tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (tim != null) tim.registerCallback(cb, h);
        check("init");
        h.postDelayed(poll, 2000);
        android.os.HandlerThread t = new android.os.HandlerThread("idle");
        t.start();
        bg = new android.os.Handler(t.getLooper());
        bg.postDelayed(idle, 15_000);
        bg.post(this::fixTime);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && i.getBooleanExtra("boot", false)) {
            h.postDelayed(() -> bootSwitch(), 8000);
        }
        return START_STICKY;
    }

    private SharedPreferences prefs() { return getSharedPreferences("home", MODE_PRIVATE); }

    static int port(String id) {
        String s = id.toLowerCase(Locale.ROOT);
        for (int p = 1; p <= 4; p++) if (s.contains("hdmi" + p)) return p;
        return 0;
    }

    private void check(String why) {
        if (tim != null) {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (port(info.getId()) == 0) continue;
                onState(info.getId(), tim.getInputState(info.getId()), why);
            }
        }
        String ext = readExt();
        if (ext != null && !ext.equals(lastExt)) {
            log("extcon hdmiin " + lastExt + " -> " + ext + " (" + why + ")");
            lastExt = ext;
        }
    }

    private void onState(String id, int state, String why) {
        int p = port(id);
        if (p == 0 || p == 2) return;   // HDMI 2 是音响（ARC），不参与自动切换
        Integer prev = last.put(id, state);
        if (prev != null && prev == state) return;
        log("HDMI" + p + " state " + prev + " -> " + state + " (" + why + ") src=" + Hdmi.currentSource());
        boolean becameConnected = prev != null && prev != TvInputManager.INPUT_STATE_CONNECTED
                && state == TvInputManager.INPUT_STATE_CONNECTED;
        if (becameConnected) trigger(p, why);
    }

    private final long[] lastTrigger = new long[5];

    /** 某个 HDMI 口有新信号：若当前没在看这个口的画面，就切过去（同一口 10 秒内只触发一次）。 */
    private void trigger(final int p, final String why) {
        if (!prefs().getBoolean("auto_hdmi", true)) return;
        long now = System.currentTimeMillis();
        if (now - lastTrigger[p] < 10_000) return;
        lastTrigger[p] = now;
        bg.post(() -> {
            String fgAct = "";
            try { fgAct = Adb.get(this).shell("dumpsys activity activities | grep mResumedActivity"); } catch (Exception ignored) { }
            boolean watching = fgAct.contains("com.cvte.tv.sharp.livetv") && ("HDMI" + p).equalsIgnoreCase(Hdmi.currentSource());
            log("trigger HDMI" + p + " (" + why + ") watching=" + watching);
            if (!watching) Hdmi.switchTo(this, p, true);
        });
    }

    private void bootSwitch() {
        if (!prefs().getBoolean("boot_hdmi", false) || tim == null) return;
        for (TvInputInfo info : tim.getTvInputList()) {
            int p = port(info.getId());
            if (p > 0 && p != 2 && tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) {
                log("boot switch -> HDMI" + p);
                Hdmi.switchTo(this, p, true);
                return;
            }
        }
    }

    private static String readExt() {
        try (BufferedReader r = new BufferedReader(new FileReader("/sys/class/extcon/hdmiin/state"))) {
            return r.readLine();
        } catch (Exception e) {
            return null;
        }
    }

    private void log(String s) {
        try {
            File dir = getExternalFilesDir(null);
            File f = new File(dir != null ? dir : getFilesDir(), "hdmi.log");
            if (f.length() > 200_000) f.delete();
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) + " " + s + "\n");
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onDestroy() {
        if (tim != null) tim.unregisterCallback(cb);
        h.removeCallbacksAndMessages(null);
        if (bg != null) { bg.removeCallbacksAndMessages(null); bg.getLooper().quit(); }
        super.onDestroy();
    }
}
