package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.basic.MochiDownloadButton
import ui.feice.mochi.basic.MochiDownloadState
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle

/** P11 keeps the field visible even when it has relinquished input focus. */
@Composable
fun MarketSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    placeholder: String,
    cancelText: String,
    height: Dp,
    modifier: Modifier,
) {
    MochiSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        collapseToIcon = false,
        placeholder = placeholder,
        cancelText = cancelText,
        onSearch = { onExpandedChange(false) },
        height = height,
        modifier = modifier,
    )
}

/**
 * App-side install/download button state. The fork's [MochiDownloadState] sealed types stay
 * inside the adapter; the app boundary sees only these product-owned states.
 */
@Immutable
sealed interface MarketDownloadState {
    /** Not installed: shows the request label (获取 / 下载 / 更新). */
    data object Idle : MarketDownloadState

    /** Queued or connecting: spinner ring. */
    data object Waiting : MarketDownloadState

    /** Downloading: progress ring, [progress] in 0..1. */
    data class Loading(val progress: Float) : MarketDownloadState

    /** Installed / finished: shows the done label. */
    data object Done : MarketDownloadState
}

/** Pinned fork App Store capsule: text pill → waiting ring → progress ring → done pill. */
@Composable
fun MarketDownloadButton(
    state: MarketDownloadState,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    doneLabel: String = label,
    enabled: Boolean = true,
) {
    val forkState = when (state) {
        MarketDownloadState.Idle -> MochiDownloadState.Idle
        MarketDownloadState.Waiting -> MochiDownloadState.Waiting
        is MarketDownloadState.Loading -> MochiDownloadState.Loading(state.progress.coerceIn(0f, 1f))
        MarketDownloadState.Done -> MochiDownloadState.Done
    }
    MochiDownloadButton(
        state = forkState,
        label = label,
        onClick = onClick,
        modifier = modifier,
        doneLabel = doneLabel,
        enabled = enabled,
    )
}

/** Pinned fork skeleton placeholder: content keeps its layout while the grey block sweeps over it. */
@Composable
fun MarketSkeleton(
    loading: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    MochiSkeleton(
        loading = loading,
        modifier = modifier,
        shape = MochiRoundedRectangle(MochiListDefaults.SectionCorner),
        content = content,
    )
}

/**
 * Pinned fork pull-to-refresh host. The adapter owns the overscroll effect and refresh state;
 * the list receives the same overscroll through [content]'s second argument, while the first
 * argument carries the hold modifier that leaves room under the indicator while refreshing.
 */
@Composable
fun MarketPullRefresh(
    listState: LazyListState,
    onRefresh: (suspend () -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier, OverscrollEffect) -> Unit,
) {
    val overscroll = rememberMochiOverscrollEffect()
    val refreshState = rememberMochiRefreshState(overscroll, listState, onRefresh)
    Box(modifier.clipToBounds()) {
        content(Modifier.mochiRefreshHold(refreshState), overscroll)
        if (onRefresh != null || refreshState.isRefreshing) {
            MochiRefreshIndicator(state = refreshState, modifier = Modifier.align(Alignment.TopCenter))
        }
    }
}
