package com.liskovsoft.smartyoutubetv2.tv.ui.browse.video;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.leanback.app.RowsSupportFragment;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ClassPresenterSelector;
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.OnItemViewSelectedListener;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.Row;
import androidx.leanback.widget.RowPresenter;
import androidx.leanback.widget.RowPresenter.ViewHolder;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.interfaces.VideoGroupPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.adapter.VideoGroupObjectAdapter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.ChannelHeaderPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.ChannelHeaderPresenter.ChannelHeaderCallback;
import com.liskovsoft.smartyoutubetv2.tv.presenter.HomeChipPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.MoreButtonPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.ShortsCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.VideoCardPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.CustomListRowPresenter;
import com.liskovsoft.smartyoutubetv2.tv.presenter.base.OnItemLongPressedListener;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.interfaces.VideoSection;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.BrowseGlassStyle;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.UriBackgroundManager;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public abstract class MultipleRowsFragment extends RowsSupportFragment implements VideoSection {
    private static final String TAG = MultipleRowsFragment.class.getSimpleName();
    /** MEETUBE: set on Home's fragment: its video cards are smaller, two more to a row. */
    public static final String ARG_HOME = "meetube_home";
    private UriBackgroundManager mBackgroundManager;
    private ArrayObjectAdapter mRowsAdapter;
    private ListRowPresenter mRowPresenter;
    private Map<Integer, VideoGroupObjectAdapter> mVideoGroupAdapters;
    private final List<VideoGroup> mPendingUpdates = new ArrayList<>();
    private VideoGroupPresenter mMainPresenter;
    private VideoCardPresenter mCardPresenter;
    private ShortsCardPresenter mShortsPresenter;
    // MEETUBE: a row's "More" item is a pill button, not an empty card
    private final androidx.leanback.widget.PresenterSelector mCardsAndMore = new androidx.leanback.widget.PresenterSelector() {
        private MoreButtonPresenter mMore;

        @Override
        public Presenter getPresenter(Object item) {
            if (item instanceof Video && ((Video) item).isContinuation()) {
                if (mMore == null) {
                    mMore = new MoreButtonPresenter(mCardPresenter);
                }
                return mMore;
            }
            return mCardPresenter;
        }
    };
    private final HomeChipPresenter mHomeChipPresenter = new HomeChipPresenter(); // MEETUBE: only Home's navigation row.
    private int mSelectedRowIndex = -1;
    private boolean mHomeFirstVideoPending; // MEETUBE: wait for asynchronous content, once per fresh load.
    private int mRowsAlignment = -1;
    private ChannelHeaderCallback mChannelHeaderCallback;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        mMainPresenter = getMainPresenter();
        boolean home = getArguments() != null && getArguments().getBoolean(ARG_HOME);
        mCardPresenter = home ? new HomeCardPresenter() : new VideoCardPresenter(BrowseGlassStyle.isBrowse(this));
        mShortsPresenter = new ShortsCardPresenter(BrowseGlassStyle.isBrowse(this));
        mBackgroundManager = ((LeanbackActivity) getActivity()).getBackgroundManager();

        setupAdapter();
        setupEventListeners();
        applyPendingUpdates();
    }

    /** MEETUBE: the row width that held n cards and their gaps holds n + 1.5, 14dp apart; the text keeps its size. */
    private static final class HomeCardPresenter extends VideoCardPresenter {
        HomeCardPresenter() {
            super(true);
        }

        @Override
        protected Pair<Integer, Integer> getCardDimensPx(Context context) {
            Pair<Integer, Integer> size = super.getCardDimensPx(context);
            int columns = GridFragmentHelper.getMaxColsNum(context, R.dimen.card_width,
                    MainUIData.instance(context).getVideoGridScale());
            int gap = context.getResources().getDimensionPixelSize(R.dimen.grid_item_horizontal_spacing);
            int width = (size.first + gap) * columns * 2 / (columns * 2 + 3) - homeGap(context);
            return new Pair<>(width, size.second * width / size.first);
        }

        @Override
        public Presenter.ViewHolder onCreateViewHolder(ViewGroup parent) {
            if (parent instanceof HorizontalGridView) {
                ((HorizontalGridView) parent).setHorizontalSpacing(homeGap(parent.getContext())); // the row the card goes in
            }
            return super.onCreateViewHolder(parent);
        }

        private static int homeGap(Context context) {
            return Math.round(14 * context.getResources().getDisplayMetrics().density);
        }
    }

    @Override
    public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // MEETUBE: measure the first row's real header height; leave all video presenters unchanged.
        view.getViewTreeObserver().addOnPreDrawListener(() -> !updateHomeAlignment());
        restorePosition();
    }

    @Override
    public void setAlignment(int alignment) {
        mRowsAlignment = alignment;
        super.setAlignment(alignment);
    }

    private boolean updateHomeAlignment() {
        if (getVerticalGridView() == null || mRowsAlignment < 0) {
            return false;
        }
        int alignment = mRowsAlignment;
        if (hasHomeChips() && getSelectedPosition() <= 1 && getParentFragment() != null &&
                getParentFragment().getView() != null) {
            ViewGroup orbs = getParentFragment().getView().findViewById(R.id.title_orbs);
            ViewHolder chips = findRowViewHolderByPosition(0);
            if (orbs == null || orbs.getHeight() == 0 || !(chips instanceof ListRowPresenter.ViewHolder)) {
                return false;
            }
            View chipRow = ((ListRowPresenter.ViewHolder) chips).getGridView();
            int[] orbsLocation = new int[2];
            int[] rowsLocation = new int[2];
            int[] chipsLocation = new int[2];
            orbs.getLocationOnScreen(orbsLocation); // the row is scaled from its left edge, on its middle line
            getVerticalGridView().getLocationOnScreen(rowsLocation);
            chipRow.getLocationOnScreen(chipsLocation);
            // MEETUBE: the chips sit on the top bar, level with its buttons and the clock: centred on the buttons' line.
            int chipsHeight = chipRow.getHeight() - chipRow.getPaddingTop() - chipRow.getPaddingBottom();
            alignment = orbsLocation[1] + Math.round(orbs.getHeight() * orbs.getScaleY() / 2) - rowsLocation[1] -
                    chipsHeight / 2 - chipRow.getPaddingTop();
            // and 16dp right of the last button: with the sidebar closed the buttons sit over the rows' start
            View lastOrb = null;
            for (int i = orbs.getChildCount() - 1; i >= 0 && lastOrb == null; i--) {
                lastOrb = orbs.getChildAt(i).getVisibility() == View.VISIBLE ? orbs.getChildAt(i) : null;
            }
            float orbsRight = lastOrb != null ? orbsLocation[0] + lastOrb.getRight() * orbs.getScaleX() : 0;
            float chipsLeft = chipsLocation[0] - chipRow.getTranslationX() + chipRow.getPaddingLeft();
            // whole pixels: the screen location is rounded with the old shift in it, so a fractional shift came out
            // different on every frame and the chips jittered by a pixel each time the clock redrew
            float shift = Math.max(0, Math.round(orbsRight + 16 * chipRow.getResources().getDisplayMetrics().density - chipsLeft));
            if (chipRow.getTranslationX() != shift) {
                chipRow.setTranslationX(shift);
            }
            // and end 16dp before the clock pill: longer labels (Spanish, German...) ran under it. The row clips to
            // its padding and scrolls the focused chip into the space left.
            View branding = getParentFragment().getView().findViewById(R.id.title_branding);
            if (branding != null && branding.getVisibility() == View.VISIBLE && branding.getWidth() > 0) {
                int[] brandingLocation = new int[2];
                branding.getLocationOnScreen(brandingLocation);
                float chipsRight = chipsLocation[0] - chipRow.getTranslationX() + shift + chipRow.getWidth();
                int end = Math.max(0, Math.round(chipsRight + 16 * chipRow.getResources().getDisplayMetrics().density -
                        brandingLocation[0]));
                if (chipRow.getPaddingRight() != end) {
                    chipRow.setPadding(chipRow.getPaddingLeft(), chipRow.getPaddingTop(), end, chipRow.getPaddingBottom());
                }
            }
            if (getSelectedPosition() == 1) {
                ViewHolder first = findRowViewHolderByPosition(1);
                if (!(first instanceof ListRowPresenter.ViewHolder)) {
                    return false;
                }
                Rect bounds = new Rect();
                getVerticalGridView().offsetDescendantRectToMyCoords(
                        ((ListRowPresenter.ViewHolder) first).getGridView(), bounds);
                alignment += bounds.top;
                bounds.setEmpty();
                getVerticalGridView().offsetDescendantRectToMyCoords(
                        ((ListRowPresenter.ViewHolder) chips).getGridView(), bounds);
                alignment -= bounds.top;
            }
        }
        if (getVerticalGridView().getWindowAlignmentOffset() == alignment) {
            return false;
        }
        getVerticalGridView().setWindowAlignmentOffset(alignment);
        return true;
    }

    private boolean hasHomeChips() {
        return mRowsAdapter != null && mRowsAdapter.size() > 0 &&
                mRowsAdapter.get(0) instanceof HomeChipPresenter.ChipRow;
    }

    @Override
    protected int getLastTitleRow() {
        return hasHomeChips() ? 1 : 0; // MEETUBE: the top bar stays over the chips and the first video row
    }

    /** MEETUBE: Home's chip row while it sits on the top bar's line (the bar shows over the first two rows), else null. */
    public View getHomeChipsView() {
        ViewHolder chips = hasHomeChips() && getSelectedPosition() <= 1 ? findRowViewHolderByPosition(0) : null;
        return chips instanceof ListRowPresenter.ViewHolder ? ((ListRowPresenter.ViewHolder) chips).getGridView() : null;
    }

    public boolean isHomeVideoReady() {
        return hasHomeChips() && mRowsAdapter.size() > 1 && !mHomeFirstVideoPending;
    }

    protected void addHeader(ChannelHeaderCallback callback) {
        mChannelHeaderCallback = callback;
    }

    protected abstract VideoGroupPresenter getMainPresenter();

    private void applyPendingUpdates() {
        // prevent modification within update method
        List<VideoGroup> copyArray = new ArrayList<>(mPendingUpdates);

        mPendingUpdates.clear();

        for (VideoGroup group : copyArray) {
            update(group);
        }
    }

    private void setupAdapter() {
        if (mVideoGroupAdapters == null) {
            mVideoGroupAdapters = new HashMap<>();
        }

        if (mRowsAdapter == null) {
            mRowPresenter = BrowseGlassStyle.isBrowse(this) ? BrowseGlassStyle.rowPresenter() : new CustomListRowPresenter();
            mRowPresenter.enableChildRoundedCorners(getMainUIData().isUiTweakEnabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS));
            if (BrowseGlassStyle.isBrowse(this)) {
                // Our card owns its 12dp outline; don't let the shared row helper replace it.
                mRowPresenter.enableChildRoundedCorners(false);
                mRowPresenter.setShadowEnabled(false);
                mRowPresenter.setHeaderPresenter(BrowseGlassStyle.rowHeaderPresenter());
            }

            ClassPresenterSelector presenterSelector = new ClassPresenterSelector();
            presenterSelector.addClassPresenter(ListRow.class, mRowPresenter);
            // MEETUBE: a separate row presenter prevents chip sizing/focus rules affecting video cards.
            presenterSelector.addClassPresenter(HomeChipPresenter.ChipRow.class, HomeChipPresenter.rowPresenter());
            presenterSelector.addClassPresenter(ChannelHeaderCallback.class, new ChannelHeaderPresenter());

            mRowsAdapter = new ArrayObjectAdapter(presenterSelector);
            setAdapter(mRowsAdapter);
        }
    }

    private void setupEventListeners() {
        setOnItemViewClickedListener(new ItemViewClickedListener());
        setOnItemViewSelectedListener(new ItemViewSelectedListener());
        mCardPresenter.setOnItemViewLongPressedListener(new ItemViewLongPressedListener());
        mShortsPresenter.setOnItemViewLongPressedListener(new ItemViewLongPressedListener());
    }

    @Override
    public void clear() {
        if (mRowsAdapter != null) {
            mRowsAdapter.clear();
            if (mChannelHeaderCallback != null) {
                mRowsAdapter.add(mChannelHeaderCallback);
            }
        }

        if (mVideoGroupAdapters != null) {
            mVideoGroupAdapters.clear();
        }

        // Reset the position (bug appeared after fragment been reused)
        setPosition(mChannelHeaderCallback != null ? 1 : 0);
    }

    private void removeByIndex(int idx) {
        if (mRowsAdapter != null && mRowsAdapter.size() > idx) {
            ListRow row = (ListRow) mRowsAdapter.get(idx);
            mRowsAdapter.remove(row);
            VideoGroupObjectAdapter group = (VideoGroupObjectAdapter) row.getAdapter();
            mVideoGroupAdapters.values().remove(group);
        }
    }

    private void removeById(int id) {
        if (mRowsAdapter != null) {
            VideoGroupObjectAdapter needed = mVideoGroupAdapters.get(id);
            for (int i = 0; i < mRowsAdapter.size(); i++) {
                Object row = mRowsAdapter.get(i);

                if (row instanceof ListRow) {
                    VideoGroupObjectAdapter adapter = (VideoGroupObjectAdapter) ((ListRow) row).getAdapter();
                    if (adapter == needed) {
                        mRowsAdapter.remove(row);
                        mVideoGroupAdapters.remove(id);
                    }
                }
            }
        }
    }

    private int findPositionById(int id) {
        if (mRowsAdapter != null) {
            VideoGroupObjectAdapter needed = mVideoGroupAdapters.get(id);
            for (int i = 0; i < mRowsAdapter.size(); i++) {
                Object row = mRowsAdapter.get(i);

                if (row instanceof ListRow) {
                    VideoGroupObjectAdapter adapter = (VideoGroupObjectAdapter) ((ListRow) row).getAdapter();
                    if (adapter == needed) {
                        return i;
                    }
                }
            }
        }

        return -1;
    }

    private boolean isComputingLayout(VideoGroup group) {
        int action = group.getAction();

        // Attempt to fix: IllegalStateException: Cannot call this method while RecyclerView is computing a layout or scrolling
        if ((action == VideoGroup.ACTION_SYNC || action == VideoGroup.ACTION_REPLACE) && getVerticalGridView() != null) {
            if (getVerticalGridView().isComputingLayout()) {
                return true;
            }
            int position = findPositionById(group.getId());
            if (position != -1) {
                RecyclerView.ViewHolder viewHolder = getVerticalGridView().findViewHolderForAdapterPosition(position);
                if (viewHolder != null) {
                    Object nestedRecyclerView = Helpers.getField(viewHolder, "mNestedRecyclerView");
                    if (nestedRecyclerView instanceof WeakReference) {
                        Object recyclerView = ((WeakReference<?>) nestedRecyclerView).get();
                        return recyclerView instanceof RecyclerView && ((RecyclerView) recyclerView).isComputingLayout();
                    }
                }
            }
        }

        return false;
    }

    @Override
    public boolean isEmpty() {
        if (mRowsAdapter == null) {
            return mPendingUpdates.isEmpty();
        }

        return mRowsAdapter.size() == 0;
    }

    @Override
    public void update(VideoGroup group) {
        if (isComputingLayout(group)) {
            return;
        }

        if (mVideoGroupAdapters == null) {
            mPendingUpdates.add(group);
            return;
        }

        // Correct position depending on the search bar presence
        if (group.getPosition() != -1 && mChannelHeaderCallback != null) {
            group.setPosition(group.getPosition() + 1);
        }

        int action = group.getAction();

        if (action == VideoGroup.ACTION_REPLACE) {
            if (BrowsePresenter.isHomeChipGroup(group)) {
                mHomeFirstVideoPending = group.getPosition() != 0;
                if (replaceHomeFeed(group)) {
                    return; // MEETUBE: preserve chips; fresh loads still wait for video row one.
                }
            }
            if (group.getPosition() == -1 || BrowsePresenter.isHomeChipGroup(group)) {
                clear(); // MEETUBE: a changed chip list must also discard the old feed.
            } else {
                removeById(group.getId());
            }
        } else if (action == VideoGroup.ACTION_REMOVE) {
            VideoGroupObjectAdapter adapter = mVideoGroupAdapters.get(group.getId());
            if (adapter != null) {
                adapter.remove(group);
            }
            return;
        } else if (action == VideoGroup.ACTION_SYNC) {
            VideoGroupObjectAdapter adapter = mVideoGroupAdapters.get(group.getId());
            if (adapter != null) {
                freeze(true);
                adapter.sync(group);
                freeze(false);
            }
            return;
        }

        if (group.isEmpty()) {
            return;
        }

        VideoGroupObjectAdapter existingAdapter = GridFragmentHelper.findRelatedAdapter(mVideoGroupAdapters, group, this::freeze);

        if (existingAdapter == null) {
            HeaderItem rowHeader = new HeaderItem(group.getTitle());
            int videoGroupId = group.getId(); // Create unique int from category.

            // MEETUBE: use the normal row-adapter presenter choice for the special chip Videos.
            boolean chips = BrowsePresenter.isHomeChipGroup(group);
            VideoGroupObjectAdapter videoGroupAdapter = chips || group.isShorts() ?
                    new VideoGroupObjectAdapter(group, chips ? mHomeChipPresenter : mShortsPresenter) :
                    new VideoGroupObjectAdapter(group, mCardsAndMore);

            mVideoGroupAdapters.put(videoGroupId, videoGroupAdapter);

            ListRow row = chips ? new HomeChipPresenter.ChipRow(videoGroupAdapter) : new ListRow(rowHeader, videoGroupAdapter);

            if (group.getPosition() == -1 || group.getPosition() > mRowsAdapter.size()) {
                mRowsAdapter.add(row);
            } else {
                mRowsAdapter.add(group.getPosition(), row);
            }
        } else {
            Log.d(TAG, "Continue row %s %s", group.getTitle(), System.currentTimeMillis());

            freeze(true);

            existingAdapter.add(group); // continue

            freeze(false);
        }

        if (BrowsePresenter.isHomeChipGroup(group)) {
            setPosition(mHomeFirstVideoPending ? 1 : 0);
        }
        restorePosition();
    }

    // MEETUBE: preserve row zero across feed switches/refreshes; rebuild it only if enabled chips changed.
    private boolean replaceHomeFeed(VideoGroup group) {
        VideoGroupObjectAdapter chips = mVideoGroupAdapters.get(group.getId());
        if (chips == null || chips.size() != group.getVideos().size()) {
            return false;
        }
        for (int i = 0; i < chips.size(); i++) {
            Video oldChip = (Video) chips.get(i);
            Video newChip = group.getVideos().get(i);
            if (!TextUtils.equals(oldChip.channelId, newChip.channelId) ||
                    !TextUtils.equals(oldChip.getTitle(), newChip.getTitle())) {
                return false;
            }
        }
        for (int i = mRowsAdapter.size() - 1; i > 0; i--) {
            removeByIndex(i);
        }
        chips.notifyItemRangeChanged(0, chips.size());
        setPosition(mHomeFirstVideoPending ? 1 : 0);
        return true;
    }

    private void restorePosition() {
        if (mHomeFirstVideoPending && hasHomeChips() && mRowsAdapter.size() > 1 && getVerticalGridView() != null) {
            // MEETUBE: select the first card only after its content row exists; chip switches skip this.
            ListRowPresenter.SelectItemViewHolderTask firstVideo = new ListRowPresenter.SelectItemViewHolderTask(0);
            firstVideo.setSmoothScroll(false);
            setSelectedPosition(1, false, firstVideo);
            mHomeFirstVideoPending = false;
            mSelectedRowIndex = -1;
            return;
        }
        setPosition(mSelectedRowIndex);

        // Maybe we don't need to load next group since all rows already fetched?
    }

    @Override
    public int getPosition() {
        return getSelectedPosition();
    }

    @Override
    public void setPosition(int index) {
        if (index < 0) {
            return;
        }

        if (mRowsAdapter != null && index < mRowsAdapter.size()) {
            setSelectedPosition(index, false);
            mSelectedRowIndex = -1;
        } else {
            mSelectedRowIndex = index;
        }
    }

    @Override
    public void selectItem(Video item) {
        // NOP
    }

    /**
     * Disable scrolling on partially updated rows. This prevent cards from misbehaving.
     */
    private void freeze(boolean freeze) {
        // Disable scrolling on partially updated rows. This prevent controls from misbehaving.
        if (mRowPresenter != null) {
            ViewHolder vh = getRowViewHolder(getSelectedPosition());
            if (vh instanceof ListRowPresenter.ViewHolder) {
                mRowPresenter.freeze(vh, freeze);
            }
        }
    }

    private MainUIData getMainUIData() {
        return MainUIData.instance(getContext());
    }

    private final class ItemViewLongPressedListener implements OnItemLongPressedListener {
        @Override
        public void onItemLongPressed(Presenter.ViewHolder itemViewHolder, Object item) {

            if (item instanceof Video) {
                mMainPresenter.onVideoItemLongClicked((Video) item);
            } else {
                Toast.makeText(getActivity(), item.toString(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private final class ItemViewClickedListener implements androidx.leanback.widget.OnItemViewClickedListener {
        @Override
        public void onItemClicked(Presenter.ViewHolder itemViewHolder, Object item,
                                  RowPresenter.ViewHolder rowViewHolder, Row row) {

            if (item instanceof Video) {
                mMainPresenter.onVideoItemClicked((Video) item);
            } else {
                Toast.makeText(getActivity(), item.toString(), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private final class ItemViewSelectedListener implements OnItemViewSelectedListener {
        @Override
        public void onItemSelected(Presenter.ViewHolder itemViewHolder, Object item,
                                   RowPresenter.ViewHolder rowViewHolder, Row row) {
            if (item instanceof Video && BrowsePresenter.isHomeChipItem((Video) item)) {
                return; // MEETUBE: navigation pills do not change the backdrop or trigger continuation.
            }
            mBackgroundManager.setBackgroundFrom(item instanceof Video ? (Video) item : null);
            if (item instanceof Video) {
                mMainPresenter.onVideoItemSelected((Video) item);

                checkScrollEnd((Video)item);
            }
        }

        private void checkScrollEnd(Video item) {
            for (VideoGroupObjectAdapter adapter : mVideoGroupAdapters.values()) {
                int index = adapter.indexOf(item);

                if (index != -1) {
                    int size = adapter.size();
                    if (index > (size - ViewUtil.ROW_SCROLL_CONTINUE_NUM)) {
                        mMainPresenter.onScrollEnd((Video) adapter.get(size - 1));
                    }
                    break;
                }
            }
        }
    }
}
