package com.openless.app.mainui.compose.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openless.app.mainui.compose.designsystem.mochi.StyleListCard
import com.openless.app.mainui.compose.designsystem.mochi.StyleStatusPill

internal val styleCardGap = 12.dp

@Composable
internal fun OpenLessStyleSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = OpenLessTheme.tokens.colors
    StyleListCard(modifier.fillMaxWidth(), if (colors.isDark) colors.surface else colors.surfaceElevated, content)
}

@Composable
internal fun OpenLessStyleTile(detail: Boolean = false) {
    val t = OpenLessTheme.tokens
    Box(Modifier.size(36.dp).background(t.colors.accentContainer, t.shapes.iconTile), Alignment.Center) {
        OpenLessGlyph("sparkles", if (detail) 20.dp else 18.dp, t.colors.onAccentContainer)
    }
}

/** The card is passive. Only its leading body opens the reader. The trailing
 * status is a sibling, never a nested click inside a larger click target. */
@Composable
internal fun OpenLessStyleCard(
    name: String,
    summary: String,
    status: String,
    current: Boolean,
    editing: Boolean,
    builtIn: Boolean,
    actionLabel: String,
    unavailable: String,
    actionTag: String,
    openLabel: String,
    body: Modifier,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    val t = OpenLessTheme.tokens
    val c = t.colors
    val density = LocalDensity.current
    // Independent of active/edit text. Reserve the whole 74 dp pill, not the
    // narrower CSS slot. Allow both dimensions to grow at larger font scales.
    val width = with(density) { maxOf(74.dp, 58.sp.toDp() + 16.dp) }
    val height = with(density) { maxOf(32.dp, 18.sp.toDp() + 12.dp) }
    val edge = if (current) c.accent else c.outline
    OpenLessStyleSurface(Modifier.border(if (c.isDark) 0.5.dp else 0.75.dp, edge, t.shapes.card)) {
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 74.dp).padding(horizontal = 16.dp, vertical = 14.dp)) {
            val stacked = maxWidth < width + 136.dp
            val leading: @Composable (Modifier) -> Unit = { frame ->
                var focused by remember { mutableStateOf(false) }
                Row(
                    frame.heightIn(min = t.spacing.touchTarget)
                        .then(body)
                        .onFocusChanged { focused = it.isFocused }
                        .border(2.dp, if (focused) c.focusIndicator else Color.Transparent, t.shapes.control)
                        .clickable(enabled = enabled, role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
                        .semantics {
                            selected = current
                            if (status.isNotEmpty()) stateDescription = status
                        },
                    horizontalArrangement = Arrangement.spacedBy(styleCardGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OpenLessStyleTile()
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        BasicText(name, style = t.typography.callout.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(summary, style = t.typography.footnote.copy(color = c.contentSecondary),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val slot: @Composable () -> Unit = {
                Box(Modifier.size(width, height).testTag(actionTag).clearAndSetSemantics {
                    contentDescription = "$name · $actionLabel"
                    stateDescription = unavailable
                    selected = current
                    if (!editing || !builtIn) role = Role.Button
                    disabled()
                }, contentAlignment = Alignment.Center) {
                    val text = t.typography.footnote.copy(fontWeight = FontWeight.SemiBold)
                    if (editing && builtIn) {
                        BasicText(actionLabel, style = text.copy(color = c.contentSecondary), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    } else {
                        val filled = current && !editing
                        val ink = if (filled) c.onAccent else c.disabledContent
                        StyleStatusPill(
                            Modifier.fillMaxSize().border(1.dp, if (filled) c.accent else c.outline, t.shapes.pill),
                            if (filled) c.accent else Color.Transparent, ink,
                        ) {
                            if (editing) OpenLessGlyph("x", 15.dp, ink)
                            else BasicText(actionLabel, style = text.copy(color = ink), maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (stacked) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(styleCardGap)) {
                    leading(Modifier.fillMaxWidth())
                    slot()
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(styleCardGap)) {
                    leading(Modifier.weight(1f))
                    slot()
                }
            }
        }
    }
}

/** A modal window, not a second navigation stack. Android isolates focus, Back,
 * accessibility and pointer delivery from floating chrome outside the route. */
@Composable
internal fun OpenLessStyleWindow(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(
        usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = false,
    )) {
        val t = OpenLessTheme.tokens
        Box(Modifier.fillMaxSize().background(t.colors.canvas.copy(alpha = 1f))
            .safeDrawingPadding().semantics { paneTitle = title }) {
            content()
        }
    }
}

// MochiSegmentedControl treats any !pressed as release, including synthetic
// cancellation. Observe eligibility only, never consume or calculate a second index.
private class TabRelease { var allowed = false }

private class TabObserver(gate: TabRelease) : Modifier.Node(), PointerInputModifierNode {
    var gate = gate
        set(value) {
            if (field === value) return
            field.allowed = false
            field = value
            field.allowed = isAttached && owner == null
        }
    private var owner: PointerId? = null
    private var rejected = false
    private var cleanDown = false

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val changes = pointerEvent.changes
        when (pass) {
            PointerEventPass.Initial -> {
                if (owner == null) owner = changes.firstOrNull { it.changedToDownIgnoreConsumed() }?.id
                val change = changes.singleOrNull()?.takeIf { it.id == owner }
                if (change == null) rejected = true
                cleanDown = !rejected && change?.changedToDown() == true
                // Close the hold exception before the fork sees ANY further event.
                gate.allowed = !rejected && change?.changedToUp() == true
            }
            PointerEventPass.Main -> {
                // The pinned control is the only inner gesture owner. Only its thumb
                // consumes Down. Before another event it cannot have dragged, so even
                // a child-first synthetic Up targets current and emits no selection.
                // A callback in this interval is the real tab semantics action.
                gate.allowed = cleanDown && changes.singleOrNull()?.isConsumed == true
                cleanDown = false
                // Off-thumb or after motion, cancel can emit the very same index as
                // semantics before we see onCancelPointerInput. No source bit exists.
            }
            PointerEventPass.Final -> if (changes.none { it.pressed }) reset()
        }
    }

    private fun reset(available: Boolean = isAttached) {
        owner = null
        rejected = false
        cleanDown = false
        gate.allowed = available
    }

    // Configuration notifications run outer-first, unlike system cancellation.
    // Keep a live stream rejected through the inner node's synthetic release.
    private fun invalidatePress() {
        if (owner != null) {
            rejected = true
            cleanDown = false
            gate.allowed = false
        }
    }

    override fun onDensityChange() = invalidatePress()
    override fun onViewConfigurationChange() = invalidatePress()
    override fun onCancelPointerInput() = reset()
    override fun onAttach() = reset()
    override fun onReset() = reset(available = false)
    override fun onDetach() = reset(available = false)
}

private data class ObserveTab(val gate: TabRelease) : ModifierNodeElement<TabObserver>() {
    override fun create() = TabObserver(gate)
    override fun update(node: TabObserver) { node.gate = gate }
}

@Composable
internal fun OpenLessStyleTabs(labels: List<String>, index: Int, onSelect: (Int) -> Unit) {
    val t = OpenLessTheme.tokens
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val gate = remember { TabRelease() }
    var focused by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf<Key?>(null) }
    OpenLessSegmentedControl(
        selectedIndex = index,
        labels = labels,
        modifier = Modifier.fillMaxWidth().then(ObserveTab(gate))
            .border(2.dp, if (focused) t.colors.focusIndicator else Color.Transparent, t.shapes.pill)
            .onFocusChanged {
                focused = it.isFocused
                if (!focused) armed = null
            }
            .onKeyEvent { event ->
                if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) armed = event.key
                if (event.type == KeyEventType.KeyUp && armed == event.key) {
                    armed = null
                    if (!event.nativeKeyEvent.isCanceled) onSelect(if ((event.key == Key.DirectionRight) != rtl) 1 else 0)
                }
                true
            }.focusable(),
        onSelect = { if (gate.allowed) onSelect(it) },
    )
}
