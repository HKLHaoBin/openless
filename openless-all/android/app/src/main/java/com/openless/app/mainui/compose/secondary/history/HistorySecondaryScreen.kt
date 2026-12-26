package com.openless.app.mainui.compose.secondary.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState as ButtonState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSearchMode
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.foundation.OpenLessComponentState
import com.openless.app.mainui.compose.foundation.OpenLessSemanticAction
import com.openless.app.mainui.compose.foundation.OpenLessTheme
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryRecordUi
import com.openless.app.mainui.compose.history.HistoryUiState
import java.time.LocalDate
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
    modifier: Modifier = Modifier,
    languageTag: String? = null,
    lifecycleStarted: Boolean = true,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(languageTag)
    val visibleRecords = historyVisibleRecords(state, records)
    // The bucket date lives in composition state so an idle screen still re-buckets records
    // after the local calendar date rolls over. On resume (foreground) or whenever the wall
    // clock has already advanced past the stored date, the date is corrected immediately; the
    // pending midnight delay loop is kept for overnight idle sessions but is not the only
    // correction path. The zone is read fresh on every date computation instead of being frozen
    // at construction, so a background timezone change or a resume picks up the current zone.
    var today by remember { mutableStateOf(currentDateInZone(ZoneId.systemDefault())) }
    LaunchedEffect(lifecycleStarted) {
        val zone = ZoneId.systemDefault()
        today = correctedToday(today, currentDateInZone(zone), resumed = lifecycleStarted)
    }
    LaunchedEffect(today) {
        val zone = ZoneId.systemDefault()
        val now = currentDateInZone(zone)
        if (now != today) {
            today = correctedToday(today, now, resumed = false)
        }
    }
    // Observe system timezone changes: reading ZoneId.systemDefault() alone does not trigger
    // recomposition, so a foreground same-day zone switch would otherwise keep waiting on the
    // old zone's midnight instant. The broadcast updates this remembered zone state, which
    // restarts the scheduler effect below.
    val context = LocalContext.current
    var observedZone by remember { mutableStateOf(ZoneId.systemDefault()) }
    DisposableEffect(context) {
        val zoneReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_TIMEZONE_CHANGED) {
                    observedZone = ZoneId.systemDefault()
                }
            }
        }
        context.registerReceiver(zoneReceiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED))
        onDispose { context.unregisterReceiver(zoneReceiver) }
    }
    // The scheduler restarts when the foreground resumes or the observed zone changes, so a
    // pending delay is cancelled and the next midnight is rescheduled in the current zone
    // instead of waiting on the previous zone's frozen instant.
    LaunchedEffect(observedZone, lifecycleStarted) {
        while (true) {
            val zone = ZoneId.systemDefault()
            val now = currentDateInZone(zone)
            if (now != today) {
                today = correctedToday(today, now, resumed = true)
            }
            // Resolve next midnight in the current zone on every loop iteration: a timezone
            // change that leaves the local date unchanged must still reschedule against the new
            // zone's midnight rather than the old zone's frozen instant.
            val nextMidnight = nextMidnightInstant(today, zone)
            delay((nextMidnight.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0L))
        }
    }
    val groups = remember(visibleRecords, today, chinese) {
        groupHistoryRecords(visibleRecords, today, chinese = chinese)
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(HistorySecondarySemantics.ROOT),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(tokens.spacing.page),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.control),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    if (chinese) "历史" else "History",
                    modifier = Modifier.semantics { heading() },
                    style = tokens.typography.heading,
                )
                OpenLessSemanticButton(
                    label = "···",
                    state = ButtonState(
                        selected = state.menuOpen,
                        contentDescription = if (chinese) "历史操作" else "History actions",
                    ),
                    modifier = Modifier.testTag(HistorySecondarySemantics.MENU),
                    onClick = { onIntent(HistorySecondaryIntent.ToggleMenu) },
                )
            }
            HistorySecondaryStatus(
                history = history,
                onRetry = onRetry,
            )
            val rows = historyRows(groups)
            // The retained scroll anchor follows the visible record row (record id + its scroll
            // offset), not the section header. Header keys live in the `section:` domain and
            // record keys in the `record:` domain, so a re-bucket after midnight can never make
            // the list jump onto a header and a different record batch. Before a filter/rebuild
            // the first visible record id and its actual relative offset are retained; after the
            // new rows are restored the anchor is re-captured from the record row, and a header
            // row is never captured as a record anchor.
            val listState = rememberLazyListState()
            var anchor by remember { mutableStateOf<HistoryScrollAnchor?>(null) }
            // Freeze the anchor only for the duration of the rows rebuild/restore. While the
            // restore effect runs, the collector does not replace the retained id; once restore
            // finishes, normal scrolling updates the anchor to the visible record (A -> B).
            var restorePending by remember(rows) { mutableStateOf(anchor != null) }
            LaunchedEffect(rows) {
                val retained = anchor
                if (retained == null) {
                    restorePending = false
                    return@LaunchedEffect
                }
                // Resolve the retained record id against the new rows only; the old visible
                // index is never reused to read the rebuilt list.
                val target = anchorRecordRowIndex(rows, retained.recordId)
                if (target == null) {
                    // The retained record was filtered out or re-bucketed away: clear the stale
                    // anchor instead of leaving it pointing at a missing record.
                    anchor = retainedAnchorOrNull(rows, retained)
                    restorePending = false
                    return@LaunchedEffect
                }
                try {
                    listState.scrollToItem(target, retained.offset)
                } finally {
                    // A cancelled scrollToItem (for example an interrupted drag/recomposition)
                    // must still unfreeze the anchor and let the collector re-collect on the
                    // next scroll; leaving restorePending set here would otherwise keep the
                    // anchor frozen and stop later scrolling from being captured.
                    anchor = recaptureHistoryAnchor(rows, target, retained)
                    restorePending = false
                }
            }
            LaunchedEffect(listState, rows) {
                snapshotFlow {
                    listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                }.collect { (index, offset) ->
                    if (restorePending) return@collect
                    anchor = captureHistoryAnchor(rows, index, offset, anchor)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(HistorySecondarySemantics.REORDER_LAYER),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.control),
            ) {
                items(rows, key = { row ->
                    when (row) {
                        is HistoryRow.GroupHeader -> sectionRowKey(row.group.bucket)
                        is HistoryRow.Record -> recordRowKey(row.record)
                    }
                }) { row ->
                    when (row) {
                        is HistoryRow.GroupHeader -> OpenLessListSection(
                            header = row.group.label,
                            modifier = Modifier.testTag(
                                HistorySecondarySemantics.group(row.group.bucket.stableId),
                            ),
                            footer = if (row.group.count == 1) {
                                if (chinese) "1 条记录" else "1 record"
                            } else {
                                if (chinese) "${row.group.count} 条记录" else "${row.group.count} records"
                            },
                        ) {}
                        is HistoryRow.Record -> HistorySecondaryRecord(
                            record = row.record,
                            selected = row.record.id in state.selection.selectedIds,
                            selecting = state.selection.isSelecting,
                            lifted = row.record.id == state.liftedRecordId,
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
            }
            Spacer(Modifier.height(HistorySecondaryRouteContract.SEARCH_CLEARANCE_DP.dp))
        }
        OpenLessGlassSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.page, vertical = 12.dp)
                .zIndex(2f)
                .testTag(HistorySecondarySemantics.SEARCH),
            contentDescription = "History search",
        ) {
            // GAP (Issue #59, owner coordination comment 2026-12-25): the pinned fork's
            // MochiSearchOverlay and MochiSearchBar are not yet adopted behind the
            // adapter/facade boundary. This screen keeps the existing OpenLessSearchField
            // presentation seam; do not import or self-draw the fork search component before
            // that adapter wiring exists.
            OpenLessSearchField(
                query = state.query,
                onQueryChange = onQueryChange,
                placeholder = "Search history",
                modifier = Modifier.fillMaxWidth(),
                contentDescription = "Search history",
                mode = OpenLessSearchMode.SECONDARY_48,
            )
        }
        if (state.selection.isSelecting) {
            HistorySelectionBar(state, onIntent, chinese)
        }
        // HIST-02 in-place container transform: these panels currently mount/unmount as
        // independent conditional composables; the shared finished component that supplies an
        // in-place shared-element transform for the menu and peel surface is not available yet.
        // Repeated/reverse close stays idempotent at the reducer level (see
        // HistorySecondaryContractTest.menuToggleAndPeelDismissalAreIdempotentOnRepeatedClose);
        // do not draw a replacement transform here before that product interface lands.
        if (state.menuOpen) {
            HistoryMenu(onIntent, chinese)
        }
        if (state.liftedRecordId != null) {
            HistoryPeelActions(state.liftedRecordId, onIntent)
        }
    }
}

sealed interface HistorySecondaryIntent {
    data object ToggleMenu : HistorySecondaryIntent
    data object EnterSelection : HistorySecondaryIntent
    data object SelectAll : HistorySecondaryIntent
    data object ExitSelection : HistorySecondaryIntent
    data class ToggleSelection(val recordId: String) : HistorySecondaryIntent
    data class PerformSelection(val operation: HistorySelectionOperation) : HistorySecondaryIntent
    data class LiftRecord(val recordId: String) : HistorySecondaryIntent
    data class PerformPeel(val recordId: String, val operation: HistoryPeelOperation) : HistorySecondaryIntent
    data object DismissPeel : HistorySecondaryIntent
    data object CloseDetail : HistorySecondaryIntent
}

@Composable
private fun HistorySecondaryStatus(
    history: HistoryUiState,
    onRetry: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val phase = history.listPhase
    if (phase == HistoryListPhase.Ready) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(HistorySecondarySemantics.STATUS),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(
            text = when (phase) {
                HistoryListPhase.InitialLoading -> "Loading history…"
                HistoryListPhase.Empty -> "No retained records"
                is HistoryListPhase.PageLoading -> "Loading more history…"
                is HistoryListPhase.Retrying -> "Retrying history…"
                is HistoryListPhase.Error -> phase.message
                HistoryListPhase.Ready -> ""
            },
            style = tokens.typography.secondary,
        )
        if (phase is HistoryListPhase.Error && phase.retryable) {
            OpenLessSemanticButton(
                label = "Retry",
                state = ButtonState(),
                modifier = Modifier.testTag(HistorySecondarySemantics.RETRY),
                onClick = onRetry,
            )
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
    lifted: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                tokens.colors.surface,
                tokens.shapes.card,
            )
            .border(1.dp, if (selected) tokens.colors.accent else tokens.colors.outline, tokens.shapes.card)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .testTag(HistorySecondarySemantics.record(record.id))
            .semantics {
                contentDescription = record.preview.ifEmpty { "Empty record" }
                if (selected || selecting) {
                    stateDescription = if (selected) "Selected" else "Not selected"
                }
            }
            .padding(tokens.spacing.card),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.control),
    ) {
        if (selecting) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(if (selected) tokens.colors.accent else tokens.colors.outline, CircleShape)
                    .testTag(HistorySecondarySemantics.selection(record.id)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) BasicText("✓", style = tokens.typography.label.copy(color = tokens.colors.onAccent))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            BasicText(record.preview.ifEmpty { "Empty record" }, style = tokens.typography.body)
            BasicText(record.createdAt, style = tokens.typography.secondary)
        }
    }
}

@Composable
private fun BoxScope.HistoryMenu(
    onIntent: (HistorySecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val copy = historyMenuCopy(chinese)
    OpenLessGlassSurface(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = 72.dp, end = tokens.spacing.page)
            .zIndex(4f)
            .testTag(HistorySecondarySemantics.MENU_PANEL),
        contentDescription = copy.panelDescription,
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HistoryMenuAction(copy.selectRecords, HistorySecondarySemantics.SELECT_MODE) {
                onIntent(HistorySecondaryIntent.EnterSelection)
            }
            // Reserved entry for the later date-filter order (#63). It stays non-operable here:
            // no intent, no host effect, and no edit-page navigation is dispatched from this row.
            HistoryMenuAction(
                label = copy.filterDateLabel,
                tag = HistorySecondarySemantics.MENU_FILTER_DATE,
                enabled = false,
                unavailableReason = copy.filterDateReason,
            )
            // Reserved entry for clearing retained history. The history mutation/readback
            // contract is not closed yet, so the row is a fail-closed placeholder: it issues no
            // delete command, records no pending mutation, and must not claim persisted state.
            HistoryMenuAction(
                label = copy.clearHistoryLabel,
                tag = HistorySecondarySemantics.MENU_CLEAR_HISTORY,
                enabled = false,
                unavailableReason = copy.clearHistoryReason,
            )
        }
    }
}

@Composable
private fun BoxScope.HistorySelectionBar(
    state: HistorySecondaryUiState,
    onIntent: (HistorySecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val copy = historyMenuCopy(chinese)
    OpenLessGlassSurface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(horizontal = tokens.spacing.page, vertical = 12.dp)
            .zIndex(5f)
            .testTag(HistorySecondarySemantics.SELECTION_BAR),
        contentDescription = copy.selectedCountDescription(state.selection.selectedCount),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryMenuAction(copy.selectAll, HistorySecondarySemantics.SELECT_ALL) {
                onIntent(HistorySecondaryIntent.SelectAll)
            }
            HistoryMenuAction(copy.copyAction, HistorySelectionOperation.COPY.stableId) {
                onIntent(HistorySecondaryIntent.PerformSelection(HistorySelectionOperation.COPY))
            }
            HistoryMenuAction(copy.deleteAction, HistorySelectionOperation.DELETE.stableId) {
                onIntent(HistorySecondaryIntent.PerformSelection(HistorySelectionOperation.DELETE))
            }
            HistoryMenuAction(copy.doneAction, HistorySecondarySemantics.EXIT_SELECTION) {
                onIntent(HistorySecondaryIntent.ExitSelection)
            }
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
            HistoryMenuAction("Share", HistoryPeelOperation.SHARE.stableId) {
                onIntent(HistorySecondaryIntent.PerformPeel(recordId, HistoryPeelOperation.SHARE))
            }
            HistoryMenuAction("Delete", HistoryPeelOperation.DELETE.stableId) {
                onIntent(HistorySecondaryIntent.PerformPeel(recordId, HistoryPeelOperation.DELETE))
            }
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
        filterDateLabel = "按日期筛选（暂不可用）",
        filterDateReason = "日期筛选属于后续历史功能",
        clearHistoryLabel = "清空历史（暂不可用）",
        clearHistoryReason = "历史记录的变更与回读契约尚未闭合",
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
        filterDateLabel = "Filter by date (unavailable)",
        filterDateReason = "Date filtering belongs to a later history order",
        clearHistoryLabel = "Clear history (unavailable)",
        clearHistoryReason = "History mutation and readback contract is not closed",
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
