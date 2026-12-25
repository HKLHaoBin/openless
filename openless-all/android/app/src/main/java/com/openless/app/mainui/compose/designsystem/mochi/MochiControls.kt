// Copyright 2026, mochi-compose contributors
// SPDX-License-Identifier: Apache-2.0
// Modified by OpenLess: solid-only action feedback and content from
// MochiFloatingActionButton.kt, MochiButton.kt and MochiSearchBar.kt.
// Text actions and the resident FAB use the fork's ButtonCore directly; no Foundation click owner remains here.
package com.openless.app.mainui.compose.designsystem.mochi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

@Composable
internal fun MochiButtonContent(
    label: String,
    state: OpenLessComponentState,
    content: (@Composable RowScope.() -> Unit)?,
) {
    if (content != null) {
        Row(content = content)
        return
    }
    val tokens = OpenLessTheme.tokens
    val color = when {
        !state.enabled || state.busy -> tokens.colors.disabledContent
        state.selected || state.accent -> tokens.colors.onAccentContainer
        else -> tokens.colors.onAccent
    }
    Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        MochiMeasuredText(
            text = label,
            style = tokens.typography.headline.copy(color = color),
            singleLine = LocalDensity.current.fontScale <= 1f && '\n' !in label,
        )
    }
}

@Composable
internal fun MochiSearchDecoration(query: String, placeholder: String, field: @Composable () -> Unit) {
    val tokens = OpenLessTheme.tokens
    Box(contentAlignment = Alignment.CenterStart) {
        if (query.isEmpty()) {
            // The outer editor owns the accessible name, including caller overrides.
            MochiMeasuredText(
                text = placeholder,
                style = tokens.typography.subhead.copy(color = tokens.colors.contentSecondary),
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        field()
    }
}
