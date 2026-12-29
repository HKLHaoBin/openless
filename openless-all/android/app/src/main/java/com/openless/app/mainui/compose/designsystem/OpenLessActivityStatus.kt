package com.openless.app.mainui.compose.designsystem

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.mochi.ActivityIndicator
import com.openless.app.mainui.compose.designsystem.mochi.OverlayChoice
import com.openless.app.mainui.compose.designsystem.mochi.OverlayDropdown

/** Bare indeterminate progress indicator exposed through the design-system root facade. */
@Composable
internal fun OpenLessActivityIndicator(modifier: Modifier = Modifier, size: Dp, color: Color) {
    ActivityIndicator(modifier, size = size, color = color)
}

/** P13's fixed trailing slot never takes input or changes the row width during the fade. */
@Composable
internal fun OpenLessVoiceCheck(isSelected: Boolean) {
    val tokens = OpenLessTheme.tokens
    val target = if (isSelected) 1f else 0f
    val fade = animateFloatAsState(target, tween(160, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f)), label = "voice-fade")
    val pop = animateFloatAsState(target, tween(280, easing = CubicBezierEasing(0.2f, 1.45f, 0.35f, 1f)), label = "voice-pop")
    Box(Modifier.graphicsLayer {
        alpha = if (tokens.motion.reduced) target else fade.value
        val progress = if (tokens.motion.reduced) target else pop.value
        scaleX = 0.4f + 0.6f * progress
        scaleY = scaleX
    }) {
        OpenLessFixedGlyph("check", 18.dp, tokens.colors.accent)
    }
}

/** The fork owns the anchor press, slide, window portal, outside dismissal and Back.
 * The list row is only button content; actionTarget adds keyboard activation, not touch. */
@Composable
internal fun OpenLessCaptureDropdown(
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    expanded: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onExpandedChange: (Boolean) -> Unit,
    onChoice: (Int) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val focus = remember { FocusRequester() }
    var cursor by remember(expanded, selectedIndex) { mutableIntStateOf(selectedIndex) }
    var finished by remember(expanded) { mutableStateOf(false) }
    fun change(open: Boolean) {
        if (!enabled || finished || open == expanded) return
        if (!open) finished = true
        onExpandedChange(open)
    }
    fun choose(index: Int) {
        if (!enabled || !expanded || finished || index !in labels.indices) return
        // MenuEngine requests close after onItemClick. The typed selection already closed it.
        finished = true
        onChoice(index)
    }
    val anchor = modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { event ->
        if (!expanded || !enabled) return@onPreviewKeyEvent false
        val step = when (event.key) {
            Key.DirectionUp, Key.DirectionLeft -> -1
            Key.DirectionDown, Key.DirectionRight -> 1
            Key.Tab -> if (event.isShiftPressed) -1 else 1
            Key.Escape -> {
                if (event.type == KeyEventType.KeyDown) change(false)
                return@onPreviewKeyEvent true
            }
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) cursor = (cursor + step + labels.size) % labels.size
        true
    }.actionTarget(
        OpenLessComponentState(enabled = enabled, stateDescription = labels[cursor]),
        title, tokens.shapes.control,
    ) { if (expanded) choose(cursor) else change(true) }
    OverlayDropdown(
        expanded = expanded,
        enabled = enabled,
        choices = labels.map { OverlayChoice(it, enabled = true, destructive = false) },
        highlighted = cursor,
        surface = tokens.colors.surfaceElevated,
        ink = tokens.colors.contentPrimary,
        danger = tokens.colors.error,
        width = 212.dp,
        modifier = anchor,
        onExpandedChange = ::change,
        onChoice = ::choose,
    ) {
        OpenLessListRow(
            title = title,
            modifier = Modifier.clearAndSetSemantics {},
            enabled = enabled,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(labels[selectedIndex], style = tokens.typography.footnote.copy(color = tokens.colors.accent))
                    OpenLessFixedGlyph("chevron-down", 14.dp, tokens.colors.accent)
                }
            },
        )
    }
    LaunchedEffect(expanded, enabled) {
        if (expanded && enabled) focus.requestFocus()
    }
}

/** One announcement for the visible label and indeterminate progress, never a second action. */
@Composable
internal fun OpenLessActivityStatus(label: String, modifier: Modifier = Modifier) {
    val tokens = OpenLessTheme.tokens
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActivityIndicator(Modifier, size = tokens.spacing.progress, color = tokens.colors.accent)
        BasicText(label, style = tokens.typography.body)
    }
}
