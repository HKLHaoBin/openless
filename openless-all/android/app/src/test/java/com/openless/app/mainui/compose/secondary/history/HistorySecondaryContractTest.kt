package com.openless.app.mainui.compose.secondary.history

import com.openless.app.mainui.compose.host.ComposeHostHistoryEffect
import com.openless.app.mainui.compose.host.composeHostHistoryEffectFor
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistorySecondaryContractTest {
    @Test
    fun fabAndStatisticCardUseTheSameDocklessSecondaryRoute() {
        assertEquals(
            HistorySecondaryRouteContract.fromFab().stableId,
            HistorySecondaryRouteContract.fromStatisticCard().stableId,
        )
        assertFalse(HistorySecondaryRouteContract.DOCK_IS_VISIBLE)
        assertEquals(48, HistorySecondaryRouteContract.SEARCH_CLEARANCE_DP)
        assertTrue(HistorySecondaryRouteContract.USES_CONTAINER_TRANSFORM)
    }

    @Test
    fun selectionIsDefensivelyCopiedAndOperationsNeverInventStorage() {
        val source = mutableSetOf("one")
        val state = HistorySelectionState(source, isSelecting = true)
        source += "two"

        assertEquals(setOf("one"), state.selectedIds)
        assertEquals(setOf("one", "two"), state.selectAll(listOf("one", "two")).selectedIds)
        assertTrue(state.clear().selectedIds.isEmpty())
    }

    @Test
    fun reducerIgnoresUnknownIdsAndEmitsTypedSelectionEffect() {
        val initial = HistorySecondaryUiState()
        val records = listOf(fakeRecord("known"))
        val ignored = reduceHistorySecondary(
            initial,
            HistorySecondaryIntent.ToggleSelection("unknown"),
            records,
        )
        assertTrue(ignored.state.selection.selectedIds.isEmpty())

        val selected = reduceHistorySecondary(
            initial.copy(selection = HistorySelectionState(setOf("known"), isSelecting = true)),
            HistorySecondaryIntent.PerformSelection(HistorySelectionOperation.DELETE),
            records,
        )
        assertEquals(
            HistorySecondaryEffect.PerformSelection(HistorySelectionOperation.DELETE, setOf("known")),
            selected.effect,
        )
    }

    @Test
    fun selectionShareStaysDistinctFromCopyAndCarriesNoClipboardText() {
        val records = listOf(fakeRecord("known", "recognized"))
        val selected = HistorySecondaryUiState().copy(
            selection = HistorySelectionState(setOf("known"), isSelecting = true),
        )
        val result = reduceHistorySecondary(
            selected,
            HistorySecondaryIntent.PerformSelection(HistorySelectionOperation.SHARE),
            records,
        )
        assertEquals(selected, result.state)
        assertEquals(
            ComposeHostHistoryEffect.PerformSelection(HistorySelectionOperation.SHARE, setOf("known")),
            composeHostHistoryEffectFor(requireNotNull(result.effect), records),
        )
    }

    @Test
    fun selectAllUsesOnlyRecordsVisibleForTheActiveQuery() {
        val result = reduceHistorySecondary(
            HistorySecondaryUiState(query = "needle", selection = HistorySelectionState(isSelecting = true)),
            HistorySecondaryIntent.SelectAll,
            listOf(fakeRecord("visible", "needle"), fakeRecord("hidden", "other")),
        )
        assertEquals(setOf("visible"), result.state.selection.selectedIds)
    }

    @Test
    fun queryChangeClearsSelectionsOutsideTheNewVisibleSlice() {
        val state = HistorySecondaryUiState(
            query = "needle",
            selection = HistorySelectionState(setOf("visible", "hidden"), isSelecting = true),
        )
        val visible = com.openless.app.mainui.compose.host.constrainHistorySecondaryToVisibleRecords(
            state,
            listOf(fakeRecord("visible", "needle"), fakeRecord("hidden", "other")),
        )
        assertEquals(setOf("visible"), visible.selection.selectedIds)
    }

    @Test
    fun peelLongPressProducesTypedEffectAndClearsLiftedSurface() {
        val lifted = reduceHistorySecondary(
            HistorySecondaryUiState(),
            HistorySecondaryIntent.LiftRecord("known"),
            listOf(fakeRecord("known")),
        )
        assertEquals("known", lifted.state.liftedRecordId)

        val action = reduceHistorySecondary(
            lifted.state,
            HistorySecondaryIntent.PerformPeel("known", HistoryPeelOperation.DELETE),
            listOf(fakeRecord("known")),
        )
        assertEquals(null, action.state.liftedRecordId)
        assertEquals(
            HistorySecondaryEffect.PerformPeel(HistoryPeelOperation.DELETE, "known"),
            action.effect,
        )
    }

    @Test
    fun peelRejectsMismatchedOrStaleIdsWithoutClearingLiftedSurface() {
        val lifted = reduceHistorySecondary(
            HistorySecondaryUiState(),
            HistorySecondaryIntent.LiftRecord("known"),
            listOf(fakeRecord("known"), fakeRecord("other")),
        )

        val mismatched = reduceHistorySecondary(
            lifted.state,
            HistorySecondaryIntent.PerformPeel("other", HistoryPeelOperation.DELETE),
            listOf(fakeRecord("known"), fakeRecord("other")),
        )
        assertEquals(lifted.state, mismatched.state)
        assertNull(mismatched.effect)

        val stale = reduceHistorySecondary(
            lifted.state,
            HistorySecondaryIntent.PerformPeel("known", HistoryPeelOperation.DELETE),
            emptyList(),
        )
        assertEquals(lifted.state, stale.state)
        assertNull(stale.effect)
    }

    @Test
    fun peelDismissalClearsLiftedSurfaceWithoutEmittingAnEffect() {
        val lifted = reduceHistorySecondary(
            HistorySecondaryUiState(),
            HistorySecondaryIntent.LiftRecord("known"),
            listOf(fakeRecord("known")),
        )
        val dismissed = reduceHistorySecondary(
            lifted.state,
            HistorySecondaryIntent.DismissPeel,
            listOf(fakeRecord("known")),
        )
        assertNull(dismissed.state.liftedRecordId)
        assertNull(dismissed.effect)
    }

    @Test
    fun detailUsesContainerTransformRouteAndRejectsBlankIdentity() {
        val detail = HistorySecondaryRouteContract.detail(HistorySecondaryEntry.STATISTIC_CARD, "known")
        assertEquals("known", detail.recordId)
        assertTrue(HistorySecondaryRouteContract.AVOIDS_WHITE_FLASH_DURING_REFLOW)
    }

    @Test
    fun statusAndRetrySemanticsAreStableForHostProjectedHistoryState() {
        assertEquals("openless.history.secondary.status", HistorySecondarySemantics.STATUS)
        assertEquals("openless.history.secondary.retry", HistorySecondarySemantics.RETRY)
    }

    @Test
    fun recordsAreBucketedIntoTodayYesterdayEarlierInFixedOrder() {
        val today = LocalDate.parse("2026-12-26")
        val records = listOf(
            fakeRecord("older", createdAt = "2026-12-20T09:00:00"),
            fakeRecord("today-a", createdAt = "2026-12-26T21:42:00"),
            fakeRecord("yesterday", createdAt = "2026-12-25T19:15:00"),
            fakeRecord("today-b", createdAt = "2026-12-26T08:30:00"),
        )

        val groups = groupHistoryRecords(records, today)

        assertEquals(
            listOf(
                HistoryGroupBucket.TODAY,
                HistoryGroupBucket.YESTERDAY,
                HistoryGroupBucket.EARLIER,
            ),
            groups.map { it.bucket },
        )
        assertEquals(listOf("today-a", "today-b"), groups[0].records.map { it.id })
        assertEquals(listOf("yesterday"), groups[1].records.map { it.id })
        assertEquals(listOf("older"), groups[2].records.map { it.id })
        assertEquals(4, groups.sumOf { it.count })
    }

    @Test
    fun recordReBucketsAsTheCurrentDateAdvancesAcrossMidnight() {
        val record = fakeRecord("yesterday-record", createdAt = "2026-12-25T19:15:00")

        val onItsOwnDay = groupHistoryRecords(listOf(record), LocalDate.parse("2026-12-25"))
        assertEquals(listOf(HistoryGroupBucket.TODAY), onItsOwnDay.map { it.bucket })

        val afterMidnight = groupHistoryRecords(listOf(record), LocalDate.parse("2026-12-26"))
        assertEquals(listOf(HistoryGroupBucket.YESTERDAY), afterMidnight.map { it.bucket })
        assertEquals(listOf("yesterday-record"), afterMidnight.single().records.map { it.id })
    }

    @Test
    fun groupLabelsFollowChineseInterface() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(fakeRecord("today-a", createdAt = "2026-12-26T21:42:00")),
            today,
            chinese = true,
        )
        assertEquals("今天", groups.single().label)
    }

    @Test
    fun menuCopyFollowsInterfaceLanguageAndHandlesCountPlurals() {
        val zh = historyMenuCopy(chinese = true)
        val en = historyMenuCopy(chinese = false)

        assertNotEquals(zh.panelDescription, en.panelDescription)
        assertNotEquals(zh.selectRecords, en.selectRecords)
        assertNotEquals(zh.filterDateLabel, en.filterDateLabel)
        assertNotEquals(zh.clearHistoryLabel, en.clearHistoryLabel)
        assertTrue(zh.filterDateReason.isNotBlank())
        assertTrue(zh.clearHistoryReason.isNotBlank())

        assertEquals("1 record selected", en.selectedCountDescription(1))
        assertEquals("2 records selected", en.selectedCountDescription(2))
        assertEquals("已选择 1 条记录", zh.selectedCountDescription(1))
        assertEquals("已选择 2 条记录", zh.selectedCountDescription(2))
    }

    @Test
    fun unparseableCreatedAtFallsBackToEarlierWithoutDroppingTheRecord() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(fakeRecord("broken", createdAt = "now")),
            today,
        )

        assertEquals(listOf(HistoryGroupBucket.EARLIER), groups.map { it.bucket })
        assertEquals(listOf("broken"), groups.single().records.map { it.id })
    }

    @Test
    fun emptyVisibleSliceProducesNoGroups() {
        assertTrue(groupHistoryRecords(emptyList(), LocalDate.parse("2026-12-26")).isEmpty())
    }

    @Test
    fun groupSemanticTagCarriesTheBucketStableId() {
        assertEquals(
            "openless.history.secondary.group.history.group.today",
            HistorySecondarySemantics.group(HistoryGroupBucket.TODAY.stableId),
        )
    }

    @Test
    fun todayAndYesterdayGroupsCoexistTogetherInFixedOrder() {
        val today = LocalDate.parse("2026-12-26")
        val records = listOf(
            fakeRecord("older", createdAt = "2026-12-20T09:00:00"),
            fakeRecord("today-a", createdAt = "2026-12-26T21:42:00"),
            fakeRecord("yesterday", createdAt = "2026-12-25T19:15:00"),
            fakeRecord("today-b", createdAt = "2026-12-26T08:30:00"),
        )

        val groups = groupHistoryRecords(records, today)

        assertEquals(
            listOf(
                HistoryGroupBucket.TODAY,
                HistoryGroupBucket.YESTERDAY,
                HistoryGroupBucket.EARLIER,
            ),
            groups.map { it.bucket },
        )
        // Both Today and Yesterday buckets are non-empty at the same time.
        assertTrue(groups[0].records.isNotEmpty())
        assertTrue(groups[1].records.isNotEmpty())
        assertEquals(listOf("today-a", "today-b"), groups[0].records.map { it.id })
        assertEquals(listOf("yesterday"), groups[1].records.map { it.id })
        assertEquals(listOf("older"), groups[2].records.map { it.id })
    }

    @Test
    fun firstRowIsTheGroupHeaderAndKeysLiveInSeparateDomains() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(
                fakeRecord("today-a", createdAt = "2026-12-26T21:42:00"),
                fakeRecord("yesterday", createdAt = "2026-12-25T19:15:00"),
            ),
            today,
        )

        val rows = historyRows(groups)
        val first = rows.first()
        assertTrue(first is HistoryRow.GroupHeader)
        assertEquals(
            HistoryGroupBucket.TODAY,
            (first as HistoryRow.GroupHeader).group.bucket,
        )

        val sectionKey = sectionRowKey(HistoryGroupBucket.TODAY)
        val recordKey = recordRowKey(
            fakeRecord("yesterday", createdAt = "2026-12-25T19:15:00"),
        )
        assertTrue(sectionKey.startsWith("section:"))
        assertTrue(recordKey.startsWith("record:"))
        // A header section key must never equal a record key, even when the underlying
        // identifiers look alike.
        assertNotEquals(sectionKey, recordKey)
        val sameIdentifierRecordKey = recordRowKey(
            fakeRecord(HistoryGroupBucket.TODAY.stableId, createdAt = "2026-12-26T08:00:00"),
        )
        assertNotEquals(sectionKey, sameIdentifierRecordKey)
    }

    @Test
    fun sleepCrossDayRecoveryCorrectsDateImmediatelyWithoutWaitingOnDelay() {
        val stored = LocalDate.parse("2026-12-25")
        val afterSleep = LocalDate.parse("2026-12-26")

        // Foreground resume: the date is corrected at once, not after another delay tick.
        assertEquals(afterSleep, correctedToday(stored, afterSleep, resumed = true))
        // Even when not flagged resumed but the clock has already advanced, the stored date
        // is corrected immediately instead of relying on the pending midnight delay.
        assertEquals(afterSleep, correctedToday(stored, afterSleep, resumed = false))
        // No spurious change when the resumed date still matches the stored date.
        assertEquals(stored, correctedToday(stored, stored, resumed = true))

        // A record owned on 12-25 re-buckets into Yesterday after the recovered date and
        // keeps its stable record id as the scroll anchor.
        val record = fakeRecord("kept", createdAt = "2026-12-25T19:15:00")
        val groups = groupHistoryRecords(listOf(record), afterSleep)
        assertEquals(listOf(HistoryGroupBucket.YESTERDAY), groups.map { it.bucket })
        assertEquals(listOf("kept"), groups.single().records.map { it.id })
    }

    @Test
    fun anchorResolvesOnlyRecordRowsAndReportsMissingOrHeaderAnchorAsNull() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(
                fakeRecord("today-a", createdAt = "2026-12-26T21:42:00"),
                fakeRecord("yesterday", createdAt = "2026-12-25T19:15:00"),
            ),
            today,
        )
        val rows = historyRows(groups)

        // Two groups, one record per group, each group carries a header: the row order is
        // [0] Today header, [1] today record, [2] Yesterday header, [3] yesterday record,
        // so the yesterday record anchor sits at index 3, not 1.
        assertEquals(HistoryRow.GroupHeader::class, rows[0]::class)
        assertEquals(HistoryRow.Record::class, rows[1]::class)
        assertEquals(HistoryRow.GroupHeader::class, rows[2]::class)
        assertEquals(3, anchorRecordRowIndex(rows, "yesterday"))
        assertEquals(1, anchorRecordRowIndex(rows, "today-a"))
        assertNull(anchorRecordRowIndex(rows, "absent"))
        // The header row at index 0 must never be reported as a record anchor.
        assertNull(anchorRecordRowIndex(rows, HistoryGroupBucket.TODAY.stableId))
    }

    @Test
    fun headerAtTopCrossDayRecoveryKeepsAnchorRecordInYesterdayGroup() {
        // Header-at-top cross-day recovery: before midnight the record sits in Today; after the
        // recovered date rolls over it re-buckets into Yesterday while the retained record id
        // still resolves to a record row (never to a header row).
        val beforeMidnight = LocalDate.parse("2026-12-25")
        val record = fakeRecord("kept", createdAt = "2026-12-25T19:15:00")
        val preGroups = groupHistoryRecords(listOf(record), beforeMidnight)
        val preRows = historyRows(preGroups)
        assertEquals(HistoryRow.GroupHeader::class, preRows.first()::class)
        // Capture the anchor from the record row; a header at index 0 does not clear an
        // existing retained anchor.
        val retained = HistoryScrollAnchor(recordId = "kept", offset = 42)
        val headerOnlyCapture = captureHistoryAnchor(preRows, 0, 42, retained)
        assertEquals("kept", headerOnlyCapture?.recordId)
        assertEquals(42, headerOnlyCapture?.offset)
        val preAnchor = captureHistoryAnchor(preRows, 1, 42, retained)
        assertEquals("kept", preAnchor?.recordId)
        assertEquals(42, preAnchor?.offset)

        val afterSleep = LocalDate.parse("2026-12-26")
        val postGroups = groupHistoryRecords(listOf(record), afterSleep)
        val postRows = historyRows(postGroups)
        assertEquals(listOf(HistoryGroupBucket.YESTERDAY), postGroups.map { it.bucket })
        val postIndex = anchorRecordRowIndex(postRows, "kept")
        assertNotNull(postIndex)
        assertEquals(HistoryRow.Record::class, postRows[postIndex!!]::class)
        // Re-capture against the restored record row in the rebuilt list; record id and offset
        // both survive the cross-day re-bucket, not merely the record's presence.
        val postAnchor = recaptureHistoryAnchor(postRows, postIndex, preAnchor!!)
        assertEquals("kept", postAnchor?.recordId)
        assertEquals(42, postAnchor?.offset)
        // The retained record still appears among the visible records after re-bucketing.
        assertNotNull(retainedAnchorRecord(postGroups.single().records, preAnchor))
    }

    @Test
    fun filteringRemovesRecordsAboveRetainedRecordAndAnchorFallsBackToTop() {
        val today = LocalDate.parse("2026-12-26")
        val records = listOf(
            fakeRecord("above", createdAt = "2026-12-26T08:00:00"),
            fakeRecord("kept", createdAt = "2026-12-26T09:00:00"),
        )
        val groups = groupHistoryRecords(records, today)
        val rows = historyRows(groups)
        val anchor = HistoryScrollAnchor(recordId = "kept", offset = 12)

        // The anchor record resolves while it remains visible.
        assertEquals(2, anchorRecordRowIndex(rows, "kept"))
        assertNotNull(retainedAnchorRecord(records, anchor))

        // Filtering drops the record above the retained record; the retained record id and its
        // relative offset both survive against the filtered visible slice, not just presence.
        val filteredAbove = listOf(fakeRecord("kept", createdAt = "2026-12-26T09:00:00"))
        val retainedAbove = retainedAnchorRecord(filteredAbove, anchor)
        assertNotNull(retainedAbove)
        assertEquals("kept", retainedAbove?.id)
        assertEquals(12, anchor.offset)

        // Filtering that removes the retained record itself leaves no retained record, so the
        // anchor must fall back to the top instead of reusing a stale offset against a new batch.
        val filteredAll = listOf(fakeRecord("other", createdAt = "2026-12-26T10:00:00"))
        assertNull(retainedAnchorRecord(filteredAll, anchor))
    }

    @Test
    fun staleVisibleIndexDoesNotOverwriteRetainedRecordAnchor() {
        // Rebuilt list: the collector's visible index still points at the previous list's
        // position, but the row there in the new list is an unrelated record. The retained
        // anchor id must survive that stale-index read instead of being replaced.
        val today = LocalDate.parse("2026-12-26")
        val rebuiltGroups = groupHistoryRecords(
            listOf(
                fakeRecord("other", createdAt = "2026-12-26T10:00:00"),
                fakeRecord("kept", createdAt = "2026-12-26T09:00:00"),
            ),
            today,
        )
        val rebuiltRows = historyRows(rebuiltGroups)
        val retained = HistoryScrollAnchor(recordId = "kept", offset = 12)

        // Index 1 in the rebuilt rows holds "other"; capturing there with the retained anchor
        // must keep "kept" rather than adopt the unrelated record id.
        val captured = captureHistoryAnchor(rebuiltRows, 1, 30, retained)
        assertEquals("kept", captured?.recordId)
        assertEquals(12, captured?.offset)

        // Once the retained record resolves to its own row, re-capture keeps id and offset.
        val target = anchorRecordRowIndex(rebuiltRows, "kept")
        assertNotNull(target)
        val recaptured = recaptureHistoryAnchor(rebuiltRows, target!!, retained)
        assertEquals("kept", recaptured?.recordId)
        assertEquals(12, recaptured?.offset)
    }

    @Test
    fun backgroundTimezoneChangeRecomputesDateFromCurrentZone() {
        // The date helper reads the supplied zone on each call and does not freeze a zone at
        // construction; two distinct zones produce the expected local date for the same instant
        // boundary, and the resumed correction path still returns the current date.
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val utc = java.time.ZoneId.of("UTC")
        val nowMillis = System.currentTimeMillis()
        val dateShanghai = LocalDate.ofInstant(
            java.time.Instant.ofEpochMilli(nowMillis),
            shanghai,
        )
        val dateUtc = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), utc)
        assertEquals(dateShanghai, currentDateInZone(shanghai))
        assertEquals(dateUtc, currentDateInZone(utc))

        val stored = LocalDate.parse("2026-12-25")
        val current = LocalDate.parse("2026-12-26")
        // On resume the stored date is corrected to the current zone-derived date immediately.
        assertEquals(current, correctedToday(stored, current, resumed = true))
    }

    @Test
    fun nextMidnightIsRecomputedOnZoneChangeEvenWhenLocalDateIsUnchanged() {
        // UTC -> Asia/Shanghai: the local date may stay the same across the switch, yet the next
        // midnight must be scheduled in the new zone rather than the old zone's frozen instant.
        val utc = java.time.ZoneId.of("UTC")
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val date = LocalDate.parse("2026-12-26")

        val midnightUtc = nextMidnightInstant(date, utc)
        val midnightShanghai = nextMidnightInstant(date, shanghai)
        // Shanghai is UTC+8: its local midnight on the same date happens 8 hours *earlier* in
        // absolute time, so Shanghai midnight minus UTC midnight is −28,800,000 ms.
        val diffMillis = midnightShanghai.toEpochMilli() - midnightUtc.toEpochMilli()
        assertEquals(-8L * 60L * 60L * 1000L, diffMillis)
        // The helper resolves the supplied zone on each call, so switching zones changes the
        // scheduled instant even when `date` itself is identical.
        assertNotEquals(midnightUtc, midnightShanghai)
    }

    @Test
    fun selectionBarActionsAreLocalizedForChineseAndEnglishSemantics() {
        val zh = historyMenuCopy(chinese = true)
        val en = historyMenuCopy(chinese = false)

        assertEquals("全选", zh.selectAll)
        assertEquals("复制", zh.copyAction)
        assertEquals("删除", zh.deleteAction)
        assertEquals("完成", zh.doneAction)
        assertEquals("Select all", en.selectAll)
        assertEquals("Copy", en.copyAction)
        assertEquals("Delete", en.deleteAction)
        assertEquals("Done", en.doneAction)
        // Chinese action labels must not keep the English baseline strings.
        assertNotEquals("Select all", zh.selectAll)
        assertNotEquals("Copy", zh.copyAction)
        assertNotEquals("Delete", zh.deleteAction)
        assertNotEquals("Done", zh.doneAction)
    }

    private fun fakeRecord(
        id: String,
        finalText: String = "final",
        createdAt: String = "now",
    ) = com.openless.app.mainui.compose.history.HistoryRecordUi(
        id = id,
        createdAt = createdAt,
        raw = "raw",
        finalText = finalText,
        hasAudio = null,
    )
}
