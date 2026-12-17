package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/** Decorations are attached to browse's existing views; shared layouts and themes stay untouched. */
final class BrowseGlassDecoration {
    /**
     * MEETUBE: the sidebar (its glass panel, the list and the buttons above it) is drawn at 80% as one piece, around
     * the buttons' line, so they stay level with the clock. A view transform: the sizes inside, and the panel math
     * below, stay in the sidebar's own unscaled units. lb_browse_rows_margin_start puts the rows next to it.
     */
    private static final float SIDEBAR_SCALE = 0.8f;
    /** MEETUBE: the clock pill (and the title's other right-hand pills) at full size, held to the right edge. */
    private static final float CLOCK_SCALE = 1f;
    private final ViewGroup mRoot;
    private final View mBranding;
    private final View mHeaders;
    private final View mFade;
    private final View mGrid;
    private final int[] mGridPadding;
    private final boolean mGridClip;
    private final View mClock;
    private final View mTime;
    private final View mDate;
    private final Drawable mHeaderBackground;
    private final Drawable mClockBackground;
    private final int mFadeVisibility;
    private final int[] mHeaderPadding;
    private final int[] mClockPadding;
    private final float mHeaderElevation;
    private final ViewGroup mOrbRow;
    private boolean mEnabled;
    private boolean mClockStyled;
    private boolean mSidebarShown;
    private Drawable mPanel;
    private int mPanelTop;
    private int mPanelBottom;
    private int mPanelInset = -1;
    private int mListPaddingRight = -1;
    private ValueAnimator mRailAnimator;
    private float mRailOpen = 1f; // 0: the icon rail, 1: the full panel
    private boolean mRailEnabled = true;

    BrowseGlassDecoration(View root, View headers) {
        mRoot = (ViewGroup) root;
        mHeaders = headers;
        mFade = headers.findViewById(R.id.fade_out_edge);
        mGrid = headers.findViewById(R.id.browse_headers);
        mGridPadding = padding(mGrid);
        mGridClip = mGrid instanceof ViewGroup && ((ViewGroup) mGrid).getClipToPadding();
        if (mGrid instanceof RecyclerView) {
            ((RecyclerView) mGrid).setItemAnimator(new BrowseHeaderAnimator());
        }
        if (mGrid != null) {
            mGrid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updatePanel());
        }
        mTime = root.findViewById(R.id.global_time);
        mDate = root.findViewById(R.id.global_date);
        mClock = mTime != null ? (View) mTime.getParent().getParent() : null; // the pill: the heart + the clock
        mBranding = mClock != null ? (View) mClock.getParent() : null; // the pills on the title's right end
        if (mBranding != null) {
            mBranding.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                v.setPivotX(r - l);
                v.setPivotY((b - t) / 2f);
            });
        }
        mHeaderBackground = mHeaders != null ? mHeaders.getBackground() : null;
        mClockBackground = mClock != null ? mClock.getBackground() : null;
        mFadeVisibility = mFade != null ? mFade.getVisibility() : View.VISIBLE;
        mHeaderPadding = padding(mHeaders);
        mClockPadding = padding(mClock);
        mHeaderElevation = Build.VERSION.SDK_INT >= 21 && mHeaders != null ? mHeaders.getElevation() : 0;
        if (mClock != null) {
            // Checked before every frame: the title hides the time as INVISIBLE (no layout pass), which left an
            // empty pill; and a changed frame is skipped so the new padding is measured first (else "3:57 pm" -> ":57 pr").
            mClock.getViewTreeObserver().addOnPreDrawListener(() -> !updateClock());
        }
        View settingsOrb = root.findViewById(R.id.settings_orb);
        mOrbRow = settingsOrb != null ? (ViewGroup) settingsOrb.getParent() : null;
        if (mOrbRow != null) {
            // the row slides left of the title's start padding, which would clip it
            ((ViewGroup) mOrbRow.getParent()).setClipToPadding(false);
            // an orb shown or hidden (Settings, the account avatar) resizes the row: place it again (a plain
            // relayout, e.g. the clock ticking, must not snap a running slide)
            mOrbRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                v.setPivotX(0); // scaled from its first button's edge, on its own middle line
                v.setPivotY((b - t) / 2f);
                if (l != ol || r != or) {
                    shiftOrbs(false);
                    updatePanel();
                }
            });
        }
    }

    void setSidebarShown(boolean shown, boolean animate) {
        mSidebarShown = shown;
        shiftOrbs(animate);
        animateRail(shown ? 1f : 0f, animate);
    }

    /**
     * MEETUBE: the closed sidebar stays as an icon rail. One float drives a clip and the panel's alpha: no layout
     * pass, no blur, so the slide costs a redraw of the sidebar only.
     */
    private void animateRail(float target, boolean animate) {
        if (mRailAnimator != null) {
            mRailAnimator.cancel();
        }
        if (!animate) {
            applyRail(target);
            return;
        }
        mRailAnimator = ValueAnimator.ofFloat(mRailOpen, target);
        mRailAnimator.setDuration(280);
        mRailAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        mRailAnimator.addUpdateListener(a -> applyRail((float) a.getAnimatedValue()));
        mRailAnimator.start();
    }

    void setRailEnabled(boolean enabled) {
        mRailEnabled = enabled;
        applyRail(mRailOpen);
        if (mHeaders != null) {
            mHeaders.post(() -> applyRail(mRailOpen)); // the headers re-layout after a section change
        }
    }

    private void applyRail(float open) {
        mRailOpen = open;
        if (mHeaders == null || Build.VERSION.SDK_INT < 18) {
            return;
        }
        if (mPanel != null) {
            mPanel.setAlpha(255); // MEETUBE: the glass stays around the rail too
        }
        mHeaders.setAlpha(mEnabled && !mRailEnabled ? open : 1f); // no rail: nothing left behind once closed
        // the pills fade with the panel on the same frame, instead of popping at either end of the slide
        int pillAlpha = mRailEnabled ? Math.round(255 * open) : 255;
        ViewGroup grid = mGrid instanceof ViewGroup ? (ViewGroup) mGrid : null;
        for (int i = 0; grid != null && i < grid.getChildCount(); i++) {
            View label = grid.getChildAt(i).findViewById(R.id.header_label);
            Drawable pill = label != null ? ((View) label.getParent()).getBackground() : null;
            if (pill != null) {
                pill.setAlpha(pillAlpha);
            }
            if (label != null) {
                label.setAlpha(pillAlpha / 255f); // closed: icons only, no letters peeking past the rail
            }
        }
        if (!mEnabled || !mRailEnabled || open >= 1f || mHeaders.getWidth() == 0) {
            if (mPanel != null && mHeaders.getWidth() > 0) {
                // MEETUBE: the slide shrank the panel's bounds; open, it fills the sidebar again. The view sets a
                // background's bounds only when its own size changes, so a reopened sidebar kept the rail's width.
                mPanel.setBounds(0, 0, mHeaders.getWidth(), mHeaders.getHeight());
                mHeaders.invalidate();
            }
            mHeaders.setClipBounds(null);
            if (Build.VERSION.SDK_INT >= 21) {
                mHeaders.setClipToOutline(false);
            }
            return;
        }
        int margin = mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_inset);
        float rail = shift() + margin + (mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_rail_width) - margin)
                / mHeaders.getScaleX(); // the rail's edge in the sidebar's unscaled units
        float icon = railIconX();
        if (icon > 0) {
            rail = 2 * icon - shift() - margin - mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_padding); // the pill's edges equally far from the icons' middle
        }
        int full = mHeaders.getWidth() - mPanelInset; // the open panel's right edge
        int right = Math.round(rail + (full - rail) * open);
        if (mPanel != null) {
            mPanel.setBounds(0, 0, right + mPanelInset, mHeaders.getHeight()); // rounded at the moving edge
            mHeaders.invalidate();
        }
        if (Build.VERSION.SDK_INT >= 21) {
            // MEETUBE: clip to the panel's rounded shape, so a pill cut mid-slide ends in a curve, not a flat edge
            mClipRight = right;
            if (mHeaders.getOutlineProvider() != mPanelOutline) {
                mHeaders.setOutlineProvider(mPanelOutline);
            }
            mHeaders.setClipToOutline(true);
            mHeaders.invalidateOutline();
        } else {
            mHeaders.setClipBounds(new Rect(0, 0, right + 2, mHeaders.getHeight()));
        }
    }

    private int mClipRight;
    private final android.view.ViewOutlineProvider mPanelOutline = Build.VERSION.SDK_INT < 21 ? null : new android.view.ViewOutlineProvider() {
        @Override
        public void getOutline(View view, android.graphics.Outline outline) {
            outline.setRoundRect(0, mPanelTop, mClipRight, view.getHeight() - mPanelBottom,
                    31 * view.getResources().getDisplayMetrics().density);
        }
    };

    /** MEETUBE: the sections centered on the screen's height, never above the rows' top. */
    private int listTop() {
        int top = mGrid.getResources().getDimensionPixelSize(R.dimen.lb_browse_rows_margin_top);
        int count = itemCount();
        if (count > 0) {
            int screen = mRoot != null && mRoot.getHeight() > 0 ? mRoot.getHeight() : mGrid.getResources().getDisplayMetrics().heightPixels;
            top = Math.max(top, (screen - count * pitch()) / 2 - (mRoot != null ? layoutTop(mGrid) : 0));
        }
        return top;
    }

    private int pitch() {
        return mGrid.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_item_height) +
                mGrid.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_item_spacing);
    }

    private int itemCount() {
        RecyclerView.Adapter<?> adapter = mGrid instanceof RecyclerView ? ((RecyclerView) mGrid).getAdapter() : null;
        return adapter != null ? adapter.getItemCount() : 0;
    }

    void setEnabled(boolean enabled) {
        boolean changed = mEnabled != enabled;
        mEnabled = enabled;
        if (mHeaders != null) {
            if (enabled) {
                updatePanel();
            } else {
                mHeaders.setBackground(mHeaderBackground);
                if (mGrid != null) {
                    mGrid.setTranslationX(0);
                    mGrid.setTranslationY(0);
                }
                restorePadding(mHeaders, mHeaderPadding);
                ViewGroup.LayoutParams lp = mHeaders.getLayoutParams();
                if (lp != null && lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                    mHeaders.setLayoutParams(lp);
                }
            }
            if (mGrid != null) {
                // MEETUBE: 20dp inside the floating card; keep Leanback's fixed top and scrolling.
                int listInset = mGrid.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_inset) +
                        mGrid.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_padding);
                // MEETUBE: the sections sit centered on the screen's height, never above the rows' top.
                int listTop = listTop();
                mGrid.setPadding(enabled ? listInset : mGridPadding[0], enabled ? listTop : mGridPadding[1],
                        enabled && mListPaddingRight >= 0 ? mListPaddingRight : mGridPadding[2],
                        enabled ? Math.max(mGridPadding[3], listInset) : mGridPadding[3]);
                ((ViewGroup) mGrid).setClipToPadding(enabled || mGridClip);
            }
            if (Build.VERSION.SDK_INT >= 21) {
                mHeaders.setElevation(enabled ? 0 : mHeaderElevation);
            }
        }
        if (mFade != null) {
            mFade.setVisibility(enabled ? View.GONE : mFadeVisibility);
        }
        setScale(mHeaders, enabled ? SIDEBAR_SCALE : 1f);
        setScale(mOrbRow, enabled ? SIDEBAR_SCALE : 1f);
        setScale(mBranding, enabled ? CLOCK_SCALE : 1f);
        updateClock();
        if (changed) {
            shiftOrbs(false); // not on every call: browse re-applies glass per section, mid sidebar slide
        }
    }

    /**
     * With the sidebar open, the title's buttons (Settings, Search, account...) line up with the list's left edge,
     * 20dp inside the glass panel. Translation only, so the title's layout - shared with the sidebar-closed state,
     * where the buttons sit over the content - never changes.
     */
    private void shiftOrbs(boolean animate) {
        if (mOrbRow == null) {
            return;
        }
        View first = shownChild(mOrbRow, true);
        float target = 0;
        if (mEnabled && mSidebarShown && first != null && mOrbRow.getWidth() > 0) {
            // MEETUBE: use the panel's insets for both the orb row and the pills; inside the panel they are scaled
            // with it, from its left edge.
            int margin = mOrbRow.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_inset);
            float start = shift() + margin + mOrbRow.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_padding) *
                    mHeaders.getScaleX();
            target = start - (mOrbRow.getLeft() + first.getLeft() * mOrbRow.getScaleX());
        } else if (mEnabled && mRailEnabled && first != null && mOrbRow.getWidth() > 0) {
            // MEETUBE: closed: the first orb sits on the rail icons' middle line
            float center = railIconCenter();
            target = center - first.getWidth() * mOrbRow.getScaleX() / 2f - (mOrbRow.getLeft() + first.getLeft() * mOrbRow.getScaleX());
        }
        if (animate) {
            mOrbRow.animate().translationX(target).setDuration(250).setInterpolator(new DecelerateInterpolator()).start();
        } else if (mOrbRow.getTranslationX() != target) {
            mOrbRow.animate().cancel();
            mOrbRow.setTranslationX(target);
        }
    }

    /** MEETUBE: the first rail icon's middle x, in the sidebar's unscaled units; 0 before layout. */
    private float railIconX() {
        View child = mGrid instanceof ViewGroup && ((ViewGroup) mGrid).getChildCount() > 0 ? ((ViewGroup) mGrid).getChildAt(0) : null;
        View icon = child != null ? child.findViewById(R.id.header_icon) : null;
        if (icon == null || icon.getWidth() == 0) {
            return 0;
        }
        float x = icon.getWidth() / 2f;
        for (View v = icon; v != null && v != mHeaders; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            x += v.getLeft() + v.getTranslationX();
        }
        return x;
    }

    /** MEETUBE: how far the sidebar and the top-left buttons sit off the screen's left edge. */
    private int shift() {
        return mHeaders != null ? mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_shift) : 0;
    }

    /** MEETUBE: x of the rail icons' middle: list inset + pill start + half an icon. */
    private float railIconCenter() {
        android.content.res.Resources r = mOrbRow.getResources();
        return shift() + r.getDimensionPixelSize(R.dimen.browse_sidebar_panel_inset) + r.getDimensionPixelSize(R.dimen.browse_sidebar_panel_padding) +
                r.getDimensionPixelSize(R.dimen.browse_sidebar_item_padding_start) + r.getDimensionPixelSize(R.dimen.browse_sidebar_icon_size) / 2f;
    }

    /**
     * One width for everything on the panel: the buttons' row, Settings to the account, sets it. The list's right
     * padding ends every header's pill on the row's right edge (leanback wraps each header in a frame as wide as
     * the list, and the pill fills it), and the panel gives both sides 20dp of breathing room.
     */
    private void updatePanel() {
        if (mHeaders == null || !mEnabled) {
            return;
        }
        // MEETUBE: a dedicated sidebar card leaves the shared clock background untouched.
        int margin = mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_inset);
        int inner = mHeaders.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_panel_padding);
        int start = margin + inner;
        View first = mOrbRow != null && mOrbRow.getWidth() > 0 ? shownChild(mOrbRow, true) : null;
        View last = mOrbRow != null && mOrbRow.getWidth() > 0 ? shownChild(mOrbRow, false) : null;
        int rowWidth = first != null && last != null ? last.getRight() - first.getLeft() : 0;
        int right = rowWidth > 0 ? start + rowWidth : 0; // where shiftOrbs puts the row while the sidebar is open
        if (mOrbRow != null && mOrbRow.getHeight() > 0 && mHeaders.getHeight() > 0) {
            // SIDEBAR_SCALE's center: the panel's left edge, on the buttons' middle line
            mHeaders.setPivotX(margin);
            mHeaders.setPivotY(layoutTop(mOrbRow) + mOrbRow.getHeight() / 2f - layoutTop(mHeaders));
            fitScaledHeight(margin);
        }
        if (mGrid instanceof ViewGroup && right > 0 && mGrid.getWidth() > 0) {
            ViewGroup grid = (ViewGroup) mGrid;
            int paddingRight = Math.max(0, grid.getLeft() + grid.getWidth() - right + 2 * inner); // pills centered in the panel
            if (grid.getPaddingRight() != paddingRight) {
                mListPaddingRight = paddingRight;
                grid.setPadding(grid.getPaddingLeft(), grid.getPaddingTop(), paddingRight, grid.getPaddingBottom());
            }
            for (int i = 0; i < grid.getChildCount(); i++) {
                // and a pill that only wraps its label still reaches the edge
                View label = grid.getChildAt(i).findViewById(R.id.header_label);
                View pill = label != null ? (View) label.getParent() : null;
                if (pill != null && pill.getMinimumWidth() != rowWidth - 2 * inner) {
                    pill.setMinimumWidth(rowWidth - 2 * inner);
                }
            }
        }
        // the sidebar's width (lb_headers_fragment); nothing measured yet: the full width
        int width = mHeaders.getResources().getDimensionPixelSize(R.dimen.lb_browse_headers_width);
        int inset = right > 0 ? Math.max(0, width - right - inner) : margin;
        int top = margin, bottom = margin;
        int count = itemCount();
        if (mGrid != null && count > 0 && mHeaders.getHeight() > 0) {
            int listTop = listTop();
            if (mGrid.getPaddingTop() != listTop) { // the sections arrived after setEnabled: center them now
                mGrid.setPadding(mGrid.getPaddingLeft(), listTop, mGrid.getPaddingRight(), mGrid.getPaddingBottom());
            }
            int gridTop = layoutTop(mGrid) - layoutTop(mHeaders);
            int itemsTop = listTop;
            ViewGroup grid = (ViewGroup) mGrid;
            if (grid.getChildCount() > 0 && ((RecyclerView) mGrid).getChildAdapterPosition(grid.getChildAt(0)) == 0) {
                itemsTop = grid.getChildAt(0).getTop(); // where Leanback really put them
            }
            int shift = 0;
            if (mRoot != null && mRoot.getHeight() > 0 && grid.getChildCount() > 0) {
                // MEETUBE: Leanback's alignment ignores the padding: slide the list onto the middle line. Measured on
                // screen, since the sidebar is scaled; the shift is in its unscaled units.
                int[] root = new int[2], item = new int[2];
                mRoot.getLocationOnScreen(root);
                grid.getChildAt(0).getLocationOnScreen(item);
                float scale = mHeaders.getScaleY() * mGrid.getScaleY();
                float itemsMid = item[1] - root[1] + (count * pitch() - mGrid.getResources().getDimensionPixelSize(R.dimen.browse_sidebar_item_spacing)) * scale / 2f;
                float delta = (mRoot.getHeight() / 2f - itemsMid) / scale;
                shift = Math.round(mGrid.getTranslationY() + delta);
                if (Math.abs(delta) >= 1) {
                    mGrid.setTranslationY(shift);
                }
            }
            top = Math.max(margin, gridTop + shift + itemsTop - inner);
            bottom = Math.max(margin, mHeaders.getHeight() - (gridTop + shift + itemsTop + count * pitch() + inner));
        }
        if (inset == mPanelInset && top == mPanelTop && bottom == mPanelBottom && mPanel != null && mHeaders.getBackground() == mPanel) {
            return;
        }
        mPanelInset = inset;
        mPanelTop = top;
        mPanelBottom = bottom;
        mPanel = new InsetDrawable(ContextCompat.getDrawable(mHeaders.getContext(), R.drawable.browse_sidebar_panel),
                margin + shift() + inner, top, inset, bottom); // the right edge stays inside the sidebar
        if (mGrid != null && mGrid.getTranslationX() != shift() + inner) {
            mGrid.setTranslationX(shift() + inner); // MEETUBE: the sidebar sits a little off the screen's edge
        }
        mHeaders.setBackground(mPanel);
        applyRail(mRailOpen); // a new size moves the clip edge
        // InsetDrawable must not move the grid or its focus targets.
        restorePadding(mHeaders, mHeaderPadding);
    }

    /**
     * Scaled around a pivot near its top, a full-height sidebar ended at 80% of the screen. Taller by the scale's
     * share instead, so the panel's bottom gap matches its top gap.
     */
    private void fitScaledHeight(int margin) {
        View parent = (View) mHeaders.getParent();
        if (parent == null || parent.getHeight() == 0) {
            return;
        }
        float scale = mHeaders.getScaleY();
        float pivot = mHeaders.getPivotY();
        float topGap = mHeaders.getTop() + pivot - (pivot - margin) * scale; // the panel's top on screen
        int height = scale == 1f ? ViewGroup.LayoutParams.MATCH_PARENT :
                Math.round(margin + pivot + (parent.getHeight() - topGap - mHeaders.getTop() - pivot) / scale);
        ViewGroup.LayoutParams lp = mHeaders.getLayoutParams();
        if (lp != null && lp.height != height) {
            lp.height = height;
            mHeaders.setLayoutParams(lp);
        }
    }

    /** The view's top in the browse frame, as laid out (the title's slide and the sidebar's scale left out). */
    private int layoutTop(View view) {
        Rect rect = new Rect();
        mRoot.offsetDescendantRectToMyCoords(view, rect);
        return rect.top;
    }

    private static void setScale(View view, float scale) {
        if (view != null) {
            view.setScaleX(scale);
            view.setScaleY(scale);
        }
    }

    /** The first or last button on show: the row also holds INVISIBLE views (they take space, draw nothing). */
    private static View shownChild(ViewGroup group, boolean first) {
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = group.getChildAt(first ? i : count - 1 - i);
            if (child.getVisibility() == View.VISIBLE) {
                return child;
            }
        }
        return null;
    }

    private boolean updateClock() {
        if (mClock == null) {
            return false;
        }
        boolean visible = mTime.getVisibility() == View.VISIBLE ||
                (mDate != null && mDate.getVisibility() == View.VISIBLE);
        // MEETUBE: the pill (heart + clock) goes with the clock: the title hides the time while scrolled, and a
        // heart left behind floated alone over the rows.
        int visibility = visible ? View.VISIBLE : View.GONE;
        boolean changed = mClock.getVisibility() != visibility;
        if (changed) {
            mClock.setVisibility(visibility);
        }
        boolean style = mEnabled && visible;
        if (style == mClockStyled) {
            return changed;
        }
        mClockStyled = style;
        if (style) {
            mClock.setBackgroundResource(R.drawable.browse_glass_title_pill);
            float density = mClock.getResources().getDisplayMetrics().density;
            mClock.setPadding(Math.round(16 * density), Math.round(4 * density),
                    Math.round(16 * density), Math.round(4 * density));
        } else {
            mClock.setBackground(mClockBackground);
            restorePadding(mClock, mClockPadding);
        }
        return true;
    }

    private static int[] padding(View view) {
        return view == null ? new int[4] : new int[] {
                view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), view.getPaddingBottom()};
    }

    private static void restorePadding(View view, int[] padding) {
        view.setPadding(padding[0], padding[1], padding[2], padding[3]);
    }
}
