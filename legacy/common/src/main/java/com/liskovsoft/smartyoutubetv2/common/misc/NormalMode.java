package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.content.Intent;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.File;

/**
 * The way back from legacy mode. These screens are packed into MeeTube TV's APK, which has its own ones for normal mode:
 * its Mode.java turned legacy mode on, and ends it (this process, its services and jobs) as it finds the flag renamed.
 */
public class NormalMode {
    private static final String TAG = NormalMode.class.getSimpleName();
    private static final String MAIN_ACTIVITY_CLASS_NAME = "io.yash.meetube.tv.MainActivity";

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
    }
}
