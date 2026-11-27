package tv.tianyi.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 内置壁纸轮播的「播放列表」逻辑（参考 Paperize / Nexus TV Launcher 等的做法）：
 * - 洗牌队列：一轮内每张只出现一次，全部播完再重新洗牌，新一轮第一张不与上一轮最后一张相同；
 * - 队列与位置持久化，重启后接着播；
 * - 文件夹新增/删除的图片在下次取图时自动合入/剔除；
 * - 「不再显示」的图片进入排除列表。
 */
public final class WallEngine {
    public static final int[] INTERVALS = {1, 5, 15, 30, 60, 180};   // 分钟

    private final SharedPreferences p;

    public WallEngine(Context c) { p = c.getSharedPreferences("wall", Context.MODE_PRIVATE); }

    public int intervalMin() { return p.getInt("interval", 15); }
    public void setInterval(int m) { p.edit().putInt("interval", m).apply(); }
    public boolean onHome() { return p.getBoolean("on_home", false); }
    public void setOnHome(boolean b) { p.edit().putBoolean("on_home", b).apply(); }
    public boolean kenBurns() { return p.getBoolean("ken_burns", true); }
    public void setKenBurns(boolean b) { p.edit().putBoolean("ken_burns", b).apply(); }
    public long lastChange() { return p.getLong("last", 0); }
    public String current() { return p.getString("cur", null); }

    private Set<String> excluded() { return new HashSet<>(p.getStringSet("excluded", Collections.<String>emptySet())); }

    public int excludedCount() { return excluded().size(); }

    public void exclude(String path) {
        Set<String> e = excluded();
        e.add(new File(path).getName());
        p.edit().putStringSet("excluded", e).apply();
    }

    public void clearExcluded() { p.edit().remove("excluded").apply(); }

    /** 可用图片（文件夹内现有、未被排除）。 */
    public List<String> pool() {
        Set<String> ex = excluded();
        List<String> out = new ArrayList<>();
        for (File f : Wallpapers.list()) if (!ex.contains(f.getName())) out.add(f.getPath());
        return out;
    }

    /** 是否到了该换的时间。 */
    public boolean due() { return System.currentTimeMillis() - lastChange() >= intervalMin() * 60_000L; }

    /** 预取下一张（不前进）。 */
    public synchronized String peekNext() {
        List<String> q = queue();
        int i = p.getInt("pos", 0);
        return q.isEmpty() ? null : q.get(Math.min(i, q.size() - 1));
    }

    /** 取下一张并前进；同时记录为当前壁纸与换图时间。 */
    public synchronized String next() {
        List<String> q = queue();
        if (q.isEmpty()) return null;
        int i = p.getInt("pos", 0);
        if (i >= q.size()) { q = reshuffle(current()); i = 0; }
        String path = q.get(i);
        p.edit().putInt("pos", i + 1).putString("cur", path).putLong("last", System.currentTimeMillis()).apply();
        return path;
    }

    /** 读取持久化的队列，并与文件夹现状对齐。 */
    private List<String> queue() {
        List<String> pool = pool();
        Set<String> poolSet = new HashSet<>(pool);
        List<String> q = new ArrayList<>();
        String saved = p.getString("queue", "");
        if (!saved.isEmpty()) for (String s : saved.split("\n")) if (poolSet.contains(s)) q.add(s);
        if (q.isEmpty() && !pool.isEmpty()) return reshuffle(current());
        // 新增的图片插入到尚未播放的部分里的随机位置
        Set<String> inQ = new HashSet<>(q);
        int pos = Math.min(p.getInt("pos", 0), q.size());
        Random r = new Random();
        boolean changed = q.size() != saved.split("\n").length;
        for (String s : pool) if (!inQ.contains(s)) {
            q.add(pos + r.nextInt(q.size() - pos + 1), s);
            changed = true;
        }
        if (changed) p.edit().putString("queue", TextUtils.join("\n", q)).putInt("pos", pos).apply();
        return q;
    }

    private List<String> reshuffle(String avoidFirst) {
        List<String> q = pool();
        Collections.shuffle(q);
        if (q.size() > 1 && q.get(0).equals(avoidFirst)) Collections.swap(q, 0, 1 + new Random().nextInt(q.size() - 1));
        p.edit().putString("queue", TextUtils.join("\n", q)).putInt("pos", 0).apply();
        return q;
    }

    public int position() { return p.getInt("pos", 0); }
}
