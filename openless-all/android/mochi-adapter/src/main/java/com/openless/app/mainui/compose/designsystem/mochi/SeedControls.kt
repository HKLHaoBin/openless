package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ui.feice.mochi.picker.MochiSeedSwatch

/** Swatch draw diameter: the pinned fork draws an intrinsic-less Spacer, so the
 *  outer Box owns an explicit size before the selection ring and seed fill can
 *  have a measurable draw area. The outer node keeps the standard minimum touch
 *  target; the inner draw swatch stays centered inside it. */
private val SwatchDrawSize = 32.dp
private val SwatchTouchTarget = 48.dp
private val SwatchRingWidth = 2.dp
private val SwatchRingGap = 2.dp
// Disabled (saving / unresolved / restored) swatches keep their own seed hue at a
// reduced alpha so all five options stay distinguishable instead of collapsing to
// the same theme container fill; the row remains non-interactive behind the fence.
private const val SwatchDisabledSeedAlpha = 0.38f

/**
 * OpenLess-owned boundary around the pinned fork's accent seed swatch.
 * The fork's generic content description is cleared so the product caller
 * owns the TalkBack label and selected state on the outer semantics node.
 * The outer node stays an activatable button; when [enabled] is false the
 * pinned interactive swatch is not mounted at all, so neither the outer click
 * action nor the inner library selection feedback fires. Clearing semantics
 * alone cannot disable the inner pointer, which is why the inner interactive
 * layer is omitted in the disabled state. The disabled draw layer still keeps
 * the circular seed fill and the selected ring (non-interactive) so the
 * current choice remains discernible while saving or unresolved; the outer
 * node reserves the full minimum touch target for narrow rows.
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
    container: Color = seed,
    onContainer: Color = Color.White,
) {
    Box(
        modifier = modifier
            .then(semanticsModifier)
            .size(SwatchTouchTarget)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (enabled) {
            MochiSeedSwatch(
                seed = seed,
                selected = selected,
                onClick = onClick,
                modifier = Modifier
                    .size(SwatchDrawSize)
                    .clearAndSetSemantics {},
            )
        } else {
            // The disabled/non-interactive preview draws its own seed hue at a reduced
            // alpha so every option stays distinguishable and matches the applied
            // seed, instead of a flat shared theme container. The selected ring still
            // marks the current choice; neither the outer click action nor the inner
            // library selection feedback fires while disabled.
            Box(
                Modifier
                    .size(SwatchDrawSize)
                    // The disabled preview shares the same seed/container basis as the
                    // enabled library swatch so one option keeps a consistent color
                    // preview across the idle and saving states; only the fill alpha is
                    // reduced while the row stays non-interactive behind the fence.
                    .background(container.copy(alpha = SwatchDisabledSeedAlpha), CircleShape)
                    .then(if (selected) {
                        Modifier.border(SwatchRingWidth, onContainer.copy(alpha = 0.55f), CircleShape)
                    } else Modifier)
                    .padding(SwatchRingGap)
                    .clearAndSetSemantics {},
            )
        }
    }
}
