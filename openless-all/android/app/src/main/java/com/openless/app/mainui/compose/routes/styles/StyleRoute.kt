package com.openless.app.mainui.compose.routes.styles

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessStyleCard
import com.openless.app.mainui.compose.designsystem.PrimaryDockLayout
import com.openless.app.mainui.compose.designsystem.styleCardGap
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSearchMode
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

object StyleRouteSemantics {
    const val ROOT = "routes.styles.root"
    const val SEARCH = "routes.styles.search"
    const val LIST = "routes.styles.list"
    const val LOADING = "routes.styles.loading"
    const val EMPTY = "routes.styles.empty"
    const val ERROR = "routes.styles.error"
    const val UNAVAILABLE = "routes.styles.unavailable"
    const val EDIT = "routes.styles.edit"
    const val IMPORT = "routes.styles.import"
    const val NOTICE = "routes.styles.notice"
    const val DOCK_CLEARANCE = "routes.styles.dock-clearance"
    const val CLOSE = "routes.styles.close"
    const val COPY = "routes.styles.copy"
    const val PARTIAL = "routes.styles.partial"

    fun card(id: String): String = "$ROOT.card.$id"
    fun use(id: String): String = "$ROOT.use.$id"
    fun remove(id: String): String = "$ROOT.remove.$id"
}

internal class StyleLabels(private val chinese: Boolean) {
    operator fun invoke(zh: String, en: String) = if (chinese) zh else en

    fun status(item: StyleRouteItem): String = listOfNotNull(
        if (!item.removable) invoke("内置", "Built-in") else null,
        if (item.active) invoke("使用中", "In use") else null,
        if (!item.enabled) invoke("已停用", "Disabled") else null,
    ).joinToString(" · ")

    fun failure(reason: StyleReadFailure): String = when (reason) {
        StyleReadFailure.MISSING -> invoke("风格数据缺失。", "Style data is missing.")
        StyleReadFailure.INVALID -> invoke("风格数据无效。", "Invalid style data.")
        StyleReadFailure.LIMIT -> invoke("风格数据过大，无法显示。", "Style data is too large to display.")
        StyleReadFailure.UNAVAILABLE -> invoke("暂时无法读取风格。", "Styles are unavailable.")
        StyleReadFailure.TRANSPORT -> invoke("读取风格失败。", "Could not load styles.")
    }

    fun rejection(notice: String): String = styleRouteNoticeCopy(notice, chinese) ?: notice
}

/** P05 style-library root. State is down; only typed style intents travel up. */
@Composable
fun StyleRoute(
    state: StyleRouteState,
    onIntent: (StyleRouteIntent) -> Unit,
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    languageTag: String? = null,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(languageTag)
    val t = remember(chinese) { StyleLabels(chinese) }
    val detail = state.detail
    val available = detail == null
    val visible = remember(state.content, state.query) { state.visibleItems }
    val mask = if (available) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() }
    Column(modifier.fillMaxSize().testTag(StyleRouteSemantics.ROOT)) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().then(mask).testTag(StyleRouteSemantics.LIST),
            userScrollEnabled = available,
            contentPadding = PaddingValues(horizontal = tokens.spacing.page, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(styleCardGap),
        ) {
            item(key = "toolbar") {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(styleCardGap)) {
                    BasicText(if (chinese) state.route.chineseTitle else state.route.title, Modifier.weight(1f).semantics { heading() },
                        style = tokens.typography.largeTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val browsing = state.hasSnapshot && !state.editMode
                    if (browsing) {
                        OpenLessIconButton(t("刷新风格", "Refresh styles"), { onIntent(StyleRouteIntent.Refresh) },
                            state = OpenLessComponentState(enabled = available)) {
                            OpenLessGlyph("refresh-cw", 18.dp, it)
                        }
                    } else if (state.hasSnapshot) {
                        // Keep the title's wrapping and the first card's position stable. Neither
                        // auxiliary button remains composed behind the single trailing Done action.
                        Spacer(Modifier.width(tokens.spacing.touchTarget * 2 + styleCardGap))
                    }
                    OpenLessIconButton(
                        if (state.editMode) t("完成编辑", "Done editing") else t("编辑风格", "Edit styles"),
                        { onIntent(StyleRouteIntent.ToggleEdit) }, Modifier.testTag(StyleRouteSemantics.EDIT),
                        OpenLessComponentState(enabled = available && (state.editMode || state.hasSnapshot), selected = state.editMode),
                    ) { OpenLessGlyph(if (state.editMode) "x" else "pencil", 18.dp, it) }
                    if (browsing) {
                        // Only local rejection feedback until SAF and native read-back are available.
                        OpenLessIconButton(
                            t("导入风格包", "Import style pack"),
                            { onIntent(StyleRouteIntent.RequestImport) },
                            Modifier.testTag(StyleRouteSemantics.IMPORT),
                            OpenLessComponentState(enabled = available),
                        ) { OpenLessGlyph("plus", 19.dp, it) }
                    }
                }
            }
            item(key = "search") {
                OpenLessSearchField(state.query, { onIntent(StyleRouteIntent.SearchChanged(it)) },
                    t("搜索风格", "Search styles"), Modifier.testTag(StyleRouteSemantics.SEARCH), enabled = available,
                    mode = OpenLessSearchMode.SECONDARY_48)
            }
            state.selectionNotice?.let { notice ->
                item(key = "notice") {
                    BasicText(t.rejection(notice), Modifier.testTag(StyleRouteSemantics.NOTICE)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                        style = tokens.typography.footnote.copy(color = tokens.colors.error))
                }
            }
            when (val content = state.content) {
                StyleRouteContent.Loading -> item {
                    BasicText(t("正在读取风格…", "Loading styles…"), Modifier.testTag(StyleRouteSemantics.LOADING),
                        style = tokens.typography.body)
                }
                is StyleRouteContent.Error -> item {
                    Column(Modifier.testTag(if (content.reason == StyleReadFailure.UNAVAILABLE)
                        StyleRouteSemantics.UNAVAILABLE else StyleRouteSemantics.ERROR)) {
                        BasicText(t.failure(content.reason), style = tokens.typography.body)
                        if (content.retryable) OpenLessSemanticButton(t("重试", "Retry"),
                            onClick = { onIntent(StyleRouteIntent.Retry) })
                    }
                }
                is StyleRouteContent.Empty -> item {
                    BasicText(t("还没有风格。", "No styles yet."), Modifier.testTag(StyleRouteSemantics.EMPTY),
                        style = tokens.typography.body)
                }
                is StyleRouteContent.Ready -> {
                    if (content.page.hasMore) item(key = "partial") {
                        val shown = content.page.items.size
                        val total = content.page.total
                        BasicText(t("共 $total 项，仅显示和搜索前 $shown 项，当前风格可能未列出。",
                            "Showing and searching the first $shown of $total. The current style may be outside this list."),
                            Modifier.testTag(StyleRouteSemantics.PARTIAL), style = tokens.typography.footnote)
                    }
                    if (visible.isEmpty()) item {
                        BasicText(t("未找到匹配的风格。", "No matching styles."), Modifier.testTag(StyleRouteSemantics.EMPTY),
                            style = tokens.typography.body)
                    } else item(key = "read-only") {
                        BasicText(t("只读 · 当前版本不支持切换、停用、移除或长按菜单。",
                            "Read only · Switching, deactivation, removal and long-press menus are unavailable."),
                            style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary))
                    }
                    items(visible, key = { "style:${it.id}" }) { pack ->
                        StyleCard(pack, state, t, available, onIntent)
                    }
                }
            }
        }
        // DockRootPage supplies this once on the production path.
        val dockClearance = PrimaryDockLayout.clearance
        if (reserveDockClearance) Spacer(Modifier.height(dockClearance).testTag(StyleRouteSemantics.DOCK_CLEARANCE))
    }
    if (detail != null && state.reader != null) StyleDetail(detail, state.reader, state, t, onIntent)
}

@Composable
private fun StyleCard(item: StyleRouteItem, state: StyleRouteState, t: StyleLabels, available: Boolean,
                      onIntent: (StyleRouteIntent) -> Unit) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    LaunchedEffect(available) {
        if (available && restore) {
            restore = false
            focus.requestFocus()
        }
    }
    val editing = state.editMode
    val label = when {
        editing && !item.removable -> t("内置", "Built-in")
        editing && item.removalProtected -> t("受保护", "Protected")
        editing -> t("移除", "Remove")
        item.active -> t("使用中", "In use")
        else -> t("使用", "Use")
    }
    val summary = if (item.enabled) item.description else t("已停用 · ", "Disabled · ") + item.description
    OpenLessStyleCard(
        name = item.name, summary = summary, status = t.status(item), current = item.active,
        editing = editing, builtIn = item.removalProtected, actionLabel = label,
        unavailable = when {
            !editing -> t.rejection(STYLE_ROUTE_SELECTION_UNAVAILABLE)
            item.removalProtected -> t("此风格受保护，不能移除。", "This style is protected and cannot be removed.")
            else -> t.rejection(STYLE_ROUTE_REMOVAL_UNAVAILABLE)
        },
        actionTag = if (editing) StyleRouteSemantics.remove(item.id) else StyleRouteSemantics.use(item.id),
        openLabel = t("查看风格详情", "View style details"), enabled = available,
        body = Modifier.testTag(StyleRouteSemantics.card(item.id)).focusRequester(focus)
            .onFocusChanged { focused = it.isFocused },
        onOpen = {
            if (available) {
                restore = focused
                onIntent(StyleRouteIntent.Open(item.id, state.requestGeneration))
            }
        },
    )
}
