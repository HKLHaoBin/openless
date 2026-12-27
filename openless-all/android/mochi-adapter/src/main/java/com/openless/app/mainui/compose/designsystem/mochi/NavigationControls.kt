package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.navigation.MochiTitleHandoff
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle

/** One vertical owner. Keep the scroll-edge effect local to this scaffold. */
@Composable
fun ScrollingTitle(
    title: String,
    modifier: Modifier,
    scroll: ScrollState,
    canvas: Color,
    spacing: Dp,
    allowBlur: Boolean,
    navigationIcon: (@Composable () -> Unit)?,
    actions: (@Composable RowScope.() -> Unit)?,
    barColor: Color?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val materials = MochiTheme.materials
    val blur = allowBlur && supportsBackdropSampling()
    val scoped = remember(materials, blur) {
        materials.copy(scrollEdge = if (blur) MochiScrollEdge.of(MochiTopBarStyle.GradientBlur) else null)
    }
    // NAV-01: the settings root follows the wireframe's linear 36dp handoff and keeps its
    // release position (no fling landing correction, no idle snap). The bar fill is decoupled
    // so it stays opaque even where the page layer paints a transparent canvas.
    val handoff = remember(barColor) {
        MochiTitleHandoff(distance = 36.dp, snapEnabled = false, barBackground = barColor)
    }
    MochiMaterialsScope(scoped) {
        MochiLargeTitleScaffold(
            title = title,
            modifier = modifier,
            scrollState = scroll,
            navigationIcon = navigationIcon,
            actions = actions,
            background = canvas,
            contentSpacing = spacing,
            handoff = handoff,
            content = content,
        )
    }
}
