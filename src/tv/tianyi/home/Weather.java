package tv.tianyi.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

/** 天气：Open-Meteo 免费接口，无需密钥。结果缓存 30 分钟。 */
public final class Weather {
    public static final String[][] CITIES = {
            {"上海", "31.23", "121.47"}, {"北京", "39.90", "116.40"}, {"广州", "23.13", "113.26"},
            {"深圳", "22.54", "114.06"}, {"杭州", "30.27", "120.15"}, {"南京", "32.06", "118.80"},
            {"苏州", "31.30", "120.62"}, {"成都", "30.57", "104.07"}, {"武汉", "30.59", "114.31"},
            {"重庆", "29.56", "106.55"}, {"西安", "34.34", "108.94"}, {"天津", "39.13", "117.20"},
            {"长沙", "28.23", "112.94"}, {"厦门", "24.48", "118.09"}, {"青岛", "36.07", "120.38"}};

    /** 「自动」= 按电视网络出口 IP 定位（城市/区一级）；也可手动选城市。 */
    public static String city(Context c) { return prefs(c).getString("city", "自动"); }

    public static String cached(Context c) { return prefs(c).getString("weather_text", ""); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("home", Context.MODE_PRIVATE); }

    public static void refresh(final Context ctx, final boolean force, final Runnable done) {
        final Context app = ctx.getApplicationContext();
        long at = prefs(app).getLong("weather_at", 0);
        boolean modeChanged = !city(app).equals(prefs(app).getString("weather_mode", ""));
        if (!force && !modeChanged && prefs(app).contains("weather_code") && System.currentTimeMillis() - at < 30 * 60_000) return;
        new Thread(() -> {
            try {
                String name = city(app);
                String[] c = CITIES[0];
                if ("自动".equals(name)) {
                    String[] loc = locate();
                    if (loc != null) c = loc;
                } else {
                    for (String[] x : CITIES) if (x[0].equals(name)) c = x;
                }
                JSONObject o = new JSONObject(Music.get("https://api.open-meteo.com/v1/forecast?latitude=" + c[1]
                        + "&longitude=" + c[2] + "&current=temperature_2m,weather_code"
                        + "&daily=temperature_2m_max,temperature_2m_min&timezone=Asia%2FShanghai&forecast_days=1"));
                JSONObject cur = o.getJSONObject("current");
                JSONObject d = o.getJSONObject("daily");
                int code = cur.getInt("weather_code");
                String text = Math.round(cur.getDouble("temperature_2m")) + "°  " + desc(code)
                        + "  " + Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)) + "°/"
                        + Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)) + "°  " + c[0];
                prefs(app).edit().putString("weather_text", text).putLong("weather_at", System.currentTimeMillis())
                        .putString("weather_mode", name).putInt("weather_code", code).apply();
                if (done != null) new Handler(Looper.getMainLooper()).post(done);
            } catch (Exception ignored) { }
        }).start();
    }

    /** IP 定位：返回 {地名, 纬度, 经度}。 */
    static String[] locate() {
        try {
            JSONObject o = new JSONObject(Music.get("http://ip-api.com/json/?lang=zh-CN&fields=status,regionName,city,district,lat,lon"));
            if (!"success".equals(o.optString("status"))) return null;
            String place = o.optString("district");
            if (place.isEmpty()) place = o.optString("city");
            if (place.isEmpty()) place = o.optString("regionName");
            return new String[]{place, String.valueOf(o.getDouble("lat")), String.valueOf(o.getDouble("lon"))};
        } catch (Exception e) {
            return null;
        }
    }

    /** 天气图标（Material Symbols）。 */
    static int iconRes(int c) {
        if (c == 0) return R.drawable.ic_sunny;
        if (c <= 2) return R.drawable.ic_partly_cloudy_day;
        if (c == 45 || c == 48) return R.drawable.ic_foggy;
        if (c == 3) return R.drawable.ic_cloud;
        if (c >= 71 && c <= 77 || c == 85 || c == 86) return R.drawable.ic_weather_snowy;
        if (c >= 95) return R.drawable.ic_thunderstorm;
        return R.drawable.ic_rainy;
    }

    /** 把天气文字和图标显示到 TextView 上（图标在左）。 */
    public static void show(Context c, android.widget.TextView tv, int iconPx) {
        String text = cached(c).replaceFirst("^[☀⛅☁❄⚡☂]\\s*", "");
        tv.setText(text);
        if (text.isEmpty()) { tv.setCompoundDrawables(null, null, null, null); return; }
        android.graphics.drawable.Drawable d = c.getDrawable(iconRes(prefs(c).getInt("weather_code", 0))).mutate();
        d.setBounds(0, 0, iconPx, iconPx);
        d.setTint(tv.getCurrentTextColor());
        tv.setCompoundDrawables(d, null, null, null);
    }

    static String desc(int c) {
        if (c == 0) return "晴";
        if (c == 1) return "晴间多云";
        if (c == 2) return "多云";
        if (c == 3) return "阴";
        if (c == 45 || c == 48) return "雾";
        if (c >= 51 && c <= 57) return "毛毛雨";
        if (c == 61 || c == 80) return "小雨";
        if (c == 63 || c == 81) return "中雨";
        if (c == 65 || c == 82) return "大雨";
        if (c == 66 || c == 67) return "冻雨";
        if (c == 71 || c == 85) return "小雪";
        if (c == 73) return "中雪";
        if (c == 75 || c == 86) return "大雪";
        if (c == 77) return "雪粒";
        if (c >= 95) return "雷阵雨";
        return "降水";
    }
}
