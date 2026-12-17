package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Hides videos by words in the title or by length.
 */
public class ContentFilterData implements ProfileChangeListener {
    private static final String CONTENT_FILTER_DATA = "content_filter_data";
    @SuppressLint("StaticFieldLeak")
    private static ContentFilterData sInstance;
    private final AppPrefs mPrefs;
    private String mWords;
    private String[] mWordList;
    private int mMinMinutes;
    private int mMaxMinutes;

    private ContentFilterData(Context context) {
        mPrefs = AppPrefs.instance(context);
        mPrefs.addListener(this);
        restoreState();
    }

    public static ContentFilterData instance(Context context) {
        if (sInstance == null) {
            sInstance = new ContentFilterData(context.getApplicationContext());
        }

        return sInstance;
    }

    /** Comma separated, as typed */
    public String getWords() {
        return mWords;
    }

    public void setWords(String words) {
        mWords = words;
        parseWords();
        persistState();
    }

    public int getMinMinutes() {
        return mMinMinutes;
    }

    public void setMinMinutes(int minutes) {
        mMinMinutes = minutes;
        persistState();
    }

    public int getMaxMinutes() {
        return mMaxMinutes;
    }

    public void setMaxMinutes(int minutes) {
        mMaxMinutes = minutes;
        persistState();
    }

    /**
     * @param durationMs zero or less if unknown (live, channel, playlist): the length limits don't apply
     */
    public boolean isHidden(String title, long durationMs) {
        if (durationMs > 0 && ((mMinMinutes > 0 && durationMs < mMinMinutes * 60_000L)
                || (mMaxMinutes > 0 && durationMs > mMaxMinutes * 60_000L))) {
            return true;
        }

        if (title == null || mWordList.length == 0) {
            return false;
        }

        String lower = title.toLowerCase(Locale.ROOT);

        for (String word : mWordList) {
            if (lower.contains(word)) {
                return true;
            }
        }

        return false;
    }

    private void parseWords() {
        List<String> words = new ArrayList<>();

        if (mWords != null) {
            for (String word : mWords.split(",")) {
                if (!word.trim().isEmpty()) {
                    words.add(word.trim().toLowerCase(Locale.ROOT));
                }
            }
        }

        mWordList = words.toArray(new String[0]);
    }

    private void persistState() {
        // The words go last: mergeData loses the delimiter after an empty first value
        mPrefs.setProfileData(CONTENT_FILTER_DATA, Helpers.mergeData(mMinMinutes, mMaxMinutes, mWords));
    }

    private void restoreState() {
        String[] split = Helpers.splitData(mPrefs.getProfileData(CONTENT_FILTER_DATA));

        mMinMinutes = Helpers.parseInt(split, 0, 0);
        mMaxMinutes = Helpers.parseInt(split, 1, 0);
        mWords = Helpers.parseStr(split, 2);
        parseWords();
    }

    @Override
    public void onProfileChanged() {
        restoreState();
    }
}
