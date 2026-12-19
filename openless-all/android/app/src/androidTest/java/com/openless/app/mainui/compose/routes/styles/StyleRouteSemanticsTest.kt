package com.openless.app.mainui.compose.routes.styles

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
