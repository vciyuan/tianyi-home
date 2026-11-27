package tv.tianyi.home;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 桌面自绘壁纸：两层 ImageView 交叉淡化（1.8 秒），每张缓慢推拉（Ken Burns，1.0→1.08，
 * 方向逐张变化）；后台线程按屏幕尺寸解码，并提前预解码下一张，避免出现黑屏帧。
 */
public class WallView extends FrameLayout {
    private static final float[][] DIRS = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {0, -1}, {0, 1}};
    private final ImageView[] layers = new ImageView[2];
    private int front;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final WallEngine eng;
    private AnimatorSet drift;
    private int dirIdx;
    private String shownPath;
    private Bitmap preloaded;
    private String preloadedPath;
    private boolean running;

    public WallView(Context c) {
        super(c);
        eng = new WallEngine(c);
        for (int i = 0; i < 2; i++) {
            layers[i] = new ImageView(c);
            layers[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            layers[i].setAlpha(0f);
            addView(layers[i], new LayoutParams(-1, -1));
        }
    }

    public WallEngine engine() { return eng; }

    /** 桌面可见时调用：先显示当前壁纸，到点或设置了「回到桌面就换」则换下一张，并开始计时。 */
    public void resume() {
        running = true;
        if (drift != null && drift.isPaused()) drift.resume();
        String cur = eng.current();
        if (shownPath == null && cur != null && new java.io.File(cur).exists()) load(cur, false);
        if (shownPath == null || eng.due() || eng.onHome()) advance();
        schedule();
    }

    public void pause() {
        running = false;
        ui.removeCallbacks(tick);
        if (drift != null) drift.pause();
    }

    public void advance() {
        io.execute(() -> {
            String path = eng.next();
            if (path == null) return;
            Bitmap bm = path.equals(preloadedPath) && preloaded != null ? preloaded : decode(path);
            preloaded = null;
            preloadedPath = null;
            if (bm != null) ui.post(() -> show(path, bm, true));
            String nx = eng.peekNext();
            if (nx != null) { preloaded = decode(nx); preloadedPath = nx; }
        });
        schedule();
    }

    /** 「不再显示这张」：排除当前壁纸并立刻换下一张。 */
    public void excludeCurrent() {
        if (shownPath != null) eng.exclude(shownPath);
        advance();
    }

    public String shown() { return shownPath; }

    private void load(String path, boolean fade) {
        io.execute(() -> {
            Bitmap bm = decode(path);
            if (bm != null) ui.post(() -> show(path, bm, fade));
        });
    }

    private Bitmap decode(String path) {
        int w = Math.max(1920, getResources().getDisplayMetrics().widthPixels);
        int h = Math.max(1080, getResources().getDisplayMetrics().heightPixels);
        return Wallpapers.decode(path, (int) (w * 1.08f), (int) (h * 1.08f));
    }

    private final Runnable tick = () -> { if (running) advance(); };

    private void schedule() {
        ui.removeCallbacks(tick);
        if (!running) return;
        long wait = eng.intervalMin() * 60_000L - (System.currentTimeMillis() - eng.lastChange());
        ui.postDelayed(tick, Math.max(5_000, wait));
    }

    private void show(String path, Bitmap bm, boolean fade) {
        ImageView in = layers[1 - front], out = layers[front];
        front = 1 - front;
        Drawable old = in.getDrawable();
        in.setImageBitmap(bm);
        if (old instanceof BitmapDrawable && old != out.getDrawable()) {
            Bitmap ob = ((BitmapDrawable) old).getBitmap();
            ui.postDelayed(() -> { if (ob != null && !ob.isRecycled()) ob.recycle(); }, 3000);
        }
        shownPath = path;
        long d = fade ? 1800 : 0;
        ObjectAnimator.ofFloat(in, "alpha", in.getAlpha(), 1f).setDuration(d).start();
        ObjectAnimator.ofFloat(out, "alpha", out.getAlpha(), 0f).setDuration(d).start();
        startDrift(in);
    }

    private void startDrift(ImageView v) {
        if (drift != null) drift.cancel();
        v.setScaleX(1f); v.setScaleY(1f); v.setTranslationX(0); v.setTranslationY(0);
        if (!eng.kenBurns()) return;
        float[] dir = DIRS[dirIdx++ % DIRS.length];
        float dx = getWidth() * 0.025f * dir[0], dy = getHeight() * 0.025f * dir[1];
        long dur = Math.max(60_000L, eng.intervalMin() * 60_000L);
        drift = new AnimatorSet();
        drift.playTogether(
                ObjectAnimator.ofFloat(v, "scaleX", 1f, 1.08f),
                ObjectAnimator.ofFloat(v, "scaleY", 1f, 1.08f),
                ObjectAnimator.ofFloat(v, "translationX", 0f, dx),
                ObjectAnimator.ofFloat(v, "translationY", 0f, dy));
        drift.setDuration(dur);
        drift.setInterpolator(new LinearInterpolator());
        drift.start();
        if (!running) drift.pause();
    }
}
