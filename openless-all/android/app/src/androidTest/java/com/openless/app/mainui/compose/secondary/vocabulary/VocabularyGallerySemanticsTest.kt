package com.openless.app.mainui.compose.secondary.vocabulary

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.bridge.Issue14UiState
import com.openless.app.mainui.compose.bridge.LifecycleState
import com.openless.app.mainui.compose.bridge.MutationState
import com.openless.app.mainui.compose.designsystem.OpenLessAccessibilityPreferences
import com.openless.app.mainui.compose.designsystem.OpenLessAppearance
import com.openless.app.mainui.compose.designsystem.OpenLessMochiAdapter
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.routes.vocab.VocabularyFilter
import com.openless.app.mainui.compose.routes.vocab.VocabularyRoute
import com.openless.app.mainui.compose.routes.vocab.VocabularyRouteIntent
import com.openless.app.mainui.compose.routes.vocab.VocabularyRouteSemantics
import com.openless.app.mainui.screens.NativeMainCapabilities
import com.openless.app.mainui.screens.NativeVocabulary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class VocabularyGallerySemanticsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val state = mutableStateOf(VocabularySecondaryState.open(listOf(
        VocabularyWord("first", "Alpha"), VocabularyWord("second", "Beta"),
    ), total = 2, supportsUndo = true))

    private fun mount() {
        compose.setContent {
            OpenLessTheme {
                VocabularySecondary(state.value) { state.value = state.value.reduce(it).state }
            }
        }
    }

    @Test fun onlyFreshUndoGetsAnotherDeadlineAcrossMotionChangesAndExit() {
        fun send(action: VocabularyAction) {
            state.value = state.value.reduce(state.value.input(action)).state
        }
        fun reply(result: VocabularyResult) {
            state.value = state.value.reduce(VocabularyEvent.Reply(requireNotNull(state.value.pending), result)).state
        }
        send(VocabularyAction.Menu)
        send(VocabularyAction.Clear)
        send(VocabularyAction.Confirm)
        reply(VocabularyResult.Applied)
        state.value = state.value.reduce(VocabularyEvent.Settled(requireNotNull(state.value.removal))).state
        val original = requireNotNull(state.value.toast)
        val reduced = mutableStateOf(false)
        val callback = mutableStateOf(0)
        val expiries = mutableListOf<Pair<Int, VocabularyToast>>()
        val clock = compose.mainClock
        clock.autoAdvance = false
        try {
            compose.setContent {
                val generation = callback.value
                val preferences = OpenLessAccessibilityPreferences(reduceMotion = reduced.value)
                OpenLessTheme(OpenLessMochiAdapter.tokens(OpenLessAppearance(accessibility = preferences))) {
                    VocabularySecondary(state.value) { event ->
                        if (event is VocabularyEvent.Expire) expiries.add(generation to event.toast)
                        state.value = state.value.reduce(event).state
                    }
                }
            }
            clock.advanceTimeBy(4000L)
            compose.runOnIdle {
                assertSame(original, state.value.toast)
                send(VocabularyAction.Undo)
                reply(VocabularyResult.RejectedBeforeDispatch)
            }
            clock.advanceTimeByFrame()
            val retry = compose.runOnIdle { requireNotNull(state.value.toast) }
            assertNotSame(original, retry)
            clock.advanceTimeBy(2000L)
            compose.runOnIdle {
                state.value = state.value.reduce(VocabularyEvent.Expire(original)).state
                assertSame(retry, state.value.toast)
                reduced.value = true
            }
            clock.advanceTimeBy(1000L)
            compose.runOnIdle { reduced.value = false }
            clock.advanceTimeBy(1360L)
            compose.runOnIdle {
                assertSame(retry, state.value.toast)
                callback.value = 1
            }
            // Cross 4500 ms, then snap during the normal 150 ms exit.
            clock.advanceTimeBy(192L)
            compose.runOnIdle { reduced.value = true }
            clock.advanceTimeBy(256L)
            compose.runOnIdle {
                assertEquals(listOf(1 to retry), expiries)
                assertNull(state.value.toast)
                assertNull(state.value.reduce(state.value.input(VocabularyAction.Undo)).effect)
            }
        } finally {
            clock.autoAdvance = true
        }
    }

    private val insideInput = hasAnyAncestor(hasTestTag("vocabulary.input"))
    private fun editor() = compose.onNode(insideInput and hasSetTextAction(), useUnmergedTree = true)
        .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.InsertTextAtCursor))

    @Test fun rapidReopenRestoresFocusButDraftChangesDoNotStealIt() {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            OpenLessTheme {
                VocabularySecondary(state.value) { state.value = state.value.reduce(it).state }
            }
        }
        val add = compose.onNodeWithContentDescription("Add word")
        add.performClick()
        editor().assertIsFocused()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithContentDescription("Close").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("vocabulary.input", useUnmergedTree = true)
                .assertIsNotEnabled()
            // A disabled BasicTextField retains EditableText but removes its write actions.
            compose.onNode(insideInput and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText),
                useUnmergedTree = true).assertIsNotEnabled()
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.InsertTextAtCursor))
            add.performClick()
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        editor().assertIsFocused().performTextInput("New")
        compose.runOnIdle { assertEquals("New", state.value.draft) }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithContentDescription("Close").requestFocus().assertIsFocused()
        compose.runOnIdle {
            // The fork input now lives in the DecorView overlay, not the Activity content focus owner.
            state.value = state.value.reduce(state.value.input(VocabularyAction.Edit("Newer"))).state
        }
        editor().assertIsNotFocused()
        compose.onNodeWithContentDescription("Close").assertIsFocused()
        compose.runOnIdle { assertEquals("Newer", state.value.draft) }
    }

    @Test fun backUsesLatestScopeAndHandlerAndYieldsWhenLockedIdleOrDisposed() {
        val mounted = mutableStateOf(true)
        val generation = mutableStateOf(0)
        val handled = mutableListOf<Int>()
        var hostBacks = 0
        val activity = compose.activity
        val dispatcher = activity.onBackPressedDispatcher
        compose.runOnUiThread {
            dispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { hostBacks++ }
            })
        }
        compose.setContent {
            val current = generation.value
            if (mounted.value) OpenLessTheme {
                VocabularySecondary(state.value) {
                    if (it is VocabularyEvent.Input && it.action == VocabularyAction.Cancel) handled.add(current)
                    state.value = state.value.reduce(it).state
                }
            }
        }
        fun back() = compose.runOnIdle { dispatcher.onBackPressed() }
        back()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.onNodeWithContentDescription("Delete selected").performClick()
        compose.runOnIdle { generation.value = 1 }
        back()
        compose.onNodeWithTag("vocabulary.gallery.first").assertIsOn()
        compose.onNodeWithContentDescription("Exit selection").assertIsEnabled()
        compose.onNodeWithContentDescription("Share selected with keyboard (unavailable)")
            .assertIsNotEnabled()
        compose.runOnIdle {
            assertNull(state.value.pending)
        }
        back()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Sync to keyboard (unavailable)").assertIsNotEnabled()
        compose.runOnIdle {
            assertNull(state.value.pending)
        }
        compose.onNodeWithText("Cancel").assertIsEnabled()
        compose.runOnIdle { mounted.value = false }
        back()
        compose.runOnIdle { assertEquals(2, hostBacks) }
    }

    @Test fun emptyMenuHasAccessibleCancelWhileBackgroundIsDisabled() {
        state.value = VocabularySecondaryState.open(emptyList(), total = 0)
        mount()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").assertIsNotEnabled()
        compose.onNodeWithText("Sync to keyboard (unavailable)").assertIsNotEnabled()
        compose.onNodeWithText("Clear dictionary").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Add word", useUnmergedTree = true).assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertHasClickAction().assertIsEnabled().performClick()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add word").assertIsEnabled()
        compose.runOnIdle { assertEquals(VocabularyPanel.None, state.value.panel) }
    }

    @Test fun unavailableSyncCannotEnterPendingState() {
        mount()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Sync to keyboard (unavailable)").assertIsNotEnabled()
        compose.runOnIdle {
            assertNull(state.value.pending)
        }
        compose.onNodeWithText("Cancel").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Vocabulary menu").assertIsEnabled()
    }

    @Test fun duplicateIsAnnouncedAndConfirmDisabledUntilCorrected() {
        mount()
        compose.onNodeWithContentDescription("Add word").performClick()
        editor().performTextInput(" alpha ")
        compose.runOnIdle { assertEquals(" alpha ", state.value.draft) }
        compose.onNodeWithContentDescription("Confirm").assertIsNotEnabled()
        compose.onNodeWithTag("vocabulary.toast").assertExists().assertHasNoClickAction()
        compose.onNodeWithContentDescription("Add word", useUnmergedTree = true).assertIsNotEnabled()
        editor().performTextReplacement("Another")
        compose.runOnIdle { assertEquals("Another", state.value.draft) }
        compose.onNodeWithContentDescription("Confirm").assertIsEnabled()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithTag("vocabulary.input").assertDoesNotExist()
    }

    private val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
    private lateinit var keyHost: View
    private val first = NativeVocabulary("first", "Alpha", "", enabled = true)
    private val second = NativeVocabulary("second", "Beta", "note", enabled = false)
    private val routeState = mutableStateOf(Issue14UiState(
        lifecycle = LifecycleState.STARTED, connection = ConnectionState.READY,
        capabilities = NativeMainCapabilities(setOf("list_vocab", "set_vocab_enabled"), false, false, false),
        vocabulary = listOf(first, second), vocabularyTotal = 2,
    ))
    private val intents = mutableListOf<VocabularyRouteIntent>()

    private fun mountRoute(direction: LayoutDirection = LayoutDirection.Ltr, modifier: Modifier = Modifier) {
        compose.setContent {
            keyHost = LocalView.current
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                OpenLessTheme {
                    VocabularyRoute(routeState.value, onIntent = { intents.add(it) }, onBridgeIntent = {}, modifier = modifier)
                }
            }
        }
    }

    private fun down(code: Int, repeat: Int = 0) {
        keyHost.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, repeat))
    }

    private fun up(code: Int, canceled: Boolean = false) {
        val event = KeyEvent(KeyEvent.ACTION_UP, code)
        keyHost.dispatchKeyEvent(if (canceled) KeyEvent.changeFlags(event, KeyEvent.FLAG_CANCELED) else event)
    }

    private fun press(code: Int) = compose.runOnIdle {
        down(code)
        down(code, repeat = 1)
        up(code)
        up(code)
    }

    private fun rejectInvalidPairs(target: SemanticsNodeInteraction, other: SemanticsNodeInteraction, code: Int) {
        target.requestFocus().assertIsFocused()
        compose.runOnIdle {
            up(code)
            down(code, repeat = 1)
            up(code)
            down(code)
            up(code, canceled = true)
            down(code)
        }
        other.requestFocus().assertIsFocused()
        target.assertIsNotFocused().requestFocus().assertIsFocused()
        compose.runOnIdle {
            up(code)
            assertEquals(emptyList<VocabularyRouteIntent>(), intents)
            down(code)
            routeState.value = routeState.value.copy(mutation = MutationState.IN_FLIGHT)
        }
        target.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.RequestFocus))
        compose.runOnIdle { routeState.value = routeState.value.copy(mutation = MutationState.IDLE) }
        target.requestFocus().assertIsFocused()
        compose.runOnIdle {
            up(code)
            assertEquals(emptyList<VocabularyRouteIntent>(), intents)
        }
    }

    @Test fun rootSwitchKeepsItsMergedRoleAndOnlyDispatchesTheTargetRow() {
        mountRoute()
        val toggle = compose.onNodeWithTag(VocabularyRouteSemantics.toggle(first.id))
        compose.onNodeWithTag(VocabularyRouteSemantics.row(first.id)).assertHasNoClickAction()
        toggle.assert(switchRole).assertIsOn().assertHasClickAction()
            .assert(hasContentDescription("Disable Alpha"))
        rejectInvalidPairs(toggle, compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS), KeyEvent.KEYCODE_ENTER)
        press(KeyEvent.KEYCODE_ENTER)
        compose.runOnIdle { assertEquals(listOf(VocabularyRouteIntent.ToggleEnabled(first)), intents) }
        compose.onNodeWithTag(VocabularyRouteSemantics.toggle(second.id)).assert(switchRole).assertIsOff()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(listOf(first, second).map { VocabularyRouteIntent.ToggleEnabled(it) }, intents)
            routeState.value = routeState.value.copy(mutation = MutationState.IN_FLIGHT)
        }
        toggle.assertIsNotEnabled().assertHasNoClickAction()
    }

    private fun tab(label: String) = compose.onNode(hasText(label) and
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private var consumeNextUp = false
    private fun parentInterceptor() = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (consumeNextUp) event.changes.firstOrNull { it.changedToUp() }?.let {
                    it.consume()
                    consumeNextUp = false
                }
            }
        }
    }

    private fun rejectReleases(target: SemanticsNodeInteraction) {
        target.performTouchInput { down(center); cancel() }
        compose.runOnIdle { consumeNextUp = true }
        target.performTouchInput { down(center); up() }
        compose.runOnIdle { assertEquals(false, consumeNextUp) }
        for (firstUp in listOf(0, 1)) {
            target.performTouchInput {
                down(0, center)
                down(1, center + Offset(2f, 0f))
                this.up(firstUp)
                this.up(1 - firstUp)
            }
        }
    }

    @Test fun filterRejectsOnlyTheTapWhoseDownWasTakenByParentInMain() {
        var consumedDowns = 0
        var cleanUps = 0
        mountRoute(modifier = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    // Observe the clean up before the fork consumes it. This
                    // ancestor consumes only the first still-available down.
                    val initial = awaitPointerEvent(PointerEventPass.Initial)
                    if (initial.changes.singleOrNull()?.changedToUp() == true) cleanUps++
                    val change = awaitPointerEvent(PointerEventPass.Main).changes.singleOrNull()
                    if (consumedDowns == 0 && change?.changedToDown() == true) {
                        change.consume()
                        if (change.isConsumed) consumedDowns++
                    }
                }
            }
        })
        val filters = compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS)
        filters.performTouchInput { down(center); up() }
        compose.runOnIdle {
            assertEquals(1, consumedDowns)
            assertEquals(1, cleanUps)
            assertEquals(emptyList<VocabularyRouteIntent>(), intents)
        }
        tab("All").assertIsSelected()
        filters.performTouchInput { click(center) }
        tab("Automatic").assertIsSelected()
        compose.runOnIdle {
            assertEquals(listOf(VocabularyRouteIntent.SetFilter(VocabularyFilter.AUTOMATIC)), intents)
        }
        filters.performTouchInput {
            down(center)
            moveTo(Offset(width * 5f / 6f, center.y))
            up()
        }
        tab("Manual").assertIsSelected()
        compose.runOnIdle {
            assertEquals(1, consumedDowns)
            assertEquals(3, cleanUps)
            assertEquals(listOf(VocabularyFilter.AUTOMATIC, VocabularyFilter.MANUAL)
                .map { VocabularyRouteIntent.SetFilter(it) }, intents)
        }
    }

    @Test fun stationaryThumbCancelCannotRevokeAnIndependentSemanticSelection() {
        var thumbClaimedDown = false
        mountRoute(modifier = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Main).changes.singleOrNull()
                    if (change?.changedToDownIgnoreConsumed() == true) thumbClaimedDown = change.isConsumed
                }
            }
        })
        val point = tab("All").assertIsSelected().fetchSemanticsNode().boundsInRoot.center
        val select = requireNotNull(tab("Automatic").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val expected = listOf(VocabularyRouteIntent.SetFilter(VocabularyFilter.AUTOMATIC))
        // No idle boundary or Main job between semantic activation and ACTION_CANCEL.
        compose.runOnIdle {
            val start = SystemClock.uptimeMillis()
            fun touch(action: Int) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    keyHost.dispatchTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
            touch(MotionEvent.ACTION_DOWN)
            try {
                assertEquals(true, thumbClaimedDown)
                assertEquals(true, select())
                assertEquals(expected, intents)
            } finally {
                touch(MotionEvent.ACTION_CANCEL)
            }
            assertEquals(expected, intents)
        }
        tab("Automatic").assertIsSelected()
        compose.runOnIdle { assertEquals(expected, intents) }
    }

    @Test fun filterRejectsCanceledTapsAndDragsThenAcceptsEachInputOnce() {
        mountRoute(modifier = parentInterceptor())
        val filters = compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS)
        rejectReleases(filters)
        filters.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(center)
            cancel()
        }
        tab("All").assertIsSelected()
        compose.runOnIdle { assertEquals(emptyList<VocabularyRouteIntent>(), intents) }
        filters.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(center)
            up()
        }
        tab("Automatic").assertIsSelected()
        filters.performTouchInput { click(Offset(width * 5f / 6f, center.y)) }
        tab("Manual").assertIsSelected()
        filters.performTouchInput { down(Offset(width / 6f, center.y)) }
        tab("Automatic").performSemanticsAction(SemanticsActions.OnClick)
        tab("Automatic").assertIsSelected()
        filters.requestFocus().assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        tab("Manual").assertIsSelected()
        filters.performTouchInput { cancel() }
        compose.runOnIdle {
            val expected = listOf(VocabularyFilter.AUTOMATIC, VocabularyFilter.MANUAL,
                VocabularyFilter.AUTOMATIC, VocabularyFilter.MANUAL)
            assertEquals(expected.map { VocabularyRouteIntent.SetFilter(it) }, intents)
        }
    }

    @Test fun removingPressedRouteDoesNotActivateTheOldFilterOrBlockTheNextTap() {
        val mounted = mutableStateOf(true)
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                if (mounted.value) OpenLessTheme {
                    VocabularyRoute(routeState.value, onIntent = { intents.add(it) }, onBridgeIntent = {})
                }
            }
        }
        val filters = compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS)
        filters.performTouchInput { down(center) }
        compose.runOnIdle { mounted.value = false }
        filters.assertDoesNotExist()
        compose.onRoot().performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(emptyList<VocabularyRouteIntent>(), intents)
            mounted.value = true
        }
        filters.performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(VocabularyRouteIntent.SetFilter(VocabularyFilter.AUTOMATIC)), intents) }
    }

    @Test fun deleteRejectsCanceledPressAndKeepsIndependentActionsWhileHeld() {
        var deletes = 0
        compose.setContent {
            keyHost = LocalView.current
            OpenLessTheme {
                Box(parentInterceptor()) {
                    VocabularySecondary(state.value) {
                        if (it is VocabularyEvent.Input && it.action == VocabularyAction.Delete) deletes++
                        state.value = state.value.reduce(it).state
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        compose.onNodeWithContentDescription("Select all").performClick()
        val delete = compose.onNodeWithContentDescription("Delete selected", useUnmergedTree = true)
        rejectReleases(delete)
        compose.runOnIdle {
            assertEquals(0, deletes)
            assertEquals(VocabularyPanel.None, state.value.panel)
        }
        fun dismiss(expected: Int) {
            compose.runOnIdle {
                assertEquals(expected, deletes)
                assertEquals(VocabularyPanel.DeleteSelected, state.value.panel)
                assertNull(state.value.pending)
            }
            compose.onNodeWithText("Cancel").performClick()
            delete.assertIsEnabled()
        }
        delete.performTouchInput { click() }
        dismiss(1)
        delete.performTouchInput { down(center) }
        delete.performSemanticsAction(SemanticsActions.OnClick)
        delete.assertIsNotEnabled().performTouchInput { cancel() }
        dismiss(2)
        delete.performTouchInput { down(center) }
        delete.requestFocus().assertIsFocused()
        press(KeyEvent.KEYCODE_ENTER)
        delete.assertIsNotEnabled().performTouchInput { cancel() }
        dismiss(3)
        delete.performTouchInput { click() }
        dismiss(4)
    }

    @Test fun filterKeysSelectRealTabsAndProjectOnlyMatchingRows() {
        mountRoute()
        val filters = compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS)
        val right = KeyEvent.KEYCODE_DPAD_RIGHT
        rejectInvalidPairs(filters, compose.onNodeWithTag(VocabularyRouteSemantics.toggle(first.id)), right)
        tab("All").assertIsSelected()
        press(right)
        tab("Automatic").assertIsSelected().assertHasClickAction()
        compose.onNodeWithTag(VocabularyRouteSemantics.row(first.id)).assertExists()
        compose.onNodeWithTag(VocabularyRouteSemantics.row(second.id)).assertDoesNotExist()
        filters.assertIsFocused()
        press(right)
        tab("Manual").assertIsSelected()
        compose.onNodeWithTag(VocabularyRouteSemantics.row(first.id)).assertDoesNotExist()
        compose.onNodeWithTag(VocabularyRouteSemantics.row(second.id)).assertExists()
        press(right) // beyond the last tab
        press(KeyEvent.KEYCODE_SPACE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        tab("Automatic").assertIsSelected()
        tab("All").performSemanticsAction(SemanticsActions.OnClick)
        tab("All").assertIsSelected()
        compose.runOnIdle {
            val expected = listOf(VocabularyFilter.AUTOMATIC, VocabularyFilter.MANUAL,
                VocabularyFilter.MANUAL, VocabularyFilter.AUTOMATIC, VocabularyFilter.ALL)
            assertEquals(expected.map { VocabularyRouteIntent.SetFilter(it) }, intents)
            routeState.value = routeState.value.copy(mutation = MutationState.IN_FLIGHT)
        }
        tab("Manual").assertIsNotEnabled().assertHasNoClickAction()
    }

    @Test fun rtlLeftAdvancesOneLogicalFilter() {
        mountRoute(LayoutDirection.Rtl)
        compose.onNodeWithTag(VocabularyRouteSemantics.FILTERS).requestFocus().assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        tab("Automatic").assertIsSelected()
        compose.runOnIdle { assertEquals(listOf(VocabularyRouteIntent.SetFilter(VocabularyFilter.AUTOMATIC)), intents) }
    }

    @Test fun galleryEditAndToggleRemainDistinctAcrossModalBusyAndSelectionStates() {
        val actions = mutableListOf<VocabularyAction>()
        compose.setContent {
            keyHost = LocalView.current
            OpenLessTheme {
                VocabularySecondary(state.value) {
                    if (it is VocabularyEvent.Input) actions.add(it.action)
                    state.value = state.value.reduce(it).state
                }
            }
        }
        val row = compose.onNodeWithTag("vocabulary.gallery.first")
        val toggle = compose.onNodeWithContentDescription("Disable Alpha")
        toggle.assert(switchRole).assertIsOn().assertHasClickAction().requestFocus().assertIsFocused()
        compose.runOnIdle { down(KeyEvent.KEYCODE_SPACE) }
        row.assert(hasContentDescription("Edit Alpha")).performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(listOf(VocabularyAction.EditWord(state.value.words.first())), actions)
            assertEquals(VocabularyPanel.Edit, state.value.panel)
            assertNull(state.value.pending)
        }
        compose.onNodeWithContentDescription("Disable Alpha", useUnmergedTree = true)
            .assertIsNotEnabled().assertHasNoClickAction()
        compose.onNodeWithContentDescription("Close").performClick()
        toggle.requestFocus().assertIsFocused()
        compose.runOnIdle {
            up(KeyEvent.KEYCODE_SPACE)
            assertNull(state.value.pending)
            actions.clear()
        }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        toggle.assertIsNotEnabled().assertHasNoClickAction()
        compose.runOnIdle {
            assertEquals(listOf(VocabularyAction.ToggleEnabled("first", false)), actions)
            assertEquals(VocabularyPanel.None, state.value.panel)
            val request = state.value.pending as VocabularyEffect.SetEnabled
            assertEquals("first", request.id)
            assertEquals(false, request.enabled)
            state.value = state.value.reduce(VocabularyEvent.Reply(request, VocabularyResult.Applied)).state
        }
        compose.onNodeWithContentDescription("Enable Alpha").assert(switchRole).assertIsOff()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(listOf(false, true).map { VocabularyAction.ToggleEnabled("first", it) }, actions)
            val request = state.value.pending as VocabularyEffect.SetEnabled
            state.value = state.value.reduce(VocabularyEvent.Reply(request, VocabularyResult.Applied)).state
        }
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        compose.onNode(switchRole, useUnmergedTree = true).assertDoesNotExist()
        row.performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(setOf("first"), state.value.selected)
            assertNull(state.value.pending)
        }
    }

    @Test fun politeCountTracksSelectionWithoutMergingToolbarActions() {
        mount()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        fun count(expected: String) {
            compose.onNodeWithText(expected).assertExists()
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
                .assertHasNoClickAction()
        }
        count("0 selected")
        compose.onNodeWithContentDescription("Select all").performClick()
        count("2 selected")
        compose.onNodeWithTag("vocabulary.gallery.second").performClick()
        count("1 selected")
        compose.onNodeWithContentDescription("Share selected with keyboard (unavailable)")
            .assertHasClickAction().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Delete selected").assertHasClickAction().assertIsEnabled()
    }

    @Test fun deleteRequiresOneFocusedKeyPairAndCancelRestoresTheTarget() {
        lateinit var view: View
        lateinit var clearFocus: () -> Unit
        var deletes = 0
        compose.setContent {
            view = LocalView.current
            val focus = LocalFocusManager.current
            clearFocus = { focus.clearFocus(force = true) }
            OpenLessTheme {
                VocabularySecondary(state.value) {
                    if (it is VocabularyEvent.Input && it.action == VocabularyAction.Delete) deletes++
                    state.value = state.value.reduce(it).state
                }
            }
        }
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        val delete = compose.onNodeWithContentDescription("Delete selected", useUnmergedTree = true)
        delete.assertIsNotEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Select all").performClick()
        delete.requestFocus()
        delete.assertIsFocused()
        val enter = KeyEvent.KEYCODE_ENTER
        fun down(repeat: Int = 0) = view.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, enter, repeat))
        fun up(code: Int = enter) = view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        compose.runOnIdle {
            up()
            down()
            view.dispatchKeyEvent(KeyEvent.changeFlags(KeyEvent(KeyEvent.ACTION_UP, enter), KeyEvent.FLAG_CANCELED))
            up()
            down()
            up(KeyEvent.KEYCODE_SPACE)
            assertEquals(0, deletes)
            down()
            clearFocus()
        }
        delete.assertIsNotFocused().requestFocus()
        delete.assertIsFocused()
        compose.runOnIdle {
            down(repeat = 1)
            up()
            assertEquals(0, deletes)
            down()
        }
        compose.onNodeWithContentDescription("Deselect all").performClick()
        delete.assertIsNotEnabled()
        compose.onNodeWithContentDescription("Select all").performClick()
        delete.requestFocus()
        compose.runOnIdle {
            up()
            down(); down(repeat = 1)
            assertEquals(0, deletes)
            up(); up()
            assertEquals(1, deletes)
            assertEquals(VocabularyPanel.DeleteSelected, state.value.panel)
            assertNull(state.value.pending)
        }
        delete.assertIsNotEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Cancel").assertIsFocused().performClick()
        delete.assertIsEnabled().assertIsFocused()
        compose.runOnIdle {
            assertEquals(1, deletes)
            assertEquals(setOf("first", "second"), state.value.selected)
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            up(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(2, deletes)
        }
        compose.onNodeWithText("Delete (2)").performClick()
        delete.assertIsNotEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(2, deletes)
            assertEquals(setOf("first", "second"), (state.value.pending as VocabularyEffect.Delete).ids)
        }
    }

    @Test fun checkedRowsSurviveConfirmationCancelAndOnlyAcknowledgedRowsLeave() {
        mount()
        compose.onNodeWithContentDescription("Vocabulary menu").performClick()
        compose.onNodeWithText("Select words").performClick()
        compose.onNodeWithContentDescription("Delete selected").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.onNodeWithTag("vocabulary.gallery.second").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Share selected with keyboard (unavailable)").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Delete selected").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("vocabulary.gallery.first").assertIsOn()
        compose.onNodeWithContentDescription("Delete selected").performClick()
        compose.onNodeWithText("Delete (1)").performClick()
        compose.runOnIdle {
            assertEquals(2, state.value.words.size)
            val request = state.value.pending as VocabularyEffect.Delete
            state.value = state.value.reduce(VocabularyEvent.Reply(request, VocabularyResult.Applied)).state
        }
        compose.onNodeWithTag("vocabulary.gallery.first").assertDoesNotExist()
        compose.onNodeWithTag("vocabulary.gallery.second").assertExists()
        compose.onNodeWithText("Undo").assertHasClickAction()
    }
}
