// MeeTune TV (../../../../../../../../meetune): YouTube Music as an app of its own, downloaded only if the viewer wants it
// (the logo's menu, src/youtube/main.ts logoEntries). It has no entry on the home screen and no sign-in: it is opened
// here, with the account in use.
package io.yash.meetube.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

final class MeeTune {
    static final String ID = "io.yash.meetube.tv.meetune";
    /** What it is told (its MainActivity.kt) */
    static final String[] FIELDS = {"token", "page", "name", "picture", "language", "theme", "clock", "dim"};

    private MeeTune() {
    }

    /** Whether this device can run it: Android 7, and ARM code (its script engine is built for ARM alone), its own or
     * translated */
    static boolean fits() {
        return Build.VERSION.SDK_INT >= 24 && String.join(" ", Build.SUPPORTED_ABIS).contains("arm");
    }

    /** The version installed, "" none. Only one signed as this app is it: it is handed the account */
    @SuppressWarnings("deprecation")
    static String version(Context context) {
        PackageManager packages = context.getPackageManager();
        try {
            String version = packages.getPackageInfo(ID, 0).versionName;
            return packages.checkSignatures(context.getPackageName(), ID) == PackageManager.SIGNATURE_MATCH && version != null ? version : "";
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** Opens it with the account (JSON: FIELDS), for a result it never gives: Android
     * names the app that asked only then, and MeeTune listens to this one alone. False: it is not there */
    static boolean open(Activity from, String account) {
        if (version(from).isEmpty()) {
            return false;
        }
        Intent intent = new Intent().setClassName(ID, "com.nuvio.tv.MainActivity").putExtra("meetube", true);
        try {
            JSONObject fields = new JSONObject(account);
            for (String field : FIELDS) {
                intent.putExtra(field, fields.optString(field));
            }
            from.startActivityForResult(intent, MainActivity.MEETUNE);
            return true;
        } catch (JSONException | RuntimeException e) {
            return false;
        }
    }
}
