package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryRecordUi

/**
 * Reducer boundary for the secondary history chrome. The bounded HistoryStateHolder
 * remains the sole owner of records and errors; this reducer owns only route UI.
 */
@Immutable
data class HistorySecondaryReduction(
    val state: HistorySecondaryUiState,
    val effect: HistorySecondaryEffect? = null,
)

sealed interface HistorySecondaryEffect {
    data class OpenDetail(val route: HistorySecondaryRoute.Detail) : HistorySecondaryEffect
    data object NavigateBack : HistorySecondaryEffect
    data class PerformSelection(val operation: HistorySelectionOperation, val ids: Set<String>) : HistorySecondaryEffect
    data class PerformPeel(val operation: HistoryPeelOperation, val recordId: String) : HistorySecondaryEffect
}

fun reduceHistorySecondary(
    state: HistorySecondaryUiState,
    intent: HistorySecondaryIntent,
    records: List<HistoryRecordUi>,
): HistorySecondaryReduction {
    val availableIds = historyVisibleRecords(state, records).mapTo(linkedSetOf()) { it.id }
    val idle = !state.detailOpen && state.liftedRecordId == null && !state.selection.isSelecting
    val selecting = state.selection.isSelecting && !state.menuOpen && !state.detailOpen && state.liftedRecordId == null
    val unchanged = HistorySecondaryReduction(state)
    return when (intent) {
        HistorySecondaryIntent.ToggleMenu -> if (state.menuOpen || idle) {
            HistorySecondaryReduction(state.copy(menuOpen = !state.menuOpen))
        } else unchanged
        HistorySecondaryIntent.OpenMenu -> if (idle && !state.menuOpen) {
            HistorySecondaryReduction(state.copy(menuOpen = true))
        } else unchanged
        HistorySecondaryIntent.DismissMenu -> if (state.menuOpen) {
            HistorySecondaryReduction(state.copy(menuOpen = false))
        } else unchanged
        HistorySecondaryIntent.EnterSelection -> if (idle && state.menuOpen && availableIds.isNotEmpty()) {
            HistorySecondaryReduction(state.copy(menuOpen = false, selection = HistorySelectionState(isSelecting = true)))
        } else unchanged
        HistorySecondaryIntent.SelectAll -> if (selecting) {
            val wanted = if (availableIds == state.selection.selectedIds) emptySet() else availableIds
            HistorySecondaryReduction(state.copy(selection = state.selection.selectAll(wanted)))
        } else unchanged
        HistorySecondaryIntent.ExitSelection -> HistorySecondaryReduction(
            state.copy(selection = state.selection.clear()),
        )
        is HistorySecondaryIntent.ToggleSelection -> HistorySecondaryReduction(
            state.copy(selection = if (selecting && intent.recordId in availableIds) {
                state.selection.toggle(intent.recordId)
            } else {
                state.selection
            }),
        )
        is HistorySecondaryIntent.PerformSelection -> {
            val ids = state.selection.selectedIds
            // Never turn a stale selection into a different, partial operation. The screen
            // also checks the date subset, which is owned by HistoryFrame, not the host.
            if (!selecting || ids.isEmpty() || !availableIds.containsAll(ids) ||
                (intent.expectedIds != null && intent.expectedIds != ids)
            ) unchanged else HistorySecondaryReduction(state, HistorySecondaryEffect.PerformSelection(intent.operation, ids))
        }
        is HistorySecondaryIntent.LiftRecord -> if (idle && !state.menuOpen && intent.recordId in availableIds) {
            HistorySecondaryReduction(state.copy(liftedRecordId = intent.recordId))
        } else {
            HistorySecondaryReduction(state)
        }
        is HistorySecondaryIntent.PerformPeel -> if (
            intent.recordId == state.liftedRecordId && intent.recordId in availableIds
        ) {
            HistorySecondaryReduction(
                state.copy(liftedRecordId = null),
                HistorySecondaryEffect.PerformPeel(intent.operation, intent.recordId),
            )
        } else {
            HistorySecondaryReduction(state)
        }
        HistorySecondaryIntent.DismissPeel -> if (state.liftedRecordId != null) {
            // Idempotent close: a repeated DismissPeel on an already-closed peel leaves the
            // state unchanged. The active menu toggle (ToggleMenu) remains a separate intent
            // that inverts menuOpen; this close intent never touches the menu flag.
            HistorySecondaryReduction(state.copy(liftedRecordId = null))
        } else {
            HistorySecondaryReduction(state)
        }
        HistorySecondaryIntent.CloseDetail -> HistorySecondaryReduction(
            state.copy(detailOpen = false),
        )
    }
}

internal fun historyVisibleRecords(
    state: HistorySecondaryUiState,
    records: List<HistoryRecordUi>,
): List<HistoryRecordUi> {
    val query = state.query.trim()
    if (query.isEmpty()) return records
    return records.filter { record ->
        record.displayText.contains(query, ignoreCase = true) || record.createdAt.contains(query, ignoreCase = true)
    }
}
