package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

/**
 * A fixed colour behind the home screen, in place of the tint taken from the focused video.
 */
public class AppBackground {
    private static final String KEY = "app_background";
    public static final String[] NAMES = {"Midnight", "Arcade", "VHS", "Mission Control", "Cinema"};
    /** Top left, middle, bottom right */
    private static final String[][] COLORS = {
            {"#2a4170", "#0b1222", "#0e1830"},
            {"#4a1a7a", "#14002b", "#1c0040"},
            {"#1f3a27", "#0c0c0c", "#101010"},
            {"#164150", "#071318", "#0a1c24"},
            {"#4a1517", "#1a0507", "#120304"}};

    /** One of NAMES, or null to follow the focused video */
    public static String get(Context context) {
        return AppPrefs.instance(context).getString(KEY, null);
    }

    public static void set(Context context, String name) {
        AppPrefs.instance(context).putString(KEY, name);
    }

    /** Null to follow the focused video */
    public static Drawable create(Context context) {
        String name = get(context);

        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) {
                int[] colors = {Color.parseColor(COLORS[i][0]), Color.parseColor(COLORS[i][1]), Color.parseColor(COLORS[i][2])};
                return new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
            }
        }

        return null;
    }
}
