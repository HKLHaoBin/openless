package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.haptic.MochiHapticScope
import ui.feice.mochi.haptic.MochiHapticSpec
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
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

/**
 * App-level focus and keyboard action for the pinned fork's segmented control and
 * list row. The fork widgets expose pointer and semantics actions but no focus or key
 * handling, so Tab and arrow/Enter/Space selection does not mirror the theme buttons.
 * This adapter layer adds focusable + key handling only; it does not install a second
 * touch/pointer handler. A matching key-up fires the activation once; focus loss,
 * canceled key-up, or a disabled row do not trigger it.
 */
@Composable
private fun OpenLessKeyboardFocusAction(
    enabled: Boolean,
    onActivate: () -> Unit,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    var armedKey by remember(enabled) { mutableStateOf<Key?>(null) }
    return Modifier
        .onFocusChanged {
            focused = it.isFocused
            if (!focused) armedKey = null
        }
        .onKeyEvent { event ->
            if (!enabled || !focused) return@onKeyEvent false
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        armedKey = event.key
                    }
                    if (event.type == KeyEventType.KeyUp && armedKey == event.key) {
                        armedKey = null
                        if (!event.nativeKeyEvent.isCanceled) onActivate()
                    }
                    true
                }
                else -> false
            }
        }
        .focusable(enabled = enabled)
}

/**
 * Focus/key handling for the segmented control. The fork exposes per-segment
 * click semantics but no per-segment focus, so the adapter keeps one focusable
 * host: arrow keys move the keyboard candidate between segments, and a matching
 * Enter/Space key-up activates that candidate. Touch selection stays owned by
 * the fork widget; this modifier installs no second pointer handler. Focus loss,
 * a canceled key-up, or a disabled control never fire activation.
 */
@Composable
private fun OpenLessSegmentedFocusAction(
    enabled: Boolean,
    itemCount: Int,
    candidate: Int,
    resetIndex: Int,
    onCandidate: (Int) -> Unit,
    onActivate: (Int) -> Unit,
): Modifier {
    var focused by remember { mutableStateOf(false) }
    // The armed key and target are invalidated whenever the applied selection
    // changes externally (touch or accessibility): a late key-up must not submit
    // the segment the press started on after a newer selection replaced it.
    var armedKey by remember(enabled, resetIndex) { mutableStateOf<Key?>(null) }
    // The target captured when Enter/Space was pressed. Arrow keys only move the
    // visible candidate; they must not change the item a matching key-up activates.
    var armedTarget by remember(enabled, resetIndex) { mutableStateOf<Int?>(null) }
    val lastIndex = (itemCount - 1).coerceAtLeast(0)
    // The pinned fork lays segments out RTL-reversed (index 0 on the right), so the
    // arrow-key step follows the active layout direction instead of a fixed index
    // sign. The keyboard candidate still drives the Enter/Space activation below.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return Modifier
        .onFocusChanged {
            focused = it.isFocused
            if (!focused) {
                armedKey = null
                armedTarget = null
                onCandidate(resetIndex.coerceIn(0, lastIndex))
            }
        }
        .onKeyEvent { event ->
            if (!enabled || !focused) return@onKeyEvent false
            when (event.key) {
                Key.DirectionLeft, Key.DirectionRight -> {
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent true
                    val step = if (event.key == Key.DirectionRight) 1 else -1
                    val delta = if (rtl) -step else step
                    // A candidate change revokes the confirmation armed on the previous
                    // target: releasing Enter must submit the item the user actually
                    // confirmed, not the one under the original press.
                    armedKey = null
                    armedTarget = null
                    onCandidate((candidate + delta).coerceIn(0, lastIndex))
                    true
                }
                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        armedKey = event.key
                        armedTarget = candidate
                    }
                    if (event.type == KeyEventType.KeyUp && armedKey == event.key) {
                        val target = armedTarget
                        armedKey = null
                        armedTarget = null
                        if (!event.nativeKeyEvent.isCanceled && target != null) onActivate(target)
                    }
                    true
                }
                else -> false
            }
        }
        .focusable(enabled = enabled)
}

/** OpenLess-owned boundary for the pinned fork's real segmented control. */
@Composable
fun OpenLessSegmentedControl(
    selectedIndex: Int,
    labels: List<String>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    semanticsModifier: Modifier = Modifier,
    chinese: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val lastIndex = (labels.size - 1).coerceAtLeast(0)
    val clampedSelected = selectedIndex.coerceIn(0, lastIndex)
    var candidate by remember(clampedSelected, labels.size) { mutableStateOf(clampedSelected) }
    // The keyboard candidate is an unselected preview, not the committed item:
    // the host exposes its label separately for assistive technology without
    // marking the segment selected, and the fork keeps the selected styling honest.
    // The preview label and its localized hint never replace the committed selection
    // until activation confirms the candidate. The prefix follows the host-provided
    // effective app language instead of the system Locale, which can differ after an
    // in-session language switch; the host already resolves this flag from the preview.
    val candidateLabel = labels.getOrNull(candidate)
    val candidatePrefix = if (chinese) "候选：" else "Candidate: "
    val candidateSemantics = if (candidate != clampedSelected && candidateLabel != null) {
        Modifier.semantics { contentDescription = "$candidatePrefix$candidateLabel" }
    } else {
        Modifier
    }
    MochiSegmentedControl(
        selectedIndex = clampedSelected,
        onSelect = onSelect,
        items = labels.toImmutableList(),
        modifier = modifier
            .then(
                OpenLessSegmentedFocusAction(
                    enabled = enabled,
                    itemCount = labels.size,
                    candidate = candidate,
                    resetIndex = clampedSelected,
                    onCandidate = { candidate = it },
                    onActivate = onSelect,
                ),
            )
            .then(candidateSemantics)
            .then(semanticsModifier),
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
    onClick: (() -> Unit)? = null,
    chevron: Boolean = false,
    semanticsModifier: Modifier = Modifier,
) {
    MochiListRow(
        title = title,
        modifier = modifier
            .then(OpenLessKeyboardFocusAction(enabled && onClick != null) { onClick?.invoke() })
            .then(semanticsModifier),
        subtitle = subtitle,
        trailing = trailing,
        enabled = enabled,
        onClick = onClick,
        chevron = chevron,
        colors = MochiListDefaults.colors(),
        leadingStyle = MochiListLeadingStyle.Symbol,
    )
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
