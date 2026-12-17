package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import android.graphics.Outline;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.RowHeaderPresenter;
import androidx.leanback.widget.RowPresenter;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.CustomListRowPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.complexcardview.ComplexImageCardView;

/** Opt-in decoration for descendants of the browse fragment, never activity-wide styling. */
public final class BrowseGlassStyle {
    private BrowseGlassStyle() {
    }

    public static boolean isBrowse(Fragment fragment) {
        for (Fragment parent = fragment.getParentFragment(); parent != null; parent = parent.getParentFragment()) {
            if (parent instanceof BrowseFragment) {
                return true;
            }
        }
        return false;
    }

    public static void styleCard(ComplexImageCardView card) {
        card.setBackground(null);
        View info = card.findViewById(R.id.info_field);
        if (info != null) {
            info.setBackgroundResource(R.drawable.browse_glass_caption);
        }
        if (Build.VERSION.SDK_INT >= 21) {
            ViewOutlineProvider outline = new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline result) {
                    result.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                            12 * view.getResources().getDisplayMetrics().density);
                }
            };
            card.setOutlineProvider(outline);
            card.setClipToOutline(true);
            View image = card.findViewById(R.id.main_image_wrapper);
            if (image != null) {
                image.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline result) {
                        float r = 12 * view.getResources().getDisplayMetrics().density;
                        // bottom edge pushed past the view: square bottom corners, flush with the caption
                        result.setRoundRect(0, 0, view.getWidth(), view.getHeight() + Math.round(r), r);
                    }
                });
                image.setClipToOutline(true);
            }
        }
        View badge = card.findViewById(R.id.extra_text_badge);
        if (badge != null) {
            // MEETUBE: the time badge becomes a rounded glass pill, lifted off the progress line
            float density = badge.getResources().getDisplayMetrics().density;
            int padH = Math.round(7 * density);
            int padV = Math.round(2 * density);
            badge.setPaddingRelative(padH, padV, padH, padV);
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) badge.getLayoutParams();
            params.bottomMargin = Math.round(5 * density);
            params.setMarginEnd(Math.round(6 * density));
            badge.setLayoutParams(params);
        }
    }

    /**
     * MEETUBE: the focused card glows: a white ring around it and a lit caption, so the whole card reads as selected.
     * Driven from setSelected because Leanback's BaseCardView strips focused/selected from its drawable state.
     */
    public static void setCardSelected(ComplexImageCardView card, boolean selected) {
        View info = card.findViewById(R.id.info_field);
        if (info != null) {
            info.setBackgroundResource(selected ? R.drawable.browse_glass_caption_selected : R.drawable.browse_glass_caption);
        }
        if (Build.VERSION.SDK_INT >= 23) {
            android.graphics.drawable.Drawable ring = null;
            if (selected) {
                ring = card.getContext().getDrawable(R.drawable.browse_glass_card_ring).mutate();
                if (ring instanceof android.graphics.drawable.GradientDrawable) {
                    ((android.graphics.drawable.GradientDrawable) ring).setStroke(
                            Math.round(2 * card.getResources().getDisplayMetrics().density),
                            MainUIData.instance(card.getContext()).isGlowEnabled() ? ambientColor(card) : 0xE6FFFFFF);
                }
            }
            card.setForeground(ring);
        }
    }

    /** MEETUBE: the thumbnail's average color, lifted to a bright glow: the same tint as the blurred backdrop. */
    private static int ambientColor(ComplexImageCardView card) {
        android.graphics.drawable.Drawable thumb = card.getMainImageView() != null ? card.getMainImageView().getDrawable() : null;
        if (thumb == null || thumb.getIntrinsicWidth() <= 0 || thumb.getIntrinsicHeight() <= 0) {
            return 0xFFFFFFFF;
        }
        android.graphics.Bitmap px = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Rect old = new android.graphics.Rect(thumb.getBounds());
        thumb.setBounds(0, 0, 8, 8);
        thumb.draw(new android.graphics.Canvas(px));
        thumb.setBounds(old);
        // the thumbnail's most common hue (12 buckets, grey pixels ignored), averaged: the color that fills the blur
        float[] hsv = new float[3];
        float[] weight = new float[12], sumS = new float[12], sumV = new float[12], sumX = new float[12], sumY = new float[12];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                android.graphics.Color.colorToHSV(px.getPixel(x, y), hsv);
                if (hsv[1] < 0.15f || hsv[2] < 0.15f) {
                    continue;
                }
                int b = (int) (hsv[0] / 30f) % 12;
                double rad = Math.toRadians(hsv[0]);
                weight[b]++;
                sumS[b] += hsv[1];
                sumV[b] += hsv[2];
                sumX[b] += (float) Math.cos(rad);
                sumY[b] += (float) Math.sin(rad);
            }
        }
        int top = 0;
        for (int b = 1; b < 12; b++) {
            if (weight[b] > weight[top]) {
                top = b;
            }
        }
        if (weight[top] == 0) {
            return 0xE6FFFFFF; // a grey thumbnail: a white rim
        }
        float hue = (float) Math.toDegrees(Math.atan2(sumY[top], sumX[top]));
        hsv = new float[] {hue < 0 ? hue + 360 : hue, sumS[top] / weight[top], sumV[top] / weight[top]};
        hsv[1] = Math.min(1f, Math.max(hsv[1], 0.45f));
        hsv[2] = Math.max(hsv[2], 0.85f);
        return android.graphics.Color.HSVToColor(0xE6, hsv);
    }

    /** MeeTube's own sidebar icons; pinned channels and playlists keep their avatars. */
    static int headerIcon(long sectionId, int fallback) {
        switch ((int) sectionId) {
            case MediaGroup.TYPE_HOME: return R.drawable.browse_ic_home;
            case MediaGroup.TYPE_SHORTS: return R.drawable.browse_ic_shorts;
            case MediaGroup.TYPE_TRENDING: return R.drawable.browse_ic_trending;
            case MediaGroup.TYPE_KIDS_HOME: return R.drawable.browse_ic_kids;
            case MediaGroup.TYPE_SPORTS: return R.drawable.browse_ic_sports;
            case MediaGroup.TYPE_LIVE: return R.drawable.browse_ic_live;
            case MediaGroup.TYPE_MY_VIDEOS: return R.drawable.browse_ic_my_videos;
            case MediaGroup.TYPE_GAMING: return R.drawable.browse_ic_gaming;
            case MediaGroup.TYPE_NEWS: return R.drawable.browse_ic_news;
            case MediaGroup.TYPE_MUSIC: return R.drawable.browse_ic_music;
            case MediaGroup.TYPE_CHANNEL_UPLOADS: return R.drawable.browse_ic_subscriptions; // MEETUBE: shown as Subscriptions
            case MediaGroup.TYPE_SUBSCRIPTIONS: return R.drawable.browse_ic_subscriptions;
            case MediaGroup.TYPE_HISTORY: return R.drawable.browse_ic_history;
            case MediaGroup.TYPE_BLOCKED_CHANNELS: return R.drawable.browse_ic_blocked;
            case MediaGroup.TYPE_USER_PLAYLISTS: return R.drawable.browse_ic_playlists;
            case MediaGroup.TYPE_NOTIFICATIONS: return R.drawable.browse_ic_notifications;
            case MediaGroup.TYPE_PLAYBACK_QUEUE: return R.drawable.browse_ic_queue;
            default: return fallback;
        }
    }

    /** Called after each bind: the card's badge color (black, or red for LIVE / NEW) as a glass pill. */
    public static void styleBadge(ComplexImageCardView card, boolean red) {
        View badge = card.findViewById(R.id.extra_text_badge);
        if (badge != null) {
            badge.setBackgroundResource(red ? R.drawable.browse_glass_badge_red : R.drawable.browse_glass_badge);
        }
    }

    /**
     * A row whose cards scrolled past either end fades out across that end's padding instead of being cut at the
     * screen edge: the same fade on both sides (the row's start and end paddings are both 56dp).
     */
    public static CustomListRowPresenter rowPresenter() {
        return new CustomListRowPresenter() {
            @Override
            protected void initializeRowViewHolder(RowPresenter.ViewHolder holder) {
                super.initializeRowViewHolder(holder);
                HorizontalGridView grid = ((ListRowPresenter.ViewHolder) holder).getGridView();
                // Leanback fades [paddingLeft - offset - length, paddingLeft - offset] and draws nothing left
                // of it: the fade starts on the line the cards start on and is gone 20dp left of it. The right
                // edge mirrors it from the line the last card ends on. The focused card never reaches a fade:
                // the row keeps it centred, and a row scrolled to its end has nothing past the line to fade.
                float density = grid.getResources().getDisplayMetrics().density;
                int length = Math.round(20 * density);
                grid.setFadingLeftEdge(true);
                grid.setFadingLeftEdgeLength(length);
                grid.setFadingLeftEdgeOffset(0);
                grid.setFadingRightEdge(true); // MEETUBE: the same fade on the right end
                grid.setFadingRightEdgeLength(length);
                grid.setFadingRightEdgeOffset(0);
            }
        };
    }

    public static RowHeaderPresenter rowHeaderPresenter() {
        return new RowHeaderPresenter() {
            @Override
            protected void onSelectLevelChanged(ViewHolder holder) {
                // Keep the existing typeface, dimensions and layout; only change the title opacity.
                holder.view.setAlpha(1f);
                TextView title = holder.view.findViewById(androidx.leanback.R.id.row_header);
                if (title != null) {
                    title.setTextColor(0xD9FFFFFF);
                }
            }
        };
    }
}
