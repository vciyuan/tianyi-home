package tv.tianyi.home;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * 屏保：壁纸文件夹缓慢推拉、交叉淡化轮播，左下大时钟和天气；
 * 有音乐在播放时，底部居中显示大字实时歌词。任意按键退出。
 */
public class SaverActivity extends Activity implements MusicMonitor.Listener {
    public static volatile boolean showing;
    private float u;
    private final ImageView[] layers = new ImageView[2];
    private int front;
    private List<File> files;
    private int idx;
    private TextView weather, songLine;
    private LyricsView lyrics;
    private View lyricBox;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        u = getResources().getDisplayMetrics().widthPixels / 1920f;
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
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xB3000000, 0x00000000, 0x00000000}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, 150 * u);
        clock.setTextColor(Color.WHITE);
        clock.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        clock.setShadowLayer(20 * u, 0, 4 * u, 0x80000000);
        clock.setIncludeFontPadding(false);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("M月d日 EEEE");
        date.setFormat12Hour("M月d日 EEEE");
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * u);
        date.setTextColor(0xE6FFFFFF);
        date.setShadowLayer(12 * u, 0, 2 * u, 0x80000000);
        weather = new TextView(this);
        weather.setTextSize(TypedValue.COMPLEX_UNIT_PX, 30 * u);
        weather.setTextColor(0xD9FFFFFF);
        weather.setShadowLayer(12 * u, 0, 2 * u, 0x80000000);
        info.addView(clock);
        info.addView(date);
        info.addView(weather);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(-2, -2);
        il.gravity = Gravity.BOTTOM | Gravity.START;
        il.leftMargin = px(90);
        il.bottomMargin = px(80);
        root.addView(info, il);

        LinearLayout lb = new LinearLayout(this);
        lb.setOrientation(LinearLayout.VERTICAL);
        lb.setGravity(Gravity.CENTER_HORIZONTAL);
        songLine = new TextView(this);
        songLine.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * u);
        songLine.setTextColor(0xB3FFFFFF);
        songLine.setSingleLine(true);
        songLine.setEllipsize(TextUtils.TruncateAt.END);
        songLine.setGravity(Gravity.CENTER);
        songLine.setShadowLayer(10 * u, 0, 2 * u, 0x80000000);
        lyrics = new LyricsView(this, u, 1.35f, true);
        lb.addView(songLine, new LinearLayout.LayoutParams(-1, -2));
        lb.addView(lyrics, new LinearLayout.LayoutParams(-1, px(250)));
        lyricBox = lb;
        lyricBox.setVisibility(View.GONE);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(px(1000), -2);
        ll.gravity = Gravity.BOTTOM | Gravity.END;
        ll.rightMargin = px(90);
        ll.bottomMargin = px(80);
        root.addView(lyricBox, ll);

        if (getSharedPreferences("home", MODE_PRIVATE).getBoolean("demo", false)) root.setBackground(MainActivity.demoBg());
        files = getSharedPreferences("home", MODE_PRIVATE).getBoolean("demo", false) ? new java.util.ArrayList<>() : saverFiles();
        Collections.shuffle(files);
        ui.post(next);
        weather.setCompoundDrawablePadding(px(10));
        Weather.show(this, weather, px(34));
        Weather.refresh(this, false, () -> Weather.show(this, weather, px(34)));
    }

    private int px(float v) { return Math.round(v * u); }

    /** 屏保沿用桌面壁纸库（已排除的不显示），随机顺序。 */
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
            ui.postDelayed(this, 40_000);
        }
    };

    private void show(Bitmap bm) {
        if (bm == null || isFinishing()) return;
        ImageView in = layers[1 - front], out = layers[front];
        front = 1 - front;
        in.setImageBitmap(bm);
        in.setScaleX(1f);
        in.setScaleY(1f);
        android.animation.ObjectAnimator.ofFloat(in, "alpha", in.getAlpha(), 1f).setDuration(2500).start();
        android.animation.ObjectAnimator.ofFloat(out, "alpha", out.getAlpha(), 0f).setDuration(2500).start();
        android.animation.ObjectAnimator zx = android.animation.ObjectAnimator.ofFloat(in, "scaleX", 1f, 1.08f);
        android.animation.ObjectAnimator zy = android.animation.ObjectAnimator.ofFloat(in, "scaleY", 1f, 1.08f);
        zx.setDuration(42_000); zy.setDuration(42_000);
        zx.setInterpolator(new android.view.animation.LinearInterpolator());
        zy.setInterpolator(new android.view.animation.LinearInterpolator());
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
        songLine.setText("♪ " + n.title + " — " + n.artist);
    }

    @Override
    public void onSong(Music.Song s) {
        if (s == null) lyrics.setData(null, "");
        else lyrics.setData(s.lines, s.failed ? "正在获取歌词…" : s.lines.isEmpty() ? "纯音乐，请欣赏" : "");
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
