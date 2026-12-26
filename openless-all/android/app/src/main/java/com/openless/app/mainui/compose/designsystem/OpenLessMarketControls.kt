package com.openless.app.mainui.compose.designsystem

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.mochi.MarketDownloadButton
import com.openless.app.mainui.compose.designsystem.mochi.MarketDownloadState
import com.openless.app.mainui.compose.designsystem.mochi.MarketPullRefresh
import com.openless.app.mainui.compose.designsystem.mochi.MarketSearchBar
import com.openless.app.mainui.compose.designsystem.mochi.MarketSkeleton

@Composable
internal fun OpenLessMarketSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    placeholder: String,
    cancelText: String,
    modifier: Modifier = Modifier,
) {
    MarketSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        placeholder = placeholder,
        cancelText = cancelText,
        height = OpenLessTheme.tokens.spacing.searchBar,
        modifier = modifier,
    )
}

/** Product-facing install/download button state; fork download types remain adapter-internal. */
typealias OpenLessMarketDownloadState = MarketDownloadState

/**
 * Referenceable product-facing install/download states. The adapter nested objects stay the
 * single source of truth; this facade object exposes them in the designsystem root package so
 * feature screens never qualify a nested object through the [OpenLessMarketDownloadState] typealias.
 */
object OpenLessMarketDownloadStates {
    /** Not installed: shows the request label (获取 / 下载 / 更新). */
    val Idle: OpenLessMarketDownloadState get() = MarketDownloadState.Idle

    /** Queued or connecting: spinner ring. */
    val Waiting: OpenLessMarketDownloadState get() = MarketDownloadState.Waiting

    /** Installed / finished: shows the done label. */
    val Done: OpenLessMarketDownloadState get() = MarketDownloadState.Done
}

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
    // The fork handles pointer cancellation and TalkBack. Add only the product's
    // keyboard/focus target; the native contract has no cancel or open action.
    val actionable = enabled && state == MarketDownloadState.Idle
    val activate = { if (actionable) onClick() }
    MarketDownloadButton(
        state = state,
        label = label,
        onClick = activate,
        modifier = modifier.actionTarget(
            state = OpenLessComponentState(
                enabled = actionable,
                busy = state == MarketDownloadState.Waiting || state is MarketDownloadState.Loading,
            ),
            description = null,
            shape = OpenLessTheme.tokens.shapes.pill,
            onClick = activate,
        ),
        doneLabel = doneLabel,
        enabled = actionable,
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
    onRefresh: (suspend () -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier, OverscrollEffect) -> Unit,
) {
    MarketPullRefresh(listState = listState, onRefresh = onRefresh, modifier = modifier, content = content)
}
