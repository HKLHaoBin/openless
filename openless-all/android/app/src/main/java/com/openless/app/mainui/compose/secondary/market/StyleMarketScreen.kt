package com.openless.app.mainui.compose.secondary.market

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadButton
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadState
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadStates
import com.openless.app.mainui.compose.designsystem.OpenLessMarketPullRefresh
import com.openless.app.mainui.compose.designsystem.OpenLessMarketSkeleton
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

object StyleMarketSemantics {
    const val ROOT = "openless.market.secondary"
    const val TITLE = "$ROOT.title"
    const val LIST = "$ROOT.list"
    const val SKELETON = "$ROOT.skeleton"
    const val SEARCH = "$ROOT.search"
    const val REFRESH = "$ROOT.refresh"
    const val EMPTY = "$ROOT.empty"
    const val ERROR = "$ROOT.error"
    const val DETAIL = "$ROOT.detail"
    const val DETAIL_CLOSE = "$DETAIL.close"
    const val DETAIL_INSTALL = "$DETAIL.install"
    const val DETAIL_MODAL_BARRIER = "$DETAIL.modal_barrier"
    const val DETAIL_MODAL_BARRIER_Z_INDEX = 3f
    fun card(id: String): String = "$ROOT.card.$id"
    fun install(id: String): String = "$ROOT.card.$id.install"
}

@Composable
fun StyleMarketScreen(
    state: StyleMarketState,
    onIntent: (StyleMarketIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val motionMillis = tokens.motion.screenMillis
    val copy = StyleMarketCopy(openlessIsChinese(tokens.appearance.languageTag))
    val visibleItems = state.visibleItems
    val listState = rememberLazyListState()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(StyleMarketSemantics.ROOT),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.page),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    copy.marketTitle(),
                    modifier = Modifier.testTag(StyleMarketSemantics.TITLE).semantics { heading() },
                    style = tokens.typography.largeTitle,
                )
                OpenLessSemanticButton(
                    label = copy.refreshLabel(),
                    state = OpenLessComponentState(contentDescription = copy.refreshDescription()),
                    modifier = Modifier.testTag(StyleMarketSemantics.REFRESH),
                    onClick = { onIntent(StyleMarketIntent.Refresh) },
                )
            }
            when (val content = state.content) {
                StyleMarketContent.Loading -> if (visibleItems.isEmpty()) {
                    MarketLoading(visibleItems = visibleItems, copy = copy)
                } else {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MarketCatalog(
                            state = state,
                            visibleItems = visibleItems,
                            onIntent = onIntent,
                            copy = copy,
                            listState = listState,
                            interactive = false,
                            catalogModifier = Modifier.fillMaxSize(),
                        )
                        MarketLoading(
                            visibleItems = visibleItems,
                            copy = copy,
                        )
                    }
                }
                is StyleMarketContent.Error -> MarketError(copy = copy) {
                    onIntent(StyleMarketIntent.Retry)
                }
                is StyleMarketContent.Empty -> MarketEmpty(copy)
                is StyleMarketContent.Ready -> MarketCatalog(
                    state = state,
                    visibleItems = visibleItems,
                    onIntent = onIntent,
                    copy = copy,
                    listState = listState,
                    interactive = true,
                    catalogModifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(StyleMarketRouteContract.SEARCH_CLEARANCE_DP.dp))
        }
        OpenLessGlassSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.page, vertical = 12.dp)
                .zIndex(2f)
                .testTag(StyleMarketSemantics.SEARCH),
            contentDescription = copy.searchDescription(),
        ) {
            OpenLessSearchField(
                query = state.query,
                onQueryChange = { onIntent(StyleMarketIntent.SearchChanged(it)) },
                placeholder = copy.searchPlaceholder(),
                contentDescription = copy.searchDescription(),
            )
        }
        if (state.detailItem != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.colors.canvas.copy(alpha = 0.32f))
                    .zIndex(StyleMarketSemantics.DETAIL_MODAL_BARRIER_Z_INDEX)
                    .testTag(StyleMarketSemantics.DETAIL_MODAL_BARRIER)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { change -> change.consume() }
                            }
                        }
                    },
            )
        }
        AnimatedVisibility(
            visible = state.detailItem != null,
            enter = fadeIn(tween(motionMillis)),
            exit = fadeOut(tween(motionMillis)),
            modifier = Modifier.align(Alignment.Center).zIndex(4f),
        ) {
            state.detailItem?.let { item ->
                StyleMarketDetail(
                    item = item,
                    busy = state.pendingInstallStyleId == item.id,
                    copy = copy,
                    onClose = { onIntent(StyleMarketIntent.CloseDetail) },
                    onInstall = { onIntent(StyleMarketIntent.Install(item.id)) },
                )
            }
        }
    }
}

@Composable
private fun MarketCatalog(
    state: StyleMarketState,
    visibleItems: List<StyleMarketItem>,
    onIntent: (StyleMarketIntent) -> Unit,
    copy: StyleMarketCopy,
    listState: LazyListState,
    interactive: Boolean,
    catalogModifier: Modifier,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessMarketPullRefresh(
        listState = listState,
        onRefresh = { onIntent(StyleMarketIntent.Refresh) },
        modifier = catalogModifier,
    ) { holdModifier, overscroll ->
        LazyColumn(
            modifier = holdModifier.fillMaxWidth().testTag(StyleMarketSemantics.LIST),
            state = listState,
            overscrollEffect = overscroll,
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            contentPadding = PaddingValues(bottom = (StyleMarketRouteContract.SEARCH_CLEARANCE_DP + 24).dp),
        ) {
            items(visibleItems, key = { it.id }) { item ->
                StyleMarketCard(
                    item = item,
                    busy = state.pendingInstallStyleId == item.id,
                    copy = copy,
                    interactive = interactive,
                    onOpen = { onIntent(StyleMarketIntent.OpenDetail(item.id)) },
                    onInstall = { onIntent(StyleMarketIntent.Install(item.id)) },
                )
            }
            if (visibleItems.isEmpty()) item { MarketFilteredEmpty(copy) }
        }
    }
}

@Composable
private fun downloadState(item: StyleMarketItem, busy: Boolean): OpenLessMarketDownloadState = when {
    item.installed -> OpenLessMarketDownloadStates.Done
    busy -> OpenLessMarketDownloadStates.Waiting
    else -> OpenLessMarketDownloadStates.Idle
}

@Composable
private fun StyleMarketCard(
    item: StyleMarketItem,
    busy: Boolean,
    copy: StyleMarketCopy,
    interactive: Boolean,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(StyleMarketSemantics.card(item.id))
            .semantics {
                contentDescription = "${item.name}, ${item.description}"
                stateDescription = copy.installStateDescription(item.installed)
            }
            .padding(tokens.spacing.card),
    ) {
        StyleMarketCardBody(
            item = item,
            copy = copy,
            busy = busy,
            interactive = interactive,
            onOpen = onOpen,
            onInstall = onInstall,
        )
    }
}

/**
 * Shared card row so the real catalog card and the loading placeholder skeleton keep
 * the identical footprint: a `weight(1f)` text column (name, conditional author row,
 * wrapped description, metadata) followed by the Details and install capsules. The
 * skeleton hands this same body to [OpenLessMarketSkeleton]; mirroring the row layout
 * — rather than a fixed six-card × four-row strip — keeps card position and height stable
 * across a refresh even when an author row is absent or the description wraps to
 * multiple lines on a narrow screen (MKT-01 in-place equal-height layout).
 */
@Composable
private fun StyleMarketCardBody(
    item: StyleMarketItem,
    copy: StyleMarketCopy,
    busy: Boolean,
    interactive: Boolean,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(item.name, style = tokens.typography.headline)
            if (item.hasAuthorRow) {
                BasicText(item.author, style = tokens.typography.caption)
            }
            BasicText(item.description, style = tokens.typography.subhead)
            BasicText(
                copy.metadataSummary(item.downloads, item.likes),
                style = tokens.typography.caption,
            )
        }
        OpenLessSemanticButton(
            label = copy.detailsLabel(),
            state = OpenLessComponentState(
                enabled = interactive,
                contentDescription = if (interactive) copy.openDetailsDescription(item.name) else null,
            ),
            onClick = onOpen,
        )
        OpenLessMarketDownloadButton(
            state = downloadState(item, busy),
            label = copy.installLabel(),
            doneLabel = copy.installedLabel(),
            enabled = interactive && !item.installed,
            onClick = onInstall,
            modifier = if (interactive) {
                Modifier
                    .testTag(StyleMarketSemantics.install(item.id))
                    .semantics { contentDescription = copy.installActionDescription(item.installed, item.name) }
            } else {
                Modifier
            },
        )
    }
}

@Composable
private fun StyleMarketDetail(
    item: StyleMarketItem,
    busy: Boolean,
    copy: StyleMarketCopy,
    onClose: () -> Unit,
    onInstall: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(tokens.spacing.page)
            .testTag(StyleMarketSemantics.DETAIL),
        contentDescription = copy.openDetailsDescription(item.name),
    ) {
        Column(
            modifier = Modifier
                .padding(tokens.spacing.card)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(item.name, style = tokens.typography.title)
                OpenLessSemanticButton(
                    label = copy.closeLabel(),
                    state = OpenLessComponentState(contentDescription = copy.closeDetailsDescription()),
                    modifier = Modifier.testTag(StyleMarketSemantics.DETAIL_CLOSE),
                    onClick = onClose,
                )
            }
            if (item.author.isNotBlank()) {
                MarketMetadataRow(copy.authorLabel(), item.author)
            }
            BasicText(item.description, style = tokens.typography.body)
            // The formatter label already owns the count number; the row renders the label alone
            // so the detail panel never repeats the numeric value (e.g. "1 download 1").
            MarketMetadataRow(copy.downloadsLabel(item.downloads))
            MarketMetadataRow(copy.likesLabel(item.likes))
            MarketPromptRow(copy, item.prompt)
            OpenLessMarketDownloadButton(
                state = downloadState(item, busy),
                label = copy.installLabel(),
                doneLabel = copy.installedLabel(),
                enabled = !item.installed,
                onClick = onInstall,
                modifier = Modifier
                    .testTag(StyleMarketSemantics.DETAIL_INSTALL)
                    .semantics { contentDescription = copy.installActionDescription(item.installed, item.name) },
            )
        }
    }
}

@Composable
private fun MarketMetadataRow(label: String) {
    val tokens = OpenLessTheme.tokens
    BasicText(label, style = tokens.typography.body)
}

@Composable
private fun MarketMetadataRow(label: String, value: String) {
    val tokens = OpenLessTheme.tokens
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = tokens.typography.caption.copy(color = tokens.colors.contentSecondary))
        BasicText(value, style = tokens.typography.body)
    }
}

@Composable
private fun MarketPromptRow(copy: StyleMarketCopy, prompt: String) {
    val tokens = OpenLessTheme.tokens
    BasicText(
        copy.promptDisplay(prompt),
        style = tokens.typography.body,
    )
}

/**
 * Placeholder catalog rendered on a cold first load while [StyleMarketContent.Loading]
 * is active. When a cached prior page exists, the skeleton mirrors those same visible
 * entries so row count, position, conditional author caption and wrapped/short description
 * height match the mounted real cards behind it; on a cold first load (no cache) the
 * built-in fixtures cover both card shapes instead. Each placeholder card reuses
 * [StyleMarketCardBody] inside the [OpenLessMarketSkeleton] wrapper. The skeleton keeps a
 * dedicated [StyleMarketSemantics.SKELETON] tag; the [StyleMarketSemantics.LIST] tag stays
 * on the real scrollable list so semantics scroll targeting never resolves to the placeholder.
 */
@Composable
private fun MarketLoading(
    visibleItems: List<StyleMarketItem>,
    copy: StyleMarketCopy,
) {
    val tokens = OpenLessTheme.tokens
    val placeholders = if (visibleItems.isNotEmpty()) {
        visibleItems.map { cached ->
            cached.copy(installed = false, prompt = "")
        }
    } else {
        marketLoadingPlaceholders()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag(StyleMarketSemantics.SKELETON)
            .semantics { contentDescription = copy.loadingDescription() },
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        placeholders.forEach { item ->
            OpenLessMarketSkeleton(
                loading = true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OpenLessGlassSurface(
                    modifier = Modifier.padding(tokens.spacing.card),
                ) {
                    StyleMarketCardBody(
                        item = item,
                        copy = copy,
                        busy = false,
                        interactive = false,
                        onOpen = {},
                        onInstall = {},
                    )
                }
            }
        }
    }
}

/**
 * Placeholder entries for the loading skeleton. The no-author fixture exercises the
 * omitted author row; the author-present fixture exercises the reserved author caption.
 * The description length mirrors a catalog entry that wraps onto multiple lines on a
 * narrow screen so the placeholder description height matches a wrapped real entry.
 */
private fun marketLoadingPlaceholders(): List<StyleMarketItem> = listOf(
    StyleMarketItem(
        id = "skeleton-no-author",
        name = "Style name",
        description = "Placeholder description that wraps onto several lines so the " +
            "placeholder card keeps the same multi-line height as a real wrapped entry.",
        downloads = 0,
        author = "",
        likes = 0,
    ),
    StyleMarketItem(
        id = "skeleton-with-author",
        name = "Style name",
        description = "Placeholder description that wraps onto several lines so the " +
            "placeholder card keeps the same multi-line height as a real wrapped entry.",
        downloads = 0,
        author = "Placeholder author",
        likes = 0,
    ),
    StyleMarketItem(
        id = "skeleton-short-description",
        name = "Style name",
        description = "Short description.",
        downloads = 0,
        author = "",
        likes = 0,
    ),
)

@Composable
private fun MarketEmpty(copy: StyleMarketCopy) {
    val tokens = OpenLessTheme.tokens
    BasicText(
        copy.marketEmptyLabel(),
        modifier = Modifier.fillMaxWidth().testTag(StyleMarketSemantics.EMPTY),
        style = tokens.typography.body,
    )
}

@Composable
private fun MarketFilteredEmpty(copy: StyleMarketCopy) {
    val tokens = OpenLessTheme.tokens
    BasicText(copy.filteredEmptyLabel(), style = tokens.typography.body)
}

@Composable
private fun MarketError(copy: StyleMarketCopy, onRetry: () -> Unit) {
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = Modifier.fillMaxWidth().testTag(StyleMarketSemantics.ERROR),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        // The native seam message is an internal fail-closed reason and must never bypass the
        // localized fallback label; the visible error always renders the market unavailable copy.
        BasicText(copy.unavailableLabel(), style = tokens.typography.body)
        OpenLessSemanticButton(
            label = copy.retryLabel(),
            state = OpenLessComponentState(contentDescription = copy.retryDescription()),
            onClick = onRetry,
        )
    }
}
