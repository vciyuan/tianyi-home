package tv.tianyi.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * 全局按键：在任何界面短按菜单键打开快捷面板；
 * 长按则通过 ADB 补发一次菜单键，保留各应用（如电视画面的画质菜单）原有的菜单功能。
 */
public class KeyService extends AccessibilityService {
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile String fg = "";
    private boolean longFired, holding;

    private final Runnable longPress = () -> {
        longFired = true;
        sendOriginalMenu(this);
    };

    /** 补发一次原生菜单键给前台应用（我们自己的补发会被放行）。 */
    static volatile boolean passFlag;

    static void sendOriginalMenu(android.content.Context c) {
        passFlag = true;
        new Thread(() -> {
            try { Adb.get(c).shell("input keyevent 82"); } catch (Exception e) { passFlag = false; }
        }).start();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getPackageName() != null) {
            fg = e.getPackageName().toString();
        }
    }

    @Override public void onInterrupt() { }

    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        if (ev.getKeyCode() != KeyEvent.KEYCODE_MENU) return false;
        if ("tv.tianyi.home".equals(fg)) return false;           // 桌面里交给桌面自己处理（选中应用时弹应用菜单）
        if (passFlag) {                                          // 我们补发的菜单键，放行
            if (ev.getAction() == KeyEvent.ACTION_UP) passFlag = false;
            return false;
        }
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            if (ev.getRepeatCount() == 0 && !holding) {
                holding = true;
                longFired = false;
                h.postDelayed(longPress, 550);
            }
            return true;
        }
        if (ev.getAction() == KeyEvent.ACTION_UP) {
            holding = false;
            h.removeCallbacks(longPress);
            if (!longFired) {
                startActivity(new Intent(this, PanelActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            return true;
        }
        return false;
    }
}
