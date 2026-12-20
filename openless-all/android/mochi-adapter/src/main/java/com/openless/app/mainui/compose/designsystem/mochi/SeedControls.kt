package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import ui.feice.mochi.picker.MochiSeedSwatch

/**
 * OpenLess-owned boundary around the pinned fork's accent seed swatch.
 * The fork's generic content description is cleared so the product caller
 * owns the TalkBack label and selected state on the outer semantics node.
 * The outer node stays an activatable button; when [enabled] is false the
 * click action and the inner selection feedback are both suppressed.
 */
@Composable
fun OpenLessSeedSwatch(
    seed: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    semanticsModifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .then(semanticsModifier)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                this.selected = selected
            },
    ) {
        MochiSeedSwatch(
            seed = seed,
            selected = selected,
            onClick = { if (enabled) onClick() },
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}
