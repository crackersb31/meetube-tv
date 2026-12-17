package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * The app wide font. Takes effect on the next app start.
 */
public class AppFont {
    private static final String TAG = AppFont.class.getSimpleName();
    private static final String KEY = "app_font";
    public static final String[] NAMES = {"Atkinson Hyperlegible", "Nunito", "Space Grotesk", "Barlow Condensed"};
    private static final int[] FONTS = {R.font.atkinson, R.font.nunito, R.font.space_grotesk, R.font.barlow_condensed};
    private static final String[] FAMILIES = {"sans-serif", "sans-serif-condensed", "sans-serif-medium", "sans-serif-light"};
    private static boolean sIsApplied;

    /** One of NAMES, or null for the TV's own font */
    public static String get(Context context) {
        return AppPrefs.instance(context).getString(KEY, null);
    }

    public static void set(Context context, String name) {
        AppPrefs.instance(context).putString(KEY, name);
    }

    /** True when the activities should ask for the "sans-serif" family, i.e. a font was swapped in */
    public static boolean isApplied() {
        return sIsApplied;
    }

    @SuppressWarnings("unchecked")
    public static void apply(Context context) {
        String name = get(context);

        if (name == null || Build.VERSION.SDK_INT < 26) {
            return;
        }

        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) {
                try {
                    // The layouts ask for the system families by name, so swap what those names point to
                    Typeface font = context.getResources().getFont(FONTS[i]);
                    Field field = Typeface.class.getDeclaredField("sSystemFontMap");
                    field.setAccessible(true);
                    Map<String, Typeface> fonts = (Map<String, Typeface>) field.get(null);

                    for (String family : FAMILIES) {
                        fonts.put(family, font);
                    }

                    sIsApplied = true;
                } catch (Exception e) {
                    Log.e(TAG, "Can't change the font: %s", e);
                }
            }
        }
    }
}
