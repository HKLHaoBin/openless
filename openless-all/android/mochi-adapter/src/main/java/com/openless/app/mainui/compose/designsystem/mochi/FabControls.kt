package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiFloatingActionButton
import ui.feice.mochi.haptic.MochiHapticScope
import ui.feice.mochi.haptic.MochiHapticSpec

/**
 * The fork's real floating action button behind the adapter boundary.
 *
 * Colors are pre-resolved by the app facade into [ActionPalette] (same mapping the text and
 * icon actions use), so this file never reads app tokens. Release eligibility reuses the
 * shared [ReleaseGate]/[ObserveRelease] from ActionControls: the fork's ButtonCore invokes
 * the same callback for a genuine release and for its synthetic release after a system
 * cancel, and only the gate can tell them apart. Keyboard activation has no pointer owner,
 * so the gate stays open and the click passes through.
 */
@Composable
fun MochiFabAction(
    modifier: Modifier,
    palette: ActionPalette,
    enabled: Boolean,
    size: Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val gate = remember { ReleaseGate() }
    val colors = MochiButtonColors(
        container = palette.fill,
        content = palette.ink,
        outline = Color.Transparent,
        pressedContainer = palette.pressed,
        glow = if (palette.flat) Color.Transparent else Color.White.copy(alpha = 0.18f),
        disabledContainer = palette.disabledFill,
        disabledContent = palette.disabledInk,
    )
    MochiHapticScope(MochiHapticSpec.Off) {
        MochiFloatingActionButton(
            onClick = { if (enabled && gate.allowed) onClick() },
            modifier = modifier.then(ObserveRelease(gate)),
            enabled = enabled,
            size = size,
            colors = colors,
            content = content,
        )
    }
}
