package com.liskovsoft.smartyoutubetv2.tv.presenter;

import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.leanback.widget.Presenter;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

/** MEETUBE: a row's "More" item as a glass pill, centered on the thumbnails, instead of an empty card. */
public class MoreButtonPresenter extends Presenter {
    private final VideoCardPresenter mCards;

    public MoreButtonPresenter(VideoCardPresenter cards) {
        mCards = cards;
    }

    @Override
    public ViewHolder onCreateViewHolder(ViewGroup parent) {
        float dp = parent.getResources().getDisplayMetrics().density;
        TextView button = new TextView(parent.getContext());
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setPadding(Math.round(22 * dp), 0, Math.round(22 * dp), 0);
        button.setTextColor(new android.content.res.ColorStateList(
                new int[][] {{android.R.attr.state_focused}, {}}, new int[] {0xFF111111, 0xFFFFFFFF}));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, pill(0xF2FFFFFF, 0x00000000, dp));
        bg.addState(new int[] {}, pill(0x33FFFFFF, 0x4DFFFFFF, dp));
        button.setBackground(bg);
        button.setDuplicateParentStateEnabled(true); // the frame takes focus and clicks, the pill shows them
        int height = Math.round(48 * dp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, height);
        lp.topMargin = Math.max(0, (mCards.getThumbHeight() - height) / 2); // on the thumbnails' middle line
        FrameLayout frame = new FrameLayout(parent.getContext());
        frame.addView(button, lp);
        frame.setFocusable(true);
        frame.setFocusableInTouchMode(true);
        return new ViewHolder(frame);
    }

    private static GradientDrawable pill(int fill, int stroke, float dp) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(24 * dp);
        d.setColor(fill);
        d.setStroke(Math.round(dp), stroke);
        return d;
    }

    @Override
    public void onBindViewHolder(ViewHolder holder, Object item) {
        ((TextView) ((FrameLayout) holder.view).getChildAt(0)).setText(((Video) item).getTitle() + "  ›");
    }

    @Override
    public void onUnbindViewHolder(ViewHolder holder) {
    }
}
