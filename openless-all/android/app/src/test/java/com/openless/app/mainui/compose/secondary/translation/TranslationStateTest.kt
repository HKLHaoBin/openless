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
        // A reveal publishes the matching row as Open; another row's reveal cannot move it.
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
    fun deleteAndChooseLabelsFollowLocaleInProductionSource() {
        // Static contract: the delete-action label and the Choose button label are resolved by
        // the production locale branch for both English and Chinese. The test reads the source
        // labels instead of concatenating an expected English string inside the assertion.
        val screen = locateTranslationSource().readText()
        assertTrue(screen.contains("deleteLabel = (if (chinese) \"删除 \${language.name}\" else \"Delete \${language.name}\").trim()"))
        assertTrue(screen.contains("label = if (chinese) \"选择\" else \"Choose\""))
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
    fun realGestureSequenceOpensTheRowWithoutAnInjectedRevealIntent() {
        // Regression for review 6513531070: the opened row must be reachable through the real
        // drag lifecycle (Start, Update, Commit) rather than relying on a hand-injected
        // RowRevealed intent to publish the open state.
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
        // The host maps Back on an opened row to RowHidden; the reducer closes only the same-id
        // Open row and leaves the pending delete untouched. This mirrors the real collapse path
        // the screen reader observes after the row is expanded.
        var state = TranslationState(languages = listOf(english, japanese), defaultOutputLanguageId = "en")
        state = reduceTranslation(state, TranslationIntent.StartSwipe("ja")).state
        state = reduceTranslation(state, TranslationIntent.UpdateSwipe("ja", -100f)).state
        state = reduceTranslation(state, TranslationIntent.CommitSwipe("ja")).state
        assertEquals(TranslationSwipeState.Open("ja"), state.swipe)

        val back = reduceTranslation(state, TranslationIntent.RowHidden("ja"))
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

        val cancel = reduceTranslation(state, TranslationIntent.CancelSwipe("ja"))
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
        // Visible copy and TalkBack labels switch between English and Chinese by locale; the
        // row name/native-name concatenation order follows the same locale branch.
        assertTrue(screen.contains("if (chinese) \"添加目标语言\" else \"Add target language\""))
        assertTrue(screen.contains("if (chinese) \"选择默认输出语言\" else \"Choose default output language\""))
        assertTrue(screen.contains("\${language.nativeName} \${language.name}\".trim()"))
        assertTrue(screen.contains("\${language.name} \${language.nativeName}\".trim()"))
        assertTrue(screen.contains("stateDescription = selected?.name ?: emptyFallback"))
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
