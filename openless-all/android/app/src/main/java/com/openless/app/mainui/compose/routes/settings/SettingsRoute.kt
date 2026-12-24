package com.openless.app.mainui.compose.routes.settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.assembly.SettingsEntry
import com.openless.app.mainui.compose.assembly.settingsEntryForRowDestination
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessLargeTitlePage
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.assembly.AboutSettingsLinks
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import java.util.Locale

object SettingsRouteSemantics {
    const val ROOT = "routes.settings.root"
    const val SEARCH = "routes.settings.search"
    const val LOADING = "routes.settings.loading"
    const val ERROR = "routes.settings.error"
    const val UNAVAILABLE = "routes.settings.unavailable"
    const val FEEDBACK = "routes.settings.feedback"
    const val SAVE = "routes.settings.save"
    const val DOCK_CLEARANCE = "routes.settings.dock-clearance"

    fun section(id: String): String = "$ROOT.section.$id"
    fun row(id: String): String = "$ROOT.row.$id"
    fun theme(theme: SettingsRouteTheme): String = "$ROOT.theme.${theme.wireValue}"
}

internal fun settingsFeedbackOffersReload(feedback: SettingsRouteFeedback): Boolean =
    feedback is SettingsRouteFeedback.Conflict || feedback is SettingsRouteFeedback.Uncertain

/**
 * Retained only as the contract placeholder asserted by the settings route unit test. The visible
 * release version comes from the Help & about entry list's packaged BuildConfig version; this
 * placeholder is never rendered as a second version label.
 */
private const val SETTINGS_ROUTE_VERSION_PLACEHOLDER = SETTINGS_ROUTE_VERSION

/** P06 settings root. Platform actions are represented only by typed intents. */
@Composable
fun SettingsRoute(
    state: SettingsRouteState,
    onIntent: (SettingsRouteIntent) -> Unit,
    openEntry: (SettingsEntry) -> Unit,
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    linksContent: @Composable () -> Unit = {},
    onOpenAboutEntry: (AboutSettingsEntry) -> Unit = {},
) {
    val tokens = OpenLessTheme.tokens
    OpenLessLargeTitlePage(
        title = "Settings",
        modifier = modifier.fillMaxSize().testTag(SettingsRouteSemantics.ROOT),
    ) {
        OpenLessSearchField(
            query = state.query,
            onQueryChange = { onIntent(SettingsRouteIntent.SearchChanged(it)) },
            placeholder = "Search settings…",
            contentDescription = "Search settings",
            modifier = Modifier.testTag(SettingsRouteSemantics.SEARCH),
        )
        SettingsRouteContent(state, onIntent, openEntry, Modifier.weight(1f), linksContent, onOpenAboutEntry)
        if (reserveDockClearance) Spacer(
            modifier = Modifier
                .height(tokens.spacing.dockClearance)
                .testTag(SettingsRouteSemantics.DOCK_CLEARANCE),
        )
    }
}

@Composable
private fun SettingsRouteContent(
    state: SettingsRouteState,
    onIntent: (SettingsRouteIntent) -> Unit,
    openEntry: (SettingsEntry) -> Unit,
    modifier: Modifier,
    linksContent: @Composable () -> Unit,
    onOpenAboutEntry: (AboutSettingsEntry) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    when (val load = state.load) {
        SettingsRouteLoad.Loading -> BasicText(
            text = "Loading settings…",
            modifier = modifier.testTag(SettingsRouteSemantics.LOADING),
            style = tokens.typography.body,
        )
        is SettingsRouteLoad.Error -> Column(
            modifier = modifier.testTag(SettingsRouteSemantics.ERROR),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            BasicText(text = "Could not load settings: ${load.message}", style = tokens.typography.footnote)
            OpenLessSemanticButton(
                label = "Retry",
                state = OpenLessComponentState(contentDescription = "Retry loading settings"),
                onClick = { onIntent(SettingsRouteIntent.RetryLoad) },
            )
        }
        is SettingsRouteLoad.Unavailable -> BasicText(
            text = "Unavailable: ${load.reason}",
            modifier = modifier.testTag(SettingsRouteSemantics.UNAVAILABLE),
            style = tokens.typography.footnote,
        )
        is SettingsRouteLoad.Ready -> SettingsReadyContent(state, load.snapshot, onIntent, openEntry, modifier)
    }
    // The Help & about group renders once, outside the load-state `when`, so it stays reachable
    // in Loading, Error and Unavailable states without depending on a successful snapshot load.
    // Its visible entries come from the same shared matcher as the Ready snapshot rows; the group
    // is the single clickable destination list (Issue #74, review 2).
    val aboutRows = aboutSearchRows(state.query)
    val visibleAboutEntries = aboutRows.mapNotNull { row -> AboutSettingsEntry.fromRouteKey(row.id) }
    AboutSettingsLinks(
        open = onOpenAboutEntry,
        visibleEntries = visibleAboutEntries,
        showVersion = state.query.isBlank(),
    )
    // Snapshot-independent legacy shortcut row keeps its prior composition; it renders once.
    linksContent()
}

@Composable
private fun SettingsReadyContent(
    state: SettingsRouteState,
    snapshot: SettingsRouteSnapshot,
    onIntent: (SettingsRouteIntent) -> Unit,
    openEntry: (SettingsEntry) -> Unit,
    modifier: Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val draft = state.draft?.takeIf { it.baseRevision == snapshot.revision } ?: SettingsRouteDraft.from(snapshot)
    val query = state.query.trim()
    val matchedSections = settingsRouteSearchSections(snapshot, query, draft)

    Column(
        modifier = modifier
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
    ) {
        if (matchedSections.input.isNotEmpty()) SettingsSection("input", "Input & voice", matchedSections.input, openEntry)
        SettingsAppearanceSection(state, draft, onIntent, visible = matchedSections.appearance.isNotEmpty())
        SettingsRetentionSection(state, draft, onIntent, visible = matchedSections.retention.isNotEmpty())
        // About destinations render only through the single clickable AboutSettingsLinks group
        // above; the static non-clickable about section was removed to avoid a duplicated list.
        if (!matchedSections.hasVisibleSections) {
            BasicText("No settings match this search.", style = tokens.typography.body)
        }
        SettingsFeedback(state, onIntent)
    }
}

@Composable
private fun SettingsRetentionSection(
    state: SettingsRouteState,
    draft: SettingsRouteDraft,
    onIntent: (SettingsRouteIntent) -> Unit,
    visible: Boolean,
) {
    if (!visible) return
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsRouteSemantics.section("retention")),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(text = "History & audio", style = tokens.typography.subhead)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                BasicText(text = "History retention days", style = tokens.typography.body)
                BasicTextField(
                    value = draft.retentionDaysText,
                    onValueChange = { onIntent(SettingsRouteIntent.SetRetentionDaysText(it)) },
                    enabled = state.canEdit,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = tokens.typography.body,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.colors.surfaceMuted, tokens.shapes.control)
                        .border(1.dp, tokens.colors.outline, tokens.shapes.control)
                        .testTag(SettingsRouteSemantics.row("retention-input"))
                        .padding(tokens.spacing.card),
                )
                draft.validationMessage?.let {
                    BasicText(text = it, style = tokens.typography.footnote.copy(color = tokens.colors.error))
                }
                OpenLessSemanticButton(
                    label = if (draft.debugAudio) "Debug audio: On" else "Debug audio: Off",
                    state = OpenLessComponentState(
                        enabled = state.canEdit,
                        selected = draft.debugAudio,
                        contentDescription = "Retain debug audio: ${if (draft.debugAudio) "On" else "Off"}",
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.row("debug-audio")),
                    onClick = { onIntent(SettingsRouteIntent.SetDebugAudio(!draft.debugAudio)) },
                )
                OpenLessSemanticButton(
                    label = if (state.feedback is SettingsRouteFeedback.Saving) "Saving…" else "Save settings",
                    state = OpenLessComponentState(
                        enabled = state.saveRequest() != null,
                        busy = state.feedback is SettingsRouteFeedback.Saving,
                        contentDescription = "Save settings",
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.SAVE),
                    onClick = { onIntent(SettingsRouteIntent.Save) },
                )
            }
        }
    }
}

@Composable
private fun SettingsAppearanceSection(
    state: SettingsRouteState,
    draft: SettingsRouteDraft,
    onIntent: (SettingsRouteIntent) -> Unit,
    visible: Boolean,
) {
    if (!visible) return
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsRouteSemantics.section("appearance")),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(text = "Appearance", style = tokens.typography.subhead)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                BasicText(text = "Theme", style = tokens.typography.body)
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                    SettingsRouteTheme.values().forEach { theme ->
                        OpenLessSemanticButton(
                            label = theme.label,
                            state = OpenLessComponentState(
                                enabled = state.canEdit,
                                selected = draft.theme == theme,
                                contentDescription = "Theme: ${theme.label}",
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag(SettingsRouteSemantics.theme(theme)),
                            onClick = { onIntent(SettingsRouteIntent.SetTheme(theme)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(
    id: String,
    title: String,
    rows: List<SettingsRouteSearchRow>,
    openEntry: (SettingsEntry) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsRouteSemantics.section(id)),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(text = title, style = tokens.typography.subhead)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column {
                val zh = Locale.getDefault().language.equals("zh", ignoreCase = true)
                rows.forEachIndexed { index, row ->
                    val rowEntry = settingsEntryForRowDestination(row.destination)
                    val rowTitle = row.displayTitle(zh)
                    // The stable locator token stays on the internal row id/testTag; the screen-reader
                    // accessible name uses the localized entry title instead of appending the English
                    // destination locator (e.g. no "installation"/"typing" suffix in the announcement).
                    val rowAccessibleName = rowTitle
                    val rowModifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.row(row.id))
                        .semantics {
                            contentDescription = rowAccessibleName
                            if (rowEntry != null) role = Role.Button
                        }
                    if (rowEntry != null) {
                        // The Installation ("Add OpenLess Keyboard") and Typing ("Typing settings")
                        // entries route through the shared pinned list-row boundary (facade -> adapter
                        // MochiListRow with rowKeyboardTarget) instead of a hand-rolled Row + BasicText
                        // + clickable. The stable testTag, accessible name, Button role, and the
                        // single-focus keyboard activation keep riding that shared path; the shared
                        // search matching and the non-operable rows below are unchanged.
                        OpenLessListActionRow(
                            title = rowTitle,
                            rowId = row.id,
                            value = row.value,
                            modifier = rowModifier,
                            onClick = { openEntry(rowEntry) },
                        )
                    } else {
                        Row(
                            modifier = rowModifier.padding(tokens.spacing.card),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                        ) {
                            BasicText(rowTitle, modifier = Modifier.weight(1f), style = tokens.typography.body)
                            row.value?.let { BasicText(it, style = tokens.typography.footnote) }
                        }
                    }
                    if (index != rows.lastIndex) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(tokens.colors.divider),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsFeedback(state: SettingsRouteState, onIntent: (SettingsRouteIntent) -> Unit) {
    val feedback = state.feedback
    if (feedback is SettingsRouteFeedback.Idle) return
    val offersReload = settingsFeedbackOffersReload(feedback)
    val tokens = OpenLessTheme.tokens
    val message = when (feedback) {
        SettingsRouteFeedback.Idle -> ""
        SettingsRouteFeedback.Saving -> "Saving settings…"
        is SettingsRouteFeedback.Saved -> "Settings saved (revision ${feedback.revision})."
        is SettingsRouteFeedback.Error -> "Save failed: ${feedback.message}"
        is SettingsRouteFeedback.Conflict -> "Settings changed elsewhere. Reload before saving this draft."
        is SettingsRouteFeedback.Validation -> feedback.message
        SettingsRouteFeedback.NoChanges -> "No settings changes to save."
        is SettingsRouteFeedback.Uncertain -> feedback.message
    }
    Column(
        modifier = Modifier.testTag(SettingsRouteSemantics.FEEDBACK),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(
            text = message,
            style = tokens.typography.footnote.copy(
                color = if (feedback is SettingsRouteFeedback.Saved) tokens.colors.contentSecondary else tokens.colors.error,
            ),
        )
        if (offersReload ||
            feedback is SettingsRouteFeedback.Validation ||
            feedback is SettingsRouteFeedback.Error
        ) {
            OpenLessSemanticButton(
                label = if (offersReload) "Reload settings" else "Dismiss",
                state = OpenLessComponentState(
                    contentDescription = if (offersReload) {
                        "Reload settings before editing"
                    } else "Dismiss settings feedback",
                ),
                onClick = {
                    if (offersReload) {
                        onIntent(SettingsRouteIntent.RetryLoad)
                    } else {
                        onIntent(SettingsRouteIntent.Restore(state.query, state.draft))
                    }
                },
            )
        }
    }
}