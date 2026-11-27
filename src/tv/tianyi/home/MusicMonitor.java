package tv.tianyi.home;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** 正在播放监听（全局单例）：桌面、全屏歌词、屏保共用同一份数据。 */
public final class MusicMonitor {
    public interface Listener {
        void onNow(Music.Now now, String status);
        void onSong(Music.Song song);
    }

    private static MusicMonitor inst;
    private final Context app;
    private final Handler bg, ui = new Handler(Looper.getMainLooper());
    private final List<Listener> ls = new CopyOnWriteArrayList<>();
    public volatile Music.Now now;
    public volatile Music.Song song;
    public volatile String status = "";
    private String songKey;
    private long lastSeen, failedAt;

    public static synchronized MusicMonitor get(Context c) {
        if (inst == null) inst = new MusicMonitor(c.getApplicationContext());
        return inst;
    }

    private MusicMonitor(Context c) {
        app = c;
        HandlerThread t = new HandlerThread("music");
        t.start();
        bg = new Handler(t.getLooper());
    }

    public void add(Listener l) {
        if (!ls.contains(l)) ls.add(l);
        l.onNow(now, status);
        l.onSong(song);
        bg.removeCallbacks(poll);
        bg.post(poll);
    }

    public void remove(Listener l) { ls.remove(l); }

    public void refreshSoon() {
        bg.removeCallbacks(poll);
        bg.postDelayed(poll, 400);
    }

    public void media(int code) {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        refreshSoon();
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            Adb adb = Adb.get(app);
            Music.Now n = null;
            try { n = Music.parse(adb.shell("dumpsys media_session")); } catch (Exception ignored) { }
            long t = SystemClock.elapsedRealtime();
            // 切歌、缓冲的瞬间可能读不到，12 秒内沿用上一次的信息
            if (n == null && now != null && t - lastSeen < 12000) n = now;
            else if (n != null) lastSeen = t;
            final Music.Now fn = n;
            final String st = adb.status;
            now = n;
            status = st;
            ui.post(() -> { for (Listener l : ls) l.onNow(fn, st); });
            // 上次取歌词失败（比如开机时间还没同步、网络未就绪），30 秒后重试
            if (n != null && song != null && song.failed && t - failedAt > 30_000) songKey = null;
            if (n != null && !n.key().equals(songKey)) {
                songKey = n.key();
                song = null;
                ui.post(() -> { for (Listener l : ls) l.onSong(null); });
                final String key = songKey;
                final Music.Song s = Music.find(adb, n);
                if (key.equals(songKey)) {
                    song = s;
                    if (s != null && s.failed) failedAt = SystemClock.elapsedRealtime();
                    ui.post(() -> { for (Listener l : ls) l.onSong(s); });
                }
            } else if (n == null) {
                songKey = null;
                song = null;
            }
            if (!ls.isEmpty()) bg.postDelayed(this, adb.connected() ? 1500 : 5000);
        }
    };
}
