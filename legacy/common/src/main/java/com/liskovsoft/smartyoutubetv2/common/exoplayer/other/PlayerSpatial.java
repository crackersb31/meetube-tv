package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.audio.AudioProcessor;
import com.google.android.exoplayer2.audio.BaseAudioProcessor;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

import java.nio.ByteBuffer;

/**
 * MEETUBE: the phone's Wide spatial sound on the TV player: the stereo difference made louder plus a dulled
 * 15 ms crossfeed from the other side, at 0.82 to make room, and loud peaks dipped in level so nothing clips.
 * No head model: that one is for headphones and a TV plays through speakers. Changes glide in over ~50 ms.
 */
public final class PlayerSpatial {
    private static final String PREF = "meetube_spatial";
    public static final int OFF = 0;
    public static final int LIGHT = 1;
    public static final int WIDE = 2;
    private static final float[] AMOUNTS = {0f, 0.5f, 1f};
    /** The wanted amount, read on the audio thread. */
    private static volatile float sAmount = -1f;

    private PlayerSpatial() {
    }

    public static AudioProcessor processor(Context context) {
        sAmount = AMOUNTS[getSetting(context)];
        return new Processor();
    }

    public static int getSetting(Context context) {
        int level = AppPrefs.instance(context).getInt(PREF, OFF);
        return level >= OFF && level <= WIDE ? level : OFF;
    }

    public static void setSetting(Context context, int level) {
        AppPrefs.instance(context).putInt(PREF, level);
        sAmount = AMOUNTS[level];
    }

    private static final class Processor extends BaseAudioProcessor {
        private boolean mStereo;
        private float mWet;
        private float mGlide;
        private float[] mDelayL = new float[1];
        private float[] mDelayR = new float[1];
        private int mDelayPos;
        private float mFeedL;
        private float mFeedR;
        private float mLimit = 1f;
        private int mHold;
        private int mHoldSamples;
        private float mRelease;

        @Override
        public boolean configure(int sampleRateHz, int channelCount, int encoding) {
            // Anything but 16-bit stereo passes by untouched (isActive false); throwing here would stop playback.
            mStereo = channelCount == 2 && encoding == C.ENCODING_PCM_16BIT;
            return setInputFormat(sampleRateHz, channelCount, encoding);
        }

        @Override
        public boolean isActive() {
            return super.isActive() && mStereo;
        }

        @Override
        protected void onFlush() {
            if (!isActive()) {
                return;
            }
            mGlide = 1f - (float) Math.exp(-1.0 / (0.05 * sampleRateHz));
            mDelayL = new float[Math.max(1, Math.round(0.015f * sampleRateHz))];
            mDelayR = new float[mDelayL.length];
            mDelayPos = 0;
            mFeedL = mFeedR = 0f;
            mLimit = 1f;
            mHold = 0;
            mHoldSamples = Math.round(0.03f * sampleRateHz);
            mRelease = 1f - (float) Math.exp(-1.0 / (0.15 * sampleRateHz));
        }

        @Override
        public void queueInput(ByteBuffer input) {
            int size = input.remaining();
            if (size == 0) {
                return;
            }
            ByteBuffer output = replaceOutputBuffer(size);
            float goal = Math.max(0f, sAmount);
            if (goal == 0f && mWet < 1e-4f) {
                mWet = 0f;
                output.put(input);
                output.flip();
                return;
            }
            while (input.remaining() >= 4) {
                float l = input.getShort() / 32768f;
                float r = input.getShort() / 32768f;
                mWet += (goal - mWet) * mGlide;
                mFeedL += 0.3f * (mDelayR[mDelayPos] - mFeedL);
                mFeedR += 0.3f * (mDelayL[mDelayPos] - mFeedR);
                mDelayL[mDelayPos] = l;
                mDelayR[mDelayPos] = r;
                mDelayPos = mDelayPos + 1 == mDelayL.length ? 0 : mDelayPos + 1;
                float m = (l + r) * 0.5f;
                float s = (l - r) * 1.25f;
                l += ((m + s + 0.2f * mFeedL) * 0.82f - l) * mWet;
                r += ((m - s + 0.2f * mFeedR) * 0.82f - r) * mWet;
                float peak = Math.max(Math.abs(l), Math.abs(r)) * mLimit;
                if (peak > 0.9f) {
                    mLimit *= 0.9f / peak;
                    mHold = mHoldSamples;
                } else if (mHold > 0) {
                    mHold--;
                } else {
                    mLimit += (1f - mLimit) * mRelease;
                }
                output.putShort((short) Math.round(Math.max(-1f, Math.min(1f, l * mLimit)) * 32767f));
                output.putShort((short) Math.round(Math.max(-1f, Math.min(1f, r * mLimit)) * 32767f));
            }
            output.flip();
        }
    }
}
