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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ui.feice.mochi.R
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSearchBar as PinnedMochiSearchBar
import ui.feice.mochi.basic.MochiSegmentSelectionSource
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiStepSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.haptic.MochiHapticScope
import ui.feice.mochi.haptic.MochiHapticSpec
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.MochiSwipeRowState
import ui.feice.mochi.list.rememberMochiSwipeRowState
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.MochiHapticProfile
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
// Internal (not private) so the adapter's other control owners (FabControls) reuse the
// same gate instead of growing a second release observer.
internal class ReleaseGate(val backTouchSlop: Float? = null) {
    var allowed = true // No pointer: leave the fork's accessibility action available.
}

internal data class ObserveRelease(val gate: ReleaseGate) : ModifierNodeElement<ReleaseObserver>() {
    override fun create() = ReleaseObserver(gate)
    override fun update(node: ReleaseObserver) { node.gate = gate }
}

internal class ReleaseObserver(var gate: ReleaseGate) : Modifier.Node(), PointerInputModifierNode {
    private var owner: PointerId? = null
    private var origin = Offset.Zero
    private var yielded = false

    override fun interceptOutOfBoundsChildEvents() = true // Include the fork's expanded touch target.

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass == PointerEventPass.Initial && owner == null) {
            val down = pointerEvent.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return
            owner = down.id
            origin = down.position
        }
        val change = pointerEvent.changes.firstOrNull { it.id == owner } ?: return
        if (pass == PointerEventPass.Initial) {
            // Back consumes even tiny moves in Main. Latch excursions in Initial instead:
            // neither reversing nor the page translating under the finger re-arms a tap.
            val slop = gate.backTouchSlop
            if (slop != null && (change.isConsumed || pointerEvent.changes.size != 1 ||
                    (change.position - origin).getDistance() > slop ||
                    (!change.pressed && pointerEvent.type != PointerEventType.Release))) yielded = true
            gate.allowed = !yielded && change.changedToUp()
        } else if (pass == PointerEventPass.Final) {
            if (!change.pressed) reset()
            else if (gate.backTouchSlop == null && change.previousPressed && change.isConsumed) yielded = true
        }
    }

    // HitPathTracker cancels children FIRST. During the fork's synthetic Main
    // release we are still closed: no real up tunneled through this ancestor.
    override fun onCancelPointerInput() = reset()
    override fun onDetach() = reset()

    private fun reset() {
        owner = null
        origin = Offset.Zero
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

/** OpenLess-owned boundary over the pinned fork's liquid search bar. */
@Composable
fun MochiLiquidSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    placeholder: String,
    cancelText: String? = null,
    height: Dp,
    collapseToIcon: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = placeholder,
) {
    PinnedMochiSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        collapseToIcon = collapseToIcon,
        placeholder = placeholder,
        cancelText = cancelText ?: stringResource(R.string.mochi_cancel),
        height = height,
        enabled = enabled,
        editorModifier = Modifier.semantics {
            this.contentDescription = contentDescription
            if (!enabled) disabled()
        },
        modifier = modifier,
    )
}

/** OpenLess-owned boundary over the pinned fork's non-liquid search bar. */
@Composable
fun MochiSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    height: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String = placeholder,
) {
    PinnedMochiSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = placeholder,
        height = height,
        enabled = enabled,
        editorModifier = Modifier.semantics {
            this.contentDescription = contentDescription
            if (!enabled) disabled()
        },
        modifier = modifier,
    )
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
    val slop = LocalViewConfiguration.current.touchSlop
    val gate = remember(slop) { ReleaseGate(backTouchSlop = slop) }
    val feedback = MochiTheme.feedback
    MochiHapticScope(MochiHapticSpec.Off) {
        MochiBackButton(
            modifier = modifier.then(ObserveRelease(gate)),
            onClick = {
                if (gate.allowed) {
                    feedback.tap()
                    onClick()
                }
            },
        )
    }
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

// The fork owns touch and semantic actions. Consume both halves of a hardware
// activation here so a nested switch cannot also activate its editable row.
@Composable
private fun Modifier.controlKeys(
    enabled: Boolean,
    value: Any,
    horizontal: Boolean = false,
    activate: (Key) -> Unit,
): Modifier {
    var focused by remember(enabled) { mutableStateOf(false) }
    var armed by remember(enabled, value) { mutableStateOf<Key?>(null) }
    return onFocusChanged {
        focused = it.isFocused
        if (!focused) armed = null
    }.onKeyEvent { event ->
        if (!enabled || !focused) return@onKeyEvent false
        val handled = when (event.key) {
            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> true
            Key.DirectionLeft, Key.DirectionRight -> horizontal
            else -> false
        }
        val native = event.nativeKeyEvent
        when {
            !handled || native.isCanceled -> armed = null
            event.type == KeyEventType.KeyDown && native.repeatCount == 0 -> armed = event.key
            event.type == KeyEventType.KeyUp -> {
                val commit = armed == event.key && native.repeatCount == 0
                armed = null
                if (commit) activate(event.key)
            }
        }
        handled
    }.focusable(enabled = enabled)
}

// Only the fork recognizes gestures. Its two vocabulary controls synchronously
// call the same function from child Main and from their accessibility actions.
internal class VocabularyActivation(private val segmented: Boolean = false) {
    private var observer: Observer? = null
    val modifier: Modifier = Watch(this).motionEventSpy { event ->
        // Compose filters changes by hit path. Also reject a second finger on
        // a different target, even if only one change reached this control.
        if (event.pointerCount != 1) observer?.reject()
    }

    fun dispatch(action: () -> Unit) { observer?.dispatch(action) }

    private data class Watch(val activation: VocabularyActivation) : ModifierNodeElement<Observer>() {
        override fun create() = Observer(activation)
        override fun update(node: Observer) = node.bind(activation)
    }

    private class Observer(private var binding: VocabularyActivation) : Modifier.Node(), PointerInputModifierNode {
        private var tracking = false
        private var owner: PointerId? = null
        private var delivering = false
        private var release = false
        private var consumedInMain = false
        private var thumbDownOnly = false
        private var unframed: Job? = null

        override fun interceptOutOfBoundsChildEvents() = true
        override fun onAttach() { binding.observer = this }
        override fun onDetach() {
            binding.observer = null
            onCancelPointerInput()
        }

        fun bind(next: VocabularyActivation) {
            binding.observer = null
            onCancelPointerInput()
            binding = next
            if (isAttached) next.observer = this
        }

        fun reject() {
            owner = null
            release = false
            thumbDownOnly = false
        }

        override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
            val change = pointerEvent.changes.singleOrNull()
            when (pass) {
                PointerEventPass.Initial -> {
                    // A new real event proves any preceding unframed callback
                    // was not part of this event's synchronous cancellation.
                    unframed = null
                    delivering = true
                    if (!tracking && change?.changedToDown() == true) owner = change.id
                    if (pointerEvent.changes.any { it.pressed }) tracking = true
                    if (change == null || change.id != owner || change.isConsumed) reject()
                    release = owner != null && change?.changedToUp() == true
                }
                PointerEventPass.Main -> {
                    // After the fork, before ancestors. Only the thumb consumes
                    // a fresh segment down. Invalidate that proof on any move.
                    consumedInMain = change?.isConsumed == true
                    thumbDownOnly = binding.segmented && owner != null && consumedInMain &&
                        change?.changedToDownIgnoreConsumed() == true
                    delivering = false
                    release = false
                }
                PointerEventPass.Final -> {
                    // Newly consumed here includes a parent taking a non-thumb down.
                    if (!consumedInMain && change?.isConsumed == true) reject()
                    if (pointerEvent.changes.none { it.pressed }) {
                        tracking = false
                        reject()
                    }
                }
            }
        }

        fun dispatch(action: () -> Unit) {
            if (delivering) {
                if (!release) return
                release = false
                action()
            } else if (!tracking || thumbDownOnly) {
                // Without a move, the pinned thumb release targets current and
                // never calls onSelect, even on synthetic up. An out-of-pass
                // callback here is semantic. ButtonCore has no such guarantee.
                action()
            } else {
                // No real Initial: either an independent accessibility click or
                // the child's synthetic release. HitPathTracker cancels children
                // first, then us, synchronously. Never use Main.immediate here.
                val source = binding
                unframed = coroutineScope.launch(Dispatchers.Main) {
                    if (source.observer === this@Observer) action()
                }
            }
        }

        override fun onCancelPointerInput() {
            unframed?.cancel()
            unframed = null
            tracking = false
            delivering = false
            reject()
        }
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
    chinese: Boolean = false,
    onSelect: (Int) -> Unit,
    onSelectWithSource: ((Int, MochiSegmentSelectionSource) -> Unit)? = null,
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
    // Keyboard activation is a non-touch selection: it reports Semantics so a
    // source-aware caller admits it without the touch-release gate. Without a
    // sourced callback it falls back to the plain onSelect contract.
    val sourcedSelect: (Int, MochiSegmentSelectionSource) -> Unit = { index, source ->
        val sourced = onSelectWithSource
        if (sourced != null) sourced(index, source) else onSelect(index)
    }
    // Vocabulary filter presses: Touch selections pass the activation guard,
    // which rejects canceled/synthetic releases; Semantics selections are
    // independent activations and bypass it (candidate semantics preserved on
    // the sourced contract).
    val vocabActivation = remember(enabled, labels.size) { VocabularyActivation(segmented = true) }
    val vocabSourcedSelect: (Int, MochiSegmentSelectionSource) -> Unit = { index, source ->
        if (source == MochiSegmentSelectionSource.Touch) {
            vocabActivation.dispatch { sourcedSelect(index, source) }
        } else {
            sourcedSelect(index, source)
        }
    }
    MochiSegmentedControl(
        selectedIndex = clampedSelected,
        onSelect = onSelect,
        onSelectWithSource = vocabSourcedSelect,
        items = labels.toImmutableList(),
        modifier = modifier
            .then(
                OpenLessSegmentedFocusAction(
                    enabled = enabled,
                    itemCount = labels.size,
                    candidate = candidate,
                    resetIndex = clampedSelected,
                    onCandidate = { candidate = it },
                    onActivate = { sourcedSelect(it, MochiSegmentSelectionSource.Semantics) },
                ),
            )
            .then(candidateSemantics)
            .then(semanticsModifier)
            .then(vocabActivation.modifier),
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

/** P12 keeps the editor mounted at rest. The fork owns focus, clear, cancel and all pointer input. */
@Composable
fun TranslationSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    placeholder: String,
    cancelText: String,
    height: Dp,
    modifier: Modifier,
) {
    PinnedMochiSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        collapseToIcon = false,
        placeholder = placeholder,
        cancelText = cancelText,
        height = height,
        modifier = modifier,
    )
}

/**
 * OpenLess-owned boundary over the pinned fork's real swipe row. The fork owns the drag,
 * snap state machine and one-open-row grouping; this adapter resolves the destructive action's
 * colors, glyph and label, and forwards the fork-owned state handle and settled open callback.
 * No second pointer/click handler is installed.
 */
typealias OpenLessSwipeRowState = MochiSwipeRowState

@Composable
fun rememberOpenLessSwipeRowState(): OpenLessSwipeRowState = rememberMochiSwipeRowState()

@Composable
fun OpenLessSwipeRow(
    title: String,
    rowId: String = "",
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    deleteEnabled: Boolean = true,
    deleteLabel: String? = null,
    semanticsModifier: Modifier = Modifier,
    fullSwipe: Boolean = true,
    onDelete: (() -> Unit)? = null,
    state: OpenLessSwipeRowState = rememberOpenLessSwipeRowState(),
    onOpenChanged: ((Boolean) -> Unit)? = null,
) {
    val scheme = MochiTheme.colorScheme
    val action = if (deleteEnabled && onDelete != null) {
        MochiSwipeAction(
            label = deleteLabel?.takeIf { it.isNotBlank() } ?: "Delete",
            color = scheme.error,
            contentColor = scheme.onError,
            removesRow = false,
            icon = { tint ->
                MochiLucideIcon(name = "trash", tint = tint, size = 18.dp, contentDescription = null)
            },
            onClick = onDelete,
        )
    } else {
        null
    }
    key(rowId) {
        MochiSwipeRow(
            actions = listOfNotNull(action),
            modifier = modifier.then(semanticsModifier),
            fullSwipe = fullSwipe,
            state = state,
            onOpenChanged = onOpenChanged,
            hapticProfile = MochiHapticProfile.Inherit,
        ) {
            OpenLessListRow(
                title = title,
                subtitle = subtitle,
                enabled = enabled,
            )
        }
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
    val change: (Boolean) -> Unit = { if (enabled && it != checked) onCheckedChange(it) }
    MochiSwitch(
        checked = checked,
        onCheckedChange = change,
        modifier = modifier.controlKeys(enabled, checked) { change(!checked) },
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
    onTextTransition: ((String) -> Unit)? = null,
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
        onTextTransition = onTextTransition,
    )
}
