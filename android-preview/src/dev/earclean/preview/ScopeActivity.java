package dev.earclean.preview;

import android.app.Activity;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

abstract class ScopeActivity extends Activity {
    private boolean darkAtCreation;
    private final ContentObserver nightModeChanges = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            refreshAppearance();
        }
    };

    @Override protected void onCreate(Bundle state) {
        darkAtCreation = ScopeUi.systemDark(this);
        super.onCreate(state);
    }

    @Override protected void onStart() {
        super.onStart();
        if (!ScopeApplication.hasFlymeRenderingOverride()) return;
        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor("ui_night_mode"), false, nightModeChanges);
        refreshAppearance();
    }

    @Override protected void onStop() {
        if (ScopeApplication.hasFlymeRenderingOverride()) {
            getContentResolver().unregisterContentObserver(nightModeChanges);
        }
        super.onStop();
    }

    private void refreshAppearance() {
        if (isFinishing() || isDestroyed()) return;
        ScopeApplication.updateRenderingMode(this);
        boolean dark = ScopeUi.systemDark(this);
        if (dark == darkAtCreation) return;
        darkAtCreation = dark;
        recreate();
    }
}
