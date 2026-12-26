package com.openless.app.mainui.compose.routes.styles

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class StyleRouteSemanticsTest {
    @get:Rule val compose = createComposeRule()

    private fun ready(active: Boolean = false): StyleRouteState {
        val items = List(40) { index ->
            StyleRouteItem("id$index", "标题 $index", "简介 $index", enabled = true,
                removable = index != 0, active = active && index == 0, prompt = "prompt $index")
        }
        return StyleRouteState(content = StyleRouteContent.Ready(StyleRoutePage(items.size, items)))
    }

    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val switches = mutableListOf<StyleRouteIntent.Switch>()

    private fun showReader(): androidx.compose.runtime.State<StyleRouteState> {
        val initial = ready()
        val state = mutableStateOf(reduceStyleRoute(initial,
            StyleRouteIntent.Open("id0", initial.requestGeneration)).state)
        compose.setContent {
            OpenLessTheme {
                val snapshot = state.value
                val reader = snapshot.reader
                if (reader != null) {
                    StyleDetail(requireNotNull(snapshot.detail), reader, snapshot, StyleLabels(false)) { intent ->
                        if (intent is StyleRouteIntent.Switch) switches.add(intent)
                        state.value = reduceStyleRoute(state.value, intent).state
                    }
                }
            }
        }
        return state
    }

    @Test fun semanticSelectionWhileHoldingPromptReachesReaderBeforeCancel() {
        val state = showReader()
        val prompt = requireNotNull(state.value.reader)
        val selected = compose.onNode(tab and isSelected())
        val other = compose.onNode(tab and isNotSelected())
        selected.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            selected.performTouchInput { down(center) }
            // r43 regression: sub-slop jitter on the held thumb must not close the
            // semantics path. Semantics now arrives tagged Semantics and is admitted
            // regardless of the touch gate, so the switch below must still happen.
            selected.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(1f, 0f)) }
            other.performSemanticsAction(SemanticsActions.OnClick) { action -> assertTrue(action()) }
            compose.runOnIdle {
                assertEquals(listOf(StyleRouteIntent.Switch(prompt, StylePart.EXAMPLES)), switches)
                assertEquals(StylePart.EXAMPLES, state.value.reader?.part)
                assertSame(prompt.session, state.value.reader?.session)
            }
            compose.mainClock.advanceTimeByFrame()
            compose.onNode(hasAnyChild(tab)).performTouchInput { cancel() }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        val examples = compose.runOnIdle {
            assertEquals(1, switches.size)
            requireNotNull(state.value.reader).also { assertEquals(StylePart.EXAMPLES, it.part) }
        }
        other.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(StyleRouteIntent.Switch(prompt, StylePart.EXAMPLES),
                StyleRouteIntent.Switch(examples, StylePart.PROMPT)), switches)
            assertEquals(StylePart.PROMPT, state.value.reader?.part)
            assertSame(state.value, reduceStyleRoute(state.value, switches.first()).state)
        }
    }

    @Test fun cancelledTapCancelledDragAndSecondPointerDoNotCommitOrPoisonNextDrag() {
        val state = showReader()
        val prompt = requireNotNull(state.value.reader)
        val control = compose.onNode(hasAnyChild(tab))
        val origin = control.fetchSemanticsNode().boundsInRoot.topLeft
        val start = compose.onNode(tab and isSelected()).fetchSemanticsNode().boundsInRoot.center - origin
        val end = compose.onNode(tab and isNotSelected()).fetchSemanticsNode().boundsInRoot.center - origin
        control.performTouchInput { down(end); cancel() }
        control.performTouchInput { down(start); moveTo(end); cancel() }
        control.performTouchInput { down(0, end); down(1, start); up(1); up(0) }
        compose.runOnIdle {
            assertTrue(switches.isEmpty())
            assertSame(prompt, state.value.reader)
        }
        control.performTouchInput { down(start); moveTo(end); up() }
        compose.runOnIdle {
            assertEquals(listOf(StyleRouteIntent.Switch(prompt, StylePart.EXAMPLES)), switches)
            assertEquals(StylePart.EXAMPLES, state.value.reader?.part)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun focusedArrowTowardExamplesDispatchesOnce() {
        val state = showReader()
        val prompt = requireNotNull(state.value.reader)
        val control = compose.onNode(hasAnyChild(tab))
        val from = compose.onNode(tab and isSelected()).fetchSemanticsNode().boundsInRoot.center.x
        val to = compose.onNode(tab and isNotSelected()).fetchSemanticsNode().boundsInRoot.center.x
        control.requestFocus().assertIsFocused().performKeyInput {
            pressKey(if (to > from) Key.DirectionRight else Key.DirectionLeft)
        }
        compose.runOnIdle {
            assertEquals(listOf(StyleRouteIntent.Switch(prompt, StylePart.EXAMPLES)), switches)
            assertEquals(StylePart.EXAMPLES, state.value.reader?.part)
        }
    }

    @Test fun currentAndEditDoNotResizeOrActivateTheSiblingSlot() {
        val state = mutableStateOf(ready())
        val intents = mutableListOf<StyleRouteIntent>()
        compose.setContent { OpenLessTheme { StyleRoute(state.value, { intents.add(it) }, reserveDockClearance = false) } }
        val body = compose.onNodeWithTag(StyleRouteSemantics.card("id0"))
        val slot = compose.onNodeWithTag(StyleRouteSemantics.use("id0"))
        val before = body.assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val size = slot.assertIsNotEnabled().fetchSemanticsNode().boundsInRoot
        slot.performTouchInput { click() }
        compose.runOnIdle { assertEquals(emptyList<StyleRouteIntent>(), intents); state.value = ready(active = true) }
        assertEquals(before, body.assertIsSelected().fetchSemanticsNode().boundsInRoot)
        assertEquals(size, slot.assertIsNotEnabled().assertIsSelected().fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { state.value = state.value.copy(editMode = true) }
        assertEquals(size, compose.onNodeWithTag(StyleRouteSemantics.remove("id0"))
            .assertIsNotEnabled().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag(StyleRouteSemantics.remove("id1")).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(emptyList<StyleRouteIntent>(), intents) }
    }

    @Test fun pencilCancelEditAndDoneKeepTheActiveCardAndRemoveHiddenActions() {
        val initial = ready(active = true)
        val state = mutableStateOf(initial)
        compose.setContent {
            OpenLessTheme {
                StyleRoute(state.value, { state.value = reduceStyleRoute(state.value, it).state },
                    reserveDockClearance = false, languageTag = "en")
            }
        }
        val edit = compose.onNodeWithTag(StyleRouteSemantics.EDIT)
        val use = compose.onNodeWithTag(StyleRouteSemantics.use("id0"))
        val before = use.assertIsSelected().fetchSemanticsNode().boundsInRoot
        edit.assertContentDescriptionEquals("Edit styles").performTouchInput { down(center); cancel() }
        compose.runOnIdle { assertEquals(initial, state.value) }
        edit.performClick()
        edit.assertContentDescriptionEquals("Done editing")
        compose.onNodeWithTag(StyleRouteSemantics.IMPORT, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(StyleRouteSemantics.use("id0"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("In use", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Use", useUnmergedTree = true).assertDoesNotExist()
        val builtin = compose.onNodeWithTag(StyleRouteSemantics.remove("id0"))
        builtin.assertIsNotEnabled().assertContentDescriptionEquals("标题 0 · Built-in")
        assertEquals(before, builtin.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag(StyleRouteSemantics.remove("id1")).assertIsNotEnabled()
            .assertContentDescriptionEquals("标题 1 · Remove").performTouchInput { click() }
        compose.runOnIdle { assertEquals(initial.copy(editMode = true), state.value) }
        edit.performClick()
        compose.onNodeWithTag(StyleRouteSemantics.IMPORT).assertIsEnabled()
        compose.onNodeWithTag(StyleRouteSemantics.remove("id0"), useUnmergedTree = true).assertDoesNotExist()
        assertEquals(before, use.assertIsSelected().fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(initial, state.value) }
    }

    private fun showImportNotice(content: StyleRouteContent, languageTag: String): StyleRouteState {
        val state = mutableStateOf(StyleRouteState(content = content))
        compose.setContent {
            OpenLessTheme {
                StyleRoute(
                    state.value,
                    { state.value = reduceStyleRoute(state.value, it).state },
                    reserveDockClearance = false,
                    languageTag = languageTag,
                )
            }
        }
        compose.onNodeWithTag(StyleRouteSemantics.IMPORT).performClick()
        compose.waitForIdle()
        return state.value
    }

    @Test fun readyImportNoticeUsesChineseRenderedCopy() {
        val state = showImportNotice(ready(active = true).content, "zh")
        compose.onNodeWithTag(StyleRouteSemantics.NOTICE)
            .assertTextEquals("当前原生切片无法导入风格包；未做任何更改。")
        compose.onNodeWithTag(StyleRouteSemantics.card("id0")).assertIsDisplayed()
        assertEquals("id0", state.activeStyleId)
    }

    @Test fun readyImportNoticeKeepsEnglishSourceCopy() {
        val state = showImportNotice(ready(active = true).content, "en")
        compose.onNodeWithTag(StyleRouteSemantics.NOTICE)
            .assertTextEquals(STYLE_ROUTE_IMPORT_UNAVAILABLE)
        compose.onNodeWithTag(StyleRouteSemantics.card("id0")).assertIsDisplayed()
        assertEquals("id0", state.activeStyleId)
    }

    @Test fun emptyImportNoticeUsesChineseRenderedCopy() {
        val emptyContent = StyleRouteContent.Empty(2)
        val zh = showImportNotice(emptyContent, "zh")
        compose.onNodeWithTag(StyleRouteSemantics.NOTICE)
            .assertTextEquals("当前原生切片无法导入风格包；未做任何更改。")
        compose.onNodeWithTag(StyleRouteSemantics.EMPTY).assertIsDisplayed()
        assertEquals(emptyContent, zh.content)
    }

    @Test fun emptyImportNoticeKeepsEnglishSourceCopy() {
        val emptyContent = StyleRouteContent.Empty(2)
        val en = showImportNotice(emptyContent, "en")
        compose.onNodeWithTag(StyleRouteSemantics.NOTICE)
            .assertTextEquals(STYLE_ROUTE_IMPORT_UNAVAILABLE)
        compose.onNodeWithTag(StyleRouteSemantics.EMPTY).assertIsDisplayed()
        assertEquals(emptyContent, en.content)
    }

    @Test fun cancelledPressDoesNotOpenAndClosingKeepsTheScrolledSource() {
        val state = mutableStateOf(ready())
        compose.setContent {
            OpenLessTheme {
                StyleRoute(state.value, { state.value = reduceStyleRoute(state.value, it).state },
                    reserveDockClearance = false)
            }
        }
        val list = compose.onNodeWithTag(StyleRouteSemantics.LIST)
        list.performScrollToIndex(18)
        list.performTouchInput { swipe(center, center.copy(y = center.y - 35f), durationMillis = 600) }
        val source = compose.onNodeWithTag(StyleRouteSemantics.card("id16"))
        val before = source.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        source.performTouchInput { down(center); cancel() }
        compose.runOnIdle { assertNull(state.value.detail) }
        source.performClick()
        compose.onNodeWithTag(StyleRouteSemantics.COPY).assertIsEnabled()
        compose.onNodeWithTag(StyleRouteSemantics.CLOSE).performClick()
        assertEquals(before, source.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertNull(state.value.reader) }
    }
}
