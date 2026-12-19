package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.locale.LocaleUtility;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;

/**
 * The way back from legacy mode. These screens are packed into MeeTube TV's APK, which has its own ones for normal mode:
 * its Mode.java turned legacy mode on, and ends it (this process, its services and jobs) as it finds the flag renamed.
 */
public class NormalMode {
    private static final String TAG = NormalMode.class.getSimpleName();
    private static final String MAIN_ACTIVITY_CLASS_NAME = "io.yash.meetube.tv.MainActivity";
    private static final String MEETUNE_CLASS_NAME = "io.yash.meetube.tv.MeeTuneScreen";
    private static final String MEETUNE_PACKAGE = "io.yash.meetube.tv.meetune";
    /** Where the newest release names MeeTune's version (normal mode's src/youtube/api/update.ts reads the same) */
    private static final String NEWEST = "https://raw.githubusercontent.com/yashoncode/meetube-tv/main/meetube_tv.json";
    private static final long ASK_EVERY_MS = 6 * 60 * 60 * 1000L;

    /**
     * The button in the accounts dialog. Nothing in the standalone build: it has no other mode.
     */
    public static void appendButton(Context context, AppDialogPresenter dialogPresenter) {
        Intent intent = new Intent().setClassName(context, MAIN_ACTIVITY_CLASS_NAME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        if (context.getPackageManager().resolveActivity(intent, 0) == null) {
            return;
        }

        dialogPresenter.appendSingleButton(UiOptionItem.from(context.getString(R.string.normal_mode), option -> {
            Utils.persistData(context);

            File files = context.getFilesDir();
            if (!new File(files, "legacy_mode").renameTo(new File(files, "legacy_left"))) {
                Log.e(TAG, "Can't leave legacy mode");
                return;
            }

            context.startActivity(intent);
        }));

        appendMeeTune(context, dialogPresenter);
    }

    /**
     * MeeTune (YouTube Music, an app of its own) under it, opened with the account selected here. The app's MeeTuneScreen
     * downloads it first if it isn't installed.
     */
    private static void appendMeeTune(Context context, AppDialogPresenter dialogPresenter) {
        Intent intent = new Intent().setClassName(context, MEETUNE_CLASS_NAME);

        if (Build.VERSION.SDK_INT < 24 || context.getPackageManager().resolveActivity(intent, 0) == null) {
            return;
        }

        boolean installed = context.getPackageManager().resolveActivity(
                new Intent().setClassName(MEETUNE_PACKAGE, "com.nuvio.tv.MainActivity"), 0) != null;

        appendMeeTune(context, dialogPresenter, intent, installed ? "MeeTune" : context.getString(R.string.get_meetune), false);

        if (installed) {
            SharedPreferences kept = context.getSharedPreferences("meetune", Context.MODE_PRIVATE);
            if (isNewer(kept.getString("newest", ""), installedVersion(context))) {
                appendMeeTune(context, dialogPresenter, intent, context.getString(R.string.update_meetune), true);
            }
            askNewest(kept);
        }
    }

    /** One entry that opens MeeTuneScreen with the account selected here; update: it installs the newest first */
    private static void appendMeeTune(Context context, AppDialogPresenter dialogPresenter, Intent screen, String title, boolean update) {
        dialogPresenter.appendSingleButton(UiOptionItem.from(title, option -> {
            Intent intent = new Intent(screen).putExtra("update", update);
            Account account = YouTubeServiceManager.instance().getSignInService().getSelectedAccount();

            if (account instanceof YouTubeAccount) {
                intent.putExtra("token", ((YouTubeAccount) account).getRefreshToken())
                        .putExtra("page", ((YouTubeAccount) account).getPageIdToken())
                        .putExtra("name", account.getName())
                        .putExtra("picture", account.getAvatarImageUrl());
            }

            intent.putExtra("language", LocaleUtility.getCurrentLocale(context).toLanguageTag()).putExtra("theme", "meetube");
            dialogPresenter.closeDialog();
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }));
    }

    @SuppressWarnings("deprecation")
    private static String installedVersion(Context context) {
        try {
            String version = context.getPackageManager().getPackageInfo(MEETUNE_PACKAGE, 0).versionName;
            return version != null ? version : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** The newest MeeTune the release names, kept for the next time the menu opens (asked at most every 6 hours) */
    private static void askNewest(SharedPreferences kept) {
        long now = System.currentTimeMillis();
        if (now - kept.getLong("asked", 0) < ASK_EVERY_MS) {
            return;
        }
        kept.edit().putLong("asked", now).apply();
        new Thread(() -> {
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(NEWEST).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                try (InputStream in = connection.getInputStream(); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    kept.edit().putString("newest", new JSONObject(all.next()).getJSONObject("package").optString("meetuneVersion")).apply();
                }
            } catch (Exception e) {
                Log.e(TAG, "MeeTune's newest version: %s", e.getMessage());
            }
        }, "meetune-newest").start();
    }

    /** Whether x.y.z newest is after installed */
    static boolean isNewer(String newest, String installed) {
        String[] a = newest.split("\\."), b = installed.split("\\.");
        try {
            for (int i = 0; i < Math.max(a.length, b.length); i++) {
                int x = i < a.length ? Integer.parseInt(a[i]) : 0, y = i < b.length ? Integer.parseInt(b[i]) : 0;
                if (x != y) {
                    return x > y;
                }
            }
        } catch (NumberFormatException e) {
            // (not x.y.z: nothing to offer)
        }
        return false;
    }
}
