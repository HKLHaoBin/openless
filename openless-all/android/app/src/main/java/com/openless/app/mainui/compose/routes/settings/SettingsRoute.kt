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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessAccentOption
import com.openless.app.mainui.compose.designsystem.OpenLessAppearancePreview
import com.openless.app.mainui.compose.assembly.SettingsEntry
import com.openless.app.mainui.compose.assembly.settingsEntryForRowDestination
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessLightCanvas
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessLargeTitlePage
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessNavigationRow
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSearchMode
import com.openless.app.mainui.compose.designsystem.OpenLessSeedSwatch
import com.openless.app.mainui.compose.designsystem.OpenLessSegmentedControl
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.designsystem.openlessLanguageAvailable
import com.openless.app.mainui.compose.assembly.AboutSettingsLinks
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry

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
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    onDestination: ((SettingsRowDestination) -> Unit)? = null,
    appearancePreview: OpenLessAppearancePreview = OpenLessAppearancePreview(),
    onAppearancePreviewChange: (OpenLessAppearancePreview) -> Unit = {},
    linksContent: @Composable () -> Unit = {},
    onOpenAboutEntry: (AboutSettingsEntry) -> Unit = {},
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(appearancePreview.languageTag)
    val copy = settingsRouteCopy(chinese)
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    OpenLessLargeTitlePage(
        title = copy.title,
        modifier = modifier.fillMaxSize().testTag(SettingsRouteSemantics.ROOT),
        actions = {
            OpenLessSearchField(
                query = state.query,
                onQueryChange = { onIntent(SettingsRouteIntent.SearchChanged(it)) },
                placeholder = copy.searchPlaceholder,
                contentDescription = copy.searchDescription,
                mode = OpenLessSearchMode.SETTINGS_TOP_BAR,
                expanded = searchExpanded || state.query.isNotEmpty(),
                onExpandedChange = { searchExpanded = it },
                modifier = Modifier.weight(1f).testTag(SettingsRouteSemantics.SEARCH),
            )
        },
    ) {
        // Measure the full body inside the scaffold's scroll column, not the viewport remainder.
        SettingsRouteContent(state, onIntent, onDestination, Modifier.weight(1f), linksContent, onOpenAboutEntry, appearancePreview, onAppearancePreviewChange)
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
    onDestination: ((SettingsRowDestination) -> Unit)?,
    modifier: Modifier,
    linksContent: @Composable () -> Unit,
    onOpenAboutEntry: (AboutSettingsEntry) -> Unit,
    preview: OpenLessAppearancePreview,
    onPreviewChange: (OpenLessAppearancePreview) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(preview.languageTag)
    val copy = settingsRouteCopy(chinese)
    // The local migration Activity does not depend on a settings snapshot. Keep the
    // same filtered row mounted through loading, read failure and recovery.
    accountSearchRows(state.query, chinese).singleOrNull()?.let { row ->
        OpenLessListSection(header = null, modifier = Modifier.testTag(SettingsRouteSemantics.section(row.id))) {
            OpenLessListActionRow(
                title = row.displayTitle(chinese),
                subtitle = if (chinese) "本地迁移" else "Local migration",
                rowId = row.id,
                modifier = Modifier.testTag(SettingsRouteSemantics.row(row.id)),
                enabled = onDestination != null,
                chevron = onDestination != null,
                onClick = onDestination?.let { open -> { open(row.destination) } },
            )
        }
    }
    when (val load = state.load) {
        SettingsRouteLoad.Loading -> BasicText(
            text = copy.loadingSettings,
            modifier = modifier.testTag(SettingsRouteSemantics.LOADING),
            style = tokens.typography.body,
        )
        is SettingsRouteLoad.Error -> Column(
            modifier = modifier.testTag(SettingsRouteSemantics.ERROR),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            BasicText(
                text = "${copy.loadErrorPrefix}${settingsErrorBodyCopy(load.message, copy, readStage = true)}",
                style = tokens.typography.footnote,
            )
            OpenLessSemanticButton(
                label = copy.retryLabel,
                state = OpenLessComponentState(contentDescription = copy.retryDescription),
                onClick = { onIntent(SettingsRouteIntent.RetryLoad) },
            )
        }
        is SettingsRouteLoad.Unavailable -> BasicText(
            text = "${copy.unavailablePrefix}${settingsErrorBodyCopy(load.reason, copy, readStage = true)}",
            modifier = modifier.testTag(SettingsRouteSemantics.UNAVAILABLE),
            style = tokens.typography.footnote,
        )
        is SettingsRouteLoad.Ready -> SettingsReadyContent(
            state,
            load.snapshot,
            onIntent,
            onDestination,
            modifier,
            preview,
            onPreviewChange,
            OpenLessTheme.tokens.appearance.lightCanvas,
        )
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
    onDestination: ((SettingsRowDestination) -> Unit)?,
    modifier: Modifier,
    preview: OpenLessAppearancePreview,
    onPreviewChange: (OpenLessAppearancePreview) -> Unit,
    lightCanvas: OpenLessLightCanvas,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(preview.languageTag)
    val copy = settingsRouteCopy(chinese)
    val draft = state.draft?.takeIf { it.baseRevision == snapshot.revision } ?: SettingsRouteDraft.from(snapshot)
    val query = state.query.trim()
    val matchedSections = settingsRouteSearchSections(snapshot, query, draft, chinese)

    Column(
        modifier = modifier
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
    ) {
        if (matchedSections.input.isNotEmpty()) SettingsSection("input", copy.inputVoice, matchedSections.input, chinese, onDestination)
        SettingsAppearanceSection(
            state,
            draft,
            onIntent,
            visible = matchedSections.appearance.isNotEmpty(),
            preview = preview,
            onPreviewChange = onPreviewChange,
            lightCanvas = lightCanvas,
        )
        SettingsRetentionSection(state, draft, onIntent, visible = matchedSections.retention.isNotEmpty(), chinese = chinese)
        if (matchedSections.about.isNotEmpty()) SettingsSection("about", copy.helpAbout, matchedSections.about, chinese, onDestination)
        if (!matchedSections.hasVisibleSections) {
            BasicText(copy.noMatches, style = tokens.typography.body)
        }
        SettingsFeedback(state, onIntent, chinese)
    }
}

@Composable
private fun SettingsRetentionSection(
    state: SettingsRouteState,
    draft: SettingsRouteDraft,
    onIntent: (SettingsRouteIntent) -> Unit,
    visible: Boolean,
    chinese: Boolean,
) {
    if (!visible) return
    val tokens = OpenLessTheme.tokens
    val copy = settingsRouteCopy(chinese)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsRouteSemantics.section("retention")),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(text = copy.retentionSectionTitle, style = tokens.typography.subhead)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                BasicText(text = copy.retentionDaysLabel, style = tokens.typography.body)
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
                    val validationCopy = settingsValidationCopy(it, copy)
                    BasicText(text = validationCopy, style = tokens.typography.footnote.copy(color = tokens.colors.error))
                }
                OpenLessSemanticButton(
                    label = if (draft.debugAudio) copy.debugAudioOnLabel else copy.debugAudioOffLabel,
                    state = OpenLessComponentState(
                        enabled = state.canEdit,
                        selected = draft.debugAudio,
                        contentDescription = if (draft.debugAudio) {
                            copy.debugAudioOnDescription
                        } else copy.debugAudioOffDescription,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.row("debug-audio")),
                    onClick = { onIntent(SettingsRouteIntent.SetDebugAudio(!draft.debugAudio)) },
                )
                OpenLessSemanticButton(
                    label = if (state.feedback is SettingsRouteFeedback.Saving) copy.savingLabel else copy.saveLabel,
                    state = OpenLessComponentState(
                        enabled = state.saveRequest() != null,
                        busy = state.feedback is SettingsRouteFeedback.Saving,
                        contentDescription = copy.saveDescription,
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

/**
 * Session-scoped language preview choices. The choice applies within the
 * running session only; it is never persisted through the frozen settings
 * draft or reported as a saved dock, title or menu appearance.
 */
private data class SettingsRouteUiLanguage(val id: String, val label: String)

private val settingsRouteUiLanguages: List<SettingsRouteUiLanguage> = listOf(
    SettingsRouteUiLanguage("en", "English"),
    SettingsRouteUiLanguage("zh", "中文"),
    SettingsRouteUiLanguage("ja", "日本語"),
)

/**
 * Parallel labels for the fixed canvas enum. The selected index applies within
 * the running session only; it is not written to the host appearance model
 * from this section.
 */
private val settingsRouteCanvasOptions: List<OpenLessLightCanvas> = listOf(
    OpenLessLightCanvas.SKY,
    OpenLessLightCanvas.PLAIN,
)

private val settingsRouteCanvasLabelsEn: List<String> = listOf("Sky gradient", "Plain gray-white")
private val settingsRouteCanvasLabelsZh: List<String> = listOf("天蓝渐变", "素净灰白")

private fun settingsRouteCanvasLabels(chinese: Boolean): List<String> =
    if (chinese) settingsRouteCanvasLabelsZh else settingsRouteCanvasLabelsEn

private fun SettingsRouteTheme.themeLabel(chinese: Boolean): String = when (this) {
    SettingsRouteTheme.SYSTEM -> if (chinese) "跟随系统" else "System"
    SettingsRouteTheme.LIGHT -> if (chinese) "浅色" else "Light"
    SettingsRouteTheme.DARK -> if (chinese) "深色" else "Dark"
}

private fun settingsDestinationLabel(destination: SettingsRowDestination, chinese: Boolean): String = when (destination) {
    SettingsRowDestination.Keyboard -> if (chinese) "键盘" else "Keyboard"
    SettingsRowDestination.Installation -> if (chinese) "添加键盘" else "Add keyboard"
    SettingsRowDestination.Voice -> if (chinese) "语音" else "Voice"
    SettingsRowDestination.Typing -> if (chinese) "打字" else "Typing"
    SettingsRowDestination.Appearance -> if (chinese) "外观" else "Appearance"
    SettingsRowDestination.Retention -> if (chinese) "历史保留" else "Retention"
    SettingsRowDestination.DebugAudio -> if (chinese) "调试音频" else "Debug audio"
    SettingsRowDestination.Help -> if (chinese) "帮助" else "Help"
    SettingsRowDestination.ReleaseNotes -> if (chinese) "版本说明" else "Release notes"
    SettingsRowDestination.Privacy -> if (chinese) "隐私" else "Privacy"
    SettingsRowDestination.Licenses -> if (chinese) "开源许可" else "Licenses"
    SettingsRowDestination.Account -> if (chinese) SettingsEntry.Account.zhTitle else SettingsEntry.Account.enTitle
}

private fun accentDisplayLabel(option: OpenLessAccentOption, chinese: Boolean): String =
    if (!chinese) option.label else when (option.id) {
        "blue" -> "OpenLess 蓝"
        "sky" -> "天蓝"
        "teal" -> "青蓝"
        "indigo" -> "靛紫"
        "emerald" -> "翠绿"
        else -> option.label
    }

@Composable
private fun SettingsAppearanceSection(
    state: SettingsRouteState,
    draft: SettingsRouteDraft,
    onIntent: (SettingsRouteIntent) -> Unit,
    visible: Boolean,
    preview: OpenLessAppearancePreview,
    onPreviewChange: (OpenLessAppearancePreview) -> Unit,
    lightCanvas: OpenLessLightCanvas,
) {
    if (!visible) return
    val tokens = OpenLessTheme.tokens
    // Accent, canvas and locale live in the host-provided preview holder as
    // session-scoped UI previews: they drive the current session's canvas and
    // navigation appearance, but nothing here is reported as saved or persisted
    // to the dock, title or menu.
    val chinese = openlessIsChinese(preview.languageTag)
    val copy = settingsRouteCopy(chinese)
    val accentIndex = preview.accentIndex
    val languageIndex = preview.languageIndex
    val accents = OpenLessAccentOption.entries
    val canvasLabels = settingsRouteCanvasLabels(chinese)
    // An unset accent/canvas/language preview resolves to null and defers to
    // the shell fallback; the row label and swatch ring follow the effective
    // preview value instead of pinning the first list entry.
    val accent = preview.accent
    val language = preview.languageTag?.let { tag ->
        settingsRouteUiLanguages.firstOrNull { it.id == tag }
    }
    // The selected canvas index follows the actually applied canvas: an unset
    // preview defers to the inherited [lightCanvas] instead of letting the pinned
    // control coerce -1 to the first list entry (SKY) while PLAIN is inherited.
    val effectiveCanvas = preview.canvas ?: lightCanvas
    val canvasSelectedIndex = settingsRouteCanvasOptions.indexOf(effectiveCanvas).takeIf { it >= 0 } ?: -1
    // When the accent preview is unset the applied seed still matches the active
    // palette default; the matching swatch keeps its ring and selected semantics
    // instead of staying unselected merely because no explicit index was chosen.
    val paletteAccent = OpenLessTheme.tokens.colors.accent
    val effectiveAccentIndex = if (accentIndex >= 0) accentIndex
        else accents.indexOfFirst { it.seed == paletteAccent }.takeIf { it >= 0 } ?: -1
    // Session-only accent/canvas/language choices must not keep a stale "settings saved"
    // message on screen. Dismissing an already-confirmed success reuses the frozen Restore
    // intent: it clears feedback only and preserves the pending save / unresolved fence,
    // so an unconfirmed write protection is never dropped. Error, Conflict and Uncertain
    // feedback are left untouched.
    val dismissStaleSaved: () -> Unit = {
        if (state.feedback is SettingsRouteFeedback.Saved) {
            onIntent(
                SettingsRouteIntent.Restore(
                    query = state.query,
                    draft = state.draft,
                    feedbackOnly = true,
                ),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SettingsRouteSemantics.section("appearance")),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(text = copy.appearance, style = tokens.typography.subhead)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                BasicText(text = copy.theme, style = tokens.typography.body)
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                    SettingsRouteTheme.values().forEach { theme ->
                        OpenLessSemanticButton(
                            label = theme.themeLabel(chinese),
                            state = OpenLessComponentState(
                                enabled = state.canEdit,
                                selected = draft.theme == theme,
                                contentDescription = "${copy.theme}: ${theme.themeLabel(chinese)}",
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
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BasicText(text = copy.accentColor, style = tokens.typography.body)
                    BasicText(
                        text = accent?.let { accentDisplayLabel(it, chinese) } ?: copy.accentDefault,
                        style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary),
                    )
                }
                // Weighted cells share the available width so all five 48dp touch
                // targets stay reachable on narrow (320dp) screens; the 32dp draw
                // swatch stays centered inside its cell.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    accents.forEachIndexed { index, option ->
                        OpenLessSeedSwatch(
                            seed = option.seed,
                            selected = index == effectiveAccentIndex,
                            label = accentDisplayLabel(option, chinese),
                            enabled = state.canEdit,
                            onClick = {
                                if (state.canEdit) {
                                    onPreviewChange(preview.copy(accentIndex = index))
                                    dismissStaleSaved()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag(SettingsRouteSemantics.row("accent-${option.id}")),
                        )
                    }
                }
            }
        }
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BasicText(text = copy.lightBackground, style = tokens.typography.body)
                    BasicText(
                        text = settingsRouteCanvasOptions.indexOf(effectiveCanvas)
                            .takeIf { it >= 0 }
                            ?.let { canvasLabels[it] }
                            ?: copy.canvasDefault,
                        style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary),
                    )
                }
                OpenLessSegmentedControl(
                    selectedIndex = canvasSelectedIndex,
                    labels = canvasLabels,
                    enabled = state.canEdit,
                    chinese = chinese,
                    onSelect = {
                        if (state.canEdit) {
                            onPreviewChange(preview.copy(canvasIndex = it))
                            dismissStaleSaved()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.row("canvas")),
                )
            }
        }
        val unavailableLanguage = settingsRouteUiLanguages.firstOrNull {
            !openlessLanguageAvailable(it.id) && it.id != language?.id
        }
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            OpenLessListRow(
                title = copy.interfaceLanguage,
                enabled = state.canEdit,
                trailing = {
                    val selectedLabel = language?.let { row ->
                        if (openlessLanguageAvailable(preview.languageTag)) row.label
                        else "${row.label} (${copy.languageUnavailableSuffix})"
                    } ?: copy.languageDefault
                    BasicText(
                        text = unavailableLanguage?.let { unavailable ->
                            "$selectedLabel; ${unavailable.label} (${copy.languageUnavailableSuffix})"
                        } ?: selectedLabel,
                        style = tokens.typography.body.copy(color = tokens.colors.contentSecondary),
                    )
                },
                onClick = {
                    if (state.canEdit) {
                        val current = if (languageIndex >= 0) languageIndex else -1
                        // Walk forward one entry at a time so an unavailable language
                        // (Japanese resources are not bundled) is skipped without
                        // replacing the last valid selection; zh and en must stay
                        // reachable for a round trip, and an unavailable entry only
                        // surfaces the suffix label instead of being applied.
                        var next = current
                        var steps = 0
                        do {
                            next = (next + 1).mod(settingsRouteUiLanguages.size)
                            steps += 1
                            val nextTag = settingsRouteUiLanguages.getOrNull(next)?.id
                            if (nextTag != null && openlessLanguageAvailable(nextTag)) break
                        } while (steps < settingsRouteUiLanguages.size)
                        onPreviewChange(preview.copy(languageIndex = next))
                        dismissStaleSaved()
                    }
                },
                chevron = true,
                modifier = Modifier.testTag(SettingsRouteSemantics.row("language")),
            )
        }
        BasicText(
            text = copy.previewNote,
            style = tokens.typography.footnote.copy(color = tokens.colors.contentSecondary),
        )
    }
}

private data class SettingsRouteCopy(
    val title: String,
    val searchPlaceholder: String,
    val searchDescription: String,
    val appearance: String,
    val theme: String,
    val accentColor: String,
    val accentDefault: String,
    val lightBackground: String,
    val canvasDefault: String,
    val interfaceLanguage: String,
    val languageDefault: String,
    val languageUnavailableSuffix: String,
    val inputVoice: String,
    val helpAbout: String,
    val noMatches: String,
    val previewNote: String,
    val themeSaved: String,
    val settingsSaved: String,
    val loadingSettings: String,
    val loadErrorPrefix: String,
    val unavailablePrefix: String,
    val retryLabel: String,
    val retryDescription: String,
    val retentionSectionTitle: String,
    val retentionDaysLabel: String,
    val debugAudioOnLabel: String,
    val debugAudioOffLabel: String,
    val debugAudioOnDescription: String,
    val debugAudioOffDescription: String,
    val savingLabel: String,
    val saveLabel: String,
    val saveDescription: String,
    val savingFeedback: String,
    val saveFailedPrefix: String,
    val blankErrorMessage: String,
    val blankReadMessage: String,
    val readGateBusyMessage: String,
    val invalidResponseMessage: String,
    val invalidNativeListMessage: String,
    val invalidSettingsSnapshotMessage: String,
    val transportUnavailableMessage: String,
    val timeoutMessage: String,
    val unconfirmedOutcomeMessage: String,
    val nativeOperationFailedMessage: String,
    val invalidRevisionMessage: String,
    val invalidRevisionIntegerMessage: String,
    val invalidRetentionMessage: String,
    val operationNotPerformedMessage: String,
    val conflictMessage: String,
    val noChangesMessage: String,
    val reloadLabel: String,
    val dismissLabel: String,
    val reloadDescription: String,
    val dismissDescription: String,
    val retentionRequiredMessage: String,
    val retentionInvalidMessage: String,
    val uncertainSaveMessage: String,
)

private fun settingsRouteCopy(chinese: Boolean): SettingsRouteCopy = if (chinese) SettingsRouteCopy(
    title = "设置",
    searchPlaceholder = "搜索设置…",
    searchDescription = "搜索设置",
    appearance = "外观",
    theme = "主题",
    accentColor = "强调色",
    accentDefault = "默认",
    lightBackground = "浅色底布",
    canvasDefault = "默认",
    interfaceLanguage = "界面语言",
    languageDefault = "跟随系统",
    languageUnavailableSuffix = "未提供",
    inputVoice = "输入与语音",
    helpAbout = "帮助与关于",
    noMatches = "没有匹配的设置。",
    previewNote = "强调色、底布和语言在当前会话内即时生效；未保存的选择不会持久化，重启后恢复为默认值。",
    themeSaved = "主题已保存（修订 %1\$s）。",
    settingsSaved = "设置已保存（修订 %1\$s）。",
    loadingSettings = "正在加载设置…",
    loadErrorPrefix = "无法加载设置：",
    unavailablePrefix = "暂不可用：",
    retryLabel = "重试",
    retryDescription = "重新加载设置",
    retentionSectionTitle = "历史与音频",
    retentionDaysLabel = "历史保留天数",
    debugAudioOnLabel = "调试音频：开",
    debugAudioOffLabel = "调试音频：关",
    debugAudioOnDescription = "保留调试音频：开",
    debugAudioOffDescription = "保留调试音频：关",
    savingLabel = "正在保存…",
    saveLabel = "保存设置",
    saveDescription = "保存设置",
    savingFeedback = "正在保存设置…",
    saveFailedPrefix = "保存失败：",
    blankErrorMessage = "保存结果未知。",
    blankReadMessage = "设置读取失败；请重试。",
    readGateBusyMessage = "首选项读取锁忙；请稍后重试。",
    invalidResponseMessage = "设置响应无效。",
    invalidNativeListMessage = "本地列表数据无效。",
    invalidSettingsSnapshotMessage = "本地设置快照无效。",
    transportUnavailableMessage = "本地传输不可用。",
    timeoutMessage = "请求超时。",
    unconfirmedOutcomeMessage = "保存结果尚未确认。",
    nativeOperationFailedMessage = "本地操作失败。",
    invalidRevisionMessage = "设置修订版本无效。",
    invalidRevisionIntegerMessage = "设置修订版本必须是整数。",
    invalidRetentionMessage = "历史保留天数无效。",
    operationNotPerformedMessage = "本次写入在提交前被拒绝；操作未执行。",
    conflictMessage = "设置已在别处变更。保存此草稿前请先重新加载。",
    noChangesMessage = "没有需要保存的设置更改。",
    reloadLabel = "重新加载设置",
    dismissLabel = "关闭",
    reloadDescription = "编辑前重新加载设置",
    dismissDescription = "关闭设置反馈",
    retentionRequiredMessage = "请填写历史保留天数。",
    retentionInvalidMessage = "历史保留天数必须是非负整数。",
    uncertainSaveMessage = "上一次设置保存结果尚未确认。编辑前请先重新加载。",
) else SettingsRouteCopy(
    title = "Settings",
    searchPlaceholder = "Search settings…",
    searchDescription = "Search settings",
    appearance = "Appearance",
    theme = "Theme",
    accentColor = "Accent color",
    accentDefault = "Default",
    lightBackground = "Light background",
    canvasDefault = "Default",
    interfaceLanguage = "Interface language",
    languageDefault = "System",
    languageUnavailableSuffix = "not available",
    inputVoice = "Input & voice",
    helpAbout = "Help & about",
    noMatches = "No settings match this search.",
    previewNote = "Accent color, background and language apply immediately within the current session. Unsaved choices are not persisted and return to the defaults after a restart.",
    themeSaved = "Theme saved (revision %1\$s).",
    settingsSaved = "Settings saved (revision %1\$s).",
    loadingSettings = "Loading settings…",
    loadErrorPrefix = "Could not load settings: ",
    unavailablePrefix = "Unavailable: ",
    retryLabel = "Retry",
    retryDescription = "Retry loading settings",
    retentionSectionTitle = "History & audio",
    retentionDaysLabel = "History retention days",
    debugAudioOnLabel = "Debug audio: On",
    debugAudioOffLabel = "Debug audio: Off",
    debugAudioOnDescription = "Retain debug audio: On",
    debugAudioOffDescription = "Retain debug audio: Off",
    savingLabel = "Saving…",
    saveLabel = "Save settings",
    saveDescription = "Save settings",
    savingFeedback = "Saving settings…",
    saveFailedPrefix = "Save failed: ",
    blankErrorMessage = "Save outcome is unknown.",
    blankReadMessage = "Settings could not be read; please retry.",
    readGateBusyMessage = "The preferences read lock is busy; please retry.",
    invalidResponseMessage = "Settings response was invalid.",
    invalidNativeListMessage = "The local list data is invalid.",
    invalidSettingsSnapshotMessage = "The local settings snapshot is invalid.",
    transportUnavailableMessage = "Local transport is unavailable.",
    timeoutMessage = "The request timed out.",
    unconfirmedOutcomeMessage = "The save outcome is not confirmed.",
    nativeOperationFailedMessage = "A local operation failed.",
    invalidRevisionMessage = "Invalid settings revision.",
    invalidRevisionIntegerMessage = "The settings revision must be an integer.",
    invalidRetentionMessage = "History retention days are invalid.",
    operationNotPerformedMessage = "The write was refused before commit; the operation was not performed.",
    conflictMessage = "Settings changed elsewhere. Reload before saving this draft.",
    noChangesMessage = "No settings changes to save.",
    reloadLabel = "Reload settings",
    dismissLabel = "Dismiss",
    reloadDescription = "Reload settings before editing",
    dismissDescription = "Dismiss settings feedback",
    retentionRequiredMessage = "Retention days are required.",
    retentionInvalidMessage = "Retention days must be a non-negative integer.",
    uncertainSaveMessage = "The last settings save is unconfirmed. Reload before editing.",
)

private fun settingsValidationCopy(message: String, copy: SettingsRouteCopy): String = when (message) {
    SettingsRouteDraft.RETENTION_REQUIRED_MESSAGE -> copy.retentionRequiredMessage
    SettingsRouteDraft.RETENTION_INVALID_MESSAGE -> copy.retentionInvalidMessage
    else -> message
}

/**
 * Maps known native/internal failure codes to localized display body text at the
 * presentation layer. The reducer and host keep their typed English outcome
 * messages; only the rendered feedback body is translated. The read stage
 * (settings snapshot load) and the write stage (settings save) keep separate
 * fallback copy: a poisoned preferences gate on a read must not be shown as a
 * refused write. An unrecognized or blank diagnostic falls back to the generic
 * localized message instead of passing the raw native detail through.
 */
private fun settingsErrorBodyCopy(message: String, copy: SettingsRouteCopy, readStage: Boolean = false): String {
    val normalized = message.trim().lowercase()
    val mapped = when {
        message.isBlank() -> if (readStage) copy.blankReadMessage else copy.blankErrorMessage
        normalized == "invalid settings response" -> copy.invalidResponseMessage
        normalized.contains("invalid native list") -> copy.invalidNativeListMessage
        normalized.contains("invalid settings snapshot") -> copy.invalidSettingsSnapshotMessage
        normalized.contains("transport unavailable") || normalized.contains("transport offline") ->
            copy.transportUnavailableMessage
        normalized.contains("timed out") || normalized.contains("timeout") -> copy.timeoutMessage
        normalized.contains("verification") || normalized.contains("durability") ->
            copy.unconfirmedOutcomeMessage
        normalized.contains("invalid settings revision") -> copy.invalidRevisionMessage
        normalized.contains("revision must be an integer") -> copy.invalidRevisionIntegerMessage
        normalized.contains("invalid history retention") -> copy.invalidRetentionMessage
        normalized.contains("poisoned") || normalized.contains("gate lock") ->
            if (readStage) copy.readGateBusyMessage else copy.operationNotPerformedMessage
        normalized.contains("operation not performed") -> copy.operationNotPerformedMessage
        normalized.contains("operation failed") || normalized.contains("native operation") ->
            copy.nativeOperationFailedMessage
        else -> null
    }
    return mapped ?: copy.nativeOperationFailedMessage
}

@Composable
private fun SettingsSection(
    id: String,
    title: String,
    rows: List<SettingsRouteSearchRow>,
    chinese: Boolean,
    onDestination: ((SettingsRowDestination) -> Unit)?,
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
                val zh = chinese
                rows.forEachIndexed { index, row ->
                    // Localized row title + accessible name (no English locator suffix);
                    // rows the host cannot open keep no Button role and no click.
                    val rowTitle = row.displayTitle(zh)
                    // The shell's onDestination is always non-null, so gate Button
                    // role/click per row: only destinations that open a page (the
                    // entry mapping, plus the about destinations routed below) are
                    // announced as buttons; in-place editing rows stay plain text.
                    val rowEntry = settingsEntryForRowDestination(row.destination)
                    val navigates = rowEntry != null || row.destination in listOf(
                        SettingsRowDestination.Help, SettingsRowDestination.ReleaseNotes,
                        SettingsRowDestination.Privacy, SettingsRowDestination.Licenses,
                    )
                    val destination = if (navigates) onDestination else null
                    key(row.id) {
                        OpenLessNavigationRow(
                            title = rowTitle,
                            description = rowTitle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(SettingsRouteSemantics.row(row.id))
                                .semantics { if (destination != null) role = Role.Button },
                            subtitle = row.value,
                            onClick = destination?.let { open -> { open(row.destination) } },
                        )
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
private fun SettingsFeedback(
    state: SettingsRouteState,
    onIntent: (SettingsRouteIntent) -> Unit,
    chinese: Boolean,
) {
    val feedback = state.feedback
    if (feedback is SettingsRouteFeedback.Idle) return
    val offersReload = settingsFeedbackOffersReload(feedback)
    val tokens = OpenLessTheme.tokens
    val copy = settingsRouteCopy(chinese)
    val message = when (feedback) {
        SettingsRouteFeedback.Idle -> ""
        SettingsRouteFeedback.Saving -> copy.savingFeedback
        is SettingsRouteFeedback.Saved -> if (feedback.themeOnly) {
            copy.themeSaved.format(feedback.revision)
        } else {
            copy.settingsSaved.format(feedback.revision)
        }
        is SettingsRouteFeedback.Error -> "${copy.saveFailedPrefix}${settingsErrorBodyCopy(feedback.message, copy)}"
        is SettingsRouteFeedback.Conflict -> copy.conflictMessage
        is SettingsRouteFeedback.Validation -> settingsValidationCopy(feedback.message, copy)
        SettingsRouteFeedback.NoChanges -> copy.noChangesMessage
        is SettingsRouteFeedback.Uncertain -> copy.uncertainSaveMessage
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
                label = if (offersReload) copy.reloadLabel else copy.dismissLabel,
                state = OpenLessComponentState(
                    contentDescription = if (offersReload) {
                        copy.reloadDescription
                    } else copy.dismissDescription,
                ),
                onClick = {
                    if (offersReload) {
                        onIntent(SettingsRouteIntent.RetryLoad)
                    } else {
                        val currentError = state.feedback as? SettingsRouteFeedback.Error
                        onIntent(
                            SettingsRouteIntent.Restore(
                                query = state.query,
                                draft = state.draft,
                                feedbackOnly = true,
                                clearError = true,
                                errorGeneration = currentError?.generation ?: -1L,
                            ),
                        )
                    }
                },
            )
        }
    }
}