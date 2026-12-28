package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryRecordUi
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Collections
import java.util.LinkedHashMap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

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
class HistoryGroup(
    val bucket: HistoryGroupBucket,
    val label: String,
    records: List<HistoryRecordUi>,
) {
    val records: List<HistoryRecordUi> = Collections.unmodifiableList(records.toList())
    val count: Int get() = records.size
}

private val groupOrder = listOf(
    HistoryGroupBucket.TODAY,
    HistoryGroupBucket.YESTERDAY,
    HistoryGroupBucket.EARLIER,
)

/**
 * Flat render row for the secondary history list. A row is either a section header (carrying a
 * date group) or one retained record. The row model is shared by the Compose screen and the
 * source-level contract tests so anchor resolution and key domains stay defined in one place.
 */
internal sealed interface HistoryRow {
    data class GroupHeader(val group: HistoryGroup) : HistoryRow
    data class Record(val record: HistoryRecordUi) : HistoryRow
}

internal fun historyRows(groups: List<HistoryGroup>): List<HistoryRow> = groups.flatMap { group ->
    listOf(HistoryRow.GroupHeader(group)) + group.records.map { record ->
        HistoryRow.Record(record)
    }
}

/**
 * LazyColumn row keys live in two disjoint domains: section/header keys are prefixed `section:`
 * and record keys are prefixed `record:`. Keeping the title/section key out of the record-key
 * domain means a header can never be mistaken for a retained record anchor, and two buckets can
 * never collide on an identifier that also names a record.
 */
internal fun sectionRowKey(bucket: HistoryGroupBucket): String = "section:${bucket.stableId}"

internal fun recordRowKey(record: HistoryRecordUi): String = "record:${record.id}"

internal fun historyRowKey(row: HistoryRow): String = when (row) {
    is HistoryRow.GroupHeader -> sectionRowKey(row.group.bucket)
    is HistoryRow.Record -> recordRowKey(row.record)
}

/**
 * Index of the row carrying the retained record anchor, or null when that record id is no longer
 * present in the visible rows. Only [HistoryRow.Record] rows can report an anchor; a header row
 * is never returned as a record anchor even when its section key matches.
 */
internal fun anchorRecordRowIndex(rows: List<HistoryRow>, recordId: String): Int? {
    val index = rows.indexOfFirst { row ->
        row is HistoryRow.Record && row.record.id == recordId
    }
    return if (index >= 0) index else null
}

/**
 * Sleep cross-day date recovery. The retained stored date is corrected to `now` immediately when
 * the screen resumes (foreground) or whenever the wall clock has already advanced past the
 * stored date; the pending midnight delay loop alone is not the only correction path.
 */
internal fun correctedToday(stored: LocalDate, now: LocalDate, resumed: Boolean): LocalDate =
    if (resumed || now != stored) now else stored

/**
 * Scroll anchor retained across a filter query change or a midnight re-bucket. The anchor
 * captures the first visible record row's id together with its actual relative scroll offset;
 * a header row can never produce an anchor because [HistoryRow.GroupHeader] carries no record id.
 */
internal data class HistoryScrollAnchor(
    val recordId: String,
    val offset: Int,
)

/** Measured item coordinates, not the scroll offset of the first item in the list. */
internal data class HistoryRowPosition(val index: Int, val key: Any, val top: Int)

internal fun captureHistoryAnchor(
    rows: List<HistoryRow>,
    visible: Sequence<HistoryRowPosition>,
): HistoryScrollAnchor? = visible.firstNotNullOfOrNull { item ->
    val row = rows.getOrNull(item.index) as? HistoryRow.Record ?: return@firstNotNullOfOrNull null
    // During remeasurement an old layout can still report this index for a different key.
    if (item.key != recordRowKey(row.record)) return@firstNotNullOfOrNull null
    // scrollToItem scrolls *forward* for a positive offset. A record below a visible
    // header needs a negative offset, including the actual remaining header and gap.
    HistoryScrollAnchor(row.record.id, -item.top)
}

/**
 * Only the child competes with drag for the scroll mutex. Cancelling that child releases
 * join and starts a fresh viewport observation, even if the drag has already stopped.
 * Replacing the entire rows effect cancels both, so an old restore cannot write back.
 */
internal suspend fun trackHistoryAnchor(
    rows: List<HistoryRow>,
    retained: HistoryScrollAnchor?,
    scrollToItem: suspend (Int, Int) -> Unit,
    viewport: Flow<HistoryScrollAnchor?>,
    onChanged: (HistoryScrollAnchor?) -> Unit,
) {
    if (retained != null) {
        val target = anchorRecordRowIndex(rows, retained.recordId)
        if (target == null) {
            if (rows.isNotEmpty()) scrollToItem(0, 0)
            onChanged(null)
        } else {
            coroutineScope { launch { scrollToItem(target, retained.offset) }.join() }
        }
    }
    viewport.collect { measured -> if (measured != null) onChanged(measured) }
}

/**
 * Clears the retained anchor when its record id no longer resolves among the rebuilt rows; keeps
 * the anchor untouched while the record still appears. Used by the restore path so a missing
 * record never leaves a stale id/offset bound to a row that no longer exists.
 */
internal fun retainedAnchorOrNull(
    rows: List<HistoryRow>,
    anchor: HistoryScrollAnchor?,
): HistoryScrollAnchor? {
    if (anchor == null) return null
    return if (anchorRecordRowIndex(rows, anchor.recordId) != null) anchor else null
}

/**
 * Re-bucketing / filtering leaves the retained anchor record in place only when it still appears
 * among the visible records. When the record above (or the anchor record itself) is filtered
 * out, the anchor id no longer resolves and the list starts from the top instead of reusing a
 * stale offset against a new row batch.
 */
internal fun retainedAnchorRecord(
    records: List<HistoryRecordUi>,
    anchor: HistoryScrollAnchor?,
): HistoryRecordUi? {
    if (anchor == null) return null
    return records.firstOrNull { record -> record.id == anchor.recordId }
}

/**
 * Recomputes the local date in the supplied zone for the given instant. The instant defaults to
 * now so production call sites stay unchanged; tests inject a fixed instant to avoid flaking
 * around midnight. The zone is resolved per call instead of being frozen at construction.
 */
internal fun currentDateInZone(
    zone: ZoneId,
    instant: java.time.Instant = java.time.Instant.now(),
): LocalDate = instant.atZone(zone).toLocalDate()

/**
 * Next midnight instant for the stored date in the supplied zone. The zone is resolved on every
 * call so a foreground timezone change (for example UTC to Asia/Shanghai) that leaves the local
 * date unchanged still schedules the next midnight in the new zone instead of waiting on the old
 * zone's midnight instant.
 */
internal fun nextMidnightInstant(date: LocalDate, zone: ZoneId): java.time.Instant =
    date.plusDays(1).atStartOfDay(zone).toInstant()

/** Native sessions use RFC 3339. Only a timestamp without an offset is already local. */
private fun historyDate(value: String, zone: ZoneId): LocalDate? {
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
    zone: ZoneId = ZoneId.systemDefault(),
): List<HistoryGroup> {
    val byBucket = LinkedHashMap<HistoryGroupBucket, MutableList<HistoryRecordUi>>()
    records.forEach { record ->
        val date = historyDate(record.createdAt, zone)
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
            HistoryGroup(bucket, groupLabel(bucket, chinese), items)
        }
    }
}

private fun groupLabel(bucket: HistoryGroupBucket, chinese: Boolean): String = when (bucket) {
    HistoryGroupBucket.TODAY -> if (chinese) "今天" else "Today"
    HistoryGroupBucket.YESTERDAY -> if (chinese) "昨天" else "Yesterday"
    HistoryGroupBucket.EARLIER -> if (chinese) "更早" else "Earlier"
}
