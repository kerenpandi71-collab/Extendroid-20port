package dev.extendroid.desktop;

import android.view.Surface;
import android.view.MotionEvent;
import android.view.KeyEvent;

interface IDesktopService {
    void destroy() = 16777114;
    void exit() = 1;
    int createDisplay(String name, int width, int height, int dpi, in Surface surface, boolean systemDecorations) = 2;
    void setSurface(in Surface surface) = 3;
    void releaseDisplay() = 4;
    int getDisplayId() = 5;
    oneway void injectMotion(in MotionEvent event, int displayId) = 6;
    oneway void injectKey(in KeyEvent event, int displayId) = 7;
    String exec(String command) = 8;
    String startHome(int displayId, String component) = 9;
    String launchApp(String component, int displayId) = 10;
    String lastError() = 11;
    void evacuateDisplay(int displayId) = 12;
}
