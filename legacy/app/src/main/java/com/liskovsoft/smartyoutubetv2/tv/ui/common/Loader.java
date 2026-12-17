package com.liskovsoft.smartyoutubetv2.tv.ui.common;

import android.app.Activity;
import android.content.Context;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * MEETUBE: the loading spinner picked in Settings > Main UI (MainUIData.getLoader), the same eight as the phone
 * app. Code-made spinners take {@link #drawable}; theme-made ones (NeonLoader styles) read ?attr/meetubeLoader,
 * which {@link #applyTo} sets per activity.
 */
public final class Loader {
    private static final String[] NAMES = {"neon", "frosted", "cookie", "frosted_cookie", "liquid_ring",
            "glass_orb", "morphing_blob", "glass_orbit"};
    private static final int[] DRAWABLES = {R.drawable.avd_neon_ring, R.drawable.avd_frosted_ring,
            R.drawable.meetube_loader, R.drawable.avd_frosted_cookie, R.drawable.avd_liquid_ring,
            R.drawable.avd_glass_orb, R.drawable.avd_morphing_blob, R.drawable.avd_glass_orbit};
    private static final int[] OVERLAYS = {R.style.Loader_Neon, R.style.Loader_Frosted, R.style.Loader_Cookie,
            R.style.Loader_FrostedCookie, R.style.Loader_LiquidRing, R.style.Loader_GlassOrb,
            R.style.Loader_MorphingBlob, R.style.Loader_GlassOrbit};

    private Loader() {
    }

    private static int index(Context context) {
        String name = MainUIData.instance(context).getLoader();
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) {
                return i;
            }
        }
        return 3; // frosted_cookie
    }

    public static int drawable(Context context) {
        return DRAWABLES[index(context)];
    }

    public static void applyTo(Activity activity) {
        activity.getTheme().applyStyle(OVERLAYS[index(activity)], true);
    }
}
