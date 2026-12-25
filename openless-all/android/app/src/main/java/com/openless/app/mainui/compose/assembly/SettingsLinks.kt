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
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntryList
import com.openless.app.mainui.compose.routes.about.AboutVersionInfo
import com.openless.app.mainui.compose.routes.settings.SettingsRowDestination
import java.util.Locale

enum class SettingsEntry(
    val zhTitle: String,
    val enTitle: String,
    /** Stable locale-independent locator token used only for initial/restored query matching. */
    val locator: String,
) {
    Voice("语音设置", "Voice settings", "voice"),
    Keyboard("键盘设置", "Keyboard settings", "keyboard"),
    Developer("开发者", "Developer", "developer"),
    Typing("打字设置", "Typing settings", "typing"),
    Installation("添加键盘", "Add keyboard", "installation"),
    Account("账户与同步", "Account & sync", "account"),
    Help("帮助中心", "Help center", "help"),
    ReleaseNotes("发布日志", "Release notes", "release-notes"),
    Privacy("权限与数据", "Privacy & data", "privacy"),
    Licenses("开源许可", "Open source licenses", "licenses");

    companion object {
        /** Settings-root link row. Typing and Installation share the #72 keyboard destination; #71 Account & sync opens the account destination. */
        val links: List<SettingsEntry> = listOf(Voice, Keyboard, Typing, Installation, Account, Developer)

        /** Help & about group destinations owned by Issue #74. */
        val aboutLinks: List<SettingsEntry> = listOf(Help, ReleaseNotes, Privacy, Licenses)

        /**
         * Resolve the row label for the given UI locale. The enum identity (and therefore the
         * shortcut-to-destination binding) is unchanged; only the displayed and screen-reader
         * label follows the current language.
         */
        internal fun titleFor(entry: SettingsEntry, locale: Locale): String =
            if (isChinese(locale)) entry.zhTitle else entry.enTitle

        /**
         * Stable query locator for the given entry. Unlike the localized title this token never
         * changes with the UI language, so the initial and restored search query keeps its
         * grouping match under both zh and en. The shared section-matching contract is unchanged;
         * only the seed query value is split from the displayed title.
         */
        internal fun locatorFor(entry: SettingsEntry): String = entry.locator

        private fun isChinese(locale: Locale): Boolean =
            locale.language.equals("zh", ignoreCase = true)
    }
}

/** Current-locale label for a settings entry; the enum identity keeps the destination binding. */
internal fun settingsEntryTitle(entry: SettingsEntry): String =
    SettingsEntry.titleFor(entry, Locale.getDefault())

/** Stable locale-independent locator token used as the initial/restored section-matching query. */
internal fun settingsEntryLocator(entry: SettingsEntry): String =
    SettingsEntry.locatorFor(entry)

/** History row label resolved by the current UI language; the history destination is unchanged. */
internal fun settingsHistoryTitle(): String =
    if (Locale.getDefault().language.equals("zh", ignoreCase = true)) "历史记录" else "History"

/** One-to-one typed binding from a P01 shortcut to its own settings destination. */
internal fun settingsEntryForShortcut(destination: OverviewShortcutDestination): SettingsEntry =
    when (destination) {
        OverviewShortcutDestination.SpeechMethod -> SettingsEntry.Voice
        OverviewShortcutDestination.KeyboardPrefs -> SettingsEntry.Keyboard
        OverviewShortcutDestination.TypingPrefs -> SettingsEntry.Typing
        OverviewShortcutDestination.Installation -> SettingsEntry.Installation
    }

/**
 * Bind a settings-root list row destination to its secondary settings entry.
 * The typing row reaches the shared #72 keyboard destination; the installation
 * ("Add OpenLess Keyboard") row reaches the Installation destination, which is the
 * only secondary destination that opens the real setup flow for a newly added
 * keyboard. Help & about destinations reach their own #74 secondary pages through
 * the AboutSettingsLinks group instead of this shortcut mapping. The keyboard
 * preview shortcut keeps its own Keyboard destination and is not remapped here.
 */
internal fun settingsEntryForRowDestination(destination: SettingsRowDestination): SettingsEntry? =
    when (destination) {
        // The keyboard preview shortcut keeps its own Keyboard destination; the installation
        // row reaches the Installation entry instead, so the "add keyboard" row opens the
        // Installation setup destination rather than the keyboard preview page.
        SettingsRowDestination.Keyboard -> SettingsEntry.Keyboard
        SettingsRowDestination.Installation -> SettingsEntry.Installation
        SettingsRowDestination.Typing -> SettingsEntry.Typing
        SettingsRowDestination.Voice,
        SettingsRowDestination.Appearance,
        SettingsRowDestination.Retention,
        SettingsRowDestination.DebugAudio,
        SettingsRowDestination.Help,
        SettingsRowDestination.ReleaseNotes,
        SettingsRowDestination.Privacy,
        SettingsRowDestination.Licenses -> null
        SettingsRowDestination.Account -> SettingsEntry.Account
    }

/**
 * Destinations whose settings pages are owned by later settings issues. The
 * Typing and Installation entries resolve to the shared #72 keyboard destination;
 * Help & about pages are rendered by the #74 secondary screen, so no unavailable
 * fallback is supplied for them here.
 */
internal fun settingsDestinationUnavailableMessage(entry: SettingsEntry): String? = when (entry) {
    SettingsEntry.Voice, SettingsEntry.Keyboard, SettingsEntry.Developer -> null
    SettingsEntry.Typing, SettingsEntry.Installation -> null
    SettingsEntry.Help, SettingsEntry.ReleaseNotes, SettingsEntry.Privacy, SettingsEntry.Licenses -> null
    SettingsEntry.Account -> null
}

@Composable
internal fun SettingsLinks(
    open: (SettingsEntry) -> Unit,
    history: () -> Unit,
    languageTag: String? = null,
) {
    // The selected preview language owns the link labels; an unset preview defers
    // to the system locale instead of pinning English. The upstream entry title and
    // history title helpers already resolve the bilingual row labels; the tag here
    // threads the preview locale through to the assembly call site.
    val chinese = openlessIsChinese(languageTag)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(OpenLessTheme.tokens.spacing.card)) {
        SettingsEntry.links.forEach { entry ->
            OpenLessSemanticButton(settingsEntryTitle(entry), onClick = { open(entry) })
        }
        OpenLessSemanticButton(settingsHistoryTitle(), onClick = history)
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
