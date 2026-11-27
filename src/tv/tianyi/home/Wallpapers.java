package tv.tianyi.home;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** 壁纸文件夹（/sdcard/Pictures/Wallpapers）读取，供屏保和海报使用。 */
public final class Wallpapers {
    public static final File DIR = new File("/sdcard/Pictures/Wallpapers");

    public static List<File> list() {
        List<File> out = new ArrayList<>();
        File[] fs = DIR.listFiles();
        if (fs == null) return out;
        Arrays.sort(fs);
        for (File f : fs) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) out.add(f);
        }
        return out;
    }

    /** 按目标尺寸采样解码，避免 4K 原图占满内存。 */
    public static Bitmap decode(String path, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(path, o);
    }
}
