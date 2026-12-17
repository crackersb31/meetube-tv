package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.Equalizer;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.audio.AudioListener;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

/**
 * MEETUBE: the phone app's equalizer on the player's audio session: off, MeeTube's Bass boost or one of the TV's
 * own presets, picked in the player's menu and applied at once. Failures never stop the sound.
 */
public final class PlayerEqualizer implements AudioListener {
    private static final String TAG = PlayerEqualizer.class.getSimpleName();
    private static final String PREF = "meetube_equalizer";
    public static final int OFF = -1;
    public static final int BASS_BOOST = -2;
    @Nullable private static PlayerEqualizer sCurrent;
    private final Context mContext;
    @Nullable private Equalizer mEqualizer;
    private int mSessionId;

    public PlayerEqualizer(Context context) {
        mContext = context.getApplicationContext();
        sCurrent = this;
    }

    @Override
    public void onAudioSessionId(int audioSessionId) {
        if (audioSessionId == mSessionId) {
            return;
        }
        releaseEqualizer();
        mSessionId = audioSessionId;
        apply();
    }

    public static int getSetting(Context context) {
        return AppPrefs.instance(context).getInt(PREF, OFF);
    }

    public static void setSetting(Context context, int setting) {
        AppPrefs.instance(context).putInt(PREF, setting);
        PlayerEqualizer current = sCurrent;
        if (current != null) {
            current.apply();
        }
    }

    /** The TV's preset names, from a private silent session; empty when the TV has no equalizer. */
    public static String[] presetNames(Context context) {
        Equalizer probe = null;
        try {
            AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            int sessionId = manager != null ? manager.generateAudioSessionId() : 0;
            if (sessionId <= 0) {
                return new String[0];
            }
            probe = new Equalizer(0, sessionId);
            String[] names = new String[probe.getNumberOfPresets()];
            for (short i = 0; i < names.length; i++) {
                names[i] = probe.getPresetName(i);
            }
            return names;
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            Log.w(TAG, "Can't query equalizer: " + e);
            return new String[0];
        } finally {
            if (probe != null) {
                probe.release();
            }
        }
    }

    private void apply() {
        int setting = getSetting(mContext);
        if (setting == OFF) {
            releaseEqualizer(); // off is no effect at all, not a flat one
            return;
        }
        if (mSessionId <= 0) {
            return; // never the deprecated global output session (0)
        }
        try {
            if (mEqualizer == null) {
                mEqualizer = new Equalizer(0, mSessionId);
            }
            if (setting == BASS_BOOST) {
                short[] range = mEqualizer.getBandLevelRange();
                for (short band = 0; band < mEqualizer.getNumberOfBands(); band++) {
                    int level = bassBoost(mEqualizer.getCenterFreq(band) / 1000f);
                    mEqualizer.setBandLevel(band, (short) Math.max(range[0], Math.min(range[1], level)));
                }
            } else if (setting < mEqualizer.getNumberOfPresets()) {
                mEqualizer.usePreset((short) setting);
            }
            mEqualizer.setEnabled(true);
        } catch (RuntimeException | UnsatisfiedLinkError e) { // e.g. 5.1 audio, or no effect engine
            Log.w(TAG, "Can't apply equalizer: " + e);
            releaseEqualizer();
        }
    }

    /** The phone's Bass boost curve (+6 dB at 60 Hz, +4 at 150, +1 at 400, flat from 1 kHz), in millibels at {@code hz}. */
    private static int bassBoost(float hz) {
        float[] at = {60, 150, 400, 1000};
        int[] mb = {600, 400, 100, 0};
        if (hz <= at[0]) return mb[0];
        for (int i = 1; i < at.length; i++) {
            if (hz <= at[i]) { // straight between the points on a log scale, as an ear hears it
                double t = Math.log(hz / at[i - 1]) / Math.log(at[i] / at[i - 1]);
                return (int) Math.round(mb[i - 1] + t * (mb[i] - mb[i - 1]));
            }
        }
        return 0;
    }

    public void release() {
        if (sCurrent == this) {
            sCurrent = null;
        }
        releaseEqualizer();
        mSessionId = 0;
    }

    private void releaseEqualizer() {
        if (mEqualizer != null) {
            try {
                mEqualizer.release();
            } catch (RuntimeException e) {
                Log.w(TAG, "Can't release equalizer: " + e);
            }
            mEqualizer = null;
        }
    }
}
