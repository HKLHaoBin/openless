package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiCheckboxDefaults
import ui.feice.mochi.basic.MochiSelectionToolbar
import ui.feice.mochi.icons.MochiLucideIcon

/** OpenLess-owned wrapper for the pinned fork's real selection checkbox. */
@Composable
fun OpenLessSelectionCheckbox(
    checked: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: ((Boolean) -> Unit)? = null,
) {
    MochiCheckbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = MochiCheckboxDefaults.colors(),
    )
}

/** OpenLess-owned wrapper for the pinned fork's real selection toolbar. */
@Composable
fun OpenLessSelectionToolbar(
    title: String,
    edgeColor: Color,
    destructiveContentColor: Color,
    disabledContentColor: Color,
    shareAvailable: Boolean,
    shareEnabled: Boolean,
    deleteEnabled: Boolean,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    deleteFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val shareLabel = if (shareAvailable) "Share selected with keyboard" else "Share selected with keyboard (unavailable)"
    val barColors = MochiButtonDefaults.barColors()
    val deleteColors = barColors.copy(
        content = destructiveContentColor,
        disabledContent = disabledContentColor,
    )
    MochiSelectionToolbar(
        title = title,
        modifier = modifier,
        edgeColor = edgeColor,
        windowInsets = WindowInsets.navigationBars,
        leading = {
            SelectionToolbarIcon(
                label = shareLabel,
                icon = "share",
                enabled = shareEnabled,
                colors = barColors,
                onClick = onShare,
            )
        },
        trailing = {
            val activation = remember(deleteEnabled) { VocabularyActivation() }
            SelectionToolbarIcon(
                label = "Delete selected",
                icon = "trash",
                enabled = deleteEnabled,
                colors = deleteColors,
                modifier = deleteKeyboard(deleteEnabled, deleteFocusRequester, onDelete).then(activation.modifier),
                onClick = { if (deleteEnabled) activation.dispatch(onDelete) },
            )
        },
    )
}

@Composable
private fun deleteKeyboard(enabled: Boolean, requester: FocusRequester?, onDelete: () -> Unit): Modifier {
    // ButtonCore owns pointer and accessibility clicks. Only pair hardware keys here.
    var focused by remember(enabled) { mutableStateOf(false) }
    var armed by remember(enabled) { mutableStateOf<Key?>(null) }
    return (requester?.let(Modifier::focusRequester) ?: Modifier)
        .onFocusChanged {
            focused = it.isFocused
            if (!focused) armed = null
        }
        .onKeyEvent { event ->
            if (!enabled || !focused) return@onKeyEvent false
            when (event.key) {
                Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> Unit
                else -> return@onKeyEvent false
            }
            val native = event.nativeKeyEvent
            when {
                native.isCanceled -> armed = null
                event.type == KeyEventType.KeyDown && native.repeatCount == 0 -> armed = event.key
                event.type == KeyEventType.KeyUp -> {
                    val activate = armed == event.key && native.repeatCount == 0
                    armed = null
                    if (activate) onDelete()
                }
            }
            true
        }
        .focusable(enabled = enabled)
}

@Composable
private fun SelectionToolbarIcon(
    label: String,
    icon: String,
    enabled: Boolean,
    colors: MochiButtonColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    MochiBarIconButton(
        onClick = onClick,
        enabled = enabled,
        colors = colors,
        modifier = modifier.semantics { contentDescription = label },
        contentKey = icon,
    ) {
        MochiLucideIcon(
            name = icon,
            tint = if (enabled) colors.content else colors.disabledContent,
            size = 18.dp,
            contentDescription = null,
        )
    }
}
