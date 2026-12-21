package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.overview.OverviewShortcutDestination
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntryList
import com.openless.app.mainui.compose.routes.about.AboutVersionInfo

internal enum class SettingsEntry(val title: String) {
    Voice("Voice"),
    Keyboard("Keyboard"),
    Developer("Developer"),
    Typing("Typing"),
    Installation("Installation"),
    Help("Help"),
    ReleaseNotes("Release notes"),
    Privacy("Privacy"),
    Licenses("Open source licenses");

    companion object {
        /** Existing settings-root link row. P01 shortcuts own the additional destinations. */
        val links: List<SettingsEntry> = listOf(Voice, Keyboard, Developer)

        /** Help & about group destinations owned by Issue #74. */
        val aboutLinks: List<SettingsEntry> = listOf(Help, ReleaseNotes, Privacy, Licenses)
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
 */
internal fun settingsDestinationUnavailableMessage(entry: SettingsEntry): String? = when (entry) {
    SettingsEntry.Voice, SettingsEntry.Keyboard, SettingsEntry.Developer -> null
    SettingsEntry.Typing -> "当前版本尚未提供打字设置。"
    SettingsEntry.Installation -> "当前版本尚未提供添加键盘步骤。"
    // Help & about pages are rendered by the #74 secondary screen; no unavailable fallback here.
    SettingsEntry.Help, SettingsEntry.ReleaseNotes, SettingsEntry.Privacy, SettingsEntry.Licenses -> null
}

@Composable
internal fun SettingsLinks(open: (SettingsEntry) -> Unit, history: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OpenLessTheme.tokens.spacing.card)) {
        SettingsEntry.links.forEach { entry ->
            OpenLessSemanticButton(entry.title, onClick = { open(entry) })
        }
        OpenLessSemanticButton("History", onClick = history)
    }
}

/**
 * Help & about entry group rendered below the settings root content (Issue #74).
 * The existing horizontal shortcut row keeps its prior composition; this group adds
 * the four typed secondary destinations without changing Voice/Keyboard/Developer.
 * The open callback receives the [AboutSettingsEntry] directly; the one-time mapping
 * to a [SettingsEntry] lives at the host shell boundary, not inside this group.
 */
@Composable
internal fun AboutSettingsLinks(
    open: (AboutSettingsEntry) -> Unit,
    visibleEntries: List<AboutSettingsEntry> = AboutSettingsEntry.entries,
    showVersion: Boolean = true,
) {
    AboutSettingsEntryList(
        open = open,
        version = AboutVersionInfo.fromBuildConfig(),
        visibleEntries = visibleEntries,
        showVersion = showVersion,
    )
}

/** Host-boundary mapping from an about destination to its legacy shortcut enum entry. */
internal fun AboutSettingsEntry.toSettingsEntry(): SettingsEntry = when (this) {
    AboutSettingsEntry.Help -> SettingsEntry.Help
    AboutSettingsEntry.ReleaseNotes -> SettingsEntry.ReleaseNotes
    AboutSettingsEntry.Privacy -> SettingsEntry.Privacy
    AboutSettingsEntry.Licenses -> SettingsEntry.Licenses
}
