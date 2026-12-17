package com.liskovsoft.smartyoutubetv2.tv.presenter;

import android.os.Looper;
import android.os.MessageQueue;
import android.os.SystemClock;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * MEETUBE: makes spare cards while the app waits, one per idle moment of the main thread, into the grid's recycled
 * view pool. A card takes 7-18 ms to make on a low end TV (4 x 1.5 GHz), so the first rows reached by scrolling made
 * five in one frame and stuck for about 80 ms; with spare cards waiting, a new row only binds them.
 */
final class CardPoolWarmer {
    /** Pools already being filled. Rows share one pool, so the first row bound fills it for all of them. */
    private static final Map<RecyclerView.RecycledViewPool, Boolean> sWarmed =
            Collections.synchronizedMap(new WeakHashMap<>());

    private CardPoolWarmer() {
    }

    static void warm(RecyclerView grid, int count) {
        RecyclerView.RecycledViewPool pool = grid.getRecycledViewPool();
        if (sWarmed.put(pool, Boolean.TRUE) != null) {
            return;
        }

        Looper.myQueue().addIdleHandler(new MessageQueue.IdleHandler() {
            private int mType = -1;
            private final long mGiveUpAt = SystemClock.uptimeMillis() + 15_000; // waits for the first card

            @Override
            public boolean queueIdle() {
                RecyclerView.Adapter<?> adapter = grid.getAdapter();
                if (adapter == null || grid.getRecycledViewPool() != pool) {
                    return false;
                }
                if (mType == -1) {
                    if (grid.getChildCount() == 0) {
                        return SystemClock.uptimeMillis() < mGiveUpAt;
                    }
                    mType = grid.getChildViewHolder(grid.getChildAt(0)).getItemViewType();
                }
                if (!grid.isAttachedToWindow() || pool.getRecycledViewCount(mType) >= count) {
                    return false;
                }
                pool.putRecycledView(adapter.createViewHolder(grid, mType));
                return true;
            }
        });
    }
}
