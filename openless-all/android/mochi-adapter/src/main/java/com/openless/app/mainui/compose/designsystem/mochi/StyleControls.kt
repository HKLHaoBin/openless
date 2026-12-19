package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults

@Composable
fun StyleListCard(modifier: Modifier, surface: Color, content: @Composable () -> Unit) {
    MochiListCard(
        modifier = modifier,
        colors = MochiListDefaults.colors(container = surface),
        showDividers = false,
        animateHeight = false,
        content = content,
    )
}

/** Native style commands are read-only. No gesture recognizer or delegated parent click. */
@Composable
fun StyleStatusPill(modifier: Modifier, fill: Color, ink: Color, content: @Composable () -> Unit) {
    MochiButton(
        onClick = {},
        modifier = modifier,
        enabled = false,
        colors = MochiButtonColors(
            container = fill,
            content = ink,
            outline = Color.Transparent,
            pressedContainer = Color.Transparent,
            glow = Color.Transparent,
            disabledContainer = fill,
            disabledContent = ink,
        ),
        contentPadding = PaddingValues(horizontal = 8.dp),
        minHeight = 32.dp,
    ) { content() }
}
