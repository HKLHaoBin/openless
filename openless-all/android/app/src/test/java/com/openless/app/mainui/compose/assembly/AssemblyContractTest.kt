package com.openless.app.mainui.compose.assembly

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.bridge.Issue14UiError
import com.openless.app.mainui.compose.bridge.Issue14UiState
import com.openless.app.mainui.compose.bridge.LifecycleState
import com.openless.app.mainui.compose.host.ComposeHostState
import com.openless.app.mainui.compose.host.HostConnectionNotice
import com.openless.app.mainui.compose.host.connectionNotice
import com.openless.app.mainui.compose.navigation.FabRoute
import com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute
import com.openless.app.mainui.compose.navigation.PrimaryNavigationState
import com.openless.app.mainui.compose.secondary.market.*
import com.openless.app.mainui.compose.secondary.settings.*
import com.openless.app.mainui.compose.secondary.vocabulary.*
import com.openless.app.mainui.compose.overview.OverviewShortcutDestination
import com.openless.app.mainui.compose.routes.vocab.VocabularyFilter
import com.openless.app.mainui.compose.routes.settings.SettingsRouteSnapshot
import com.openless.app.mainui.compose.routes.settings.SettingsRouteTheme
import com.openless.app.mainui.compose.routes.settings.SettingsRowDestination
import com.openless.app.mainui.compose.routes.settings.accountSearchRows
import com.openless.app.mainui.compose.routes.settings.settingsRouteSearchSections
import com.openless.app.mainui.screens.NativeVocabulary
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AssemblyContractTest {
    @Test fun fabTraversalCyclesThroughEveryRouteAndCloseInBothDirections() {
        val targets = List(FabRoute.entries.size + 1) { FocusRequester() }
        targets.indices.forEach { index ->
            val order = object : FocusProperties {
                override var canFocus = false
                override var previous = FocusRequester.Default
                override var next = FocusRequester.Default
                override var up = FocusRequester.Default
                override var down = FocusRequester.Default
                override var left = FocusRequester.Default
                override var right = FocusRequester.Default
            }
            order.fabTraversal(targets, index)
            assertTrue(order.canFocus)
            val backward = targets[(index + targets.size - 1) % targets.size]
            val forward = targets[(index + 1) % targets.size]
            listOf(order.previous, order.up, order.left).forEach { assertSame(backward, it) }
            listOf(order.next, order.down, order.right).forEach { assertSame(forward, it) }
        }
    }

    @Test fun marketDenialsSettleTheMatchingRequest() {
        val first = marketStep(StyleMarketState(query = "q"), StyleMarketIntent.Refresh)
        val retry = marketStep(first, StyleMarketIntent.Retry)
        assertTrue(retry.content is StyleMarketContent.Error)
        assertEquals(2L, retry.requestGeneration)
        assertEquals("q", retry.query)
        val item = StyleMarketItem("fixture", "Fixture", "query", 0)
        val ready = retry.copy(content = StyleMarketContent.Ready(StyleMarketPage(1, listOf(item))))
        val detail = marketStep(ready, StyleMarketIntent.OpenDetail(item.id))
        val settled = marketStep(detail, StyleMarketIntent.Install(item.id))
        assertNull(settled.pendingInstallStyleId)
        assertEquals(detail.installGeneration + 1, settled.installGeneration)
        assertEquals(item, settled.detailItem)
        assertEquals(StyleMarketIntent.CloseDetail, marketBackIntent(settled))
        val back = marketStep(settled, checkNotNull(marketBackIntent(settled)))
        assertNull(back.detailItem)
        assertEquals("q", back.query)
        assertEquals(StyleMarketIntent.SearchChanged(""), marketBackIntent(back))
        assertNull(marketBackIntent(marketStep(back, checkNotNull(marketBackIntent(back)))))
    }

    @Test fun marketSkeletonReusesTheRealCardRowLayoutForStablePlaceholderFootprint() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        fun String.requireParts(vararg parts: String) {
            parts.forEach { assertTrue("Missing: $it", contains(it)) }
        }
        val screen = source("secondary/market/StyleMarketScreen")

        // One stable call site for Ready and cached Loading. The only scroll target
        // is the genuine lazy list; loading does not disable its scroll semantics.
        val route = screen.substringBefore("private fun MarketCatalog(")
        assertEquals(1, route.split("MarketCatalog(").size - 1)
        assertFalse(screen.contains("ColumnScope.MarketCatalog"))
        assertEquals(1, screen.split(".testTag(StyleMarketSemantics.LIST)").size - 1)
        route.requireParts("val body = Modifier.weight(1f)", "catalogModifier = body",
            "loading && visibleItems.isEmpty() -> MarketLoading(copy, body)")
        val catalog = screen.substringAfter("private fun MarketCatalog(").substringBefore("private fun downloadState")
        val lazy = callArguments(catalog, "LazyColumn(")
        lazy.requireParts("testTag(StyleMarketSemantics.LIST)", "state = listState", "userScrollEnabled = !covered",
            "overscrollEffect = overscroll")
        val keyed = catalog.substringAfter("items(visibleItems, key = { it.id }) { item ->", "")
            .substringBefore("if (visibleItems.isEmpty())")
        keyed.requireParts("Box(Modifier.fillMaxWidth())", "OpenLessStyleSurface(mask)", "StyleMarketCardBody(",
            "item = item,", "if (refreshing)", "OpenLessMarketSkeleton(",
            "Modifier.matchParentSize().testTag(StyleMarketSemantics.skeleton(item.id))")
        assertFalse(keyed.contains(".height(") || keyed.contains("item.copy("))
        assertFalse(catalog.contains("scrollToItem(") || catalog.contains("MarketLoading("))
        val body = screen.substringAfter("private fun StyleMarketCardBody(").substringBefore("private fun StyleMarketDetail")
        body.requireParts(
            "leading(Modifier.weight(1f))",
            "BasicText(item.description,",
            "copy.metadataSummary(item.author, item.downloads)",
            "clickable(enabled = interactive",
            "OpenLessMarketDownloadButton(",
            "enabled = installAvailable && canInstall && !item.installed && !busy",
        )
        val loading = screen.substringAfter("private fun MarketLoading(")
        loading.requireParts("OpenLessMarketSkeleton(", "testTag(StyleMarketSemantics.SKELETON)")
        assertFalse(loading.contains("StyleMarketItem(") || loading.contains("StyleMarketSemantics.LIST"))

        // The list state is hoisted to the screen and passed into the catalog so a refresh
        // turn keeps the mounted LazyColumn and its scroll offset instead of resetting to top.
        screen.requireParts(
            "val listState = rememberLazyListState()",
            "listState: LazyListState,",
            "listState = listState,",
        )

        // The reducer caches the last Ready page; visible items and detail resolution fall back
        // to that cache during a Loading turn so prior cards keep their keys and position.
        val stateSource = source("secondary/market/StyleMarketState")
        stateSource.requireParts(
            "val cachedPage: StyleMarketPage? = null",
            "(content as? StyleMarketContent.Ready)?.page ?: cachedPage",
            "cachedPage = intent.page",
            "val hasAuthorRow: Boolean get() = author.isNotBlank()",
            "state.content !is StyleMarketContent.Ready",
            "val page = state.sourcePage",
        )

        // A cached refresh turn keeps the mounted catalog non-interactive behind the skeleton,
        // and the visible error row always renders the localized unavailable fallback label.
        screen.requireParts(
            "val interactive = !refreshing && !covered",
            "OpenLessStyleWindow(detail.name, close)",
            "OpenLessMarketSearchBar(",
            "copy.installUnavailableLabel()",
            "copy.unavailableLabel()",
        )

        // Visible and read-screen copy flows through the localized StyleMarketCopy instead of
        // hard-coded English literals in the card Details, detail close, loading and error rows.
        screen.requireParts(
            "copy.getLabel()",
            "copy.openDetailsDescription(item.name)",
            "copy.closeLabel()",
            "copy.closeDetailsDescription()",
            "copy.loadingDescription()",
            "copy.refreshDescription()",
            "copy.searchPlaceholder()",
        )

        val destination = source("assembly/StyleDestinations")
        destination.requireParts(
            "StyleMarketIntent.LoadFailed(effect.generation, \"\")",
            "StyleMarketIntent.InstallFailed(effect.generation, \"\")",
            "installAvailable = false",
            "snapshotFlow { market }.first",
        )
    }

    @Test fun marketSkeletonReusesTheRealCardRowLayoutForStablePlaceholderFootprint() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        fun String.requireParts(vararg parts: String) {
            parts.forEach { assertTrue("Missing: $it", contains(it)) }
        }
        val screen = source("secondary/market/StyleMarketScreen")

        // The real card and the loading placeholder share one card-row body: a weight(1f)
        // text column followed by the Details and install capsules, so the skeleton keeps
        // the same text-column width and button reservation as a real card on narrow screens.
        val body = screen.substringAfter("private fun StyleMarketCardBody(").substringBefore("private fun StyleMarketDetail")
        body.requireParts(
            "Row(",
            "Column(modifier = Modifier.weight(1f)",
            "if (item.hasAuthorRow)",
            "OpenLessSemanticButton(",
            "OpenLessMarketDownloadButton(",
        )

        // The loading placeholder still goes through the existing skeleton facade, and each
        // placeholder card hands the shared card body to that skeleton wrapper.
        val loading = screen.substringAfter("private fun MarketLoading(").substringBefore("private fun marketLoadingPlaceholders")
        loading.requireParts(
            "OpenLessMarketSkeleton(",
            "StyleMarketCardBody(",
            "marketLoadingPlaceholders()",
        )

        // Placeholder fixtures cover both card shapes: one without an author row and one
        // with the author caption, plus a long wrapped description and a short one-line card.
        val placeholders = screen.substringAfter("private fun marketLoadingPlaceholders()")
        placeholders.requireParts(
            "author = \"\"",
            "author = \"Placeholder author\"",
            "wraps onto several lines",
            "Short description.",
        )

        // The list state is hoisted to the screen and passed into the catalog so a refresh
        // turn keeps the mounted LazyColumn and its scroll offset instead of resetting to top.
        screen.requireParts(
            "val listState = rememberLazyListState()",
            "listState: LazyListState,",
            "listState = listState,",
        )

        // The reducer caches the last Ready page; visible items and detail resolution fall back
        // to that cache during a Loading turn so prior cards keep their keys and position.
        val stateSource = source("secondary/market/StyleMarketState")
        stateSource.requireParts(
            "val cachedPage: StyleMarketPage? = null",
            "(content as? StyleMarketContent.Ready)?.page ?: cachedPage",
            "cachedPage = intent.page",
            "val hasAuthorRow: Boolean get() = author.isNotBlank()",
            "state.content !is StyleMarketContent.Ready",
            "val page = state.sourcePage",
        )

        // A cached refresh turn keeps the mounted catalog non-interactive behind the skeleton,
        // and the visible error row always renders the localized unavailable fallback label.
        screen.requireParts(
            "interactive = false",
            "interactive = true",
            "copy.unavailableLabel()",
        )

        // Visible and read-screen copy flows through the localized StyleMarketCopy instead of
        // hard-coded English literals in the card Details, detail close, loading and error rows.
        screen.requireParts(
            "copy.detailsLabel()",
            "copy.openDetailsDescription(item.name)",
            "copy.closeLabel()",
            "copy.closeDetailsDescription()",
            "copy.loadingDescription()",
            "copy.refreshLabel()",
            "copy.searchPlaceholder()",
        )

        val destination = source("assembly/StyleDestinations")
        destination.requireParts(
            "StyleMarketIntent.LoadFailed(effect.generation, \"\")",
            "StyleMarketIntent.InstallFailed(effect.generation, \"\")",
            "copy.installUnavailableLabel()",
        )
    }

    @Test fun previewDoesNotBecomeSavedAndRestoredEditorIsEmpty() {
        val session = SettingsSession(0, 0, SettingsSurface.Sections)
        fun send(intent: SettingsSecondaryIntent) = session.dispatch(intent) { fail("Unexpected permission request") }
        send(SettingsSecondaryIntent.SetKeyboardHeight(120))
        assertEquals(120, session.state.keyboard.heightPercent)
        assertNull(session.state.toast)
        send(SettingsSecondaryIntent.ResetKeyboard)
        assertEquals(KeyboardSettingsState.DEFAULT, session.state.keyboard)
        send(SettingsSecondaryIntent.CheckVoiceModel)
        assertFalse(session.state.voice.model.checking)
        assertNull(session.state.toast)
        val restored = SettingsSession(3, 4, SettingsSurface.Picker)
        restored.dispatch(SettingsSecondaryIntent.CancelProviderPicker) { fail() }
        val editor = restored.state.overlay as SettingsSecondaryOverlay.ProviderConfiguration
        assertNull(editor.draft.apiKey)
        assertFalse(restored.state.saving)
        assertEquals(4L, restored.state.nextCredentialValidationRequestId)
        restored.dispatch(SettingsSecondaryIntent.CloseOverlay) { fail() }
        assertFalse(restored.state.isOverlayOpen)
    }

    @Test fun dictionaryEntryAndCancellationAreRealReducerTransitions() {
        val list = VocabularySecondaryState.open(listOf(VocabularyWord("1", "fixture")), 1)
        assertEquals(VocabularyPanel.Add, list.enter(WordEntry.Add).panel)
        val menu = list.enter(WordEntry.Menu)
        val selecting = menu.reduce(menu.input(VocabularyAction.Select)).state
        assertTrue(selecting.selecting)
        assertFalse(selecting.reduce(selecting.input(VocabularyAction.Cancel)).state.selecting)
    }

    private fun VocabularySecondaryState.actOn(action: VocabularyAction) = reduce(input(action)).state

    private fun VocabularyWriteNotice.recreate(): VocabularyWriteNotice {
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any) = value is Boolean
        }
        val saved: Boolean = with(VocabularyWriteNotice.saver) { checkNotNull(scope.save(this@recreate)) }
        return checkNotNull(VocabularyWriteNotice.saver.restore(saved))
    }

    private fun pendingBatch() = VocabularySecondaryState.open(
        listOf(VocabularyWord("1", "first"), VocabularyWord("2", "second")), 2,
    ).enter(WordEntry.Selection).actOn(VocabularyAction.SelectAll)
        .actOn(VocabularyAction.Delete).actOn(VocabularyAction.Confirm)

    @Test fun partialBatchRestoresOnlyWarningWhetherSavedBeforeOrAfterStop() {
        val notice = VocabularyWriteNotice()
        assertFalse(notice.recreate().interrupted) // Initial read.
        val request = pendingBatch().pending as VocabularyEffect.Delete
        assertEquals(2, request.ids.size)
        notice.begin(request)
        val beforeStop = notice.recreate()
        assertFalse(notice.interrupted) // Saving must not disturb the live batch.
        notice.stop()
        val afterStop = notice.recreate()
        val refreshed = VocabularySecondaryState.open(listOf(VocabularyWord("2", "second")), 1)
        assertNull(refreshed.pending)
        for (restored in listOf(beforeStop, afterStop)) {
            assertTrue(restored.interrupted)
            restored.stop() // No successful read yet.
            assertTrue(restored.recreate().interrupted)
            restored.settle(refreshed)
            assertFalse(restored.recreate().interrupted)
        }
    }

    @Test fun onlyUnknownBatchOutcomeRetainsWarningAfterReply() {
        val pending = pendingBatch()
        val request = pending.pending as VocabularyEffect.Delete
        for (result in listOf(VocabularyResult.Applied, VocabularyResult.RejectedBeforeDispatch, VocabularyResult.Unknown)) {
            val notice = VocabularyWriteNotice()
            notice.begin(request)
            val settled = pending.reduce(VocabularyEvent.Reply(request, result)).state
            assertNull(settled.pending)
            notice.settle(settled)
            assertEquals(result == VocabularyResult.Unknown, notice.recreate().interrupted)
            notice.stop()
            assertEquals(result == VocabularyResult.Unknown, notice.recreate().interrupted)
        }
    }

    @Test fun confirmedBatchConsumesBackUntilSettledAndStaleRepliesCannotCompleteAnotherBatch() {
        val rows = listOf(VocabularyWord("1", "first"), VocabularyWord("2", "second"))
        val confirm = VocabularySecondaryState.open(rows, 2).enter(WordEntry.Selection)
            .actOn(VocabularyAction.SelectAll).actOn(VocabularyAction.Delete)
        var exits = 0
        fun back(state: VocabularySecondaryState) = vocabularyBack(state) { exits++ }
        assertNull(back(confirm))
        assertTrue(confirm.actOn(VocabularyAction.Cancel).selecting)
        val pending = confirm.actOn(VocabularyAction.Confirm)
        val request = pending.pending as VocabularyEffect.Delete
        assertEquals(setOf("1", "2"), request.ids)
        repeat(3) { checkNotNull(back(pending)).invoke() }
        assertEquals(0, exits)
        assertSame(pending, pending.actOn(VocabularyAction.Cancel))
        assertNull(pending.reduce(pending.input(VocabularyAction.Confirm)).effect)
        val partial = pending.reduce(VocabularyEvent.Reply(request, VocabularyResult.Unknown)).state
        assertTrue(partial.uncertain)
        assertNull(partial.pending)
        checkNotNull(back(partial)).invoke()
        assertEquals(1, exits)
        val reloaded = VocabularySecondaryState.open(rows.drop(1), 1).enter(WordEntry.Selection)
        assertNull(reloaded.pending)
        val late = VocabularyEvent.Reply(request, VocabularyResult.Applied)
        assertSame(reloaded, reloaded.reduce(late).state)
        val next = reloaded.actOn(VocabularyAction.SelectAll).actOn(VocabularyAction.Delete)
            .actOn(VocabularyAction.Confirm)
        assertSame(next, next.reduce(late).state)
        val completed = pending.reduce(late).state
        assertTrue(completed.words.isEmpty())
        checkNotNull(back(completed)).invoke()
        assertEquals(2, exits)
    }

    @Test fun vocabularyEdgeAndDispatcherShareTheGuardedPageExit() {
        var page: VocabularySecondaryState? = null
        var exits = 0
        fun binding() = VocabularyPageBack(page, { page }) { exits++ }
        fun assertExit(state: VocabularySecondaryState?) {
            page = state
            val back = binding()
            assertTrue(back.popsPage)
            val before = exits
            checkNotNull(back.onBack).invoke()
            assertEquals(before + 1, exits)
        }

        assertExit(null) // Both loading and a failed dictionary read leave page null.
        val idle = VocabularySecondaryState.open(listOf(VocabularyWord("1", "first")), 1)
        assertExit(idle)
        val armed = checkNotNull(binding().onBack)
        val menu = idle.enter(WordEntry.Menu)
        val selecting = menu.actOn(VocabularyAction.Select)
        val confirm = selecting.actOn(VocabularyAction.SelectAll).actOn(VocabularyAction.Delete)
        for (layer in listOf(menu, idle.enter(WordEntry.Add), selecting, confirm)) {
            page = layer
            val back = binding()
            assertFalse(back.popsPage)
            assertNull(back.onBack)
            armed() // Even before the shell has observed the new target.
        }
        val pending = confirm.actOn(VocabularyAction.Confirm)
        val request = checkNotNull(pending.pending)
        for (writing in listOf(pending, idle.actOn(VocabularyAction.ToggleEnabled("1", false)))) {
            page = writing
            val back = binding()
            assertFalse(back.popsPage)
            checkNotNull(back.onBack).invoke()
            armed()
        }
        page = selecting.actOn(VocabularyAction.Cancel)
        armed() // Returning to an idle gallery must not revive the old gesture.
        assertEquals(2, exits)
        assertExit(page)
        val unknown = pending.reduce(VocabularyEvent.Reply(request, VocabularyResult.Unknown)).state
        assertTrue(unknown.uncertain && unknown.panel == VocabularyPanel.DeleteSelected)
        assertExit(unknown)
        val applied = pending.reduce(VocabularyEvent.Reply(request, VocabularyResult.Applied)).state
        assertExit(applied)
        assertExit(applied.reduce(VocabularyEvent.Settled(checkNotNull(applied.removal))).state)
    }

    @Test fun onlyRejectedDictionaryValuesSuppressReload() {
        fun row(id: String) = JSONObject().put("id", id).put("phrase", "fixture").put("enabled", true)
        fun rejected(value: Any) {
            val error = assertThrows(DictionaryRejected::class.java) { decodeDictionary(value, VocabularyFilter.ALL) }
            assertNull(error.cause)
            assertNull(error.message)
            val failure = dictionaryLoadFailure(error)
            assertFalse(failure.retryable)
            assertTrue(failure.message.contains("Back"))
        }
        val rows = JSONArray()
        repeat(4096) { rows.put(row(it.toString())) }
        assertTrue(decodeDictionary(rows, VocabularyFilter.ALL).atCapacity)
        rejected(rows.put(row("4096")))
        rejected(JSONObject())
        rejected(JSONArray().put("not a row"))
        rejected(JSONArray().put(JSONObject()))
        rejected(JSONArray().put(row("1")).put(row("1")))
        rejected(JSONArray().put(row("x".repeat(257))))
        rejected(JSONArray().put(row("1").put("phrase", "x".repeat(513))))
        rejected(JSONArray().put(row("1").put("note", "x".repeat(4097))))

        assertTrue(dictionaryLoadFailure(java.io.IOException()).retryable)
        assertTrue(dictionaryLoadFailure(IllegalArgumentException()).retryable)
        val cancelled = CancellationException("cancelled")
        assertSame(cancelled, assertThrows(CancellationException::class.java) { dictionaryLoadFailure(cancelled) })
        var closed = false
        checkNotNull(vocabularyBack(null) { closed = true }).invoke()
        assertTrue(closed)
    }

    @Test fun queueBindingFailureAllowsReloadButCannotAcknowledgeWrites() {
        fun delivered(error: Throwable) = vocabularyDelivery(Result.failure<VocabularyResult>(error))
        val missing = delivered(UnsatisfiedLinkError())
        val failure = assertThrows(IllegalStateException::class.java) { missing.getOrThrow() }
        assertTrue(dictionaryLoadFailure(failure).retryable)
        assertEquals(VocabularyResult.Unknown, vocabularyWrite { missing.getOrThrow() })

        val batch = pendingBatch()
        val request = batch.pending as VocabularyEffect.Delete
        assertSame(Unit, vocabularyDelivery(Result.success(Unit)).getOrThrow())
        val partial = vocabularyWrite {
            vocabularyDelivery(Result.success(Unit)).getOrThrow()
            delivered(NoClassDefFoundError()).getOrThrow()
        }
        assertEquals(VocabularyResult.Unknown, partial)
        assertTrue(batch.reduce(VocabularyEvent.Reply(request, partial)).state.uncertain)
        val rejected = DictionaryRejected()
        assertSame(rejected, delivered(rejected).exceptionOrNull())
        val ordinary = java.io.IOException()
        assertSame(ordinary, delivered(ordinary).exceptionOrNull())
        val cancelled = CancellationException("cancelled")
        assertSame(cancelled, assertThrows(CancellationException::class.java) {
            vocabularyWrite { delivered(cancelled).getOrThrow() }
        })
        val fatal = AssertionError()
        assertSame(fatal, assertThrows(AssertionError::class.java) {
            vocabularyWrite { delivered(fatal).getOrThrow() }
        })
        assertThrows(UnsatisfiedLinkError::class.java) { vocabularyWrite { throw UnsatisfiedLinkError() } }
    }

    @Test fun dictionaryAndAddRequireUncoercedFields() {
        val filter = VocabularyFilter.ALL
        fun row() = JSONObject().put("id", "1").put("phrase", "fixture").put("enabled", false)
        fun reject(raw: JSONObject) {
            val error = assertThrows(DictionaryRejected::class.java) { decodeDictionary(JSONArray().put(raw), filter) }
            assertFalse(dictionaryLoadFailure(error).retryable)
            assertEquals(VocabularyResult.Unknown, vocabularyWrite { decodeAddedWord(raw, filter) })
        }
        for (key in listOf("id", "phrase", "enabled")) {
            reject(row().apply { remove(key) })
            reject(row().put(key, JSONObject.NULL))
        }
        reject(row().put("id", 1))
        reject(row().put("phrase", true))
        reject(row().put("enabled", "true"))
        reject(row().put("note", 0))
        reject(row().put("note", JSONArray()))
        reject(row().put("note", "x".repeat(4097)))
        for (raw in listOf(row(), row().put("note", JSONObject.NULL), row().put("note", "manual"))) {
            val word = VocabularyWord("1", "fixture")
            assertEquals(word, decodeDictionary(JSONArray().put(raw), filter).words.single())
            assertEquals(VocabularyResult.Added(word), vocabularyWrite { decodeAddedWord(raw, filter) })
        }
    }

    @Test fun addedRowsUseNativeNoteVisibilityBeforeSelectionAndAfterReload() {
        val manual = NativeVocabulary("1", "first", "manual", true)
        val added = NativeVocabulary("2", "second", "", true)
        for (filter in listOf(VocabularyFilter.MANUAL, VocabularyFilter.AUTOMATIC, VocabularyFilter.ALL)) {
            val initial = VocabularySecondaryState.open(projectWords(listOf(manual), filter), 1)
            val pending = initial.enter(WordEntry.Add).actOn(VocabularyAction.Edit(added.phrase))
                .actOn(VocabularyAction.Submit)
            val word = projectWords(listOf(added), filter).single()
            assertEquals(filter != VocabularyFilter.MANUAL, word.visible)
            val result = pending.reduce(VocabularyEvent.Reply(checkNotNull(pending.pending), VocabularyResult.Added(word))).state
            assertEquals(projectWords(listOf(added, manual), filter), result.words)
            val selection = result.enter(WordEntry.Selection).actOn(VocabularyAction.SelectAll)
            assertEquals(filter != VocabularyFilter.MANUAL, added.id in selection.selected)
            assertEquals(filter != VocabularyFilter.AUTOMATIC, manual.id in selection.selected)
        }
    }

    @Test fun cancelledEditorsRestoreOnlyTheirOriginListsWithoutReplayingBridgePixels() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        val shell = source("host/ComposeMochiShell")
        val switch = shell.substringAfter("private fun ComposeMochiShellContent(").substringBefore("private fun PrimaryContent(")
        assertTrue(switch.substringBefore("when {").contains("val wordList = rememberSaveableStateHolder()"))
        val exit = switch.substringAfter("val close = { words = null; refresh() }", "")
        assertTrue(exit.substringAfter("CompositionLocalProvider(LocalPageExit provides close)", "")
            .contains("VocabularyPage(state, entry, refresh, close)"))
        // PrimaryContent keeps the upstream interactive gating and wordList holder,
        // then the integration appearance preview and its change callback.
        val primaryCall = switch.substringAfter("PrimaryBack(state, onIntent)").substringAfter("PrimaryContent(")
        assertTrue(primaryCall.contains("{ if (interactive) preferences = it }"))
        assertTrue(primaryCall.contains("wordList,"))
        assertTrue(primaryCall.contains("appearancePreview.value,"))
        assertTrue(primaryCall.contains("{ appearancePreview.value = it }"))
        val words = shell.substringAfter("PrimaryRouteId.VOCABULARY -> key(").substringBefore("GlobalDockAndFab(")
        assertTrue(words.contains("val placeholder = state.bridge.vocabularyLoading"))
        assertTrue(words.contains("initialScrollPosition = initial"))
        assertTrue(words.contains("scrollPositionRestoreIntent(state.bridge, position)"))
        val provider = "else wordList.SaveableStateProvider(\"words\")"
        assertTrue(words.contains(provider))
        assertTrue(words.substringAfter("if (placeholder) {").substringBefore(provider).contains("render(ScrollPositionPx(0))"))
        val loaded = words.substringAfter(provider)
        assertTrue(loaded.contains("rememberSaveable(saver = InitialWordScroll)"))
        assertTrue(loaded.contains("scrollPositionForRoute(state.bridge)"))
        assertTrue(loaded.contains("render(initial)"))
        assertTrue(shell.contains("Saver<ScrollPositionPx, Int>(save = { 0 }, restore = { ScrollPositionPx(it) })"))
        val route = source("routes/vocab/VocabularyRoute")
        assertTrue(route.contains("val listState = rememberLazyListState()"))
        assertTrue(route.substringAfter("LazyColumn(").contains("state = listState"))

        val frame = source("assembly/HistoryFrame")
        assertTrue(frame.substringBefore("ChildPage(").contains("val historyList = rememberSaveableStateHolder()"))
        assertTrue(frame.contains("editing -> ({ editing = false })"))
        assertTrue(frame.contains("if (first != start || last != end) historyList.removeState(\"history\")"))
        assertTrue(frame.substringAfter("ShellLevel(open = editing && idle, push = true, source = {").substringAfter("key(start, end) {")
            .contains("historyList.SaveableStateProvider(\"history\") { content(records, send) }"))
        val secondary = switch.substringAfter("ComposeHostFallbackNotice(", "")
            .substringBefore("return@Box", "")
        assertTrue(secondary.contains("HistoryFrame("))
        assertTrue(secondary.substringAfter("HistoryFrame(").contains("HistorySecondaryScreen("))
        assertFalse(secondary.contains("var words by wordState"))
        val historySource = source("secondary/history/HistorySecondaryScreen")
        assertTrue(historySource.contains("HistorySecondaryStatus(history, footer, chinese, active && !selecting && canRequestPage"))
    }

    @Test fun onlyTheShellCanCommitAnEdgeReleaseAndListenersLeaveWithTheHost() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        val shell = source("host/ComposeMochiShell")
        val stage = source("assembly/ShellNavigation")
        val page = source("assembly/AssemblyFrame")
        assertEquals(1, shell.split("ShellStage {").size - 1)
        assertEquals(1, stage.split("OpenLessEdgeBackController(").size - 1)
        assertFalse(page.contains("pointerInput") || page.contains("addCallback("))
        assertTrue(page.contains("LocalBack(enabled = true, pop = popsPage, action = onBack)"))
        assertTrue(page.contains("OpenLessBackButton") && page.contains("dispatcher.onBackPressed()"))
        val edge = stage.substringAfter("private fun Modifier.edgeReturn(")
        assertTrue(edge.indexOf("change.isConsumed") in 0 until edge.indexOf("controller.end("))
        assertTrue(edge.indexOf("!change.changedToUp()") in 0 until edge.indexOf("controller.end("))
        assertTrue(edge.contains("owner.finish(page, pose.decision == EdgeBackDecision.COMMIT)"))
        val cancel = edge.substringAfter("finally {").substringBefore("/**")
        assertTrue(cancel.contains("owner.finish(page, commit = false)"))
        assertFalse(cancel.contains("controller.end(") || cancel.contains("dispatcher.onBackPressed()"))
        assertTrue(stage.contains("if (pop && active && target === page && !imeVisible())"))
        assertTrue(stage.contains("slide.move(0f, 380)") && stage.contains("slide.move(1f, 320)"))
        assertTrue(stage.contains("slide.move(0f, 280)") && stage.contains(".focusRestorer()"))
        assertTrue(shell.contains("val hierarchy = !detail"))
        assertTrue(shell.contains("WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)"))
        val chrome = shell.substringAfter("private fun ComposeHostChrome(", "")
        val guard = chrome.indexOf("if (state.connectionNotice == null && state.migrationNotice == null) return")
        assertTrue(guard in 0 until chrome.indexOf("Column("))
        assertTrue(chrome.indexOf("HostRecovery(state, onIntent, languageTag = languageTag, enabled = operable)") in (guard + 1) until chrome.indexOf("ComposeHostIntent.ReturnToViews"))
        assertTrue(chrome.contains("languageTag = languageTag"))
        // The fallback notice only mounts the recovery chrome while it is not covered
        // by the open history sheet; the occlusion guard is checked on this call site
        // itself, not via a whole-file language string that would match other callers.
        val fallback = shell.substringAfter("private fun ComposeHostFallbackNotice(", "")
            .substringBefore("private fun ComposeMochiShellContent(", "")
        assertTrue(fallback.contains("if (!covered) ComposeHostChrome("))
        val fallbackChromeCall = fallback.substringAfter("if (!covered) ComposeHostChrome(", "")
        assertTrue(fallbackChromeCall.contains("languageTag = languageTag"))
        assertFalse(fallbackChromeCall.contains("languageTag = null"))
        // The fallback notice threads the preview language tag through to its chrome,
        // so a history secondary page recovery prompt follows the preview language.
        // Check the actual ComposeMochiShellContent call site instead of a whole-file
        // match: another caller's `languageTag` argument must not satisfy this guard.
        val shellContent = shell.substringAfter("private fun ComposeMochiShellContent(")
            .substringBefore("private fun PrimaryContent(")
        val fallbackNoticeCall = shellContent.substringAfter("ComposeHostFallbackNotice(", "")
            .substringBefore(") {", "")
        assertTrue(fallbackNoticeCall.contains("languageTag = appearancePreview.value.languageTag,"))
        assertFalse(fallbackNoticeCall.contains("languageTag = null"))
        // Review 6461745257 item 3 / review 6466396432 item 2: a retained source layer keeps
        // composition and list state, but its recovery notice chrome stays gated on the foreground
        // `primary` flag; the covered source must not render an interactive notice. The source
        // LocalFront flag excludes the covered page from focus and traversal, and the open
        // destination layer's full-size hit surface shields the retained source so the background
        // notice cannot take pointer/keyboard focus or clicks. Scroll-offset preservation/
        // restoration on cover and return depends on an app-layer seam that does not exist yet; it
        // is recorded as a blocker in the PR comment rather than asserted as covered here.
        assertTrue(shell.contains("val showRecovery = primary && !state.primaryNavigation.fabMenuOpen"))
        assertTrue(shell.contains("if (showRecovery) ComposeHostChrome(state = state, onIntent = onIntent)"))
        assertTrue(stage.contains("CompositionLocalProvider(LocalFront provides (front && !open))"))
        // The covered source layer keeps its subtree measured and placed (the retained source is
        // not removed from layout); only its focus/traversal participation is withheld while
        // LocalFront is false. The destination hit surface owns pointer events on the open layer.
        assertTrue(stage.contains("if (!open || (slide?.fraction ?: 0f) > 0f) child.place(0, 0)"))
        assertTrue(stage.contains("Box(Modifier.fillMaxSize().focusRequester(childFocus).focusGroup().pointerInput(Unit) {}"))
        assertTrue(source("assembly/SecondarySettings").contains("open = developer && renderer && !overlay"))
    }

    @Test
    fun retainedSettingsSourceKeepsViewportAndShieldsNoticeAcrossCoverCancelAndCommit() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        val shell = source("host/ComposeMochiShell")
        val stage = source("assembly/ShellNavigation")
        val frame = source("assembly/AssemblyFrame")
        val secondary = source("assembly/SecondarySettings")

        // Review 6469512326 item 1: compare the two recovery-notice states at the host-state level.
        // The idle bridge carries no notice; a failed bridge derives a non-null unavailable
        // notice through the real HostRecovery extension rather than a test-local fixture.
        val settingsNavigation = PrimaryNavigationState(route = PrimaryNavigationRoute.Settings)
        val noNotice = ComposeHostState(primaryNavigation = settingsNavigation)
        val noticeBridge = Issue14UiState(
            lifecycle = LifecycleState.STARTED,
            connection = ConnectionState.FAILED,
            error = Issue14UiError.NativeUnavailable,
        )
        val withNotice = ComposeHostState(bridge = noticeBridge, primaryNavigation = settingsNavigation)
        assertEquals(null, noNotice.connectionNotice)
        assertNotNull(withNotice.connectionNotice)
        assertEquals(HostConnectionNotice.UNAVAILABLE, withNotice.connectionNotice)
        // Neither fixture carries a migration notice; the retained settings chrome therefore
        // derives its operability from the foreground flag only, not from a test-local override.
        assertNull(noNotice.migrationNotice)
        assertNull(withNotice.migrationNotice)

        // The retained source keeps its SettingsRoute body and list state composed; the recovery
        // chrome mounts only while the source is foreground (showRecovery = primary && !fabMenuOpen),
        // so a covered source never renders an operable background notice. The style and history
        // branches keep their foreground-only chrome mount; the settings branch reserves the
        // chrome row slot behind the open Help/About detail.
        assertTrue(shell.contains("val showRecovery = primary && !state.primaryNavigation.fabMenuOpen"))
        assertTrue(shell.contains("if (showRecovery) ComposeHostChrome(state = state, onIntent = onIntent)"))
        val settingsBranch = shell.substringAfter("PrimaryRouteId.SETTINGS) {")
        assertTrue(settingsBranch.contains("if (state.connectionNotice != null || state.migrationNotice != null)"))
        assertTrue(settingsBranch.contains("ComposeHostChrome("))
        assertTrue(settingsBranch.contains("operable = showRecovery"))
        // Review 6490169077 item 2: the recovery row is a bounded weight sibling of the settings
        // body rather than an unrestricted non-weight child. Under compact heights or large fonts
        // the notice cards and return button cannot measure away the whole body slot; the Help/About
        // entries and Voice/Keyboard/Developer/History shortcuts stay reachable in the body's own
        // scrollable region while the recovery region scrolls separately. The modifier slot is the
        // layout allocation anchor; runtime measurement, last-row reachability and scroll-offset
        // restoration remain JVM-suite runtime blockers noted below.
        assertTrue(settingsBranch.contains("modifier = Modifier.weight(0.35f, fill = false)"))
        // The settings branch must not bind the chrome operability to a literal true: a covered
        // source keeps the slot mounted but its notice stays non-operable through showRecovery.
        assertFalse(settingsBranch.contains("operable = true"))
        // The covered chrome stays mounted so the weight(1f) settings body keeps the same viewport
        // height; its actions are disabled through the component state rather than removed from
        // the layout. HostRecovery forwards the enabled flag to its retry and dismiss buttons.
        val recovery = source("host/HostRecovery")
        val chrome = shell.substringAfter("private fun ComposeHostChrome(", "")
        assertTrue(chrome.contains("operable: Boolean = true"))
        assertTrue(chrome.contains("modifier: Modifier = Modifier"))
        // The caller-supplied modifier is applied before the recovery test tag, fillMaxWidth and its
        // own verticalScroll, so the bounded weight allocation composes with the region's internal
        // scroll instead of replacing it.
        assertTrue(chrome.contains("modifier"))
        assertTrue(chrome.contains(".testTag(\"host.recovery\")"))
        assertTrue(chrome.contains(".verticalScroll(rememberScrollState())"))
        assertTrue(chrome.contains("HostRecovery(state, onIntent, enabled = operable)"))
        assertTrue(chrome.contains("OpenLessComponentState(enabled = operable)"))
        assertTrue(recovery.contains("enabled: Boolean = true"))
        assertTrue(recovery.contains("OpenLessComponentState(enabled = enabled)"))
        // The settings root body occupies a weight(1f) row inside the retained Column. Last-row
        // reachability, a retained non-zero offset, viewport-height measurement and covered-source
        // scroll-offset restoration are runtime layout and scroll-state properties: the app-layer
        // hoisted saveable ScrollState seam and a vendor list ScrollState held outside this editable
        // module do not exist yet, and runtime viewport measurement and real button dispatch are not
        // exercised in this JVM contract suite. They remain residual blockers and are not asserted as
        // measured, visible or restored here (review 6471505605 item 1; review 6490169077 item 2).
        assertTrue(shell.contains("modifier = Modifier.weight(1f),"))

        // Half-swipe cancellation and full commit are the two ShellLevel return branches. A cancel
        // finishes with commit = false and never pops the retained source; a commit finishes
        // through the edge-back decision. The retained source child stays placed whenever the open
        // layer has any visible fraction (or while closed), so its list subtree survives the cover.
        // The substring is limited to the edgeReturn modifier so the gesture finally is inspected
        // on its own: the dispatcher delegate finally and the controller.end() tracking call live
        // outside this modifier and must not appear in the cancel-branch exclusion (review
        // 6477740900 item 1).
        val edge = stage.substringAfter("private fun Modifier.edgeReturn(")
        val cancel = edge.substringAfter("finally {").substringBefore("/**")
        assertTrue(cancel.contains("owner.finish(page, commit = false)"))
        assertFalse(cancel.contains("controller.end(") || cancel.contains("dispatcher.onBackPressed()"))
        // The commit branch reaches finish exactly once through the edge-back decision; the cancel
        // branch above finishes with commit = false.
        assertEquals(1, edge.split("owner.finish(page, pose.decision == EdgeBackDecision.COMMIT)").size - 1)
        assertTrue(edge.contains("owner.finish(page, pose.decision == EdgeBackDecision.COMMIT)"))
        assertTrue(stage.contains("if (!open || (slide?.fraction ?: 0f) > 0f) child.place(0, 0)"))

        // The ChildPage toolbar reserves its touch-target height as a spacer while covered, so the
        // retained list viewport keeps its original height; the list-level scroll state outlives the
        // detail/list swap on the about secondary pages instead of rebuilding from the top.
        val spacer = frame.substringAfter("Row(")
        assertTrue(spacer.contains("if (front)"))
        assertTrue(spacer.contains("Spacer(Modifier.defaultMinSize(minHeight = tokens.spacing.touchTarget))"))
        assertTrue(secondary.contains("val listScroll = rememberScrollState()"))

        // The destination full-size hit surface shields the retained source from pointer events;
        // LocalFront excludes the covered source from focus and traversal, so the background notice
        // cannot take focus, clicks or keyboard activation.
        assertTrue(stage.contains("CompositionLocalProvider(LocalFront provides (front && !open))"))
        assertTrue(stage.contains("Box(Modifier.fillMaxSize().focusRequester(childFocus).focusGroup().pointerInput(Unit) {}"))

        // The mounted chrome's only action returns to Views; behind the open destination that
        // button is unreachable through the shielded source layer. The chrome guard precedes the
        // HostRecovery call, and the call forwards the operable flag as its enabled argument in
        // the declared order (state, onIntent, enabled = operable).
        val guard = chrome.indexOf("if (state.connectionNotice == null && state.migrationNotice == null) return")
        assertTrue(guard in 0 until chrome.indexOf("Column("))
        assertTrue(chrome.indexOf("HostRecovery(state, onIntent, enabled = operable)") in (guard + 1) until chrome.indexOf("ComposeHostIntent.ReturnToViews"))
    }

    @Test fun productionEdgesAndCredentialRejectionStayConnected() {
        val root = generateSequence(Path.of(System.getProperty("user.dir")).toAbsolutePath()) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .first { Files.isDirectory(it) }
        fun source(path: String) = Files.readString(root.resolve("$path.kt")).replace("\r\n", "\n")
        val shell = source("host/ComposeMochiShell")
        val primary = source("assembly/PrimaryAssembly")
        val portal = primary.substringAfter("internal fun FabPortal(")
        assertTrue(shell.substringAfter("if (state.primaryNavigation.fabMenuOpen)").contains("FabPortal("))
        assertTrue(shell.contains("Box(primaryLayer(state.primaryNavigation.fabMenuOpen))"))
        assertTrue(primary.substringBefore("fun FabPortal(").contains("onPreviewKeyEvent { true }"))
        assertTrue(primary.contains("modifier.focusRequester(targets[index])"))
        assertTrue(primary.contains(".focusProperties { fabTraversal(targets, index) }"))
        val routeFab = portal.substringAfter("FabAction(").substringBefore(") {")
        // The FAB label is localized per route before the call; the named argument
        // passes `localizedLabel`, not the raw `label` parameter. Verify the real
        // named argument while keeping the targets/index wiring assertions.
        assertTrue(routeFab.contains("label = localizedLabel,"))
        assertTrue(routeFab.contains("targets = targets,"))
        assertTrue(routeFab.contains("index = index,"))
        assertTrue(portal.contains("FabAction(accessibilityLabels.closeFab, targets, targets.lastIndex)"))
        assertTrue(portal.contains("Lifecycle.Event.ON_RESUME) targets.first().requestFocus()"))
        assertTrue(portal.contains("lifecycle.addObserver(observer)"))
        assertTrue(portal.contains("onDispose { lifecycle?.removeObserver(observer) }"))
        val home = shell.substringAfter("PrimaryRouteId.HOME -> key(").substringBefore("PrimaryRouteId.HISTORY -> key(")
        assertTrue(home.contains("HomeRoute("))
        assertTrue(home.contains("scrollPositionRestoreIntent(state.bridge, position)"))
        assertFalse(shell.contains("OverviewShortcuts("))
        assertFalse(source("assembly/SettingsLinks").contains("OverviewShortcuts("))
        listOf("HistoryFrame(", "HistorySecondaryScreen(",
            "VocabularyRouteIntent.Add -> openWords", "VocabularyRouteIntent.Menu -> openWords",
            "VocabularyPage(state", "SettingsLinks(", "SecondarySettings(",
            "SettingsRowDestination.Account -> openSettings(SettingsEntry.Account)",
            "keyboardState = state.keyboard,", "onKeyboardIntent = { onIntent(ComposeHostIntent.Keyboard(it)) },",
            "returnToViews = { onIntent(ComposeHostIntent.ReturnToViews) },",
            "onDestination = { destination ->",
            "SettingsRowDestination.Keyboard -> openSettings(SettingsEntry.Installation)",
            "FabPortal(", "FabRoute.MARKET -> MarketPage()", "FabRoute.TRANSLATION -> TranslationPage(languageTag = appearancePreview.value.languageTag)")
            .forEach { assertTrue(it, shell.contains(it)) }

        // Review 6470236728 item 5: SecondarySettings receives the actual selected destination
        // (`section`) as its first positional argument. A fixed SettingsEntry literal in that
        // slot would route both the home shortcut and the settings row into the wrong preview;
        // both entries feed the same openSettings(entry) -> section argument.
        val secondaryCall = callArguments(shell, "SecondarySettings(")
        val firstArg = secondaryCall.lineSequence().firstOrNull { it.trim().isNotBlank() }?.trim()?.removeSuffix(",")
        assertEquals("section", firstArg)
        assertFalse(secondaryCall.contains("SettingsEntry.Keyboard"))
        assertFalse(secondaryCall.contains("SettingsEntry.Typing"))
        assertTrue(shell.contains("onDestination = { destination ->"))
        assertTrue(shell.contains("in aboutDestinations -> openAbout(destination)"))
        assertTrue(shell.contains("onShortcut = rememberHomeShortcut(state, primary, preferencesState)"))

        // SecondarySettings and SettingsLinks pass the return/close callbacks and the
        // preview language tag by name; parse the balanced call argument block instead
        // of a newline-paren cut that can run past an indented closing paren and match
        // the following ComposeHostChrome call.
        val settingsSectionCall = secondaryCall
        assertTrue(settingsSectionCall.contains("accountState = state.account,"))
        assertTrue(settingsSectionCall.contains("onIntent(ComposeHostIntent.Account(it))"))
        assertTrue(settingsSectionCall.contains("section,"))
        assertTrue(settingsSectionCall.contains("{ onIntent(ComposeHostIntent.ReturnToViews) }"))
        assertTrue(settingsSectionCall.contains("close = { preferences = null }"))
        assertTrue(settingsSectionCall.contains("languageTag = appearancePreview.value.languageTag,"))
        assertFalse(settingsSectionCall.contains("languageTag = null"))
        val linksCall = callArguments(shell, "SettingsLinks(")
        assertTrue(linksCall.contains("openSettings,"))
        assertTrue(linksCall.contains("{ onIntent(ComposeHostIntent.Overview(OverviewIntent.OpenHistory)) }"))
        assertTrue(linksCall.contains("languageTag = appearancePreview.languageTag,"))
        assertFalse(linksCall.contains("languageTag = null"))

        assertTrue(source("assembly/SettingsLinks").contains("settingsEntryForRowDestination"))
        val settings = source("assembly/SecondarySettings")
        assertTrue(settings.contains("SettingsSecondaryScreen("))
        assertTrue(settings.contains("chinese = chinese,"))
        assertTrue(settings.contains("SettingsSecondaryIntent.CredentialValidationCompleted("))
        assertTrue(settings.contains("request.requestId, request.draft"))
        assertTrue(settings.contains("SettingsSecondaryCredentialOutcome.Rejected("))
        assertFalse(settings.contains("request.credential"))
        assertTrue(settings.contains("copy(toast = null)"))
        val back = settings.substringAfter("ChildPage(").substringAfter("onBack = {").substringBefore("popsPage =")
        val picker = back.indexOf("session.state.overlay is SettingsSecondaryOverlay.ProviderPickerPortal")
        val overlay = back.indexOf("session.state.isOverlayOpen -> send(SettingsSecondaryIntent.CloseOverlay)")
        assertTrue(picker in 0 until overlay && overlay < back.indexOf("else -> close()"))
        assertTrue(back.substringBefore("session.state.isOverlayOpen").contains("send(SettingsSecondaryIntent.CancelProviderPicker)"))
        assertTrue(source("assembly/VocabularyPage").contains("VocabularyEvent.Reply(pending, result)"))
        val page = source("assembly/VocabularyPage")
        val port = source("assembly/VocabularyPort")
        assertTrue(port.contains("gateway.invoke(scope, command, args, decode) { continuation.resumeWith(vocabularyDelivery(it)) }"))
        assertTrue(port.contains("decodeVocabularyRow(array.getJSONObject(it))"))
        val writes = port.substringAfter("return vocabularyWrite {")
        assertTrue(writes.contains("decodeAddedWord(raw, filter)"))
        assertTrue(writes.substringAfter("for (id in request.ids)").contains("invoke(command, JSONObject().put(\"id\", id))"))
        assertTrue(port.substringAfter("invoke(\"list_vocab\", JSONObject()) { raw ->").trimStart()
            .startsWith("decodeDictionary(raw, filter)"))
        val load = page.substringAfter("active.load()").substringBefore("fun accept(")
        assertTrue(load.contains("val reason = dictionaryLoadFailure(error)"))
        assertTrue(load.contains("if (port === active) loadFailure = reason"))
        assertTrue(page.contains("val problem = loadFailure"))
        val reload = page.substringBefore("OpenLessSemanticButton(label = \"Reload\"")
        assertTrue(reload.trimEnd().endsWith("if (current?.uncertain == true || problem?.retryable == true) {"))
        assertEquals(1, page.split("reload++").size - 1)
        assertTrue(page.substringAfter("if (!ready", "").substringBefore("return").contains("ChildPage(onBack = close)"))
        val binding = page.substringAfter("val back = VocabularyPageBack(current, { page }) { if (port === active) close() }", "")
        assertTrue(binding.substringAfter("Box(primaryLayer(masked = modal)) {", "").trimStart()
            .startsWith("ChildPage(onBack = back.onBack, popsPage = back.popsPage) {"))
        assertTrue(page.contains("val modal = current != null && !current.uncertain && current.panel != VocabularyPanel.None"))
        assertTrue(page.contains("Lifecycle.Event.ON_START -> if (port == null)"))
        assertTrue(page.contains("port = VocabularyPort(gateway, commands, lifecycle, filter)"))
        assertTrue(page.contains("Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> release()"))
        assertTrue(page.substringAfter("onDispose {").substringBefore("}").contains("release()"))
        val release = page.substringAfter("fun release() {").substringBefore("old.close()")
        assertTrue(release.contains("notice.stop()"))
        assertTrue(page.substringBefore("if (!ready").contains("rememberSaveable(saver = VocabularyWriteNotice.saver)"))
        assertTrue(page.substringAfter("page = snapshot.enter(mode)").substringBefore("catch (").contains("notice.settle(snapshot)"))
        assertTrue(page.contains("event is VocabularyEvent.Reply && next.pending == null) notice.settle(next)"))
        assertTrue(release.contains("port = null") && release.contains("page = null"))
        assertTrue(page.substringAfter("active.load()").substringBefore("page = snapshot").contains("port !== active"))
        val dispatch = page.substringAfter("LaunchedEffect(active, pending)").substringBefore("accept(VocabularyEvent.Reply")
        val guard = "port !== active || page?.pending !== pending"
        assertTrue(dispatch.substringAfter(guard).substringBefore("active.perform(pending)").contains("notice.begin(pending)"))
        assertTrue(dispatch.substringBefore("active.perform(pending)").contains(guard))
        assertTrue(dispatch.substringAfter("active.perform(pending)").contains(guard))
        assertEquals(1, page.split("active.perform(pending)").size - 1)
        assertTrue(port.contains("VocabularyResult.Added(projectWords(listOf(row), filter).single())"))
        assertTrue(port.contains("VocabularySecondaryState.open(projectWords(rows, filter)"))
        assertTrue(port.contains("filterVocabularyRows(rows, filter)"))
        assertTrue(port.contains("fun close() = scope.close()"))
        val stage = source("assembly/ShellNavigation")
        assertTrue(stage.contains("host.onBackPressedDispatcher.addCallback(host, owner)"))
        assertTrue(stage.substringAfter("onDispose {\n            owner.invalidate()").contains("owner.remove()"))
        assertTrue(stage.contains("host.lifecycle.removeObserver(observer)"))
        assertNull(day("2025-02-29"))
        assertNotNull(day("2024-02-29"))
    }

    @Test fun accountRowUsesOneSearchAndDestinationWithOrWithoutASnapshot() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 1L)
        assertFalse(SettingsEntry.Account in SettingsEntry.links)
        for (chinese in listOf(false, true)) {
            for (query in listOf(" GitHub ", "云同步", "E2EE", "migration", "本地迁移", "sign in")) {
                val row = accountSearchRows(query, chinese).single()
                val ready = settingsRouteSearchSections(snapshot, query, chinese = chinese)
                assertEquals(row, ready.account.single())
                assertTrue(ready.hasVisibleSections)
                assertEquals(SettingsRowDestination.Account, row.destination)
                assertEquals(SettingsEntry.Account, settingsEntryForRowDestination(row.destination))
                assertEquals(settingsEntryTitle(SettingsEntry.Account, if (chinese) "zh" else "en"), row.displayTitle(chinese))
            }
            assertTrue(accountSearchRows("keyboard", chinese).isEmpty())
        }
    }

    @Test fun settingsEntryLabelsFollowUiLocaleWhileShortcutDestinationsStayBound() {
        val zhTag = "zh-CN"
        val enTag = "en-US"
        SettingsEntry.entries.forEach { entry ->
            assertEquals(entry.zhTitle, SettingsEntry.titleFor(entry, zhTag))
            assertEquals(entry.enTitle, SettingsEntry.titleFor(entry, enTag))
            // The English label must not leak into the Chinese row and vice versa.
            assertNotEquals(entry.enTitle, SettingsEntry.titleFor(entry, zhTag))
            assertNotEquals(entry.zhTitle, SettingsEntry.titleFor(entry, enTag))
            // The locator is stable across locales: the seed query used for section matching
            // must not be the localized title, which would drop the target group under en.
            assertEquals(entry.locator, SettingsEntry.locatorFor(entry))
            assertNotEquals(entry.locator, SettingsEntry.titleFor(entry, zhTag))
            assertNotEquals(entry.locator, SettingsEntry.titleFor(entry, enTag))
        }
        // Destination binding is locale-independent: the same shortcut resolves to the same entry.
        assertEquals(SettingsEntry.Voice, settingsEntryForShortcut(OverviewShortcutDestination.SpeechMethod))
        assertEquals(SettingsEntry.Keyboard, settingsEntryForShortcut(OverviewShortcutDestination.KeyboardPrefs))
        assertEquals(SettingsEntry.Typing, settingsEntryForShortcut(OverviewShortcutDestination.TypingPrefs))
        assertEquals(SettingsEntry.Installation, settingsEntryForShortcut(OverviewShortcutDestination.Installation))

        // History title follows the selected interface tag, not the device Locale default.
        assertEquals("History", settingsHistoryTitle(enTag))
        assertEquals("历史记录", settingsHistoryTitle(zhTag))
    }

    private fun callArguments(source: String, marker: String): String {
        val markerStart = source.indexOf(marker)
        require(markerStart >= 0) { "Missing call marker: $marker" }
        val paren = source.indexOf('(', markerStart)
        var depth = 0
        for (index in paren until source.length) {
            when (source[index]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return source.substring(paren + 1, index)
                }
            }
        }
        return source.substring(paren + 1)
    }
}
