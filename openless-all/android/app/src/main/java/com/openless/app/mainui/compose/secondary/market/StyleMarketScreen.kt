package com.openless.app.mainui.compose.secondary.market

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadButton
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadState
import com.openless.app.mainui.compose.designsystem.OpenLessMarketDownloadStates
import com.openless.app.mainui.compose.designsystem.OpenLessMarketPullRefresh
import com.openless.app.mainui.compose.designsystem.OpenLessMarketSearchBar
import com.openless.app.mainui.compose.designsystem.OpenLessMarketSkeleton
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessStyleSurface
import com.openless.app.mainui.compose.designsystem.OpenLessStyleWindow
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.designsystem.styleCardGap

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
    fun skeleton(id: String): String = "$SKELETON.$id"
    fun card(id: String): String = "$ROOT.card.$id"
    fun install(id: String): String = "$ROOT.card.$id.install"
}

@Composable
fun StyleMarketScreen(
    state: StyleMarketState,
    onIntent: (StyleMarketIntent) -> Unit,
    modifier: Modifier = Modifier,
    installAvailable: Boolean = false,
    searchExpanded: Boolean = false,
    onSearchExpandedChange: (Boolean) -> Unit = {},
    onPullRefresh: suspend () -> Unit = { onIntent(StyleMarketIntent.Refresh) },
) {
    val tokens = OpenLessTheme.tokens
    val copy = StyleMarketCopy(openlessIsChinese(tokens.appearance.languageTag))
    val visibleItems = state.visibleItems
    val listState = rememberLazyListState()
    val detail = state.detailItem
    val loading = state.content is StyleMarketContent.Loading
    val covered = detail != null
    val mask = if (covered) Modifier.clearAndSetSemantics { invisibleToUser() } else Modifier
    Box(modifier.fillMaxSize().testTag(StyleMarketSemantics.ROOT)) {
        Column(
            modifier = Modifier.fillMaxSize().then(mask).padding(horizontal = tokens.spacing.page),
            verticalArrangement = Arrangement.spacedBy(styleCardGap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = tokens.spacing.page),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    copy.marketTitle(),
                    modifier = Modifier.weight(1f).testTag(StyleMarketSemantics.TITLE).semantics { heading() },
                    style = tokens.typography.largeTitle,
                )
                OpenLessIconButton(
                    label = copy.refreshDescription(),
                    state = OpenLessComponentState(enabled = !loading && !covered && state.pendingInstallStyleId == null),
                    modifier = Modifier.testTag(StyleMarketSemantics.REFRESH),
                    onClick = { onIntent(StyleMarketIntent.Refresh) },
                ) { OpenLessGlyph("refresh-cw", tokens.spacing.icon, it) }
            }
            val body = Modifier.weight(1f).fillMaxWidth()
            when {
                loading && visibleItems.isEmpty() -> MarketLoading(copy, body)
                state.content is StyleMarketContent.Error -> Column(body.verticalScroll(rememberScrollState())) {
                    OpenLessEmptyState(
                        title = copy.unavailableLabel(),
                        modifier = Modifier.testTag(StyleMarketSemantics.ERROR),
                        iconName = "triangle-alert",
                        actionLabel = copy.retryLabel(),
                        onAction = { onIntent(StyleMarketIntent.Retry) },
                    )
                }
                state.content is StyleMarketContent.Empty -> Column(body.verticalScroll(rememberScrollState())) {
                    OpenLessEmptyState(title = copy.marketEmptyLabel(), modifier = Modifier.testTag(StyleMarketSemantics.EMPTY))
                }
                else -> MarketCatalog(
                    state = state,
                    visibleItems = visibleItems,
                    onIntent = onIntent,
                    copy = copy,
                    listState = listState,
                    installAvailable = installAvailable,
                    onPullRefresh = onPullRefresh,
                    catalogModifier = body,
                )
            }
            if (covered) Spacer(Modifier.height(tokens.spacing.searchBar)) else OpenLessMarketSearchBar(
                query = state.query,
                onQueryChange = {
                    onSearchExpandedChange(true)
                    onIntent(StyleMarketIntent.SearchChanged(it))
                },
                expanded = searchExpanded,
                onExpandedChange = onSearchExpandedChange,
                placeholder = copy.searchPlaceholder(),
                cancelText = copy.cancelSearchLabel(),
                modifier = Modifier.testTag(StyleMarketSemantics.SEARCH)
                    .semantics { contentDescription = copy.searchDescription() },
            )
        }
        if (detail != null) {
            val close = { onIntent(StyleMarketIntent.CloseDetail) }
            OpenLessStyleWindow(detail.name, close) {
                StyleMarketDetail(
                    item = detail,
                    busy = state.pendingInstallStyleId == detail.id,
                    installAvailable = installAvailable,
                    canInstall = state.content is StyleMarketContent.Ready && state.pendingInstallStyleId == null,
                    copy = copy,
                    onClose = close,
                    onInstall = { onIntent(StyleMarketIntent.Install(detail.id)) },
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
    installAvailable: Boolean,
    onPullRefresh: suspend () -> Unit,
    catalogModifier: Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val refreshing = state.content is StyleMarketContent.Loading
    val covered = state.detailItem != null
    val interactive = !refreshing && !covered
    val idle = state.pendingInstallStyleId == null
    val loadingTag = if (refreshing) Modifier.testTag(StyleMarketSemantics.SKELETON)
        .semantics { stateDescription = copy.loadingDescription() } else Modifier
    OpenLessMarketPullRefresh(
        listState = listState,
        onRefresh = if (interactive && idle) onPullRefresh else null,
        modifier = catalogModifier.then(loadingTag),
    ) { holdModifier, overscroll ->
        LazyColumn(
            modifier = holdModifier.fillMaxSize().testTag(StyleMarketSemantics.LIST),
            state = listState,
            userScrollEnabled = !covered,
            overscrollEffect = overscroll,
            verticalArrangement = Arrangement.spacedBy(styleCardGap),
            contentPadding = PaddingValues(bottom = tokens.spacing.card),
        ) {
            items(visibleItems, key = { it.id }) { item ->
                // Only the actual card measures this keyed item. The skeleton follows
                // its lazy placement, including partially clipped rows and overscroll.
                Box(Modifier.fillMaxWidth()) {
                    val mask = if (refreshing) Modifier.alpha(0f).clearAndSetSemantics { invisibleToUser() } else Modifier
                    OpenLessStyleSurface(mask) {
                        StyleMarketCardBody(
                            item = item,
                            busy = state.pendingInstallStyleId == item.id,
                            copy = copy,
                            interactive = interactive,
                            installAvailable = installAvailable,
                            canInstall = interactive && idle,
                            onOpen = { onIntent(StyleMarketIntent.OpenDetail(item.id)) },
                            onInstall = { onIntent(StyleMarketIntent.Install(item.id)) },
                        )
                    }
                    if (refreshing) {
                        OpenLessMarketSkeleton(
                            loading = true,
                            modifier = Modifier.matchParentSize().testTag(StyleMarketSemantics.skeleton(item.id)),
                        ) { Spacer(Modifier.fillMaxSize()) }
                    }
                }
            }
            if (visibleItems.isEmpty()) item {
                OpenLessEmptyState(
                    title = copy.filteredEmptyLabel(),
                    modifier = Modifier.testTag(StyleMarketSemantics.EMPTY),
                    iconName = "search",
                    actionLabel = copy.clearSearchLabel(),
                    onAction = { onIntent(StyleMarketIntent.SearchChanged("")) },
                )
            }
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
private fun StyleMarketCardBody(
    item: StyleMarketItem,
    copy: StyleMarketCopy,
    busy: Boolean,
    interactive: Boolean,
    installAvailable: Boolean,
    canInstall: Boolean,
    onOpen: () -> Unit,
    onInstall: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    LaunchedEffect(interactive) {
        if (interactive && restore) {
            restore = false
            focus.requestFocus()
        }
    }
    val slotWidth = with(LocalDensity.current) { maxOf(74.dp, 64.sp.toDp() + 32.dp) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(tokens.spacing.card)) {
        val leading: @Composable (Modifier) -> Unit = { frame ->
            Column(
                modifier = frame.heightIn(min = tokens.spacing.touchTarget)
                    .testTag(StyleMarketSemantics.card(item.id))
                    .focusRequester(focus).onFocusChanged { focused = it.isFocused }
                    .clickable(enabled = interactive, role = Role.Button, onClickLabel = copy.openDetailsDescription(item.name)) {
                        if (interactive) {
                            restore = focused
                            onOpen()
                        }
                    }.semantics { stateDescription = copy.installStateDescription(item.installed) },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(item.name, style = tokens.typography.headline)
                BasicText(item.description, style = tokens.typography.subhead.copy(color = tokens.colors.contentSecondary))
                BasicText(copy.metadataSummary(item.author, item.downloads),
                    style = tokens.typography.caption.copy(color = tokens.colors.contentSecondary))
            }
        }
        val action: @Composable () -> Unit = {
            Box(Modifier.width(slotWidth), contentAlignment = Alignment.CenterEnd) {
                MarketInstall(item, busy, copy, installAvailable, canInstall, false, onInstall)
            }
        }
        if (maxWidth < slotWidth + 136.dp) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(styleCardGap)) {
                leading(Modifier.fillMaxWidth())
                action()
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(styleCardGap),
                verticalAlignment = Alignment.CenterVertically) {
                leading(Modifier.weight(1f))
                action()
            }
        }
    }
}

@Composable
private fun MarketInstall(
    item: StyleMarketItem,
    busy: Boolean,
    copy: StyleMarketCopy,
    installAvailable: Boolean,
    canInstall: Boolean,
    detail: Boolean,
    onInstall: () -> Unit,
) {
    val tag = if (detail) StyleMarketSemantics.DETAIL_INSTALL else StyleMarketSemantics.install(item.id)
    OpenLessMarketDownloadButton(
        state = downloadState(item, busy),
        label = if (detail) copy.installLabel() else copy.getLabel(),
        doneLabel = copy.installedLabel(),
        enabled = installAvailable && canInstall && !item.installed && !busy,
        onClick = onInstall,
        modifier = Modifier.testTag(tag).semantics {
            contentDescription = copy.installActionDescription(item.installed, item.name)
            if (busy) stateDescription = copy.installingLabel()
            else if (!item.installed && !installAvailable) stateDescription = copy.installUnavailableLabel()
        },
    )
}

@Composable
private fun StyleMarketDetail(
    item: StyleMarketItem,
    busy: Boolean,
    installAvailable: Boolean,
    canInstall: Boolean,
    copy: StyleMarketCopy,
    onClose: () -> Unit,
    onInstall: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(item.id) { closeFocus.requestFocus() }
    Column(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page).testTag(StyleMarketSemantics.DETAIL)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(item.name, Modifier.weight(1f).semantics { heading() }, style = tokens.typography.title, maxLines = 1)
            OpenLessSemanticButton(
                label = copy.closeLabel(),
                state = OpenLessComponentState(contentDescription = copy.closeDetailsDescription()),
                modifier = Modifier.testTag(StyleMarketSemantics.DETAIL_CLOSE).focusRequester(closeFocus),
                onClick = onClose,
            )
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
            OpenLessStyleSurface {
                Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(item.name, style = tokens.typography.headline)
                    BasicText(item.description, style = tokens.typography.body)
                    if (item.hasAuthorRow) MarketMetadataRow(copy.authorLabel(), item.author)
                    MarketMetadataRow(copy.downloadsLabel(item.downloads))
                    MarketMetadataRow(copy.likesLabel(item.likes))
                }
            }
            OpenLessStyleSurface {
                Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(copy.promptLabel(), Modifier.semantics { heading() }, style = tokens.typography.headline)
                    MarketPromptRow(copy, item.prompt)
                }
            }
            MarketInstall(item, busy, copy, installAvailable, canInstall, true, onInstall)
            if (!installAvailable && !item.installed) BasicText(copy.installUnavailableLabel(), style = tokens.typography.footnote)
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

/** Cold load only. No fake catalog entries or invisible button semantics. */
@Composable
private fun MarketLoading(copy: StyleMarketCopy, modifier: Modifier) {
    Column(
        modifier = modifier
            .testTag(StyleMarketSemantics.SKELETON)
            .semantics { contentDescription = copy.loadingDescription() },
        verticalArrangement = Arrangement.spacedBy(styleCardGap),
    ) {
        repeat(4) {
            OpenLessMarketSkeleton(loading = true, modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.fillMaxWidth().height(92.dp))
            }
        }
    }
}
