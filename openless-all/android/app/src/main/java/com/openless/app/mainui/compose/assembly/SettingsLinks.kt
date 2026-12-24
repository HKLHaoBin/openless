package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.overview.OverviewShortcutDestination

internal enum class SettingsEntry(val stableId: String, val english: String, val chinese: String) {
    Voice("voice", "Voice", "语音"),
    Keyboard("keyboard", "Keyboard", "键盘"),
    Developer("developer", "Developer", "开发者"),
    Typing("typing", "Typing", "打字"),
    Installation("installation", "Installation", "安装");

    companion object {
        /** Existing settings-root link row. P01 shortcuts own the additional destinations. */
        val links: List<SettingsEntry> = listOf(Voice, Keyboard, Developer)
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
 * Destinations whose settings pages are owned by later settings issues. They keep an
 * explicit truthful unavailable page instead of an empty filtered screen or fake success.
 * The message follows the resolved preview language instead of staying fixed in Chinese.
 */
internal fun settingsDestinationUnavailableMessage(entry: SettingsEntry, chinese: Boolean): String? = when (entry) {
    SettingsEntry.Voice, SettingsEntry.Keyboard, SettingsEntry.Developer -> null
    SettingsEntry.Typing -> if (chinese) "当前版本尚未提供打字设置。" else "Typing settings are not available in this version."
    SettingsEntry.Installation -> if (chinese) "当前版本尚未提供添加键盘步骤。" else "Keyboard setup steps are not available in this version."
}

@Composable
internal fun SettingsLinks(
    open: (SettingsEntry) -> Unit,
    history: () -> Unit,
    languageTag: String? = null,
) {
    // The selected preview language owns the link labels; an unset preview defers
    // to the system locale instead of pinning English.
    val chinese = openlessIsChinese(languageTag)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OpenLessTheme.tokens.spacing.card)) {
        SettingsEntry.links.forEach { entry ->
            OpenLessSemanticButton(if (chinese) entry.chinese else entry.english, onClick = { open(entry) })
        }
        OpenLessSemanticButton(if (chinese) "历史记录" else "History", onClick = history)
    }
}
