package com.openless.app.mainui.compose.routes.vocab

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.bridge.Issue14UiError
import com.openless.app.mainui.compose.bridge.Issue14UiIntent
import com.openless.app.mainui.compose.bridge.Issue14UiState
import com.openless.app.mainui.compose.bridge.MutationState
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.OpenLessTokens
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessSegmentedControl
import com.openless.app.mainui.compose.designsystem.OpenLessSwitch
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.navigation.ScrollPositionPx
import com.openless.app.mainui.screens.NativeVocabulary
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

internal fun accumulateRestoredScrollPosition(currentPosition: Int, consumed: Int): Int =
    (currentPosition + consumed).coerceAtLeast(0)

@Immutable
enum class VocabularyFilter(val english: String, val chinese: String) {
    ALL("All", "全部"),
    AUTOMATIC("Automatic", "自动"),
    MANUAL("Manual", "手动"),
}

internal fun VocabularyFilter.displayLabel(chinese: Boolean): String =
    if (chinese) this.chinese else english

sealed interface VocabularyRouteIntent {
    data object Add : VocabularyRouteIntent
    data object Menu : VocabularyRouteIntent
    data object Refresh : VocabularyRouteIntent
    data class SetFilter(val filter: VocabularyFilter) : VocabularyRouteIntent
    data class ToggleEnabled(val row: NativeVocabulary) : VocabularyRouteIntent
}

/** Stable semantics for the P02 vocabulary root route. */
object VocabularyRouteSemantics {
    const val ROOT = "vocabulary.route"
    const val LARGE_TITLE = "vocabulary.large.title"
    const val COMPACT_TITLE = "vocabulary.compact.title"
    const val ADD = "vocabulary.add"
    const val MENU = "vocabulary.menu"
    const val FILTERS = "vocabulary.filters"
    const val LIST = "vocabulary.list"
    const val LOADING = "vocabulary.loading"
    const val EMPTY = "vocabulary.empty"
    const val ERROR = "vocabulary.error"
    const val RETRY = "vocabulary.retry"
    fun row(id: String) = "vocabulary.row.$id"
    fun toggle(id: String) = "vocabulary.toggle.$id"
}

internal fun vocabularyRecoveryIntent(state: Issue14UiState): Issue14UiIntent? = when {
    state.vocabularyLoading -> null
    state.connection == ConnectionState.FAILED -> Issue14UiIntent.RetryStartup
    state.connection == ConnectionState.READY && state.error != null -> Issue14UiIntent.RefreshVocabulary
    else -> null
}

internal fun applyVocabularyFilterSelection(
    candidate: VocabularyFilter,
    setActiveFilter: (VocabularyFilter) -> Unit,
    onIntent: (VocabularyRouteIntent) -> Unit,
) {
    setActiveFilter(candidate)
    onIntent(VocabularyRouteIntent.SetFilter(candidate))
}

@Composable
fun VocabularyRoute(
    state: Issue14UiState,
    filter: VocabularyFilter = VocabularyFilter.ALL,
    onIntent: (VocabularyRouteIntent) -> Unit,
    onBridgeIntent: (Issue14UiIntent) -> Unit,
    initialScrollPosition: ScrollPositionPx = ScrollPositionPx(0),
    onScrollPositionChanged: (ScrollPositionPx) -> Unit = {},
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    languageTag: String? = null,
) {
    val tokens = OpenLessTheme.tokens
    // The preview language chosen in settings owns the auxiliary action
    // descriptions; an unset preview defers to the system locale instead of English.
    val chinese = openlessIsChinese(languageTag)
    var activeFilter by remember(filter) { mutableStateOf(filter) }
    val selectFilter: (VocabularyFilter) -> Unit = { candidate ->
        applyVocabularyFilterSelection(candidate, { activeFilter = it }, onIntent)
    }
    val visibleRows = remember(state.vocabulary, activeFilter) {
        filterVocabularyRows(state.vocabulary, activeFilter)
    }
    val listState = rememberLazyListState()
    val scrollPosition = remember {
        mutableIntStateOf(0)
    }
    var pendingRestoration by remember {
        mutableIntStateOf(initialScrollPosition.value)
    }
    val scrollCallback = rememberUpdatedState(onScrollPositionChanged)
    val restorationInProgress = remember { mutableStateOf(false) }
    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (restorationInProgress.value) return Offset.Zero
                val next = (scrollPosition.intValue + consumed.y.roundToInt()).coerceAtLeast(0)
                if (next != scrollPosition.intValue) {
                    scrollPosition.intValue = next
                    scrollCallback.value(ScrollPositionPx(next))
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(visibleRows, state.vocabularyLoading, pendingRestoration) {
        // Keep the saved pixel offset pending while the async vocabulary page
        // is empty or too short. Applying it to an empty/short list would
        // consume it through clamping, and a LazyColumn index is not a pixel
        // offset. Re-apply only when the rows actually change.
        val pending = pendingRestoration
        if (pending > 0 && !state.vocabularyLoading && visibleRows.isNotEmpty()) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { count -> count >= 2 + visibleRows.size }
            restorationInProgress.value = true
            val consumed = try {
                listState.scrollBy(pending.toFloat()).roundToInt().coerceAtLeast(0)
            } finally {
                restorationInProgress.value = false
            }
            val restoredPosition = accumulateRestoredScrollPosition(scrollPosition.intValue, consumed)
            if (restoredPosition != scrollPosition.intValue) {
                scrollPosition.intValue = restoredPosition
                scrollCallback.value(ScrollPositionPx(restoredPosition))
            }
            pendingRestoration = (pending - consumed).coerceAtLeast(0)
        }
    }

    val compactTitle by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 28
        }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(VocabularyRouteSemantics.ROOT),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.page, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VocabularyTopButton(
                label = "+",
                description = if (chinese) "添加新词" else "Add new word",
                tag = VocabularyRouteSemantics.ADD,
                onClick = { onIntent(VocabularyRouteIntent.Add) },
                accent = true,
            )
            Spacer(modifier = Modifier.size(8.dp))
            VocabularyTopButton(
                label = "···",
                description = if (chinese) "词典菜单" else "Vocabulary menu",
                tag = VocabularyRouteSemantics.MENU,
                onClick = { onIntent(VocabularyRouteIntent.Menu) },
            )
        }

        if (compactTitle) {
            BasicText(
                text = if (chinese) "词典" else "Vocabulary",
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.colors.glassContainer)
                    .testTag(VocabularyRouteSemantics.COMPACT_TITLE)
                    .semantics { heading() }
                    .padding(horizontal = tokens.spacing.page, vertical = 14.dp),
                style = tokens.typography.navTitle,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = tokens.spacing.page)
                .testTag(VocabularyRouteSemantics.LIST)
                .nestedScroll(scrollConnection),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                bottom = if (reserveDockClearance) tokens.spacing.dockClearance else 0.dp,
            ),
        ) {
            item {
                BasicText(
                    text = if (chinese) "词典" else "Vocabulary",
                    modifier = Modifier
                        .testTag(VocabularyRouteSemantics.LARGE_TITLE)
                        .semantics { heading() },
                    style = tokens.typography.largeTitle,
                )
            }
            item {
                VocabularyFilters(
                    activeFilter = activeFilter,
                    enabled = state.mutation == MutationState.IDLE && !state.vocabularyLoading,
                    onFilterSelected = selectFilter,
                    chinese = chinese,
                )
            }
            vocabularyContentItems(
                state = state,
                rows = visibleRows,
                filter = activeFilter,
                tokens = tokens,
                onIntent = onIntent,
                onBridgeIntent = onBridgeIntent,
                onFilterSelected = selectFilter,
                chinese = chinese,
            )
        }
    }
}

private fun LazyListScope.vocabularyContentItems(
    state: Issue14UiState,
    rows: List<NativeVocabulary>,
    filter: VocabularyFilter,
    tokens: OpenLessTokens,
    onIntent: (VocabularyRouteIntent) -> Unit,
    onBridgeIntent: (Issue14UiIntent) -> Unit,
    onFilterSelected: (VocabularyFilter) -> Unit,
    chinese: Boolean,
) {
    val recoveryIntent = vocabularyRecoveryIntent(state)
    when {
        state.connection == ConnectionState.CONNECTING || state.vocabularyLoading -> {
            item {
                BasicText(
                    text = if (chinese) "正在加载词典…" else "Loading vocabulary…",
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VocabularyRouteSemantics.LOADING),
                    style = tokens.typography.body,
                )
            }
        }
        recoveryIntent != null -> {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VocabularyRouteSemantics.ERROR),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                ) {
                    BasicText(
                        text = vocabularyError(state.error, chinese),
                        style = tokens.typography.body.copy(color = tokens.colors.error),
                    )
                    OpenLessSemanticButton(
                        label = if (chinese) "重试" else "Retry",
                        state = OpenLessComponentState(
                            contentDescription = if (chinese) "重试" else "Retry",
                        ),
                        modifier = Modifier.testTag(VocabularyRouteSemantics.RETRY),
                        onClick = { onBridgeIntent(recoveryIntent) },
                    )
                }
            }
            if (rows.isNotEmpty()) vocabularyRows(rows, state, onIntent, chinese)
        }
        rows.isEmpty() -> {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(VocabularyRouteSemantics.EMPTY),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                ) {
                    BasicText(
                        text = if (state.vocabulary.isEmpty()) {
                            if (chinese) "暂无词条" else "No vocabulary yet"
                        } else {
                            if (chinese) "没有匹配「${filter.displayLabel(true)}」的词条"
                            else "No ${filter.displayLabel(false).lowercase()} words"
                        },
                        style = tokens.typography.body,
                    )
                    if (state.vocabulary.isNotEmpty()) {
                        OpenLessSemanticButton(
                            label = if (chinese) "显示全部" else "Show all",
                            state = OpenLessComponentState(),
                            onClick = { onFilterSelected(VocabularyFilter.ALL) },
                        )
                    }
                }
            }
        }
        else -> {
            vocabularyRows(rows, state, onIntent, chinese)
        }
    }
}

private fun LazyListScope.vocabularyRows(
    rows: List<NativeVocabulary>,
    state: Issue14UiState,
    onIntent: (VocabularyRouteIntent) -> Unit,
    chinese: Boolean,
) {
    items(rows, key = { it.id }) { row ->
        VocabularyCard(
            row = row,
            busy = state.mutation == MutationState.IN_FLIGHT,
            onToggle = { onIntent(VocabularyRouteIntent.ToggleEnabled(row)) },
            chinese = chinese,
        )
    }
}

@Composable
private fun VocabularyFilters(
    activeFilter: VocabularyFilter,
    enabled: Boolean,
    onFilterSelected: (VocabularyFilter) -> Unit,
    chinese: Boolean,
) {
    OpenLessSegmentedControl(
        selectedIndex = VocabularyFilter.entries.indexOf(activeFilter),
        labels = VocabularyFilter.entries.map { it.displayLabel(chinese) },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(VocabularyRouteSemantics.FILTERS),
        semanticsModifier = Modifier.semantics {
            contentDescription = if (chinese) "词典筛选" else "Vocabulary filters"
        },
        chinese = chinese,
        onSelect = { index -> VocabularyFilter.entries.getOrNull(index)?.let(onFilterSelected) },
    )
}

@Composable
private fun VocabularyCard(
    row: NativeVocabulary,
    busy: Boolean,
    onToggle: () -> Unit,
    chinese: Boolean,
) {
    OpenLessListRow(
        title = row.phrase,
        subtitle = listOfNotNull(
            row.note.takeIf(String::isNotBlank)?.let { if (chinese) "手动" else "Manual" },
            if (row.enabled) null else if (chinese) "已禁用" else "Disabled",
        ).joinToString(" · ").takeIf(String::isNotEmpty),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(VocabularyRouteSemantics.row(row.id)),
        semanticsModifier = Modifier.semantics {
            contentDescription = if (chinese) "词条 ${row.phrase}" else "Vocabulary word ${row.phrase}"
        },
        enabled = !busy,
        trailing = {
            OpenLessSwitch(
                checked = row.enabled,
                enabled = !busy,
                modifier = Modifier
                    .testTag(VocabularyRouteSemantics.toggle(row.id))
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (row.enabled) {
                            if (chinese) "禁用 ${row.phrase}" else "Disable ${row.phrase}"
                        } else {
                            if (chinese) "启用 ${row.phrase}" else "Enable ${row.phrase}"
                        }
                        stateDescription = if (row.enabled) {
                            if (chinese) "已启用" else "Enabled"
                        } else {
                            if (chinese) "已禁用" else "Disabled"
                        }
                    },
                onCheckedChange = { next -> if (next != row.enabled) onToggle() },
            )
        },
    )
}

@Composable
private fun VocabularyTopButton(
    label: String,
    description: String,
    tag: String,
    onClick: () -> Unit,
    accent: Boolean = false,
) {
    OpenLessSemanticButton(
        label = label,
        state = OpenLessComponentState(contentDescription = description, accent = accent),
        modifier = Modifier.testTag(tag),
        onClick = onClick,
    )
}

internal fun vocabularyError(error: Issue14UiError?, chinese: Boolean): String = when (error) {
    Issue14UiError.NativeUnavailable -> if (chinese) "词典服务暂不可用。" else "Vocabulary service is unavailable."
    // Known bridge failure types get a localized body; the raw detail is kept only as
    // a safe fallback for an unreleased diagnostic instead of leaking internal English.
    is Issue14UiError.ContractViolation -> vocabularyContractCopy(error.detail, chinese)
    is Issue14UiError.ExecutorRejected -> if (chinese) "本地结果未能送达，请重试。" else "The local result was not delivered. Please try again."
    is Issue14UiError.OperationFailed -> if (chinese) "本地操作失败，请重试。" else "A local operation failed. Please try again."
    Issue14UiError.MutationUncertain -> if (chinese) "请先刷新词典，再重试操作。" else "Refresh vocabulary before trying again."
    null -> if (chinese) "词典加载失败。" else "Vocabulary could not be loaded."
}

private fun vocabularyContractCopy(detail: String, chinese: Boolean): String {
    val normalized = detail.trim().lowercase()
    val known = when {
        normalized.contains("required vocabulary commands") ->
            if (chinese) "缺少所需的词典命令。" else "The required vocabulary commands are unavailable."
        normalized.contains("invalid native list") ->
            if (chinese) "本地列表数据无效。" else "The local list data is invalid."
        normalized.contains("invalid settings snapshot") ->
            if (chinese) "本地设置快照无效。" else "The local settings snapshot is invalid."
        normalized.contains("vocabulary identity is required") ->
            if (chinese) "词条标识缺失，请刷新后重试。" else "Vocabulary identity is required. Refresh before retrying."
        else -> null
    }
    // An unreleased diagnostic must never be echoed raw: fall back to a localized
    // generic contract message instead of leaking internal English detail.
    return known ?: if (chinese) "词典命令校验未通过，请刷新后重试。" else
        "A vocabulary command check failed. Refresh before retrying."
}

internal fun filterVocabularyRows(
    rows: List<NativeVocabulary>,
    filter: VocabularyFilter,
): List<NativeVocabulary> = rows.filter { row ->
    when (filter) {
        VocabularyFilter.ALL -> true
        VocabularyFilter.AUTOMATIC -> row.note.isBlank()
        VocabularyFilter.MANUAL -> row.note.isNotBlank()
    }
}
