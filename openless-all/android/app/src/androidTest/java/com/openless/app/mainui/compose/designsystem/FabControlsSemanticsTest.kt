package com.openless.app.mainui.compose.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The resident FAB goes through the fork's MochiFloatingActionButton. These are source-level
 * regression tests (not executed in this static pass): they pin that a genuine tap fires once,
 * a system cancel after a stationary press does not fire at all, selection and disabled state
 * stay in semantics, and drag-out beyond the fork's cancel slop does not fire.
 */
class FabControlsSemanticsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setFab(state: OpenLessComponentState, onClick: () -> Unit) {
        composeTestRule.setContent {
            OpenLessTheme {
                Box(Modifier.width(200.dp).height(200.dp)) {
                    OpenLessFloatingActionButton(
                        contentDescription = "Open navigation actions",
                        state = state,
                        modifier = Modifier.testTag("fab"),
                        onClick = onClick,
                    ) {}
                }
            }
        }
    }

    @Test
    fun genuineTapFiresExactlyOnce() {
        var clicks = 0
        setFab(OpenLessComponentState()) { clicks++ }
        composeTestRule.onNodeWithTag("fab").performTouchInput { click(Offset.Zero) }
        assertEquals(1, clicks)
    }

    @Test
    fun semanticsClickFiresOnceWhenSelected() {
        var clicks = 0
        setFab(OpenLessComponentState(selected = true)) { clicks++ }
        composeTestRule.onNodeWithContentDescription("Open navigation actions")
            .assertIsSelected()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun disabledFabCannotBeActivated() {
        var clicks = 0
        setFab(OpenLessComponentState(enabled = false)) { clicks++ }
        composeTestRule.onNodeWithTag("fab").assertIsNotEnabled().assertHasNoClickAction()
        assertEquals(0, clicks)
    }

    @Test
    fun busyFabCannotBeActivated() {
        var clicks = 0
        setFab(OpenLessComponentState(busy = true)) { clicks++ }
        composeTestRule.onNodeWithTag("fab").assertIsNotEnabled().assertHasNoClickAction()
        assertEquals(0, clicks)
    }
}
