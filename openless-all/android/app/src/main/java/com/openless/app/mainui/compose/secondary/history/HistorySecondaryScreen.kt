@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.openless.app.mainui.compose.secondary.history

import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState as ButtonState
import com.openless.app.mainui.compose.designsystem.MenuAction
import com.openless.app.mainui.compose.designsystem.OpenLessCornerMenu
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessFixedGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessSelectionCheckbox
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSearchMode
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.foundation.OpenLessComponentState
import com.openless.app.mainui.compose.foundation.OpenLessSemanticAction
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.history.HistoryDetailPhase
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryRecordUi
import com.openless.app.mainui.compose.history.HistoryUiState
import java.time.ZoneId
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistorySecondaryScreen(
    state: HistorySecondaryUiState,
    history: HistoryUiState,
    records: List<HistoryRecordUi>,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onIntent: (HistorySecondaryIntent) -> Unit,
    onOpenRecord: (String) -> Unit,
    onLoadMore: () -> Unit,
    canRequestPage: Boolean,
    modifier: Modifier = Modifier,
    languageTag: String? = null,
    lifecycleStarted: Boolean = true,
    clockRevision: Int = 0,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(languageTag)
    val copy = historyMenuCopy(chinese)
    val zone = remember(clockRevision, lifecycleStarted) { ZoneId.systemDefault() }
    var today by remember(zone, clockRevision, lifecycleStarted) { mutableStateOf(currentDateInZone(zone)) }
    LaunchedEffect(zone, clockRevision, lifecycleStarted) {
        if (!lifecycleStarted) return@LaunchedEffect
        while (true) {
            today = correctedToday(today, currentDateInZone(zone), resumed = true)
            delay((nextMidnightInstant(today, zone).toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1L))
        }
    }
    val matches = remember(records, state.query, state.activeDateFilter, today, zone) { historyVisibleRecords(state, records, today, zone) }
    val visibleRecords = remember(matches, today, zone, chinese) {
        historyRows(groupHistoryRecords(matches, today, chinese, zone))
    }
    val selecting = state.selection.isSelecting
    val selected = state.selection.selectedIds
    val ids = remember(matches) { matches.mapTo(linkedSetOf()) { it.id } }
    val covered = state.detailOpen || history.detail != HistoryDetailPhase.Closed ||
        state.liftedRecordId != null || state.dateFilterDraft != null
    val active = lifecycleStarted && !covered && !state.menuOpen
    val footer = historyFooter(history, matches.isNotEmpty(), state.query.isNotBlank())
    val reduced = tokens.motion.reduced
    val collapse = if (reduced) 0 else 110
    val slide = if (reduced) 0 else 260
    val listState = rememberLazyListState()
    var anchor by remember { mutableStateOf<HistoryScrollAnchor?>(null) }
    LaunchedEffect(listState, visibleRecords) {
        trackHistoryAnchor(visibleRecords, anchor, listState::scrollToItem, snapshotFlow {
            val layout = listState.layoutInfo
            captureHistoryAnchor(visibleRecords, layout.visibleItemsInfo.asSequence().map {
                HistoryRowPosition(it.index, it.key, it.offset - layout.viewportStartOffset)
            })
        }) { anchor = it }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(HistorySecondarySemantics.ROOT),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    if (selecting) copy.selectRecords else if (chinese) "历史" else "History",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = tokens.typography.title.copy(color = tokens.colors.contentPrimary),
                )
                if (selecting) {
                    val all = ids.isNotEmpty() && ids == selected
                    OpenLessIconButton(
                        label = if (all) { if (chinese) "取消全选" else "Deselect all" } else copy.selectAll,
                        modifier = Modifier.testTag(HistorySecondarySemantics.SELECT_ALL),
                        state = ButtonState(enabled = active && ids.isNotEmpty(), selected = all),
                        onClick = { onIntent(HistorySecondaryIntent.SelectAll) },
                    ) { OpenLessFixedGlyph("check", tokens.spacing.icon, it) }
                    OpenLessIconButton(copy.doneAction, { onIntent(HistorySecondaryIntent.ExitSelection) },
                        Modifier.testTag(HistorySecondarySemantics.EXIT_SELECTION), ButtonState(enabled = active)) {
                        OpenLessFixedGlyph("x", tokens.spacing.icon, it)
                    }
                } else {
                    HistoryMenu(
                        state.menuOpen,
                        lifecycleStarted && !covered,
                        ids.isNotEmpty(),
                        today,
                        onIntent,
                        chinese,
                    )
                }
            }
            LazyColumn(
                state = listState,
                userScrollEnabled = active,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(if (active) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() })
                    .testTag(HistorySecondarySemantics.REORDER_LAYER),
            ) {
                items(visibleRecords, key = ::historyRowKey) { row ->
                    val placement = if (reduced || selecting) Modifier else Modifier.animateItem(
                        fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(tokens.motion.controlMillis),
                    )
                    when (row) {
                        is HistoryRow.GroupHeader -> androidx.compose.animation.AnimatedVisibility(
                            visible = !selecting, modifier = placement,
                            enter = expandVertically(tween(collapse, delayMillis = slide)),
                            exit = shrinkVertically(tween(collapse)),
                        ) {
                            val count = row.group.count
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)
                                .testTag(HistorySecondarySemantics.group(row.group.bucket.stableId))
                                .semantics(mergeDescendants = true) { heading() },
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                BasicText(row.group.label, style = tokens.typography.headline.copy(color = tokens.colors.contentPrimary))
                                BasicText(if (chinese) "$count 条" else if (count == 1) "1 record" else "$count records",
                                    style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary))
                            }
                        }
                        is HistoryRow.Record -> HistorySecondaryRecord(
                            record = row.record,
                            selected = row.record.id in selected,
                            selecting = selecting,
                            enabled = active,
                            chinese = chinese,
                            modifier = placement,
                            slide = slide,
                            collapse = collapse,
                            onClick = {
                                if (state.selection.isSelecting) {
                                    onIntent(HistorySecondaryIntent.ToggleSelection(row.record.id))
                                } else {
                                    onOpenRecord(row.record.id)
                                }
                            },
                            onLongClick = { onIntent(HistorySecondaryIntent.LiftRecord(row.record.id)) },
                        )
                    }
                }
                if (footer != HistoryFooter.NONE) item(key = "history:status") {
                    HistorySecondaryStatus(history, footer, chinese, active && !selecting && canRequestPage, onRetry, onLoadMore)
                }
            }
            Box(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                androidx.compose.animation.AnimatedVisibility(!selecting, enter = fadeIn(tween(slide)), exit = fadeOut(tween(collapse))) {
                    HistorySearch(state.query, active && !selecting, chinese, onQueryChange)
                }
                androidx.compose.animation.AnimatedVisibility(selecting, enter = fadeIn(tween(slide, collapse)), exit = fadeOut(tween(collapse))) {
                    HistorySelectionBar(state, ids, active && selecting, onIntent, chinese)
                }
            }

        }
        if (state.liftedRecordId != null) {
            HistoryPeelActions(state.liftedRecordId, onIntent)
        }
    }
}

sealed interface HistorySecondaryIntent {
    data object ToggleMenu : HistorySecondaryIntent
    data object OpenMenu : HistorySecondaryIntent
    data object DismissMenu : HistorySecondaryIntent
    data class OpenDateFilter(val today: java.time.LocalDate) : HistorySecondaryIntent
    data class DateFilterPresetChanged(val preset: HistoryDatePreset, val today: java.time.LocalDate) : HistorySecondaryIntent
    data class DateFilterEndpointChanged(val endpoint: HistoryDateFilterEndpoint) : HistorySecondaryIntent
    data class DateFilterStartChanged(val value: String) : HistorySecondaryIntent
    data class DateFilterEndChanged(val value: String) : HistorySecondaryIntent
    data object ResetDateFilter : HistorySecondaryIntent
    data object CancelDateFilter : HistorySecondaryIntent
    data class ApplyDateFilter(val today: java.time.LocalDate) : HistorySecondaryIntent
    data object ClearDateFilter : HistorySecondaryIntent
    data object EnterSelection : HistorySecondaryIntent
    data object SelectAll : HistorySecondaryIntent
    data object ExitSelection : HistorySecondaryIntent
    data class ToggleSelection(val recordId: String) : HistorySecondaryIntent
    class PerformSelection(val operation: HistorySelectionOperation, expectedIds: Set<String>? = null) : HistorySecondaryIntent {
        val expectedIds = expectedIds?.toSet()
    }
    data class LiftRecord(val recordId: String) : HistorySecondaryIntent
    data class PerformPeel(val recordId: String, val operation: HistoryPeelOperation) : HistorySecondaryIntent
    data object DismissPeel : HistorySecondaryIntent
    data object CloseDetail : HistorySecondaryIntent
}

@Composable
private fun HistorySearch(query: String, enabled: Boolean, chinese: Boolean, onQueryChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val tokens = OpenLessTheme.tokens
    // The shared field remains the only editor; #58 has not exposed the liquid search control.
    Row(Modifier.fillMaxWidth().then(if (enabled) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() }),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OpenLessSearchField(
            query = query,
            onQueryChange = { if (enabled) onQueryChange(it.take(QUERY_CODE_POINT_LIMIT * 2)) },
            placeholder = if (chinese) "搜索历史记录" else "Search history",
            enabled = enabled,
            modifier = Modifier.weight(1f).testTag(HistorySecondarySemantics.SEARCH)
                .onFocusChanged { focused = it.isFocused },
        )
        if (focused || query.isNotEmpty()) {
            OpenLessIconButton(
                label = if (chinese) "清空并关闭搜索" else "Clear and close search",
                state = ButtonState(enabled = enabled),
                modifier = Modifier.testTag(HistorySecondarySemantics.CLEAR_QUERY),
                onClick = { if (enabled) { onQueryChange(""); focus.clearFocus() } },
            ) { OpenLessFixedGlyph("x", tokens.spacing.icon, it) }
        }
    }
}

@Composable
private fun HistorySecondaryStatus(
    history: HistoryUiState,
    footer: HistoryFooter,
    chinese: Boolean,
    enabled: Boolean,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val t = OpenLessTheme.tokens
    val label = when (footer) {
        HistoryFooter.NONE -> return
        HistoryFooter.LOADING -> if (chinese) "正在加载历史记录…" else "Loading history…"
        HistoryFooter.RETRYING -> if (chinese) "正在重试…" else "Retrying…"
        HistoryFooter.EMPTY -> if (chinese) "暂无历史记录" else "No retained records"
        HistoryFooter.NO_RESULTS -> if (chinese) "未找到匹配的记录" else "No matching records"
        HistoryFooter.MORE -> if (chinese) "加载更多" else "Load more"
        HistoryFooter.SEARCH_MORE -> if (chinese) "继续搜索下一页" else "Search next page"
        HistoryFooter.RETRY, HistoryFooter.REJECTED -> (history.listPhase as HistoryListPhase.Error).message
    }
    Column(Modifier.fillMaxWidth().testTag(HistorySecondarySemantics.STATUS), horizontalAlignment = Alignment.CenterHorizontally) {
        when (footer) {
            HistoryFooter.EMPTY, HistoryFooter.NO_RESULTS -> OpenLessEmptyState(title = label)
            HistoryFooter.MORE, HistoryFooter.SEARCH_MORE -> {
                val progress = if (chinese) "已加载 ${history.loaded} / ${history.total} 条" else "${history.loaded} of ${history.total} loaded"
                BasicText(progress, style = t.typography.footnote.copy(color = t.colors.contentSecondary))
                OpenLessSemanticButton(label, ButtonState(enabled = enabled), Modifier.testTag(HistorySecondarySemantics.LOAD_MORE), onLoadMore)
            }
            else -> BasicText(label, style = t.typography.body.copy(color = t.colors.contentPrimary))
        }
        if (footer == HistoryFooter.RETRY) {
            OpenLessSemanticButton(if (chinese) "重试" else "Retry", ButtonState(enabled = enabled),
                Modifier.testTag(HistorySecondarySemantics.RETRY), onRetry)
        }
    }
}

enum class HistoryPeelOperation(val stableId: String) {
    COPY("history.peel.copy"),
    DELETE("history.peel.delete"),
    SHARE("history.peel.share"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistorySecondaryRecord(
    record: HistoryRecordUi,
    selected: Boolean,
    selecting: Boolean,
    enabled: Boolean,
    chinese: Boolean,
    modifier: Modifier,
    slide: Int,
    collapse: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp)
            .combinedClickable(
                enabled = enabled,
                role = if (selecting) Role.Checkbox else Role.Button,
                onClick = onClick,
                onLongClick = if (selecting) null else onLongClick,
            )
            .testTag(HistorySecondarySemantics.record(record.id))
            .semantics {
                if (selecting) this.selected = selected
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.animation.AnimatedVisibility(selecting,
            enter = expandHorizontally(tween(slide, delayMillis = collapse), expandFrom = Alignment.Start),
            exit = shrinkHorizontally(tween(slide), shrinkTowards = Alignment.Start)) {
            // The entire row owns the toggle. The fork checkbox is a passive indicator.
            OpenLessSelectionCheckbox(selected, enabled,
                Modifier.padding(end = 8.dp).testTag(HistorySecondarySemantics.selection(record.id)))
        }
        OpenLessListSection(header = null, modifier = Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(record.createdAt.take(64), style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary))
                BasicText(record.preview.ifEmpty { if (chinese) "空记录" else "Empty record" },
                    style = tokens.typography.body.copy(color = tokens.colors.contentPrimary))
            }
        }
    }
}

@Composable
private fun HistoryMenu(
    expanded: Boolean,
    enabled: Boolean,
    canSelect: Boolean,
    today: java.time.LocalDate,
    onIntent: (HistorySecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val copy = historyMenuCopy(chinese)
    fun change(open: Boolean) {
        if (enabled) onIntent(if (open) HistorySecondaryIntent.OpenMenu else HistorySecondaryIntent.DismissMenu)
    }
    // The anchor already occupies its toolbar slot. The library measures it and owns
    // pointer input, the window overlay, outside dismissal and the reverse transition.
    // The fork owns the separate window. Expose the expanded actions to assistive
    // technology at the stable menu owner, without adding another touch handler.
    val cancel = if (chinese) "取消" else "Cancel"
    val panel = if (expanded && enabled) Modifier.testTag(HistorySecondarySemantics.MENU_PANEL).semantics {
        stateDescription = copy.clearHistoryReason
        customActions = buildList {
            if (canSelect) add(CustomAccessibilityAction(copy.selectRecords) {
                onIntent(HistorySecondaryIntent.EnterSelection)
                true
            })
            add(CustomAccessibilityAction(copy.filterDateLabel) {
                onIntent(HistorySecondaryIntent.OpenDateFilter(today))
                true
            })
            add(CustomAccessibilityAction(cancel) { change(false); true })
        }
    } else Modifier
    Box(Modifier.size(tokens.spacing.touchTarget).then(panel)) {
        Box(Modifier.testTag(HistorySecondarySemantics.MENU).clearAndSetSemantics {
            contentDescription = copy.panelDescription
            role = Role.Button
            if (!enabled) disabled() else onClick { change(!expanded); true }
        }) {
            OpenLessCornerMenu(
                anchor = IntOffset.Zero,
                label = copy.panelDescription,
                expanded = expanded,
                enabled = enabled,
                actions = listOf(
                    MenuAction(copy.selectRecords, canSelect),
                    MenuAction(copy.filterDateLabel, true, checked = false),
                    MenuAction(copy.clearHistoryLabel, false, destructive = true),
                    MenuAction(cancel, true),
                ),
                onExpandedChange = ::change,
                onChoice = { index ->
                    if (index == 0 && canSelect) onIntent(HistorySecondaryIntent.EnterSelection)
                    else if (index == 1) onIntent(HistorySecondaryIntent.OpenDateFilter(today))
                    else change(false)
                },
            )
        }
    }
}

@Composable
private fun HistorySelectionBar(
    state: HistorySecondaryUiState,
    visibleIds: Set<String>,
    enabled: Boolean,
    onIntent: (HistorySecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val copy = historyMenuCopy(chinese)
    val ids = state.selection.selectedIds
    val count = ids.count { it in visibleIds }
    val canCopy = enabled && count > 0 && count == ids.size
    Row(Modifier.fillMaxWidth().testTag(HistorySecondarySemantics.SELECTION_BAR)
        .then(if (enabled) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() }),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OpenLessIconButton(copy.copyAction, {
            if (canCopy) onIntent(HistorySecondaryIntent.PerformSelection(HistorySelectionOperation.COPY, ids))
        }, Modifier.testTag(HistorySelectionOperation.COPY.stableId), ButtonState(enabled = canCopy)) {
            OpenLessFixedGlyph("copy", tokens.spacing.icon, it)
        }
        OpenLessGlassSurface(Modifier.weight(1f)) {
            BasicText(if (count == 0) copy.selectRecords else copy.selectedCountDescription(count),
                Modifier.align(Alignment.Center).padding(12.dp), style = tokens.typography.footnote.copy(color = tokens.colors.contentPrimary))
        }
        OpenLessIconButton(copy.deleteAction, {}, Modifier.testTag(HistorySelectionOperation.DELETE.stableId),
            ButtonState(enabled = false, stateDescription = copy.clearHistoryReason)) {
            OpenLessFixedGlyph("trash-2", tokens.spacing.icon, it)
        }
    }
}

@Composable
private fun BoxScope.HistoryPeelActions(
    recordId: String,
    onIntent: (HistorySecondaryIntent) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessGlassSurface(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(tokens.spacing.page)
            .zIndex(6f)
            .testTag(HistorySecondarySemantics.PEEL_ACTIONS),
        contentDescription = "Actions for $recordId",
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HistoryMenuAction("Copy", HistoryPeelOperation.COPY.stableId) {
                onIntent(HistorySecondaryIntent.PerformPeel(recordId, HistoryPeelOperation.COPY))
            }
            HistoryMenuAction("Share", HistoryPeelOperation.SHARE.stableId, enabled = false, unavailableReason = "Sharing is unavailable")
            HistoryMenuAction("Delete", HistoryPeelOperation.DELETE.stableId, enabled = false, unavailableReason = "Deletion is unavailable")
            HistoryMenuAction("Cancel", HistorySecondarySemantics.DISMISS_PEEL) {
                onIntent(HistorySecondaryIntent.DismissPeel)
            }
        }
    }
}

/**
 * Localized copy for the more-history menu and selection bar. The mapping follows the existing
 * [openlessIsChinese] interface-language resolution; English copy keeps the baseline wording so
 * English TalkBack semantics keep their original meaning, while Chinese rows stop surfacing
 * fixed English labels and disabled reasons to a Chinese reader.
 */
internal data class HistoryMenuCopy(
    val panelDescription: String,
    val selectRecords: String,
    val filterDateLabel: String,
    val filterDateReason: String,
    val clearHistoryLabel: String,
    val clearHistoryReason: String,
    val selectAll: String,
    val copyAction: String,
    val deleteAction: String,
    val doneAction: String,
    val selectedCountDescription: (Int) -> String,
)

internal fun historyMenuCopy(chinese: Boolean): HistoryMenuCopy = if (chinese) {
    HistoryMenuCopy(
        panelDescription = "历史操作",
        selectRecords = "选择记录",
        filterDateLabel = "按日期筛选",
        filterDateReason = "打开日期筛选",
        clearHistoryLabel = "清空历史（暂不可用）",
        clearHistoryReason = "当前版本不支持删除历史记录",
        selectAll = "全选",
        copyAction = "复制",
        deleteAction = "删除",
        doneAction = "完成",
        selectedCountDescription = { count ->
            if (count == 1) "已选择 1 条记录" else "已选择 $count 条记录"
        },
    )
} else {
    HistoryMenuCopy(
        panelDescription = "History actions",
        selectRecords = "Select records",
        filterDateLabel = "Filter by date",
        filterDateReason = "Open date filter",
        clearHistoryLabel = "Clear history (unavailable)",
        clearHistoryReason = "This version cannot delete history records",
        selectAll = "Select all",
        copyAction = "Copy",
        deleteAction = "Delete",
        doneAction = "Done",
        selectedCountDescription = { count ->
            if (count == 1) "1 record selected" else "$count records selected"
        },
    )
}

@Composable
private fun HistoryMenuAction(
    label: String,
    tag: String,
    enabled: Boolean = true,
    unavailableReason: String? = null,
    contentDescription: String? = null,
    onClick: () -> Unit = {},
) {
    OpenLessSemanticAction(
        label = label,
        state = OpenLessComponentState(
            enabled = enabled,
            contentDescription = contentDescription ?: label,
        ),
        modifier = Modifier
            .testTag(tag)
            .semantics {
                if (!enabled) disabled()
                unavailableReason?.let { stateDescription = it }
            },
        onClick = onClick,
    )
}
