package tv.tianyi.home;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 屏保（设计稿 04 + 审查建议）：
 * 底部暗角高 620；时钟 150/300 左下（左 72 下 136）、日期天气 32/500；音乐块右下宽 760，当前句 44/700、上下句 34（55%）。
 * 防烧屏：每次换壁纸时时钟块与歌词块左右互换，其间在 ±24px 内缓慢漂移，白字亮度 85%。任意键退出。
 */
public class SaverActivity extends Activity implements MusicMonitor.Listener {
    public static volatile boolean showing;
    private float u;
    private final ImageView[] layers = new ImageView[2];
    private int front;
    private List<File> files;
    private int idx;
    private boolean swapped;
    private LinearLayout infoBox, lyricBox;
    private TextView weather, songLine;
    private LyricsView lyrics;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private static final int TEXT = 0xD9FFFFFF;   // 白 85%

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        u = Ui.u(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        for (int i = 0; i < 2; i++) {
            layers[i] = new ImageView(this);
            layers[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            layers[i].setAlpha(0f);
            root.addView(layers[i], new FrameLayout.LayoutParams(-1, -1));
        }
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xB8000000, 0x5C000000, 0x00000000}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, px(620), Gravity.BOTTOM));

        infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 150 * u);
        clock.setTextColor(TEXT);
        clock.setTypeface(Ui.weight(300));
        clock.setIncludeFontPadding(false);
        clock.setShadowLayer(24 * u, 0, 2 * u, 0x66000000);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("M月d日 EEEE");
        date.setFormat12Hour("M月d日 EEEE");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 32 * u);
        date.setTypeface(Ui.weight(500));
        date.setTextColor(TEXT);
        date.setShadowLayer(24 * u, 0, 2 * u, 0x66000000);
        weather = Ui.text(this, 28, 500, 0xB3FFFFFF);
        weather.setShadowLayer(24 * u, 0, 2 * u, 0x66000000);
        weather.setCompoundDrawablePadding(px(10));
        infoBox.addView(clock);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = px(20);
        infoBox.addView(date, dl);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
        wl.topMargin = px(10);
        infoBox.addView(weather, wl);
        root.addView(infoBox, corner(true, 136));

        lyricBox = new LinearLayout(this);
        lyricBox.setOrientation(LinearLayout.VERTICAL);
        lyricBox.setGravity(Gravity.CENTER_HORIZONTAL);
        songLine = Ui.text(this, 26, 500, 0xB3FFFFFF);
        songLine.setGravity(Gravity.CENTER);
        songLine.setShadowLayer(24 * u, 0, 2 * u, 0x66000000);
        android.graphics.drawable.Drawable note = getDrawable(R.drawable.ic_music_note).mutate();
        note.setBounds(0, 0, px(28), px(28));
        note.setTint(0xB3FFFFFF);
        songLine.setCompoundDrawables(note, null, null, null);
        songLine.setCompoundDrawablePadding(px(10));
        lyrics = new LyricsView(this, new LyricsView.Style().sizes(44, 34, 28).gap(10).fade(55, 25).center(true).maxLines(2).edge(0.18f));
        lyricBox.addView(songLine, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, px(260));
        ll.topMargin = px(20);
        lyricBox.addView(lyrics, ll);
        lyricBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams lbl = corner(false, 72);
        lbl.width = px(760);
        root.addView(lyricBox, lbl);

        boolean demo = getSharedPreferences("home", MODE_PRIVATE).getBoolean("demo", false);
        if (demo) root.setBackground(MainActivity.demoBg());
        files = demo ? new java.util.ArrayList<>() : saverFiles();
        Collections.shuffle(files);
        ui.post(next);
        ui.post(drift);
        Weather.show(this, weather, px(32));
        Weather.refresh(this, false, () -> Weather.show(this, weather, px(32)));
    }

    private int px(float v) { return Math.round(v * u); }

    private FrameLayout.LayoutParams corner(boolean left, float bottom) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | (left ? Gravity.START : Gravity.END));
        lp.leftMargin = lp.rightMargin = px(72);
        lp.bottomMargin = px(bottom);
        return lp;
    }

    /** 时钟块与歌词块左右互换。 */
    private void swapSides() {
        swapped = !swapped;
        FrameLayout.LayoutParams a = (FrameLayout.LayoutParams) infoBox.getLayoutParams();
        FrameLayout.LayoutParams b = (FrameLayout.LayoutParams) lyricBox.getLayoutParams();
        a.gravity = Gravity.BOTTOM | (swapped ? Gravity.END : Gravity.START);
        b.gravity = Gravity.BOTTOM | (swapped ? Gravity.START : Gravity.END);
        infoBox.setGravity(swapped ? Gravity.END : Gravity.START);
        infoBox.setLayoutParams(a);
        lyricBox.setLayoutParams(b);
    }

    private List<File> saverFiles() {
        List<File> l = new java.util.ArrayList<>();
        for (String s : new WallEngine(this).pool()) l.add(new File(s));
        return l;
    }

    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (!files.isEmpty()) {
                final String path = files.get(idx++ % files.size()).getPath();
                new Thread(() -> {
                    final Bitmap bm = Wallpapers.decode(path, 1920, 1080);
                    ui.post(() -> show(bm));
                }).start();
            }
            if (idx > 1) swapSides();
            ui.postDelayed(this, 60_000);
        }
    };

    /** 在 ±24px 内缓慢漂移。 */
    private final Runnable drift = new Runnable() {
        @Override public void run() {
            for (View v : new View[]{infoBox, lyricBox}) {
                v.animate().translationX((rnd.nextFloat() * 2 - 1) * px(24)).translationY((rnd.nextFloat() * 2 - 1) * px(24))
                        .setDuration(20_000).setInterpolator(new LinearInterpolator()).start();
            }
            ui.postDelayed(this, 20_000);
        }
    };

    private void show(Bitmap bm) {
        if (bm == null || isFinishing()) return;
        ImageView in = layers[1 - front], out = layers[front];
        front = 1 - front;
        in.setImageBitmap(bm);
        ObjectAnimator.ofFloat(in, "alpha", in.getAlpha(), 1f).setDuration(1800).start();
        ObjectAnimator.ofFloat(out, "alpha", out.getAlpha(), 0f).setDuration(1800).start();
        boolean zoomIn = idx % 2 == 1;   // 相邻两张方向相反
        ObjectAnimator zx = ObjectAnimator.ofFloat(in, "scaleX", zoomIn ? 1f : 1.08f, zoomIn ? 1.08f : 1f);
        ObjectAnimator zy = ObjectAnimator.ofFloat(in, "scaleY", zoomIn ? 1f : 1.08f, zoomIn ? 1.08f : 1f);
        zx.setDuration(62_000); zy.setDuration(62_000);
        zx.setInterpolator(new LinearInterpolator());
        zy.setInterpolator(new LinearInterpolator());
        zx.start(); zy.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showing = true;
        MusicMonitor.get(this).add(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        showing = false;
        MusicMonitor.get(this).remove(this);
        finish();
    }

    @Override protected void onDestroy() { ui.removeCallbacksAndMessages(null); super.onDestroy(); }

    @Override
    public void onNow(Music.Now n, String status) {
        lyrics.setNow(n);
        if (n == null || n.state == 2) { lyricBox.setVisibility(View.GONE); return; }
        lyricBox.setVisibility(View.VISIBLE);
        songLine.setText(n.title + " — " + n.artist);
    }

    @Override
    public void onSong(Music.Song s) {
        if (s == null) lyrics.setData(null, "");
        else lyrics.setData(s.lines, s.failed ? "" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) finish();
        return true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        finish();
        return true;
    }
}
