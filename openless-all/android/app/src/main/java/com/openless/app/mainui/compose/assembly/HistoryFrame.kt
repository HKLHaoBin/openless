package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessDatePicker
import com.openless.app.mainui.compose.designsystem.OpenLessOverlay
import com.openless.app.mainui.compose.designsystem.OpenLessOverlayPage
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSheet
import com.openless.app.mainui.compose.designsystem.OpenLessTextField
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.history.HistoryRecordUi
import com.openless.app.mainui.compose.secondary.history.HistoryDateFilterDraft
import com.openless.app.mainui.compose.secondary.history.HistoryDateFilterEndpoint
import com.openless.app.mainui.compose.secondary.history.HistoryDatePreset
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryUiState
import com.openless.app.mainui.compose.secondary.history.dateFilteredHistoryRecords
import com.openless.app.mainui.compose.secondary.history.parseHistoryDate
import com.openless.app.mainui.compose.secondary.history.validateHistoryDateFilter
import com.openless.app.mainui.compose.secondary.history.message
import com.openless.app.mainui.compose.secondary.history.toHistoryDateFilter
import java.time.LocalDate

@Composable
internal fun HistoryFrame(
    allowPageDrag: Boolean,
    state: HistorySecondaryUiState,
    items: List<HistoryRecordUi>,
    detailMounted: Boolean,
    clearQuery: () -> Unit,
    dispatch: (HistorySecondaryIntent) -> Unit,
    content: @Composable (List<HistoryRecordUi>, (HistorySecondaryIntent) -> Unit) -> Unit,
) {
    val idle = !detailMounted && !state.menuOpen && !state.detailOpen &&
        state.liftedRecordId == null && !state.selection.isSelecting &&
        state.dateFilterDraft == null && !state.dateFilterActive
    val back: (() -> Unit)? = if (idle && state.query.isNotEmpty()) clearQuery else null
    val overlay = if (state.dateFilterDraft != null) OpenLessOverlay.Configuration else OpenLessOverlay.None
    OpenLessOverlayPage(
        kind = overlay,
        floating = {
            if (state.dateFilterDraft != null) {
                OpenLessSheet(
                    kind = overlay,
                    busy = false,
                    onDismiss = { dispatch(HistorySecondaryIntent.CancelDateFilter) },
                ) { interactive ->
                    HistoryDateFilterSheet(
                        draft = state.dateFilterDraft,
                        records = items,
                        today = LocalDate.now(),
                        chinese = openlessIsChinese(OpenLessTheme.tokens.appearance.languageTag),
                        interactive = interactive,
                        onIntent = dispatch,
                    )
                }
            }
        },
    ) {
        ShellLevel(open = false, push = true, source = {
            ChildPage(onBack = back, popsPage = allowPageDrag && idle && back == null) {
                Box(Modifier.weight(1f)) {
                    val historyList = rememberSaveableStateHolder()
                    historyList.SaveableStateProvider("history") {
                        content(items, dispatch)
                    }
                }
            }
        })
    }
}

@Composable
private fun HistoryDateFilterSheet(
    draft: HistoryDateFilterDraft,
    records: List<HistoryRecordUi>,
    today: LocalDate,
    chinese: Boolean,
    interactive: Boolean,
    onIntent: (HistorySecondaryIntent) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val validation = validateHistoryDateFilter(draft)
    val error = validation.message(chinese)
    val start = parseHistoryDate(draft.startText) ?: today
    val end = parseHistoryDate(draft.endText) ?: today
    val pickerDate = if (draft.endpoint == HistoryDateFilterEndpoint.START) start else end
    val matches = draft.toHistoryDateFilter(today)?.let { dateFilteredHistoryRecords(it, records, today).size } ?: 0
    val presets = listOf(
        HistoryDatePreset.ALL_TIME to if (chinese) "全部时间" else "All time",
        HistoryDatePreset.TODAY to if (chinese) "今天" else "Today",
        HistoryDatePreset.LAST_7_DAYS to if (chinese) "近 7 天" else "Last 7 days",
        HistoryDatePreset.LAST_30_DAYS to if (chinese) "近 30 天" else "Last 30 days",
        HistoryDatePreset.CUSTOM to if (chinese) "自定义范围" else "Custom range",
    )
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.page, vertical = tokens.spacing.card),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.foundation.text.BasicText(
            if (chinese) "按日期筛选" else "Filter by date",
            style = tokens.typography.title.copy(color = tokens.colors.contentPrimary),
        )
        presets.forEach { (preset, label) ->
            OpenLessSemanticButton(
                label = label,
                state = OpenLessComponentState(
                    enabled = interactive,
                    selected = draft.preset == preset,
                ),
                onClick = { onIntent(HistorySecondaryIntent.DateFilterPresetChanged(preset, today)) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenLessSemanticButton(
                label = if (chinese) "开始日期" else "Start date",
                state = OpenLessComponentState(
                    enabled = interactive,
                    selected = draft.endpoint == HistoryDateFilterEndpoint.START,
                ),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.DateFilterEndpointChanged(HistoryDateFilterEndpoint.START)) },
            )
            OpenLessSemanticButton(
                label = if (chinese) "结束日期" else "End date",
                state = OpenLessComponentState(
                    enabled = interactive,
                    selected = draft.endpoint == HistoryDateFilterEndpoint.END,
                ),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.DateFilterEndpointChanged(HistoryDateFilterEndpoint.END)) },
            )
        }
        OpenLessTextField(
            value = draft.startText,
            onValueChange = { onIntent(HistorySecondaryIntent.DateFilterStartChanged(it.take(10))) },
            placeholder = if (chinese) "开始日期 YYYY-MM-DD" else "Start date YYYY-MM-DD",
            enabled = interactive,
            error = if (validation is com.openless.app.mainui.compose.secondary.history.HistoryDateFilterValidation.InvalidStart) error else null,
            supportingText = if (draft.preset == HistoryDatePreset.CUSTOM) draft.startText else null,
            maxLength = 10,
            textStyle = tokens.typography.body,
            modifier = Modifier.fillMaxWidth(),
        )
        OpenLessTextField(
            value = draft.endText,
            onValueChange = { onIntent(HistorySecondaryIntent.DateFilterEndChanged(it.take(10))) },
            placeholder = if (chinese) "结束日期 YYYY-MM-DD" else "End date YYYY-MM-DD",
            enabled = interactive,
            error = if (validation is com.openless.app.mainui.compose.secondary.history.HistoryDateFilterValidation.InvalidEnd) error else null,
            supportingText = if (draft.preset == HistoryDatePreset.CUSTOM) draft.endText else null,
            maxLength = 10,
            textStyle = tokens.typography.body,
            modifier = Modifier.fillMaxWidth(),
        )
        OpenLessDatePicker(
            date = pickerDate,
            onDateChange = { date ->
                if (draft.endpoint == HistoryDateFilterEndpoint.START) {
                    onIntent(HistorySecondaryIntent.DateFilterStartChanged(date.toString()))
                } else {
                    onIntent(HistorySecondaryIntent.DateFilterEndChanged(date.toString()))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        androidx.compose.foundation.text.BasicText(
            if (chinese) "匹配 $matches 条已加载记录" else "$matches loaded records match",
            style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary),
        )
        error?.let {
            androidx.compose.foundation.text.BasicText(
                it,
                style = tokens.typography.footnote.copy(color = tokens.colors.error),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenLessSemanticButton(
                label = if (chinese) "重置" else "Reset",
                state = OpenLessComponentState(enabled = interactive),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.ResetDateFilter) },
            )
            OpenLessSemanticButton(
                label = if (chinese) "清除" else "Clear",
                state = OpenLessComponentState(enabled = interactive),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.ClearDateFilter) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenLessSemanticButton(
                label = if (chinese) "取消" else "Cancel",
                state = OpenLessComponentState(enabled = interactive),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.CancelDateFilter) },
            )
            OpenLessSemanticButton(
                label = if (chinese) "应用" else "Apply",
                state = OpenLessComponentState(
                    enabled = interactive && validation == com.openless.app.mainui.compose.secondary.history.HistoryDateFilterValidation.Valid,
                ),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HistorySecondaryIntent.ApplyDateFilter(LocalDate.now())) },
            )
        }
    }
}
