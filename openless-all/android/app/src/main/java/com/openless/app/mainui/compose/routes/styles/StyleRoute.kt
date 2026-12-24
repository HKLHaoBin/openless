package com.openless.app.mainui.compose.routes.styles

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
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
    const val NOTICE = "routes.styles.notice"
    const val DOCK_CLEARANCE = "routes.styles.dock-clearance"

    fun card(id: String): String = "$ROOT.card.$id"
    fun use(id: String): String = "$ROOT.use.$id"
    fun remove(id: String): String = "$ROOT.remove.$id"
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
    // The preview language chosen in settings owns this route's labels and
    // semantics; an unset preview defers to the system locale instead of English.
    val chinese = openlessIsChinese(languageTag)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(StyleRouteSemantics.ROOT)
            .padding(tokens.spacing.page),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            BasicText(
                text = if (chinese) state.route.chineseTitle else state.route.title,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = tokens.typography.largeTitle,
            )
            OpenLessSemanticButton(
                label = if (state.editMode) {
                    if (chinese) "完成" else "Done"
                } else {
                    if (chinese) "编辑" else "Edit"
                },
                state = OpenLessComponentState(
                    selected = state.editMode,
                    contentDescription = if (state.editMode) {
                        if (chinese) "完成编辑风格" else "Done editing styles"
                    } else {
                        if (chinese) "编辑风格" else "Edit styles"
                    },
                ),
                modifier = Modifier.testTag(StyleRouteSemantics.EDIT),
                onClick = { onIntent(StyleRouteIntent.ToggleEdit) },
            )
        }
        OpenLessSearchField(
            query = state.query,
            onQueryChange = { onIntent(StyleRouteIntent.SearchChanged(it)) },
            placeholder = if (chinese) "搜索风格…" else "Search styles…",
            contentDescription = if (chinese) "搜索风格" else "Search styles",
            modifier = Modifier.testTag(StyleRouteSemantics.SEARCH),
        )
        state.selectionNotice?.let { notice ->
            // Fail-closed feedback for a control this native slice cannot perform.
            // The loaded content stays mounted underneath this bounded notice.
            BasicText(
                text = styleRouteNoticeCopy(notice, chinese) ?: notice,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(StyleRouteSemantics.NOTICE),
                style = tokens.typography.footnote.copy(color = tokens.colors.error),
            )
        }
        StyleRouteContent(state, onIntent, Modifier.weight(1f), chinese)
        // The dock is an overlay owner. Keep this reserved tail in every content state
        // so route entry and loading/error transitions cannot jump under the dock.
        if (reserveDockClearance) Spacer(
            modifier = Modifier
                .height(tokens.spacing.dockClearance)
                .testTag(StyleRouteSemantics.DOCK_CLEARANCE),
        )
    }
}

@Composable
private fun StyleRouteContent(
    state: StyleRouteState,
    onIntent: (StyleRouteIntent) -> Unit,
    modifier: Modifier,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    when (val content = state.content) {
        StyleRouteContent.Loading -> BasicText(
            text = if (chinese) "正在加载风格…" else "Loading styles…",
            modifier = modifier
                .testTag(StyleRouteSemantics.LOADING)
                .padding(vertical = tokens.spacing.card),
            style = tokens.typography.body,
        )
        is StyleRouteContent.Error -> Column(
            modifier = modifier.testTag(StyleRouteSemantics.ERROR),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            BasicText(
                text = (if (chinese) "无法加载风格：" else "Could not load styles: ") +
                    styleRouteReasonCopy(content.message, chinese),
                style = tokens.typography.footnote,
            )
            OpenLessSemanticButton(
                label = if (chinese) "重试" else "Retry",
                state = OpenLessComponentState(
                    contentDescription = if (chinese) "重试加载风格" else "Retry loading styles",
                ),
                onClick = { onIntent(StyleRouteIntent.Retry) },
            )
        }
        is StyleRouteContent.Unavailable -> BasicText(
            text = (if (chinese) "暂不可用：" else "Unavailable: ") +
                styleRouteReasonCopy(content.reason, chinese),
            modifier = modifier.testTag(StyleRouteSemantics.UNAVAILABLE),
            style = tokens.typography.footnote,
        )
        is StyleRouteContent.Empty -> BasicText(
            text = if (content.total == 0) {
                if (chinese) "暂无风格。" else "No styles yet."
            } else {
                if (chinese) "没有匹配的风格。" else "No styles match this search."
            },
            modifier = modifier.testTag(StyleRouteSemantics.EMPTY),
            style = tokens.typography.body,
        )
        is StyleRouteContent.Ready -> {
            val items = state.visibleItems
            if (items.isEmpty()) {
                BasicText(
                    text = if (chinese) "没有匹配的风格。" else "No styles match this search.",
                    modifier = modifier.testTag(StyleRouteSemantics.EMPTY),
                    style = tokens.typography.body,
                )
            } else {
                LazyColumn(
                    modifier = modifier
                        .fillMaxWidth()
                        .testTag(StyleRouteSemantics.LIST),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                ) {
                    items(items, key = { it.id }) { item ->
                        StyleCard(item, state, onIntent, chinese)
                    }
                    if (content.page.hasMore) {
                        item(key = "style-bound") {
                            BasicText(
                                text = if (chinese) {
                                    "仅显示前 $STYLE_ROUTE_MAX_ITEMS 个风格。"
                                } else {
                                    "Showing the first $STYLE_ROUTE_MAX_ITEMS styles."
                                },
                                style = tokens.typography.footnote,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleCard(
    item: StyleRouteItem,
    state: StyleRouteState,
    onIntent: (StyleRouteIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(StyleRouteSemantics.card(item.id))
            .clickable(
                role = Role.Button,
                onClick = { onIntent(StyleRouteIntent.SelectStyle(item.id)) },
            )
            .semantics {
                role = Role.Button
                selected = state.activeStyleId == item.id
                contentDescription = "${item.name}, ${if (item.enabled) {
                    if (chinese) "已启用" else "enabled"
                } else {
                    if (chinese) "已禁用" else "disabled"
                } }"
            }
            .padding(tokens.spacing.card),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                BasicText(text = item.name, style = tokens.typography.headline)
                if (item.description.isNotBlank()) {
                    BasicText(text = item.description, style = tokens.typography.footnote)
                }
                BasicText(
                    text = if (item.enabled) {
                        if (chinese) "已启用" else "Enabled"
                    } else {
                        if (chinese) "已禁用" else "Disabled"
                    },
                    style = tokens.typography.caption,
                )
            }
            if (state.editMode) {
                if (item.removable) {
                    OpenLessSemanticButton(
                        label = if (chinese) "移除" else "Remove",
                        state = OpenLessComponentState(
                            contentDescription = if (chinese) "移除 ${item.name}" else "Remove ${item.name}",
                        ),
                        modifier = Modifier.testTag(StyleRouteSemantics.remove(item.id)),
                        onClick = { onIntent(StyleRouteIntent.RequestRemoveStyle(item.id)) },
                    )
                } else {
                    BasicText(
                        text = if (chinese) "内置" else "Built-in",
                        style = tokens.typography.caption,
                    )
                }
            } else {
                OpenLessSemanticButton(
                    label = if (state.activeStyleId == item.id) {
                        if (chinese) "使用中" else "In use"
                    } else {
                        if (chinese) "使用" else "Use"
                    },
                    state = OpenLessComponentState(
                        selected = state.activeStyleId == item.id,
                        contentDescription = if (state.activeStyleId == item.id) {
                            if (chinese) "${item.name} 使用中" else "${item.name} in use"
                        } else {
                            if (chinese) "使用 ${item.name}" else "Use ${item.name}"
                        },
                    ),
                    modifier = Modifier.testTag(StyleRouteSemantics.use(item.id)),
                    onClick = { onIntent(StyleRouteIntent.SelectStyle(item.id)) },
                )
            }
        }
    }
}
