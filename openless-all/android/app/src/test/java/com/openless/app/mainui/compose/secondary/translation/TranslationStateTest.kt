package com.openless.app.mainui.compose.secondary.translation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationStateTest {
    private val english = TranslationLanguage("en", "English")
    private val japanese = TranslationLanguage("ja", "Japanese", "日本語")

    @Test
    fun routeContractKeepsBottomSearchAndPortalMenuPromises() {
        assertTrue(!TranslationRouteContract.DOCK_IS_VISIBLE)
        assertEquals(48, TranslationRouteContract.SEARCH_CLEARANCE_DP)
        assertTrue(TranslationRouteContract.USES_PORTAL_MENU)
    }

    @Test
    fun cancelledSwipeRestoresIdleAndNeverLeavesAnOpenedRow() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -120f)).state
        state = reduceTranslation(state, TranslationIntent.CancelSwipe("ja")).state
        assertEquals(TranslationSwipeState.Idle, state.swipe)
        assertNull(state.pendingDeleteLanguageId)
    }

    @Test
    fun committedSwipeOpensOnlyTheActiveRowAndDeleteEmitsTypedEffect() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)

        val deletion = reduceTranslation(state, TranslationIntent.DeleteLanguage("ja"))
        assertEquals(TranslationEffect.DeleteLanguage("ja"), deletion.effect)
        assertEquals("ja", deletion.state.pendingDeleteLanguageId)
        assertEquals(2, deletion.state.languages.size)
        val completed = reduceTranslation(deletion.state, TranslationIntent.DeleteSucceeded("ja"))
        assertEquals(1, completed.state.languages.size)
    }

    @Test
    fun cancelSwipeAlsoClosesAnOpenedRow() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.CancelSwipe("ja")).state
        assertEquals(TranslationSwipeState.Idle, state.swipe)
        assertNull(state.pendingDeleteLanguageId)
    }

    @Test
    fun rowRevealedAndHiddenPairTheMatchingIdOnly() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        // A second reveal transfers ownership; a stale hide must not follow it.
        state = reduceTranslation(state, TranslationIntent.RowRevealed("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)
        state = reduceTranslation(state, TranslationIntent.RowRevealed("en")).state
        assertEquals(TranslationSwipeState.Open("en"), state.swipe)

        // A stale hide from the previously open row must not collapse the newly opened one.
        val staleHide = reduceTranslation(state, TranslationIntent.RowHidden("ja"))
        assertEquals(TranslationSwipeState.Open("en"), staleHide.state.swipe)
        assertNull(staleHide.effect)

        val matchingHide = reduceTranslation(staleHide.state, TranslationIntent.RowHidden("en"))
        assertEquals(TranslationSwipeState.Idle, matchingHide.state.swipe)

        // A hide for a row that was never open leaves the reducer untouched.
        val idle = reduceTranslation(matchingHide.state, TranslationIntent.RowHidden("ja"))
        assertEquals(TranslationSwipeState.Idle, idle.state.swipe)
        assertNull(idle.effect)
    }

    @Test
    fun revealStateFeedOpensTheRowBeforeExplicitDeleteOnce() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        // The component-driven reveal transition mirrors the real open row; delete still passes
        // the same-id Open guard and emits exactly one typed effect.
        state = reduceTranslation(state, TranslationIntent.RowRevealed("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)

        val first = reduceTranslation(state, TranslationIntent.DeleteLanguage("ja"))
        assertEquals(TranslationEffect.DeleteLanguage("ja"), first.effect)
        val second = reduceTranslation(first.state, TranslationIntent.DeleteLanguage("ja"))
        assertNull(second.effect)
        assertEquals("ja", second.state.pendingDeleteLanguageId)
    }

    @Test
    fun localizedOutputAndSwipeUseProductionLabels() {
        val zh = TranslationLabels("zh-CN")
        val en = TranslationLabels("en")
        assertEquals("选择", zh.choose)
        assertEquals("选择默认输出语言", zh.chooseOutput)
        assertEquals("删除 Japanese", zh.delete(japanese))
        assertEquals("日本語 Japanese", zh.describe(japanese))
        assertEquals("请先添加目标语言", zh.emptyOutput)
        assertEquals("添加目标语言", zh.addTarget)
        assertEquals("Choose", en.choose)
        assertEquals("Choose default output language", en.chooseOutput)
        assertEquals("Delete Japanese", en.delete(japanese))
        assertEquals("Japanese 日本語", en.describe(japanese))
        assertEquals("Add a target language first", en.emptyOutput)
        assertEquals("Add target language", en.addTarget)
        assertEquals("English", en.describe(english.copy(nativeName = "English")))
    }

    @Test
    fun filteredTargetsNeverReplaceTheOutputOptionsOrAuthorizeHiddenDeletes() {
        val state = TranslationState(listOf(english, japanese), swipe = TranslationSwipeState.Open("en"))
        assertEquals("en", state.defaultOutputLanguageId)
        for (term in listOf(" JA ", "日本語", "japanese")) {
            val filtered = reduceTranslation(state, TranslationIntent.SearchChanged(term)).state
            assertEquals(listOf(japanese), filtered.visibleLanguages)
            assertEquals(state.languages, filtered.menuOptions)
            assertEquals("en", filtered.defaultOutputLanguageId)
            assertEquals(TranslationSwipeState.Idle, filtered.swipe)
            val late = reduceTranslation(filtered, TranslationIntent.RowRevealed("en")).state
            assertNull(reduceTranslation(late, TranslationIntent.DeleteLanguage("en")).effect)
        }
        val noMatch = reduceTranslation(state, TranslationIntent.SearchChanged("missing")).state
        assertTrue(noMatch.visibleLanguages.isEmpty())
        assertTrue(!noMatch.emptyGuidanceVisible)
        assertEquals(state.languages, reduceTranslation(noMatch, requireNotNull(noMatch.backIntent)).state.visibleLanguages)
    }

    @Test
    fun menuDismissIsIdempotentAndLateChoicesCannotChangeDefault() {
        val state = TranslationState(listOf(english, japanese), searchExpanded = true)
        val open = reduceTranslation(state, state.outputAction).state
        assertTrue(open.menuOpen && !open.searchExpanded)
        assertEquals(TranslationIntent.DismissOutputMenu, open.backIntent)
        assertEquals(open, reduceTranslation(open, TranslationIntent.SearchChanged("ignored")).state)
        val closed = reduceTranslation(open, requireNotNull(open.backIntent)).state
        assertTrue(!closed.menuOpen)
        assertEquals(closed, reduceTranslation(closed, TranslationIntent.DismissOutputMenu).state)
        assertEquals(closed, reduceTranslation(closed, TranslationIntent.SelectDefaultOutput("ja")).state)
        assertEquals(TranslationEffect.RequestModelSettings, reduceTranslation(closed, TranslationIntent.RequestModelSettings).effect)
        assertNull(reduceTranslation(open, TranslationIntent.RequestModelSettings).effect)
    }

    @Test
    fun deletionRequiresConfirmationAndReadditionAppendsExactlyOnce() {
        val start = TranslationState(listOf(english, japanese), swipe = TranslationSwipeState.Open("en"))
        val pending = reduceTranslation(start, TranslationIntent.DeleteLanguage("en")).state
        assertEquals(start.languages, pending.languages)
        val failed = reduceTranslation(pending, TranslationIntent.DeleteFailed("en", "Unavailable")).state
        assertEquals(start.languages, failed.menuOptions)
        assertEquals("en", failed.defaultOutputLanguageId)
        assertNull(failed.pendingDeleteLanguageId)
        val removed = reduceTranslation(pending, TranslationIntent.DeleteSucceeded("en")).state
        assertEquals("ja", removed.defaultOutputLanguageId)
        val added = reduceTranslation(removed, TranslationIntent.LanguageAdded(english)).state
        assertEquals(listOf(japanese, english), added.menuOptions)
        assertEquals("ja", added.defaultOutputLanguageId)
        assertEquals(added, reduceTranslation(added, TranslationIntent.LanguageAdded(english.copy(name = "英语"))).state)
    }

    @Test
    fun secondDeleteRejectedWhileFirstRowDeleteIsPending() {
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        val first = reduceTranslation(state, TranslationIntent.DeleteLanguage("ja"))
        val second = reduceTranslation(first.state, TranslationIntent.DeleteLanguage("ja"))
        assertNull(second.effect)
        assertEquals("ja", second.state.pendingDeleteLanguageId)
    }

    @Test
    fun reducerDragSequenceOpensOnlyAfterCommit() {
        // Reducer contract only; the pinned component does not publish these transitions.
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        assertEquals(TranslationSwipeState.Dragging("ja", 0f), state.swipe)
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)
        assertEquals("ja", state.activeRowLanguageId)

        val deletion = reduceTranslation(state, TranslationIntent.DeleteLanguage("ja"))
        assertEquals(TranslationEffect.DeleteLanguage("ja"), deletion.effect)
        assertEquals("ja", deletion.state.pendingDeleteLanguageId)
        // The explicit second delete on the same pending row emits no second effect.
        val duplicate = reduceTranslation(deletion.state, TranslationIntent.DeleteLanguage("ja"))
        assertNull(duplicate.effect)
        assertEquals("ja", duplicate.state.pendingDeleteLanguageId)
    }

    @Test
    fun firstBackCollapsesOpenedRowThroughMatchingRowHiddenIntent() {
        // Exercise the decision used by the host, not a claim of fork gesture delivery.
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)

        assertEquals(TranslationIntent.RowHidden("ja"), state.backIntent)
        val back = reduceTranslation(state, requireNotNull(state.backIntent))
        assertEquals(TranslationSwipeState.Idle, back.state.swipe)
        assertNull(back.state.pendingDeleteLanguageId)
        assertNull(back.effect)

        // A stale hide for a different row cannot collapse the reopened row.
        state = reduceTranslation(back.state, TranslationIntent.RowRevealed("ja")).state
        val staleHide = reduceTranslation(state, TranslationIntent.RowHidden("en"))
        assertEquals(TranslationSwipeState.Open("ja"), staleHide.state.swipe)
    }

    @Test
    fun firstBackCancelsARowStillBeingDragged() {
        // A row that has not snapped open yet is collapsed on Back through CancelSwipe, matching
        // the host branch for the Dragging state; the reducer must keep the same-id guard.
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -40f)).state
        assertEquals(TranslationSwipeState.Dragging("ja", -40f), state.swipe)

        assertEquals(TranslationIntent.CancelSwipe("ja"), state.backIntent)
        val cancel = reduceTranslation(state, requireNotNull(state.backIntent))
        assertEquals(TranslationSwipeState.Idle, cancel.state.swipe)
        assertNull(cancel.state.pendingDeleteLanguageId)
        assertNull(cancel.effect)

        // Cancel for an unknown or idle row leaves the reducer untouched.
        val idle = reduceTranslation(cancel.state, TranslationIntent.CancelSwipe("en"))
        assertEquals(TranslationSwipeState.Idle, idle.state.swipe)
        assertNull(idle.effect)
    }

    @Test
    fun deleteRequiresTheMatchingRowToBeOpen() {
        val state = TranslationState(languages = listOf(english, japanese))
        val closed = reduceTranslation(state, TranslationIntent.DeleteLanguage("ja"))
        assertNull(closed.effect)

        val dragging = reduceTranslation(
            reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state,
            TranslationIntent.DeleteLanguage("ja"),
        )
        assertNull(dragging.effect)
    }

    @Test
    fun stateCopiesCallerOwnedLanguageList() {
        val source = mutableListOf(english, japanese)
        val state = TranslationState(languages = source)
        source.clear()
        assertEquals(2, state.languages.size)
        assertEquals(listOf("en", "ja"), state.languages.map(TranslationLanguage::id))
    }

    @Test
    fun deletingTheLastLanguageShowsGuidanceAndClearsInvalidDefault() {
        var state = TranslationState(languages = listOf(english), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("en")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("en", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("en")).state
        state = reduceTranslation(state, TranslationIntent.DeleteLanguage("en")).state
        state = reduceTranslation(state, TranslationIntent.DeleteSucceeded("en")).state
        assertTrue(state.emptyGuidanceVisible)
        assertNull(state.defaultOutputLanguageId)
        assertTrue(state.menuOptions.isEmpty())
        val request = reduceTranslation(state, state.outputAction)
        assertEquals(TranslationEffect.RequestAddLanguage, request.effect)
        assertTrue(!request.state.menuOpen)
        val restored = reduceTranslation(request.state, TranslationIntent.LanguageAdded(japanese)).state
        assertEquals(listOf(japanese), restored.menuOptions)
        assertEquals("ja", restored.defaultOutputLanguageId)
    }

    @Test
    fun outputMenuOptionsStaySynchronizedWithTheLiveLanguageList() {
        val state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        val selected = reduceTranslation(
            reduceTranslation(state, TranslationIntent.ToggleOutputMenu).state,
            TranslationIntent.SelectDefaultOutput("ja"),
        ).state
        assertEquals("ja", selected.defaultOutputLanguageId)
        assertTrue(!selected.menuOpen)
        assertEquals(listOf("en", "ja"), selected.menuOptions.map(TranslationLanguage::id))
    }

    @Test
    fun requestAddLanguageClosesMenuBeforeOpeningPicker() {
        // Review 6513896099: choosing add from the open empty-list menu must collapse the panel
        // before the picker opens; the menu must not stay mounted behind it or reappear on cancel
        // or a successful add.
        val empty = TranslationState()
        val opened = reduceTranslation(empty, TranslationIntent.ToggleOutputMenu).state
        assertTrue(opened.menuOpen)

        val add = reduceTranslation(opened, TranslationIntent.RequestAddLanguage)
        assertEquals(TranslationEffect.RequestAddLanguage, add.effect)
        assertTrue(!add.state.menuOpen)

        // A successful add keeps the menu closed; it does not reopen the output panel.
        val added = reduceTranslation(add.state, TranslationIntent.LanguageAdded(english))
        assertTrue(!added.state.menuOpen)

        // The menu Back path still toggles the panel open and closed on its own.
        val reopened = reduceTranslation(added.state, TranslationIntent.ToggleOutputMenu).state
        assertTrue(reopened.menuOpen)
        val closed = reduceTranslation(reopened, TranslationIntent.ToggleOutputMenu).state
        assertTrue(!closed.menuOpen)
    }

    @Test
    fun emptyListMenuSourceWiresAddEntryAndDismissiblePanelWithLocalizedContract() {
        val screen = locateTranslationSource().readText()
        // The empty-list panel must not gate the host on a missing choice: closing is a plain
        // navigation exit, so the menu host keeps enabled = true and onExpandedChange reachable.
        assertTrue(screen.contains("enabled = true,"))
        // The sole empty-list entry forwards to the add flow instead of a disabled, unreachable
        // placeholder; a non-empty list still selects the chosen language.
        assertTrue(screen.contains("onIntent(TranslationIntent.RequestAddLanguage)"))
        assertTrue(screen.contains("TranslationIntent.SelectDefaultOutput(language.id)"))
        assertTrue(screen.contains("if (overlay == OpenLessOverlay.Menu && anchorSnapshot != null)"))
        assertTrue(screen.contains("OpenLessSheet(overlay"))
        assertTrue(screen.contains("OpenLessTranslationSearchBar("))
        assertTrue(screen.contains("onClick = { onIntent(state.outputAction) }"))
        assertTrue(screen.contains("BasicText(labels.choose,"))
        assertTrue(screen.contains("deleteLabel = labels.delete(language)"))
        assertTrue(screen.contains("contentDescription = labels.describe(language)"))
        assertTrue(screen.contains("TranslationIntent.RowRevealed(language.id)"))
        assertTrue(screen.contains("TranslationIntent.RowHidden(language.id)"))
        assertTrue(!screen.contains("pointerInput"))
        assertTrue(screen.contains("languageTag: String? = null"))
    }

    private fun locateTranslationSource(): File {
        return generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/secondary/translation/TranslationScreen.kt") }
            .first { it.isFile }
    }

    @Test
    fun screenExposesStableSemanticsForSearchMenuAndLanguageRows() {
        assertEquals("openless.translation.secondary.search", TranslationSemantics.SEARCH)
        assertEquals("openless.translation.secondary.output.menu", TranslationSemantics.OUTPUT_MENU)
        assertEquals("openless.translation.secondary.language.ja", TranslationSemantics.language("ja"))
        assertEquals("openless.translation.secondary.delete.requires_open_row", TranslationSemantics.DELETE_ACTION_REQUIRES_OPEN_ROW)
    }
}
