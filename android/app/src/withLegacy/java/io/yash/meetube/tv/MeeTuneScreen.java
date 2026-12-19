// MeeTune opened from Legacy mode's account menu (legacy/common NormalMode.java), with the account selected there; downloaded
// and installed first if it is not on the device, or if Legacy's "Update MeeTune" asks for the newest ("update"). Normal mode does the same from its page (MainActivity, src/youtube/main.ts).
package io.yash.meetube.tv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;

public final class MeeTuneScreen extends Activity {
    /** Where the newest release names its APKs (src/youtube/api/update.ts reads the same) */
    private static final String NEWEST = "https://raw.githubusercontent.com/yashoncode/meetube-tv/main/meetube_tv.json";

    private TextView text;
    private Updater updater;
    private boolean front;
    private boolean ready;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        text = new TextView(this);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(24);
        text.setTextColor(0xfff1f1f1);
        setContentView(text);
        updater = new Updater(this, (what, more) -> runOnUiThread(() -> heard(what, more)));
        updater.register();
        if (!MeeTune.version(this).isEmpty() && !getIntent().getBooleanExtra("update", false)) {
            ready = true;
        } else if (state == null && MeeTune.fits()) {
            text.setText("MeeTune");
            new Thread(this::download, "meetune").start();
        } else {
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
        openReady();
    }

    @Override
    protected void onPause() {
        front = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        updater.unregister();
        super.onDestroy();
    }

    /** MeeTune closed: back to Legacy mode */
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        finish();
    }

    private void download() {
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(NEWEST).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            try (InputStream in = connection.getInputStream(); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                updater.start(new JSONObject(all.next()).getJSONObject("package").getString("downloadUrl_meetune"), MeeTune.ID);
            }
        } catch (Exception e) {
            runOnUiThread(() -> heard("failed", String.valueOf(e.getMessage())));
        }
    }

    private void heard(String what, String more) {
        if (what.equals("progress")) {
            text.setText(more.equals("-1") ? "MeeTune" : "MeeTune " + more + "%");
        } else if (what.equals("done")) {
            ready = true;
            openReady();
        } else if (what.equals("failed")) {
            Toast.makeText(this, "MeeTune: " + more, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    /** Opens it, once it is installed and this screen is in front again (Android's question about it was over it) */
    private void openReady() {
        if (!ready || !front) {
            return;
        }
        ready = false;
        JSONObject account = new JSONObject();
        try {
            for (String field : MeeTune.FIELDS) {
                String value = getIntent().getStringExtra(field);
                account.put(field, value == null ? "" : value);
            }
        } catch (JSONException e) {
            // (never: the names are there)
        }
        if (!MeeTune.open(this, account.toString())) {
            finish();
        }
    }
}
