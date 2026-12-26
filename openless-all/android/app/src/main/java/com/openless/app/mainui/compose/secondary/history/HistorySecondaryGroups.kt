package com.openless.app.mainui.compose.secondary.history

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.history.HistoryRecordUi
import java.time.LocalDate
import java.time.ZoneId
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
 * Flat render row for the secondary history list. A row is either a section header (carrying a
 * date group) or one retained record. The row model is shared by the Compose screen and the
 * source-level contract tests so anchor resolution and key domains stay defined in one place.
 */
internal sealed interface HistoryRow {
    data class GroupHeader(val group: HistoryGroup) : HistoryRow
    data class Record(val group: HistoryGroup, val record: HistoryRecordUi) : HistoryRow
}

internal fun historyRows(groups: List<HistoryGroup>): List<HistoryRow> = groups.flatMap { group ->
    listOf(HistoryRow.GroupHeader(group)) + group.records.map { record ->
        HistoryRow.Record(group, record)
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

/**
 * Extracts the record anchor from the first visible row when that row is a record; returns null
 * when the first visible row is a section header, so a header is never captured as the record
 * anchor. When the visible row is a header, the retained anchor on record identity and offset is
 * preserved untouched rather than overwritten with an empty or stale value.
 */
internal fun captureHistoryAnchor(
    rows: List<HistoryRow>,
    firstVisibleIndex: Int,
    firstVisibleOffset: Int,
    retained: HistoryScrollAnchor?,
): HistoryScrollAnchor? {
    val row = rows.getOrNull(firstVisibleIndex)
    if (row is HistoryRow.Record) {
        // On a rebuilt list the visible index may still carry the previous list's position.
        // Do not let an unrelated record found at that stale index overwrite the retained
        // anchor id; the retained anchor is replaced only after the restore effect resolves it.
        if (retained != null && row.record.id != retained.recordId) return retained
        return HistoryScrollAnchor(row.record.id, firstVisibleOffset)
    }
    return retained
}

/**
 * Re-captures the anchor against an already-restored record row in the new list. This runs only
 * after the retained record id has been resolved to a target index in the rebuilt rows, so the new
 * rows are never read with a stale index from the previous list.
 */
internal fun recaptureHistoryAnchor(
    rows: List<HistoryRow>,
    targetIndex: Int,
    retained: HistoryScrollAnchor,
): HistoryScrollAnchor? {
    val row = rows.getOrNull(targetIndex)
    return if (row is HistoryRow.Record) {
        HistoryScrollAnchor(row.record.id, retained.offset)
    } else {
        retained
    }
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
 * Recomputes the current local date in the supplied zone without freezing the zone at
 * construction time. The zone is read on each call so a background timezone change or a
 * foreground resume picks up the current system zone instead of replaying a stale snapshot.
 */
internal fun currentDateInZone(zone: ZoneId): LocalDate = LocalDate.now(zone)

/**
 * Next midnight instant for the stored date in the supplied zone. The zone is resolved on every
 * call so a foreground timezone change (for example UTC to Asia/Shanghai) that leaves the local
 * date unchanged still schedules the next midnight in the new zone instead of waiting on the old
 * zone's midnight instant.
 */
internal fun nextMidnightInstant(date: LocalDate, zone: ZoneId): java.time.Instant =
    date.plusDays(1).atStartOfDay(zone).toInstant()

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
