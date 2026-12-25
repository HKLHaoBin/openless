package com.openless.app.mainui.compose.designsystem

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.mochi.MarketDownloadButton
import com.openless.app.mainui.compose.designsystem.mochi.MarketDownloadState
import com.openless.app.mainui.compose.designsystem.mochi.MarketPullRefresh
import com.openless.app.mainui.compose.designsystem.mochi.MarketSkeleton

/** Product-facing install/download button state; fork download types remain adapter-internal. */
typealias OpenLessMarketDownloadState = MarketDownloadState

/** Pinned fork App Store download capsule, surfaced through the OpenLess design system facade. */
@Composable
fun OpenLessMarketDownloadButton(
    state: OpenLessMarketDownloadState,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    doneLabel: String = label,
    enabled: Boolean = true,
) {
    MarketDownloadButton(
        state = state,
        label = label,
        onClick = onClick,
        modifier = modifier,
        doneLabel = doneLabel,
        enabled = enabled,
    )
}

/** Pinned fork skeleton placeholder for the market catalog while the load seam is pending. */
@Composable
fun OpenLessMarketSkeleton(
    loading: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    MarketSkeleton(loading = loading, modifier = modifier, content = content)
}

/**
 * Pinned fork pull-to-refresh host. [content] receives the hold modifier and the overscroll
 * effect the list must attach through its `overscrollEffect` parameter.
 */
@Composable
fun OpenLessMarketPullRefresh(
    listState: LazyListState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier, OverscrollEffect) -> Unit,
) {
    MarketPullRefresh(listState = listState, onRefresh = onRefresh, modifier = modifier, content = content)
}
