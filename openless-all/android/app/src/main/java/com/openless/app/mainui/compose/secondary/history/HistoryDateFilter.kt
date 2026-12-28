package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryRecordUi
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

@Immutable
enum class HistoryDatePreset {
    ALL_TIME,
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS,
    CUSTOM,
}

@Immutable
enum class HistoryDateFilterEndpoint {
    START,
    END,
}

@Immutable
data class HistoryDateFilter(
    val preset: HistoryDatePreset = HistoryDatePreset.ALL_TIME,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
) {
    val isActive: Boolean get() = preset != HistoryDatePreset.ALL_TIME
}

@Immutable
data class HistoryDateFilterDraft(
    val preset: HistoryDatePreset,
    val startText: String,
    val endText: String,
    val endpoint: HistoryDateFilterEndpoint = HistoryDateFilterEndpoint.START,
)

sealed interface HistoryDateFilterValidation {
    data object Valid : HistoryDateFilterValidation
    data object MissingStart : HistoryDateFilterValidation
    data object MissingEnd : HistoryDateFilterValidation
    data object InvalidStart : HistoryDateFilterValidation
    data object InvalidEnd : HistoryDateFilterValidation
    data object InvertedRange : HistoryDateFilterValidation
}

fun historyDateFilterForPreset(preset: HistoryDatePreset, today: LocalDate): HistoryDateFilter = when (preset) {
    HistoryDatePreset.ALL_TIME -> HistoryDateFilter()
    HistoryDatePreset.TODAY -> HistoryDateFilter(preset, today, today)
    HistoryDatePreset.LAST_7_DAYS -> HistoryDateFilter(preset, today.minusDays(6), today)
    HistoryDatePreset.LAST_30_DAYS -> HistoryDateFilter(preset, today.minusDays(29), today)
    HistoryDatePreset.CUSTOM -> HistoryDateFilter(preset)
}

fun historyDateFilterDraft(
    active: HistoryDateFilter,
    today: LocalDate,
): HistoryDateFilterDraft {
    val resolved = if (active.preset == HistoryDatePreset.CUSTOM) active else historyDateFilterForPreset(active.preset, today)
    return HistoryDateFilterDraft(
        preset = active.preset,
        startText = resolved.start?.toString().orEmpty(),
        endText = resolved.end?.toString().orEmpty(),
    )
}

fun validateHistoryDateFilter(draft: HistoryDateFilterDraft): HistoryDateFilterValidation {
    if (draft.preset != HistoryDatePreset.CUSTOM) return HistoryDateFilterValidation.Valid
    if (draft.startText.isBlank()) return HistoryDateFilterValidation.MissingStart
    if (draft.endText.isBlank()) return HistoryDateFilterValidation.MissingEnd
    val start = parseHistoryDate(draft.startText) ?: return HistoryDateFilterValidation.InvalidStart
    val end = parseHistoryDate(draft.endText) ?: return HistoryDateFilterValidation.InvalidEnd
    return if (start > end) HistoryDateFilterValidation.InvertedRange else HistoryDateFilterValidation.Valid
}

fun HistoryDateFilterDraft.toHistoryDateFilter(today: LocalDate): HistoryDateFilter? {
    if (validateHistoryDateFilter(this) != HistoryDateFilterValidation.Valid) return null
    if (preset != HistoryDatePreset.CUSTOM) return historyDateFilterForPreset(preset, today)
    return HistoryDateFilter(
        preset = preset,
        start = parseHistoryDate(startText),
        end = parseHistoryDate(endText),
    )
}

fun parseHistoryDate(value: String, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
    if (value.length !in 10..64) return null
    return try {
        when {
            value.length == 10 -> LocalDate.parse(value)
            value.endsWith('Z') || value.indexOfAny(charArrayOf('+', '-'), startIndex = 10) >= 0 ->
                OffsetDateTime.parse(value).atZoneSameInstant(zone).toLocalDate()
            else -> LocalDateTime.parse(value).toLocalDate()
        }
    } catch (_: DateTimeException) {
        null
    }
}

fun HistoryDateFilter.effective(today: LocalDate): HistoryDateFilter =
    if (preset == HistoryDatePreset.CUSTOM || preset == HistoryDatePreset.ALL_TIME) this
    else historyDateFilterForPreset(preset, today)

fun HistoryDateFilter.matches(
    record: HistoryRecordUi,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): Boolean {
    val bounds = effective(today)
    if (!bounds.isActive) return true
    if (bounds.preset == HistoryDatePreset.CUSTOM &&
        (bounds.start == null || bounds.end == null || bounds.start > bounds.end)
    ) return false
    val date = parseHistoryDate(record.createdAt, zone) ?: return false
    return (bounds.start == null || date >= bounds.start) && (bounds.end == null || date <= bounds.end)
}

fun dateFilteredHistoryRecords(
    filter: HistoryDateFilter,
    records: List<HistoryRecordUi>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<HistoryRecordUi> = records.filter { it.let { record -> filter.matches(record, today, zone) } }

fun HistoryDateFilterValidation.message(chinese: Boolean): String? = when (this) {
    HistoryDateFilterValidation.Valid -> null
    HistoryDateFilterValidation.MissingStart -> if (chinese) "请选择开始日期" else "Choose a start date"
    HistoryDateFilterValidation.MissingEnd -> if (chinese) "请选择结束日期" else "Choose an end date"
    HistoryDateFilterValidation.InvalidStart -> if (chinese) "开始日期格式无效" else "Start date is invalid"
    HistoryDateFilterValidation.InvalidEnd -> if (chinese) "结束日期格式无效" else "End date is invalid"
    HistoryDateFilterValidation.InvertedRange -> if (chinese) "开始日期不能晚于结束日期" else "Start date cannot be later than end date"
}
