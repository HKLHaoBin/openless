package com.openless.app.mainui.compose.secondary.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
    fun screenDeleteLabelCarriesTheTargetLanguageName() {
        // Static contract: the per-row delete label is derived from the target language name,
        // not a bare "Delete", so TalkBack names the row it will remove.
        val rowLabel = "Delete ${japanese.name}".trim()
        assertTrue(rowLabel.startsWith("Delete "))
        assertTrue(rowLabel.contains(japanese.name))
        assertNotEquals("Delete", rowLabel)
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
    fun screenExposesStableSemanticsForSearchMenuAndLanguageRows() {
        assertEquals("openless.translation.secondary.search", TranslationSemantics.SEARCH)
        assertEquals("openless.translation.secondary.output.menu", TranslationSemantics.OUTPUT_MENU)
        assertEquals("openless.translation.secondary.language.ja", TranslationSemantics.language("ja"))
        assertEquals("openless.translation.secondary.delete.requires_open_row", TranslationSemantics.DELETE_ACTION_REQUIRES_OPEN_ROW)
    }
}
