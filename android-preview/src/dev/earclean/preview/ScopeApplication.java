package dev.earclean.preview;

import android.app.Application;
import android.app.UiModeManager;
import android.content.Context;
import android.os.Build;

public final class ScopeApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        updateRenderingMode(this);
        try {
            new ScopeBackup(this).finishInterrupted();
        } catch (java.io.IOException | IllegalArgumentException failure) {
            android.util.Log.w("ScopeBackup", "Could not complete restore recovery");
        }
        java.io.File[] stale = getCacheDir().listFiles(file -> file.isDirectory()
                && file.getName().matches("scope-restore-[0-9a-f-]{36}"));
        if (stale != null) {
            for (java.io.File directory : stale) new ScopeBackup.Prepared(directory).close();
        }
    }

    static boolean hasFlymeRenderingOverride() {
        return Build.VERSION.SDK_INT >= 31 && "meizu".equalsIgnoreCase(Build.MANUFACTURER);
    }

    static int systemNightMode(Context context) {
        return context.getSystemService(UiModeManager.class).getNightMode();
    }

    static void updateRenderingMode(Context context) {
        if (Build.VERSION.SDK_INT < 31) return;
        int renderingMode = UiModeManager.MODE_NIGHT_AUTO;
        if (hasFlymeRenderingOverride()) {
            int systemMode = systemNightMode(context);
            if (systemMode == UiModeManager.MODE_NIGHT_YES || systemMode == UiModeManager.MODE_NIGHT_NO) {
                // Flyme recolors custom canvases in night mode. The palette still follows the system.
                renderingMode = UiModeManager.MODE_NIGHT_NO;
            }
        }
        context.getSystemService(UiModeManager.class).setApplicationNightMode(renderingMode);
    }
}
