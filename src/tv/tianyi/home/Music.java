package tv.tianyi.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 正在播放信息的解析，以及网易云歌词、封面的获取。 */
public final class Music {

    /** 一次 dumpsys media_session 解析出的播放状态。 */
    public static final class Now {
        public String pkg, title, artist;
        public int state;          // 3 播放中，2 暂停
        public long position;      // 毫秒
        public long updated;       // elapsedRealtime 毫秒
        public float speed = 1f;

        public long positionNow() {
            if (state != 3) return position;
            return position + (long) ((SystemClock.elapsedRealtime() - updated) * speed);
        }

        public String key() { return title + "\u0001" + artist; }
    }

    public static final class Line {
        public final long t;
        public final String text;
        public String trans;
        Line(long t, String text) { this.t = t; this.text = text; }
    }

    public static final class Song {
        public long id, duration;
        public String coverUrl;
        public List<Line> lines = new ArrayList<>();
        public Bitmap cover;
        public boolean failed;   // 网络/证书等原因没取到歌词
    }

    private static final Pattern STATE = Pattern.compile(
            "state=PlaybackState \\{state=(\\d+), position=(-?\\d+), buffered position=-?\\d+, speed=([\\d.]+), updated=(\\d+)");
    private static final Pattern META = Pattern.compile("metadata:\\s*size=\\d+, description=(.*)");

    /** 解析 dumpsys media_session，优先返回正在播放的会话，否则返回暂停的。 */
    public static Now parse(String dump) {
        Now playing = null, paused = null, cur = null;
        for (String raw : dump.split("\n")) {
            String l = raw.trim();
            if (l.startsWith("package=")) {
                cur = new Now();
                cur.pkg = l.substring(8);
            } else if (cur != null && l.startsWith("state=PlaybackState")) {
                Matcher m = STATE.matcher(l);
                if (m.find()) {
                    cur.state = Integer.parseInt(m.group(1));
                    cur.position = Long.parseLong(m.group(2));
                    cur.speed = Float.parseFloat(m.group(3));
                    cur.updated = Long.parseLong(m.group(4));
                }
            } else if (cur != null && l.startsWith("metadata:")) {
                Matcher m = META.matcher(l);
                if (m.find()) {
                    String d = m.group(1);
                    if (!"null".equals(d)) {
                        String[] p = d.split(", ");
                        cur.title = p.length > 0 ? p[0] : "";
                        cur.artist = p.length > 1 ? p[1] : "";
                    }
                }
                if (cur.title != null && !cur.title.isEmpty()) {
                    // 3 播放中；6 缓冲中、8 连接中（切歌时会短暂出现）也视为正在播放；2 暂停
                    boolean active = cur.state == 3 || cur.state == 6 || cur.state == 8;
                    if (active && playing == null) playing = cur;
                    else if (cur.state == 2 && paused == null) paused = cur;
                }
                cur = null;
            }
        }
        return playing != null ? playing : paused;
    }

    private static final Pattern NETEASE_LOG = Pattern.compile(
            "musicName='(.*?)', id=(\\d+), duration=(\\d+).*?image='(.*?)'");

    /** 从网易云的日志中找当前歌曲 ID（最准）；找不到就按歌名歌手搜索。 */
    public static Song find(Adb adb, Now now) {
        Song s = null;
        try {
            String log = adb.shell("logcat -d -t 3000 -s Quality_getPlayNew:I");
            Matcher m = NETEASE_LOG.matcher(log);
            while (m.find()) {
                if (m.group(1).equals(now.title)) {
                    s = new Song();
                    s.id = Long.parseLong(m.group(2));
                    s.duration = Long.parseLong(m.group(3));
                    s.coverUrl = m.group(4);
                }
            }
        } catch (Exception ignored) { }
        if (s == null) s = search(now.title, now.artist);
        if (s == null) { Song f = new Song(); f.failed = true; return f; }
        try { s.lines = lyrics(s.id); } catch (Exception e) { s.failed = true; }
        try { if (s.coverUrl != null) s.cover = bitmap(https(s.coverUrl) + "?param=240y240"); } catch (Exception ignored) { }
        return s;
    }

    static Song search(String title, String artist) {
        try {
            String q = URLEncoder.encode(title + " " + artist, "UTF-8");
            JSONObject o = new JSONObject(get("https://music.163.com/api/cloudsearch/pc?type=1&limit=10&offset=0&s=" + q));
            JSONArray songs = o.getJSONObject("result").getJSONArray("songs");
            JSONObject best = null;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject x = songs.getJSONObject(i);
                boolean nameOk = x.optString("name").equals(title);
                boolean artistOk = false;
                JSONArray ar = x.optJSONArray("ar");
                if (ar != null) for (int k = 0; k < ar.length(); k++)
                    if (artist.contains(ar.getJSONObject(k).optString("name"))) artistOk = true;
                if (nameOk && artistOk) { best = x; break; }
                if (best == null && nameOk) best = x;
            }
            if (best == null && songs.length() > 0) best = songs.getJSONObject(0);
            if (best == null) return null;
            Song s = new Song();
            s.id = best.getLong("id");
            s.duration = best.optLong("dt");
            JSONObject al = best.optJSONObject("al");
            if (al != null) s.coverUrl = al.optString("picUrl", null);
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    static List<Line> lyrics(long id) throws Exception {
        JSONObject o = new JSONObject(get("https://music.163.com/api/song/lyric?lv=-1&tv=-1&id=" + id));
        List<Line> main = parseLrc(o.optJSONObject("lrc") != null ? o.getJSONObject("lrc").optString("lyric") : "");
        List<Line> tr = parseLrc(o.optJSONObject("tlyric") != null ? o.getJSONObject("tlyric").optString("lyric") : "");
        for (Line t : tr) {
            for (Line l : main) {
                if (Math.abs(l.t - t.t) < 200) { l.trans = t.text; break; }
            }
        }
        return main;
    }

    private static final Pattern TAG = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]");

    static List<Line> parseLrc(String lrc) {
        List<Line> out = new ArrayList<>();
        if (lrc == null) return out;
        for (String raw : lrc.split("\n")) {
            Matcher m = TAG.matcher(raw);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                long ms = Long.parseLong(m.group(1)) * 60000 + Long.parseLong(m.group(2)) * 1000;
                String f = m.group(3);
                if (f != null) ms += f.length() == 3 ? Long.parseLong(f) : Long.parseLong(f) * 10;
                times.add(ms);
                end = m.end();
            }
            String text = raw.substring(end).trim();
            if (times.isEmpty() || text.isEmpty()) continue;
            for (long t : times) out.add(new Line(t, text));
        }
        Collections.sort(out, (a, b) -> Long.compare(a.t, b.t));
        return out;
    }

    static String https(String u) { return u.startsWith("http://") ? "https://" + u.substring(7) : u; }

    static String get(String url) throws Exception {
        return new String(fetch(url), "UTF-8");
    }

    static Bitmap bitmap(String url) throws Exception {
        byte[] d = fetch(url);
        return BitmapFactory.decodeByteArray(d, 0, d.length);
    }

    private static byte[] fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        c.setRequestProperty("Referer", "https://music.163.com/");
        try (InputStream s = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
