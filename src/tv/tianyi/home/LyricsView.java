package tv.tianyi.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.text.TextPaint;
import android.view.View;

import java.util.Collections;
import java.util.List;

/** 实时滚动歌词：当前句放大高亮，下方附翻译，上下句渐隐。 */
public class LyricsView extends View {
    private List<Music.Line> lines = Collections.emptyList();
    private Music.Now now;
    private final TextPaint pCur = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pOther = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint pTrans = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mask = new Paint();
    private float offset = -1, lineH;
    private String placeholder = "";
    private final boolean center;

    public LyricsView(Context c, float u) { this(c, u, 1f, false); }

    /** scale：整体字号倍数；center：是否居中排列（全屏歌词/屏保用）。 */
    public LyricsView(Context c, float u0, float scale, boolean center) {
        super(c);
        this.center = center;
        float u = u0 * scale;
        lineH = 58 * u;
        pCur.setTextSize(32 * u);
        pCur.setColor(Color.WHITE);
        pCur.setTypeface(Typeface.DEFAULT_BOLD);
        pOther.setTextSize(26 * u);
        pOther.setColor(Color.WHITE);
        pTrans.setTextSize(21 * u);
        pTrans.setColor(0xCCBFE6FF);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    public void setData(List<Music.Line> l, String placeholder) {
        lines = l == null ? Collections.<Music.Line>emptyList() : l;
        this.placeholder = placeholder == null ? "" : placeholder;
        offset = -1;
        invalidate();
    }

    public void setNow(Music.Now n) { now = n; }

    private int index(long pos) {
        int i = 0;
        for (int k = 0; k < lines.size(); k++) if (pos >= lines.get(k).t) i = k; else break;
        return i;
    }

    private void text(Canvas c, String s, TextPaint p, int w, float y) {
        String t = TextUtils.ellipsize(s, p, w, TextUtils.TruncateAt.END).toString();
        float x = center ? (w - p.measureText(t)) / 2f : 0;
        c.drawText(t, x, y, p);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        mask.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x00000000, 0xFF000000, 0xFF000000, 0x00000000},
                new float[]{0f, 0.25f, 0.75f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (lines.isEmpty()) {
            pOther.setAlpha(150);
            text(c, placeholder, pOther, w, h / 2f + pOther.getTextSize() / 3);
            return;
        }
        long pos = now == null ? 0 : now.positionNow() + 300;
        int cur = index(pos);
        float target = cur * lineH;
        if (offset < 0 || Math.abs(target - offset) > lineH * 4) offset = target;
        else offset += (target - offset) * 0.18f;
        int sc = c.saveLayer(0, 0, w, h, null);
        float center = h / 2f - lineH * 0.25f;
        int span = (int) (h / lineH) + 2;
        for (int k = Math.max(0, cur - span); k < Math.min(lines.size(), cur + span + 1); k++) {
            float y = center + k * lineH - offset;
            Music.Line l = lines.get(k);
            if (k == cur) {
                text(c, l.text, pCur, w, y);
                if (!TextUtils.isEmpty(l.trans)) text(c, l.trans, pTrans, w, y + pTrans.getTextSize() * 1.25f);
            } else {
                float yy = k > cur && !TextUtils.isEmpty(lines.get(cur).trans) ? y + lineH * 0.35f : y;
                int dist = Math.abs(k - cur);
                pOther.setAlpha(dist == 1 ? 115 : dist == 2 ? 70 : 40);
                text(c, l.text, pOther, w, yy);
            }
        }
        c.drawRect(0, 0, w, h, mask);
        c.restoreToCount(sc);
        if (isShown()) postInvalidateOnAnimation();
    }
}
