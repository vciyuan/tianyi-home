package tv.tianyi.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 实时滚动歌词（参考 Apple Music / 网易云的做法）：
 * - 长句自动换行，不截断（最多 maxLines 行，超出才省略）；行高随内容变化，按累计高度滚动；
 * - 当前句加粗白字（无辉光），外文歌在当前句下附翻译（同样可换行）；
 * - 其余句按距离渐隐，上下边缘渐隐；换句时平滑上滚。
 * 尺寸均为画布 px，由调用方按设计稿传入。
 */
public class LyricsView extends View {
    public static final class Style {
        float cur = 32, other = 26, trans = 24, gap = 22;
        int[] fade = {55, 32, 18};
        int curWeight = 700, otherWeight = 500, maxLines = 2;
        boolean center;
        float edge = 0.22f;
        public Style sizes(float cur, float other, float trans) { this.cur = cur; this.other = other; this.trans = trans; return this; }
        public Style gap(float g) { gap = g; return this; }
        public Style fade(int... f) { fade = f; return this; }
        public Style weights(int c, int o) { curWeight = c; otherWeight = o; return this; }
        public Style center(boolean c) { center = c; return this; }
        public Style edge(float e) { edge = e; return this; }
        public Style maxLines(int n) { maxLines = n; return this; }
    }

    private List<Music.Line> lines = Collections.emptyList();
    private Music.Now now;
    private final TextPaint pCur = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pOther = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pTrans = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mask = new Paint();
    private final Style st;
    private final float gapPx, transGap;
    private float offset = Float.NaN;
    private String placeholder = "";
    private boolean showTrans = true;
    private int layoutWidth;
    private final Map<Long, StaticLayout> cache = new HashMap<>();

    public LyricsView(Context c, Style s) {
        super(c);
        st = s;
        float u = Ui.u(c);
        pCur.setTextSize(s.cur * u);
        pCur.setColor(Color.WHITE);
        pCur.setTypeface(Ui.weight(s.curWeight));
        pOther.setTextSize(s.other * u);
        pOther.setColor(Color.WHITE);
        pOther.setTypeface(Ui.weight(s.otherWeight));
        pTrans.setTextSize(s.trans * u);
        pTrans.setColor(Ui.white(72));
        pTrans.setTypeface(Ui.weight(400));
        gapPx = s.gap * u;
        transGap = 8 * u;
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setData(List<Music.Line> l, String placeholder) {
        lines = l == null ? Collections.<Music.Line>emptyList() : l;
        this.placeholder = placeholder == null ? "" : placeholder;
        offset = Float.NaN;
        cache.clear();
        showTrans = getContext().getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("lyric_trans", true);
        invalidate();
    }

    public void setNow(Music.Now n) { now = n; }

    private int index(long pos) {
        int i = 0;
        for (int k = 0; k < lines.size(); k++) if (pos >= lines.get(k).t) i = k; else break;
        return i;
    }

    /** kind：0 当前句、1 其他句、2 翻译。 */
    private StaticLayout layout(int idx, int kind) {
        long key = ((long) idx << 2) | kind;
        StaticLayout l = cache.get(key);
        if (l != null) return l;
        Music.Line ln = lines.get(idx);
        String text = kind == 2 ? ln.trans : ln.text;
        TextPaint p = kind == 0 ? pCur : kind == 1 ? pOther : pTrans;
        l = StaticLayout.Builder.obtain(text, 0, text.length(), p, layoutWidth)
                .setAlignment(st.center ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0, 1.12f)
                .setIncludePad(false)
                .setMaxLines(st.maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .build();
        cache.put(key, l);
        return l;
    }

    private boolean hasTrans(int idx) { return showTrans && !TextUtils.isEmpty(lines.get(idx).trans); }

    /** 第 idx 句（含其翻译，若它是当前句）的总高度。 */
    private float height(int idx, int cur) {
        float h = layout(idx, idx == cur ? 0 : 1).getHeight();
        if (idx == cur && hasTrans(idx)) h += transGap + layout(idx, 2).getHeight();
        return h;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        layoutWidth = Math.max(1, w);
        cache.clear();
        mask.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, st.edge, 1f - st.edge, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0) return;
        if (lines.isEmpty()) {
            pOther.setAlpha(150);
            String t = TextUtils.ellipsize(placeholder, pOther, w, TextUtils.TruncateAt.END).toString();
            c.drawText(t, st.center ? (w - pOther.measureText(t)) / 2f : 0, h / 2f + pOther.getTextSize() / 3, pOther);
            return;
        }
        long pos = now == null ? 0 : now.positionNow() + 300;
        int cur = index(pos);

        // 当前句顶部位置（以第 0 句顶部为 0），让当前句整体垂直居中
        float top = 0;
        for (int k = 0; k < cur; k++) top += height(k, cur) + gapPx;
        float target = top + height(cur, cur) / 2f - h / 2f;
        if (Float.isNaN(offset) || Math.abs(target - offset) > h) offset = target;
        else offset += (target - offset) * 0.16f;

        int sc = c.saveLayer(0, 0, w, h, null);
        // 向上找第一句可见的，再往下画
        int start = cur;
        float y = top - offset;
        while (start > 0 && y > 0) { start--; y -= height(start, cur) + gapPx; }
        for (int k = start; k < lines.size() && y < h; k++) {
            float lh = height(k, cur);
            if (y + lh > 0) {
                c.save();
                c.translate(0, y);
                if (k == cur) {
                    StaticLayout l = layout(k, 0);
                    l.draw(c);
                    if (hasTrans(k)) {
                        c.translate(0, l.getHeight() + transGap);
                        layout(k, 2).draw(c);
                    }
                } else {
                    int d = Math.min(Math.abs(k - cur), st.fade.length) - 1;
                    pOther.setAlpha(Math.round(st.fade[Math.max(0, d)] * 2.55f));
                    layout(k, 1).draw(c);
                }
                c.restore();
            }
            y += lh + gapPx;
        }
        c.drawRect(0, 0, w, h, mask);
        c.restoreToCount(sc);
        if (isShown()) postInvalidateOnAnimation();
    }
}
