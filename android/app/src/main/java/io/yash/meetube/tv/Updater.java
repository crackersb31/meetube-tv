// Installs a newer MeeTube TV over the one running, or MeeTune (MeeTune.java) beside it: the APK goes from the web straight into an install session of
// Android's package installer, which asks the viewer to confirm (and, the first time, to allow this app to install apps).
// The page asks for it (Shell.update) and hears how it goes in window.meetubeUpdate(state, text): "progress" with the
// percent ("-1": not known), "installing" once the confirmation is open, "done" once it is installed (never heard of the
// app itself, which Android ends for it), "failed" with the reason.
package io.yash.meetube.tv;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.os.Build;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class Updater {
    interface Say {
        void say(String state, String text);
    }

    private static final String STATUS = "io.yash.meetube.tv.UPDATE_STATUS";
    /** Only the app's own releases are downloaded, whatever the page asks */
    private static final String FROM = "https://github.com/yashoncode/meetube-tv/releases/download/";

    private final Context context;
    private final Say say;
    private boolean busy;

    Updater(Context context, Say say) {
        this.context = context;
        this.say = say;
    }

    /** Hears the installer's word on the session: the viewer's confirmation to open, or a failure to tell */
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        @SuppressWarnings("deprecation")
        public void onReceive(Context c, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                    say.say("installing", "");
                }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                say.say("done", "");
            } else {
                String why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                say.say("failed", why == null ? "" : why);
            }
        }
    };

    void register() {
        IntentFilter filter = new IntentFilter(STATUS);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    void unregister() {
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException e) {
            // (never registered)
        }
    }

    /** Downloads the APK at url, of the app with this id, into a new install session and commits it; one at a time */
    void start(String url, String id) {
        if (busy || !url.startsWith(FROM)) {
            return;
        }
        busy = true;
        new Thread(() -> {
            try {
                download(url, id);
            } catch (Exception e) {
                say.say("failed", e.getMessage() == null ? e.toString() : e.getMessage());
            } finally {
                busy = false;
            }
        }, "update").start();
    }

    private void download(String url, String app) throws Exception {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app);
        int id = installer.createSession(params);
        PackageInstaller.Session session = installer.openSession(id);
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            if (connection.getResponseCode() != 200) {
                throw new java.io.IOException("HTTP " + connection.getResponseCode());
            }
            long size = connection.getContentLengthLong();
            try (InputStream in = connection.getInputStream(); OutputStream out = session.openWrite("meetube.apk", 0, size)) {
                byte[] buffer = new byte[65536];
                long done = 0;
                int last = -2;
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    done += n;
                    int percent = size > 0 ? (int) (done * 100 / size) : -1;
                    if (percent != last) {
                        last = percent;
                        say.say("progress", String.valueOf(percent));
                    }
                }
                session.fsync(out);
            }
            Intent status = new Intent(STATUS).setPackage(context.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(context, id, status, flags).getIntentSender());
        } catch (Exception e) {
            session.abandon();
            throw e;
        } finally {
            session.close();
        }
    }
}
