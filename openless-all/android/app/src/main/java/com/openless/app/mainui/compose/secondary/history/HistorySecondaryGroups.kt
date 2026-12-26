package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryRecordUi
import java.time.LocalDate
import java.util.LinkedHashMap

/**
 * Date buckets for the P08 history list. The buckets are presentation-only: the bounded
 * HistoryStateHolder remains the sole owner of records, ordering, paging and errors.
 */
enum class HistoryGroupBucket(val stableId: String) {
    TODAY("history.group.today"),
    YESTERDAY("history.group.yesterday"),
    EARLIER("history.group.earlier"),
}

/**
 * One retained-history date group. Records keep the order supplied by the host slice; the group
 * only buckets them, it never re-sorts records or invents timestamps.
 */
@Immutable
data class HistoryGroup(
    val bucket: HistoryGroupBucket,
    val label: String,
    val records: List<HistoryRecordUi>,
) {
    val count: Int get() = records.size
}

private val groupOrder = listOf(
    HistoryGroupBucket.TODAY,
    HistoryGroupBucket.YESTERDAY,
    HistoryGroupBucket.EARLIER,
)

/**
 * Buckets already visible records (query filtering happens upstream) into Today / Yesterday /
 * Earlier. A record whose `createdAt` cannot be parsed as an ISO date falls back to Earlier
 * instead of being dropped; the fallback keeps an unparseable wire value visible rather than
 * silently hiding it.
 */
internal fun groupHistoryRecords(
    records: List<HistoryRecordUi>,
    today: LocalDate = LocalDate.now(),
    chinese: Boolean = false,
): List<HistoryGroup> {
    val byBucket = LinkedHashMap<HistoryGroupBucket, MutableList<HistoryRecordUi>>()
    records.forEach { record ->
        val date = runCatching { LocalDate.parse(record.createdAt.take(10)) }.getOrNull()
        val bucket = when {
            date == null -> HistoryGroupBucket.EARLIER
            date == today -> HistoryGroupBucket.TODAY
            date == today.minusDays(1) -> HistoryGroupBucket.YESTERDAY
            else -> HistoryGroupBucket.EARLIER
        }
        byBucket.getOrPut(bucket) { mutableListOf() }.add(record)
    }
    return groupOrder.mapNotNull { bucket ->
        val items = byBucket[bucket]
        if (items.isNullOrEmpty()) {
            null
        } else {
            HistoryGroup(bucket, groupLabel(bucket, chinese), items.toList())
        }
    }
}

private fun groupLabel(bucket: HistoryGroupBucket, chinese: Boolean): String = when (bucket) {
    HistoryGroupBucket.TODAY -> if (chinese) "今天" else "Today"
    HistoryGroupBucket.YESTERDAY -> if (chinese) "昨天" else "Yesterday"
    HistoryGroupBucket.EARLIER -> if (chinese) "更早" else "Earlier"
}
