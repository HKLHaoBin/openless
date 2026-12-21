package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.overview.OverviewShortcutDestination

internal enum class SettingsEntry(val title: String) {
    Voice("语音设置"),
    Keyboard("键盘设置"),
    Developer("开发者"),
    Typing("打字设置"),
    Installation("添加键盘");

    companion object {
        /** Settings-root link row. Typing and Installation share the #72 keyboard destination. */
        val links: List<SettingsEntry> = listOf(Voice, Keyboard, Typing, Installation, Developer)
    }
}

/** One-to-one typed binding from a P01 shortcut to its own settings destination. */
internal fun settingsEntryForShortcut(destination: OverviewShortcutDestination): SettingsEntry =
    when (destination) {
        OverviewShortcutDestination.SpeechMethod -> SettingsEntry.Voice
        OverviewShortcutDestination.KeyboardPrefs -> SettingsEntry.Keyboard
        OverviewShortcutDestination.TypingPrefs -> SettingsEntry.Typing
        OverviewShortcutDestination.Installation -> SettingsEntry.Installation
    }

/**
 * Destinations whose settings pages are owned by later settings issues. The
 * Typing and Installation entries resolve to the shared #72 keyboard destination;
 * every remaining unavailable entry keeps an explicit truthful unavailable page.
 */
internal fun settingsDestinationUnavailableMessage(entry: SettingsEntry): String? = when (entry) {
    SettingsEntry.Voice, SettingsEntry.Keyboard, SettingsEntry.Developer -> null
    SettingsEntry.Typing, SettingsEntry.Installation -> null
}

@Composable
internal fun SettingsLinks(open: (SettingsEntry) -> Unit, history: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OpenLessTheme.tokens.spacing.card)) {
        SettingsEntry.links.forEach { entry ->
            OpenLessSemanticButton(entry.title, onClick = { open(entry) })
        }
        OpenLessSemanticButton("历史记录", onClick = history)
    }
}
