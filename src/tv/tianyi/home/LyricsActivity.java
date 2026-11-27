package tv.tianyi.home;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 全屏歌词：左侧大封面与歌曲信息，右侧逐句滚动的大字歌词，背景为封面模糊。 */
public class LyricsActivity extends Activity implements MusicMonitor.Listener {
    private float u;
    private ImageView bg, cover;
    private TextView title, artist, state, cur, dur;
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
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        bg = new ImageView(this);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        View dim = new View(this);
        dim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xB3000000, 0x8C000000}));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF66CCFF, 0xFFFFD36E}));
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 24 * u); }
        });
        cover.setClipToOutline(true);
        cover.setElevation(30 * u);
        left.addView(cover, new LinearLayout.LayoutParams(px(500), px(500)));
        title = text(46, Color.WHITE, true);
        artist = text(28, 0xCCFFFFFF, false);
        state = text(20, 0x99FFFFFF, false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(px(500), -2);
        tp.topMargin = px(36);
        left.addView(title, tp);
        left.addView(artist, new LinearLayout.LayoutParams(px(500), -2));
        bar = new MainActivity.Bar(this);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(px(500), px(6));
        bp.topMargin = px(26);
        left.addView(bar, bp);
        LinearLayout times = new LinearLayout(this);
        cur = text(18, 0x99FFFFFF, false);
        dur = text(18, 0x99FFFFFF, false);
        dur.setGravity(Gravity.END);
        times.addView(cur, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(dur, new LinearLayout.LayoutParams(0, -2, 1));
        left.addView(times, new LinearLayout.LayoutParams(px(500), -2));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(px(500), -2);
        sp.topMargin = px(26);
        left.addView(state, sp);
        root.addView(left, at(150, 190, 500, -2));

        lyrics = new LyricsView(this, u, 1.55f, false);
        root.addView(lyrics, at(800, 70, 1000, 940));

        ui.post(tick);
    }

    private int px(float v) { return Math.round(v * u); }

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
        return t;
    }

    @Override protected void onResume() { super.onResume(); MusicMonitor.get(this).add(this); }

    @Override protected void onPause() { super.onPause(); MusicMonitor.get(this).remove(this); }

    @Override protected void onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy(); }

    @Override
    public void onNow(Music.Now n, String status) {
        if (n == null) { title.setText("没有正在播放的音乐"); artist.setText(""); state.setText(""); return; }
        now = n;
        lyrics.setNow(n);
        title.setText(n.title);
        artist.setText(n.artist);
        state.setText(n.state == 2 ? "已暂停" : n.state == 3 ? "正在播放" : "正在缓冲…");
    }

    @Override
    public void onSong(Music.Song s) {
        song = s;
        if (s == null) { lyrics.setData(null, "正在获取歌词…"); return; }
        cover.setImageBitmap(s.cover);
        if (s.cover != null) bg.setImageBitmap(blur(s.cover));
        lyrics.setData(s.lines, s.failed ? "正在获取歌词…" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
    }

    /** 简易模糊：缩到很小再放大，配合暗色遮罩足够柔和。 */
    static Bitmap blur(Bitmap b) {
        Bitmap small = Bitmap.createScaledBitmap(b, 12, 12, true);
        return Bitmap.createScaledBitmap(small, 192, 108, true);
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
