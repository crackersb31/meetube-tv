package io.yash.meetube.tv;

import android.app.Application;
import android.os.Build;
import android.webkit.WebView;

import androidx.startup.AppInitializer;

import com.liskovsoft.smartyoutubetv2.tv.ui.main.MainApplication;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

import okhttp3.internal.platform.PlatformInitializer;

/** The app in each of its processes: legacy mode's screens (Mode) run in one of their own, ":legacy", and only there are
 * they set up; normal mode's start does nothing of theirs */
public final class App extends MainApplication {
    @Override
    public void onCreate() {
        if (!processName().endsWith(Mode.PROCESS)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 28) {
            // (two processes cannot share a web view's files; the legacy screens make one for YouTube's checks)
            WebView.setDataDirectorySuffix("legacy");
        }
        // (OkHttp's own start runs in the main process alone)
        AppInitializer.getInstance(this).initializeComponent(PlatformInitializer.class);
        super.onCreate();
    }

    private static String processName() {
        if (Build.VERSION.SDK_INT >= 28) {
            return Application.getProcessName();
        }
        try (BufferedReader in = new BufferedReader(new FileReader("/proc/self/cmdline"))) {
            return in.readLine().trim();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }
}
