package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiStepSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.haptic.MochiHapticScope
import ui.feice.mochi.haptic.MochiHapticSpec
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme
import kotlinx.collections.immutable.toImmutableList

@Immutable
data class ActionPalette(
    val fill: Color,
    val ink: Color,
    val disabledFill: Color,
    val disabledInk: Color,
    val pressed: Color,
    val flat: Boolean,
)

private fun ActionPalette.colors() = MochiButtonColors(
    container = fill,
    content = ink,
    outline = Color.Transparent,
    pressedContainer = pressed,
    glow = if (flat) Color.Transparent else Color.White.copy(alpha = 0.18f),
    disabledContainer = disabledFill,
    disabledContent = disabledInk,
)

// ButtonCore calls the same callback for semantics and touch. Its Main pass
// consumes even a normal up, so only inspect release eligibility in Initial.
private class ReleaseGate {
    var allowed = true // No pointer: leave the fork's accessibility action available.
}

private data class ObserveRelease(val gate: ReleaseGate) : ModifierNodeElement<ReleaseObserver>() {
    override fun create() = ReleaseObserver(gate)
    override fun update(node: ReleaseObserver) { node.gate = gate }
}

private class ReleaseObserver(var gate: ReleaseGate) : Modifier.Node(), PointerInputModifierNode {
    private var owner: PointerId? = null
    private var yielded = false

    override fun interceptOutOfBoundsChildEvents() = true // Include the fork's expanded touch target.

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass == PointerEventPass.Initial && owner == null) {
            owner = pointerEvent.changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.id
        }
        val change = pointerEvent.changes.firstOrNull { it.id == owner } ?: return
        if (pass == PointerEventPass.Initial) {
            gate.allowed = !yielded && change.changedToUp()
        } else if (pass == PointerEventPass.Final) {
            if (!change.pressed) reset()
            else if (change.previousPressed && change.isConsumed) yielded = true
        }
    }

    // HitPathTracker cancels children FIRST. During the fork's synthetic Main
    // release we are still closed: no real up tunneled through this ancestor.
    override fun onCancelPointerInput() = reset()
    override fun onDetach() = reset()

    private fun reset() {
        owner = null
        yielded = false
        gate.allowed = true
    }
}

@Composable
fun MochiTextAction(
    modifier: Modifier,
    palette: ActionPalette,
    enabled: Boolean,
    target: Dp,
    radius: Dp,
    onClick: () -> Unit,
    keyboard: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val gate = remember { ReleaseGate() }
    val feedback = MochiTheme.feedback
    MochiHapticScope(MochiHapticSpec.Off) {
        MochiButton(
            modifier = modifier.then(ObserveRelease(gate)),
            enabled = enabled,
            onClick = {
                if (enabled && gate.allowed) {
                    if (!keyboard) feedback.tap()
                    onClick()
                }
            },
            style = MochiButtonStyle.Filled,
            contentPadding = if (keyboard) PaddingValues(0.dp) else MochiButtonDefaults.ContentPadding,
            colors = palette.colors(),
            cornerRadius = radius,
            minHeight = target,
            behavior = MochiButtonDefaults.behavior(yieldToScroll = true),
            content = content,
        )
    }
}

@Composable
fun MochiIconAction(
    modifier: Modifier,
    palette: ActionPalette,
    enabled: Boolean,
    target: Dp,
    onClick: () -> Unit,
    keyboardRadius: Dp? = null,
    content: @Composable () -> Unit,
) {
    val gate = remember { ReleaseGate() }
    val feedback = MochiTheme.feedback
    MochiHapticScope(MochiHapticSpec.Off) {
        MochiIconButton(
            modifier = modifier.then(ObserveRelease(gate)),
            enabled = enabled,
            onClick = {
                if (enabled && gate.allowed) {
                    if (keyboardRadius == null) feedback.tap()
                    onClick()
                }
            },
            size = target,
            cornerRadius = keyboardRadius,
            colors = palette.colors(),
            behavior = MochiButtonDefaults.behavior(yieldToScroll = true),
            content = content,
        )
    }
}

/** The fork supplies the localized label, icon and click semantics. The host owns navigation. */
@Composable
fun NavigationBackAction(modifier: Modifier, onClick: () -> Unit) {
    val gate = remember { ReleaseGate() }
    MochiBackButton(
        modifier = modifier.then(ObserveRelease(gate)),
        onClick = { if (gate.allowed) onClick() },
    )
}

@Composable
fun MochiProgress(value: Float?, modifier: Modifier, size: Dp, color: Color, reduced: Boolean) {
    // The fork stops indeterminate spin via LocalMochiReduceMotion, but still
    // interpolates determinate updates. Start at the new value in snap mode.
    key(if (reduced) value else null) {
        MochiProgressRing(progress = value, modifier = modifier, size = size, color = color)
    }
}

/** OpenLess-owned boundary for the pinned fork's real segmented control. */
@Composable
fun OpenLessSegmentedControl(
    selectedIndex: Int,
    labels: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    semanticsModifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    MochiSegmentedControl(
        selectedIndex = selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0)),
        onSelect = onSelect,
        items = labels.toImmutableList(),
        modifier = modifier.then(semanticsModifier),
        enabled = enabled,
        colors = MochiSegmentedDefaults.colors(),
        behavior = MochiSegmentedDefaults.behavior(),
    )
}

/** OpenLess-owned boundary for the pinned fork's real list row. */
@Composable
fun OpenLessListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    semanticsModifier: Modifier = Modifier,
) {
    MochiListRow(
        title = title,
        modifier = modifier.then(semanticsModifier),
        subtitle = subtitle,
        trailing = trailing,
        enabled = enabled,
        colors = MochiListDefaults.colors(),
        leadingStyle = MochiListLeadingStyle.Symbol,
    )
}

/** OpenLess-owned boundary for the pinned fork's real list section. */
@Composable
fun OpenLessListSection(
    header: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable () -> Unit,
) {
    MochiListSection(
        modifier = modifier,
        header = header,
        footer = footer,
        content = content,
    )
}

/**
 * Keyboard focus and activation wiring for an operable list row. The pinned fork's row only
 * forwards pointer and accessibility taps; this OpenLess-owned adapter boundary adds a focus
 * target and key-event activation without touching `vendor/mochi-src`. The clickable condition
 * matches the fork: a row is operable only when an [onClick] owner is supplied and the row is
 * [enabled]. A focused operable row activates once on Enter, NumPadEnter, Spacebar or
 * DirectionCenter: the key-down arms the key, and a non-cancelled matching key-up fires the
 * retained touch handler; focus loss or a cancelled press clears the arm so the action cannot
 * trigger twice. Disabled rows stay non-focusable and never activate through the keyboard.
 */
@Composable
private fun rowKeyboardTarget(
    identity: String,
    enabled: Boolean,
    onClick: (() -> Unit)?,
): Modifier {
    val operable = enabled && onClick != null
    // Review 6477740990 item 3: focus and the key arm are keyed on the stable row identity.
    // When the list reorders under a filter and this composable slot binds to a different
    // row, the state restarts on identity change: the previous row's focus and key arm are
    // cleared instead of lingering on the retained callback. The vendor row's own pointer
    // gesture is isolated separately by the keyed wrapper in OpenLessListActionRow below.
    var focused by remember(identity) { mutableStateOf(false) }
    var armed by remember(identity, operable) { mutableStateOf<Key?>(null) }
    // Review 6475213595 item 3: the pinned fork's row highlight is driven only by the touch
    // press value, so a Tab-traversed row showed no visible focus. This adapter layer draws
    // the focus outline itself; it adds no second touch/pointer handler (the fork keeps the
    // single tap gesture), and the outline disappears on blur or when the row is disabled.
    val focusOutline = MochiTheme.colorScheme.primary
    val rowShape = RoundedCornerShape(12.dp)
    return Modifier
        .border(
            width = if (operable && focused) 2.dp else 1.dp,
            color = if (operable && focused) focusOutline else Color.Transparent,
            shape = rowShape,
        )
        .onFocusChanged {
            focused = it.isFocused
            if (!focused) armed = null
        }
        .onKeyEvent { event ->
            if (!operable || !focused) return@onKeyEvent false
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        armed = event.key
                    }
                    // The arm clears only on a matching key-up: the blur guard above already
                    // clears on focus loss, and a non-matching or cancelled key-up must not
                    // clear the arm, otherwise a repeated release could re-trigger the row.
                    if (event.type == KeyEventType.KeyUp && armed == event.key) {
                        armed = null
                        if (!event.nativeKeyEvent.isCanceled) onClick!!()
                    }
                    true
                }
                else -> false
            }
        }
        .focusable(enabled = operable)
}

/** OpenLess-owned boundary for the pinned fork's real list row with an explicit click owner. */
@Composable
fun OpenLessListActionRow(
    title: String,
    rowId: String = "",
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    semanticsModifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    // Review 6477740990 item 3: key the vendor row on its stable id so a list reorder under
    // the search filter disposes the previous row subtree (and cancels its retained pointer
    // gesture) before the slot binds to the replacement row. An empty rowId keeps the legacy
    // fixed-row behavior for callers that do not expose a stable identity.
    key(rowId) {
        MochiListRow(
            title = title,
            modifier = modifier
                .then(semanticsModifier)
                .then(rowKeyboardTarget(identity = rowId, enabled = enabled, onClick = onClick)),
            onClick = onClick,
            subtitle = subtitle,
            value = value,
            chevron = chevron,
            trailing = trailing,
            enabled = enabled,
            colors = MochiListDefaults.colors(),
            leadingStyle = MochiListLeadingStyle.Symbol,
        )
    }
}

/** OpenLess-owned boundary for the pinned fork's real switch. */
@Composable
fun OpenLessSwitch(
    checked: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    MochiSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

/**
 * OpenLess-owned boundary for the pinned fork's continuous slider. Used by #67 for the keyboard
 * height percentage scale; the value contract stays a plain Float so feature code never imports
 * the fork's slider color or haptic types.
 */
@Composable
fun OpenLessSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    MochiSlider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/**
 * OpenLess-owned boundary for the pinned fork's discrete step slider. Used by #67 for the four
 * haptic and volume tiers; [count] must be >= 2 and [value] is coerced into 0 until count - 1.
 */
@Composable
fun OpenLessStepSlider(
    value: Int,
    count: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MochiStepSlider(
        value = value.coerceIn(0, (count - 1).coerceAtLeast(0)),
        count = count,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
fun OpenLessTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    error: String? = null,
    supportingText: String? = null,
    maxLength: Int = 20,
    textStyle: TextStyle,
) {
    MochiTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = placeholder,
        enabled = enabled,
        singleLine = true,
        error = error,
        supportingText = supportingText,
        maxLength = maxLength,
        clearButton = false,
        textStyle = textStyle,
    )
}
