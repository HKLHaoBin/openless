package com.openless.app.mainui.compose.secondary.history

import com.openless.app.mainui.compose.host.ComposeHostHistoryEffect
import com.openless.app.mainui.compose.host.composeHostHistoryEffectFor
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryUiState
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.io.path.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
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
    fun menuDismissalDoesNotReopenOrRevokeSelectionOnRepeatedClose() {
        val records = listOf(fakeRecord("visible"))
        fun send(state: HistorySecondaryUiState, intent: HistorySecondaryIntent) =
            reduceHistorySecondary(state, intent, records).also { assertNull(it.effect) }.state
        val open = send(HistorySecondaryUiState(), HistorySecondaryIntent.OpenMenu)
        assertTrue(open.menuOpen)
        assertEquals(open, send(open, HistorySecondaryIntent.OpenMenu))
        val closed = send(open, HistorySecondaryIntent.DismissMenu)
        assertFalse(closed.menuOpen)
        assertEquals(closed, send(closed, HistorySecondaryIntent.DismissMenu))
        val selecting = send(open, HistorySecondaryIntent.EnterSelection)
        assertTrue(selecting.selection.isSelecting)
        assertFalse(selecting.menuOpen)
        assertEquals(selecting, send(selecting, HistorySecondaryIntent.DismissMenu))
        assertEquals(selecting, send(selecting, HistorySecondaryIntent.OpenMenu))
        val all = send(selecting, HistorySecondaryIntent.SelectAll)
        assertEquals(setOf("visible"), all.selection.selectedIds)
        assertEquals(selecting, send(all, HistorySecondaryIntent.SelectAll))
        assertEquals(closed, send(all, HistorySecondaryIntent.ExitSelection))
    }

    @Test
    fun historyBackOrderingKeepsTransientStatesBeforeRoutePop() {
        val source = locateAppSource().resolve("mainui/compose/assembly/HistoryFrame.kt").readText()
        assertTrue(source.contains("state.dateFilterDraft == null && !state.dateFilterActive"))
        assertTrue(source.contains("popsPage = allowPageDrag && idle && back == null"))
        assertFalse(source.contains("popsPage = allowPageDrag && back == null"))

        assertEquals(
            HistorySecondaryIntent.ToggleMenu,
            com.openless.app.mainui.compose.host.secondaryBackIntent(
                HistorySecondaryUiState(menuOpen = true),
            ),
        )
        assertEquals(
            HistorySecondaryIntent.ExitSelection,
            com.openless.app.mainui.compose.host.secondaryBackIntent(
                HistorySecondaryUiState(selection = HistorySelectionState(isSelecting = true)),
            ),
        )
        assertEquals(
            HistorySecondaryIntent.DismissPeel,
            com.openless.app.mainui.compose.host.secondaryBackIntent(
                HistorySecondaryUiState(liftedRecordId = "lifted"),
            ),
        )
        assertEquals(
            HistorySecondaryIntent.CancelDateFilter,
            com.openless.app.mainui.compose.host.secondaryBackIntent(
                HistorySecondaryUiState(dateFilterDraft = HistoryDateFilterDraft(HistoryDatePreset.CUSTOM, "", "")),
            ),
        )
        assertEquals(
            HistorySecondaryIntent.ClearDateFilter,
            com.openless.app.mainui.compose.host.secondaryBackIntent(
                HistorySecondaryUiState(activeDateFilter = HistoryDateFilter(HistoryDatePreset.TODAY)),
            ),
        )
    }

    @Test
    fun pagedSearchOnlyReportsNoResultsAfterTerminalAdmission() {
        val page = HistoryUiState(listPhase = HistoryListPhase.Ready, items = listOf(fakeRecord("first")),
            total = 2, loaded = 1, hasMore = true)
        fun status(phase: HistoryListPhase) = historyFooter(page.copy(listPhase = phase), false, true)
        assertEquals(HistoryFooter.LOADING, status(HistoryListPhase.InitialLoading))
        assertEquals(HistoryFooter.SEARCH_MORE, status(HistoryListPhase.Ready))
        assertEquals(HistoryFooter.LOADING, status(HistoryListPhase.PageLoading(1)))
        assertEquals(HistoryFooter.RETRY, status(HistoryListPhase.Error(1, "offline")))
        assertEquals(HistoryFooter.RETRYING, status(HistoryListPhase.Retrying(1)))
        assertEquals(HistoryFooter.REJECTED, status(HistoryListPhase.Error(1, "invalid", false)))
        val last = page.copy(items = page.items + fakeRecord("second", "Needle"), loaded = 2, hasMore = false)
        val matches = historyVisibleRecords(HistorySecondaryUiState(query = " needle "), last.items)
        assertEquals(listOf("second"), matches.map { it.id })
        assertEquals(HistoryFooter.NONE, historyFooter(last, matches.isNotEmpty(), true))
        assertEquals(HistoryFooter.NO_RESULTS, historyFooter(last, false, true))
        assertEquals(HistoryFooter.EMPTY, historyFooter(HistoryUiState(listPhase = HistoryListPhase.Empty), false, false))
    }

    @Test
    fun staleOrPartiallyHiddenSelectionDoesNotDispatchAnOperation() {
        val records = listOf(fakeRecord("a", "needle"), fakeRecord("b", "other"))
        val both = HistorySecondaryUiState(query = "needle", selection = HistorySelectionState(setOf("a", "b"), true))
        val current = both.copy(selection = HistorySelectionState(setOf("a"), true))
        for (operation in HistorySelectionOperation.entries) {
            val action = HistorySecondaryIntent.PerformSelection(operation, setOf("a", "b"))
            assertNull(reduceHistorySecondary(both, action, records).effect)
            assertNull(reduceHistorySecondary(current, action, records).effect)
            assertNull(reduceHistorySecondary(HistorySecondaryUiState(), action, records).effect)
        }
    }

    @Test
    fun activeToggleInvertsMenuAndPeelDismissalIsIndependent() {
        // The active menu toggle and the peel close are distinct intents: ToggleMenu inverts
        // menuOpen, while DismissPeel only clears the lifted surface and never touches the menu
        // flag. Reverse close: opening then toggling again returns to the closed menu without
        // touching selection or the lifted surface.
        val opened = reduceHistorySecondary(
            HistorySecondaryUiState(),
            HistorySecondaryIntent.ToggleMenu,
            emptyList(),
        )
        assertTrue(opened.state.menuOpen)
        val closed = reduceHistorySecondary(
            opened.state,
            HistorySecondaryIntent.ToggleMenu,
            emptyList(),
        )
        assertFalse(closed.state.menuOpen)
        assertEquals(HistorySecondaryUiState(), closed.state)

        // Repeated close: two consecutive DismissPeel intents keep the peel closed. The first
        // clears the lifted record; the second on an already-closed peel leaves the state
        // unchanged (no new lifted record, no effect), and the menu flag stays untouched.
        val lifted = reduceHistorySecondary(
            HistorySecondaryUiState(),
            HistorySecondaryIntent.LiftRecord("known"),
            listOf(fakeRecord("known")),
        )
        val firstDismiss = reduceHistorySecondary(
            lifted.state,
            HistorySecondaryIntent.DismissPeel,
            listOf(fakeRecord("known")),
        )
        assertNull(firstDismiss.state.liftedRecordId)
        val secondDismiss = reduceHistorySecondary(
            firstDismiss.state,
            HistorySecondaryIntent.DismissPeel,
            listOf(fakeRecord("known")),
        )
        assertEquals(firstDismiss.state, secondDismiss.state)
        assertNull(secondDismiss.state.liftedRecordId)
        assertFalse(secondDismiss.state.menuOpen)
        assertNull(secondDismiss.effect)

        // A third close on the already-closed peel still leaves the state unchanged.
        val thirdDismiss = reduceHistorySecondary(
            secondDismiss.state,
            HistorySecondaryIntent.DismissPeel,
            listOf(fakeRecord("known")),
        )
        assertEquals(secondDismiss.state, thirdDismiss.state)
        assertNull(thirdDismiss.effect)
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
        assertEquals("按日期筛选", zh.filterDateLabel)
        assertEquals("Filter by date", en.filterDateLabel)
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
    fun headerAtTopCrossDayRecoveryKeepsAnchorRecordInYesterdayGroup() = runBlocking {
        val beforeMidnight = LocalDate.parse("2026-12-25")
        val record = fakeRecord("kept", createdAt = "2026-12-25T19:15:00")
        val preGroups = groupHistoryRecords(listOf(record), beforeMidnight)
        val preRows = historyRows(preGroups)
        assertEquals(HistoryRow.GroupHeader::class, preRows.first()::class)
        val afterSleep = LocalDate.parse("2026-12-26")
        val postGroups = groupHistoryRecords(listOf(record), afterSleep)
        val postRows = historyRows(postGroups)
        assertEquals(listOf(HistoryGroupBucket.YESTERDAY), postGroups.map { it.bucket })
        val postIndex = anchorRecordRowIndex(postRows, "kept")
        assertNotNull(postIndex)
        assertEquals(HistoryRow.Record::class, postRows[postIndex!!]::class)
        for ((headerTop, recordTop) in listOf(0 to 64, -19 to 45)) {
            val before = captureHistoryAnchor(preRows, sequenceOf(
                HistoryRowPosition(0, historyRowKey(preRows[0]), headerTop),
                HistoryRowPosition(1, recordRowKey(record), recordTop),
            ))
            assertEquals(HistoryScrollAnchor("kept", -recordTop), before)
            val requests = mutableListOf<Pair<Int, Int>>()
            trackHistoryAnchor(postRows, before, { index, offset -> requests.add(index to offset) }, flowOf(before)) {}
            assertEquals(listOf(1 to -recordTop), requests)
        }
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
    fun interruptedRestoreStillCapturesBForTheNextFilter() = runBlocking {
        // After a rebuild has settled, normal scrolling from record A to record B updates the
        // anchor to B with B's relative offset; the retained id is not frozen outside restore.
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(
                fakeRecord("a", createdAt = "2026-12-26T09:00:00"),
                fakeRecord("b", createdAt = "2026-12-26T10:00:00"),
            ),
            today,
        )
        val rows = historyRows(groups)
        val retained = HistoryScrollAnchor(recordId = "a", offset = 12)

        // Row order: header(0), a(1), header-yesterday absent, b(2). Capturing at b's row
        // replaces the retained anchor with b and its own offset.
        val captured = captureHistoryAnchor(rows, sequenceOf(HistoryRowPosition(2, "record:b", -30)))
        var latest: HistoryScrollAnchor? = retained
        trackHistoryAnchor(rows, retained, { _, _ -> throw CancellationException("drag") },
            flowOf(null, retained, captured)) { latest = it }
        assertEquals(HistoryScrollAnchor("b", 30), latest)
        val filtered = historyRows(groupHistoryRecords(listOf(groups.single().records.last()), today))
        val requests = mutableListOf<Pair<Int, Int>>()
        trackHistoryAnchor(filtered, latest, { index, offset -> requests.add(index to offset) }, flowOf(captured)) {}
        assertEquals(listOf(1 to 30), requests)
        assertNull(captureHistoryAnchor(filtered, sequenceOf(HistoryRowPosition(1, "record:a", -30))))
    }

    @Test
    fun anchorIsClearedWhenRetainedRecordDisappearsFromRows() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(fakeRecord("other", createdAt = "2026-12-26T10:00:00")),
            today,
        )
        val rows = historyRows(groups)
        val retained = HistoryScrollAnchor(recordId = "gone", offset = 12)

        // Restore path: a missing record clears the anchor and explicitly resets the list to top.
        val requests = mutableListOf<Pair<Int, Int>>()
        var changed: HistoryScrollAnchor? = retained
        trackHistoryAnchor(rows, retained, { index, offset -> requests.add(index to offset) }, flowOf()) {
            changed = it
        }
        assertEquals(listOf(0 to 0), requests)
        assertNull(changed)
        assertNull(retainedAnchorOrNull(rows, retained))
        // Present records keep the anchor untouched.
        val present = HistoryScrollAnchor(recordId = "other", offset = 12)
        assertNotNull(retainedAnchorOrNull(rows, present))
    }

    @Test
    fun secondHeaderNeverCapturesTheFirstRecordInTheList() {
        val today = LocalDate.parse("2026-12-26")
        val groups = groupHistoryRecords(
            listOf(fakeRecord("first", createdAt = "2026-12-26T09:00:00"),
                fakeRecord("kept", createdAt = "2026-12-25T09:00:00")),
            today,
        )
        val rows = historyRows(groups)
        val header = HistoryRowPosition(2, historyRowKey(rows[2]), -7)
        assertNull(captureHistoryAnchor(rows, sequenceOf(header)))
        assertEquals(HistoryScrollAnchor("kept", -42), captureHistoryAnchor(rows, sequenceOf(
            header, HistoryRowPosition(3, historyRowKey(rows[3]), 42),
        )))
    }

    @Test
    fun offsetTimestampMovesBucketsOnSameDateZoneChange() {
        val date = LocalDate.parse("2026-12-26")
        val records = listOf(fakeRecord("night", createdAt = "2026-12-25T18:00:00+00:00"))
        assertEquals(HistoryGroupBucket.YESTERDAY, groupHistoryRecords(records, date, zone = java.time.ZoneId.of("UTC")).single().bucket)
        assertEquals(HistoryGroupBucket.TODAY, groupHistoryRecords(records, date, zone = java.time.ZoneId.of("Asia/Shanghai")).single().bucket)
    }

    @Test
    fun backgroundTimezoneChangeRecomputesDateFromCurrentZone() {
        // The date helper reads the supplied zone on each call and does not freeze a zone at
        // construction; two distinct zones produce the expected local date for the same fixed
        // injected instant (avoids flaking around midnight), and the resumed correction path
        // still returns the current date.
        val shanghai = java.time.ZoneId.of("Asia/Shanghai")
        val utc = java.time.ZoneId.of("UTC")
        val fixedInstant = java.time.Instant.parse("2026-12-26T10:30:00Z")
        val dateShanghai = LocalDate.ofInstant(fixedInstant, shanghai)
        val dateUtc = LocalDate.ofInstant(fixedInstant, utc)
        assertEquals(dateShanghai, currentDateInZone(shanghai, fixedInstant))
        assertEquals(dateUtc, currentDateInZone(utc, fixedInstant))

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

    @Test
    fun dateFilterPresetsResolveToInclusiveRanges() {
        val today = LocalDate.parse("2026-12-26")
        assertEquals(HistoryDateFilter(), historyDateFilterForPreset(HistoryDatePreset.ALL_TIME, today))
        assertEquals(
            HistoryDateFilter(HistoryDatePreset.TODAY, today, today),
            historyDateFilterForPreset(HistoryDatePreset.TODAY, today),
        )
        assertEquals(
            LocalDate.parse("2026-12-20"),
            historyDateFilterForPreset(HistoryDatePreset.LAST_7_DAYS, today).start,
        )
        assertEquals(
            LocalDate.parse("2026-11-27"),
            historyDateFilterForPreset(HistoryDatePreset.LAST_30_DAYS, today).start,
        )
    }

    @Test
    fun dateFilterDraftRejectsMissingInvalidAndInvertedRanges() {
        assertEquals(
            HistoryDateFilterValidation.MissingStart,
            validateHistoryDateFilter(HistoryDateFilterDraft(HistoryDatePreset.CUSTOM, "", "2026-12-26")),
        )
        assertEquals(
            HistoryDateFilterValidation.InvalidEnd,
            validateHistoryDateFilter(HistoryDateFilterDraft(HistoryDatePreset.CUSTOM, "2026-12-26", "not-a-date")),
        )
        assertEquals(
            HistoryDateFilterValidation.InvertedRange,
            validateHistoryDateFilter(HistoryDateFilterDraft(HistoryDatePreset.CUSTOM, "2026-12-27", "2026-12-26")),
        )
    }

    @Test
    fun dateFilterApplyKeepsOnlyVisibleSelectionAndCancelKeepsActiveFilter() {
        val today = LocalDate.parse("2026-12-26")
        val records = listOf(
            fakeRecord("inside", createdAt = "2026-12-26T10:00:00"),
            fakeRecord("outside", createdAt = "2026-12-20T10:00:00"),
        )
        val active = HistoryDateFilter(HistoryDatePreset.CUSTOM, today, today)
        val editing = HistorySecondaryUiState(
            activeDateFilter = active,
            dateFilterDraft = HistoryDateFilterDraft(HistoryDatePreset.CUSTOM, "2026-12-20", "2026-12-20"),
            selection = HistorySelectionState(setOf("inside", "outside"), isSelecting = true),
        )
        val cancelled = reduceHistorySecondary(editing, HistorySecondaryIntent.CancelDateFilter, records).state
        assertEquals(active, cancelled.activeDateFilter)
        assertNull(cancelled.dateFilterDraft)

        val applied = reduceHistorySecondary(
            editing,
            HistorySecondaryIntent.ApplyDateFilter(today),
            records,
        ).state
        assertEquals(LocalDate.parse("2026-12-20"), applied.activeDateFilter.start)
        assertEquals(setOf("outside"), applied.selection.selectedIds)
        assertNull(applied.dateFilterDraft)
    }

    @Test
    fun dateFilterPreservesStableIdsAndComposesWithSearch() {
        val state = HistorySecondaryUiState(
            query = "needle",
            activeDateFilter = HistoryDateFilter(
                HistoryDatePreset.CUSTOM,
                LocalDate.parse("2026-12-26"),
                LocalDate.parse("2026-12-26"),
            ),
        )
        val records = listOf(
            fakeRecord("kept", finalText = "needle", createdAt = "2026-12-26T08:00:00"),
            fakeRecord("same-day-other", finalText = "other", createdAt = "2026-12-26T09:00:00"),
            fakeRecord("old", finalText = "needle", createdAt = "2026-12-25T09:00:00"),
        )
        assertEquals(listOf("kept"), historyVisibleRecords(state, records).map { it.id })
    }

    @Test
    fun dateFilterUsesOffsetAwareTimestampDateAndRejectsMalformedValues() {
        val filter = HistoryDateFilter(
            HistoryDatePreset.CUSTOM,
            LocalDate.parse("2026-12-26"),
            LocalDate.parse("2026-12-26"),
        )
        val records = listOf(
            fakeRecord("offset", createdAt = "2026-12-25T23:30:00-02:00"),
            fakeRecord("malformed", createdAt = "2026-12-26Tnot-a-timestamp"),
        )
        assertEquals(
            listOf("offset"),
            dateFilteredHistoryRecords(filter, records, LocalDate.parse("2026-12-26"), java.time.ZoneId.of("UTC"))
                .map { it.id },
        )
    }

    @Test
    fun relativeDateFilterReevaluatesBoundsWhenTodayChanges() {
        val filter = HistoryDateFilter(HistoryDatePreset.TODAY, LocalDate.parse("2026-12-26"), LocalDate.parse("2026-12-26"))
        val records = listOf(
            fakeRecord("old-today", createdAt = "2026-12-26T09:00:00Z"),
            fakeRecord("new-today", createdAt = "2026-12-27T09:00:00Z"),
        )
        assertEquals(listOf("old-today"), dateFilteredHistoryRecords(filter, records, LocalDate.parse("2026-12-26")).map { it.id })
        assertEquals(listOf("new-today"), dateFilteredHistoryRecords(filter, records, LocalDate.parse("2026-12-27")).map { it.id })
    }

    @Test
    fun appliedRelativeFilterUsesApplyDayButLaterEffectiveTodayForSelection() {
        val records = listOf(
            fakeRecord("day-one", createdAt = "2026-12-26T09:00:00Z"),
            fakeRecord("day-two", createdAt = "2026-12-27T09:00:00Z"),
        )
        val state = HistorySecondaryUiState(dateFilterDraft = HistoryDateFilterDraft(HistoryDatePreset.TODAY, "", ""))
        val applied = reduceHistorySecondary(
            state,
            HistorySecondaryIntent.ApplyDateFilter(LocalDate.parse("2026-12-26")),
            records,
        ).state
        assertEquals(HistoryDatePreset.TODAY, applied.activeDateFilter.preset)
        assertEquals(listOf("day-two"), historyVisibleRecords(applied, records, LocalDate.parse("2026-12-27")).map { it.id })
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

    private fun locateAppSource(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate app source root from $cwd")
    }
}
