package tv.tianyi.home;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 全屏歌词（设计稿 03）：背景为封面放大模糊 + 黑 50%；封面 500 r32 · 左 144 上 171；
 * 歌名 48/700、歌手 30（72%）；进度条宽 500 高 8；歌词栏左 784 右 96，当前句 68/700，其余 44/500 按 55/32/18% 渐隐。
 */
public class LyricsActivity extends Activity implements MusicMonitor.Listener {
    private float u;
    private ImageView bg, cover;
    private TextView title, artist, cur, dur;
    private MainActivity.Bar bar;
    private LyricsView lyrics;
    private Music.Now now;
    private Music.Song song;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        u = Ui.u(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        bg = new ImageView(this);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        View dim = new View(this);
        dim.setBackgroundColor(0x80000000);
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF9BE8DC, Ui.BLUE, 0xFFF7BFDC}));
        Ui.round(cover, 32);
        cover.setElevation(px(40));
        root.addView(cover, at(144, 171, 500, 500));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        title = Ui.text(this, 48, 700, Color.WHITE);
        artist = Ui.text(this, 30, 500, Ui.white(72));
        info.addView(title, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.topMargin = px(6);
        info.addView(artist, al);
        bar = new MainActivity.Bar(this);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, px(8));
        bp.topMargin = px(32);
        info.addView(bar, bp);
        LinearLayout times = new LinearLayout(this);
        cur = Ui.text(this, 24, 400, Ui.white(72));
        dur = Ui.text(this, 24, 400, Ui.white(72));
        dur.setGravity(Gravity.END);
        times.addView(cur, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(dur, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = px(12);
        info.addView(times, tl);
        root.addView(info, at(144, 171 + 500 + 44, 500, -2));

        lyrics = new LyricsView(this, new LyricsView.Style().sizes(68, 44, 32).gap(30).fade(55, 32, 18).maxLines(3).edge(0.22f));
        root.addView(lyrics, at(784, 40, 1920 - 784 - 96, 1000));
        ui.post(tick);
    }

    private int px(float v) { return Math.round(v * u); }

    private FrameLayout.LayoutParams at(float x, float y, float w, float h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w < 0 ? (int) w : px(w), h < 0 ? (int) h : px(h));
        lp.leftMargin = px(x);
        lp.topMargin = px(y);
        return lp;
    }

    @Override protected void onResume() { super.onResume(); MusicMonitor.get(this).add(this); }

    @Override protected void onPause() { super.onPause(); MusicMonitor.get(this).remove(this); }

    @Override protected void onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy(); }

    @Override
    public void onNow(Music.Now n, String status) {
        if (n == null) { title.setText(""); artist.setText(""); return; }
        now = n;
        lyrics.setNow(n);
        title.setText(n.title);
        artist.setText(n.artist);
    }

    @Override
    public void onSong(Music.Song s) {
        song = s;
        if (s == null) { lyrics.setData(null, ""); return; }
        cover.setImageBitmap(s.cover);
        if (s.cover != null) bg.setImageBitmap(blur(s.cover));
        lyrics.setData(s.lines, s.failed ? "" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
    }

    /** 模糊：多级缩小再放大，近似大半径高斯模糊。 */
    static Bitmap blur(Bitmap b) {
        Bitmap s1 = Bitmap.createScaledBitmap(b, 24, 24, true);
        Bitmap s2 = Bitmap.createScaledBitmap(s1, 8, 8, true);
        Bitmap s3 = Bitmap.createScaledBitmap(s2, 24, 24, true);
        return Bitmap.createScaledBitmap(s3, 192, 108, true);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (now != null) {
                long pos = now.positionNow(), d = song != null ? song.duration : 0;
                cur.setText(MainActivity.fmt(pos));
                dur.setText(d > 0 ? MainActivity.fmt(d) : "");
                bar.frac = d > 0 ? pos / (float) d : 0;
                bar.invalidate();
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    public boolean onKeyDown(int code, KeyEvent ev) {
        MusicMonitor m = MusicMonitor.get(this);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: m.media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: m.media(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: m.media(KeyEvent.KEYCODE_MEDIA_NEXT); return true;
            default: return super.onKeyDown(code, ev);
        }
    }
}
