package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryUiState

/** Stable product-owned semantics identifiers for P08-P10. */
object HistorySecondarySemantics {
    const val ROOT = "openless.history.secondary"
    const val SEARCH = "$ROOT.search"
    const val CLEAR_QUERY = "$SEARCH.clear"
    const val LOAD_MORE = "$ROOT.load_more"
    const val MENU = "$ROOT.menu"
    const val MENU_PANEL = "$MENU.panel"
    const val OPEN_DETAIL = "$ROOT.open_detail"
    const val CLOSE_DETAIL = "$ROOT.close_detail"
    const val SELECT_MODE = "$ROOT.select_mode"
    const val SELECT_ALL = "$ROOT.select_all"
    const val EXIT_SELECTION = "$ROOT.exit_selection"
    const val SELECTION_BAR = "$ROOT.selection_bar"
    const val PEEL_ACTIONS = "$ROOT.peel.actions"
    const val DISMISS_PEEL = "$ROOT.peel.dismiss"
    const val REORDER_LAYER = "$ROOT.reflow"
    const val STATUS = "$ROOT.status"
    const val RETRY = "$ROOT.retry"
    const val MENU_FILTER_DATE = "$ROOT.menu.filter_date"
    const val MENU_CLEAR_HISTORY = "$ROOT.menu.clear_history"

    fun record(recordId: String): String = "$ROOT.record.$recordId"
    fun selection(recordId: String): String = "${record(recordId)}.selection"
    fun group(groupId: String): String = "$ROOT.group.$groupId"
}

@Immutable
data class HistorySecondaryUiState(
    val route: HistorySecondaryRoute = HistorySecondaryRouteContract.fromFab(),
    val query: String = "",
    val menuOpen: Boolean = false,
    val selection: HistorySelectionState = HistorySelectionState(),
    val liftedRecordId: String? = null,
    val detailOpen: Boolean = false,
    val activeDateFilter: HistoryDateFilter = HistoryDateFilter(),
    val dateFilterDraft: HistoryDateFilterDraft? = null,
) {
    init {
        require(query.length <= QUERY_CODE_POINT_LIMIT * 2 && query.codePointCount(0, query.length) <= QUERY_CODE_POINT_LIMIT) {
            "History search query exceeds the presentation bound"
        }
        liftedRecordId?.let { require(it.isNotBlank()) { "Lifted history identity must not be blank" } }
    }

    val dockVisible: Boolean get() = HistorySecondaryRouteContract.DOCK_IS_VISIBLE
    val searchClearanceDp: Int get() = HistorySecondaryRouteContract.SEARCH_CLEARANCE_DP
    val reflowKeepsListMounted: Boolean
        get() = HistorySecondaryRouteContract.KEEPS_LIST_MOUNTED_DURING_REFLOW

    val dateFilterActive: Boolean get() = activeDateFilter.isActive
}

const val QUERY_CODE_POINT_LIMIT: Int = 200

internal enum class HistoryFooter { NONE, LOADING, MORE, SEARCH_MORE, EMPTY, NO_RESULTS, RETRYING, RETRY, REJECTED }

/** Only terminal admission can establish emptiness. A failed page is not a search result. */
internal fun historyFooter(history: HistoryUiState, hasMatches: Boolean, searching: Boolean): HistoryFooter =
    when (val phase = history.listPhase) {
        HistoryListPhase.InitialLoading, is HistoryListPhase.PageLoading -> HistoryFooter.LOADING
        is HistoryListPhase.Retrying -> HistoryFooter.RETRYING
        is HistoryListPhase.Error -> if (phase.retryable) HistoryFooter.RETRY else HistoryFooter.REJECTED
        HistoryListPhase.Empty, HistoryListPhase.Ready -> when {
            history.hasMore -> if (searching) HistoryFooter.SEARCH_MORE else HistoryFooter.MORE
            hasMatches -> HistoryFooter.NONE
            searching || history.items.isNotEmpty() -> HistoryFooter.NO_RESULTS
            else -> HistoryFooter.EMPTY
        }
    }

internal fun historyVisibleRecords(
    state: HistorySecondaryUiState,
    records: List<com.openless.app.mainui.compose.history.HistoryRecordUi>,
    today: java.time.LocalDate = java.time.LocalDate.now(),
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): List<com.openless.app.mainui.compose.history.HistoryRecordUi> {
    val dated = dateFilteredHistoryRecords(state.activeDateFilter, records, today, zone)
    val query = state.query.trim()
    if (query.isEmpty()) return dated
    return dated.filter { record ->
        record.displayText.contains(query, ignoreCase = true) || record.createdAt.contains(query, ignoreCase = true)
    }
}
