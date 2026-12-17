package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;
import android.graphics.drawable.Drawable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.Action;
import com.liskovsoft.smartyoutubetv2.tv.R;

public class EqualizerAction extends Action {
    public EqualizerAction(Context context) {
        super(R.id.action_equalizer);
        Drawable uncoloredDrawable = ContextCompat.getDrawable(context, R.drawable.action_equalizer);

        setIcon(uncoloredDrawable);
        setLabel1(context.getString(
                R.string.equalizer));
    }
}
