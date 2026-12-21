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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessAccentOption
import com.openless.app.mainui.compose.designsystem.OpenLessAppearancePreview
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessLightCanvas
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessLargeTitlePage
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSeedSwatch
import com.openless.app.mainui.compose.designsystem.OpenLessSegmentedControl
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

object SettingsRouteSemantics {
    const val ROOT = "routes.settings.root"
    const val SEARCH = "routes.settings.search"
    const val LOADING = "routes.settings.loading"
    const val ERROR = "routes.settings.error"
    const val UNAVAILABLE = "routes.settings.unavailable"
    const val FEEDBACK = "routes.settings.feedback"
    const val SAVE = "routes.settings.save"
    const val VERSION = "routes.settings.version"
    const val DOCK_CLEARANCE = "routes.settings.dock-clearance"

    fun section(id: String): String = "$ROOT.section.$id"
    fun row(id: String): String = "$ROOT.row.$id"
    fun theme(theme: SettingsRouteTheme): String = "$ROOT.theme.${theme.wireValue}"
}

internal fun settingsFeedbackOffersReload(feedback: SettingsRouteFeedback): Boolean =
    feedback is SettingsRouteFeedback.Conflict || feedback is SettingsRouteFeedback.Uncertain

/** P06 settings root. Platform actions are represented only by typed intents. */
@Composable
fun SettingsRoute(
    state: SettingsRouteState,
    onIntent: (SettingsRouteIntent) -> Unit,
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    appearancePreview: OpenLessAppearancePreview = OpenLessAppearancePreview(),
    onAppearancePreviewChange: (OpenLessAppearancePreview) -> Unit = {},
) {
    val tokens = OpenLessTheme.tokens
    val systemChinese = java.util.Locale.getDefault().language.startsWith("zh")
    val chinese = appearancePreview.languageTag?.let { it == "zh" } ?: systemChinese
    val copy = settingsRouteCopy(chinese)
    OpenLessLargeTitlePage(
        title = copy.title,
        modifier = modifier.fillMaxSize().testTag(SettingsRouteSemantics.ROOT),
    ) {
        OpenLessSearchField(
            query = state.query,
            onQueryChange = { onIntent(SettingsRouteIntent.SearchChanged(it)) },
            placeholder = copy.searchPlaceholder,
            contentDescription = copy.searchDescription,
            modifier = Modifier.testTag(SettingsRouteSemantics.SEARCH),
        )
        SettingsRouteContent(state, onIntent, Modifier.weight(1f), appearancePreview, onAppearancePreviewChange)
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
    modifier: Modifier,
    preview: OpenLessAppearancePreview,
    onPreviewChange: (OpenLessAppearancePreview) -> Unit,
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
        is SettingsRouteLoad.Ready -> SettingsReadyContent(
            state,
            load.snapshot,
            onIntent,
            modifier,
            preview,
            onPreviewChange,
            OpenLessTheme.tokens.appearance.lightCanvas,
        )
    }
}

@Composable
private fun SettingsReadyContent(
    state: SettingsRouteState,
    snapshot: SettingsRouteSnapshot,
    onIntent: (SettingsRouteIntent) -> Unit,
    modifier: Modifier,
    preview: OpenLessAppearancePreview,
    onPreviewChange: (OpenLessAppearancePreview) -> Unit,
    lightCanvas: OpenLessLightCanvas,
) {
    val tokens = OpenLessTheme.tokens
    val systemChinese = java.util.Locale.getDefault().language.startsWith("zh")
    val chinese = preview.languageTag?.let { it == "zh" } ?: systemChinese
    val copy = settingsRouteCopy(chinese)
    val draft = state.draft?.takeIf { it.baseRevision == snapshot.revision } ?: SettingsRouteDraft.from(snapshot)
    val query = state.query.trim()
    val matchedSections = settingsRouteSearchSections(snapshot, query, draft)

    Column(
        modifier = modifier
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
    ) {
        if (matchedSections.input.isNotEmpty()) SettingsSection("input", copy.inputVoice, matchedSections.input)
        SettingsAppearanceSection(
            state,
            draft,
            onIntent,
            visible = matchedSections.appearance.isNotEmpty(),
            preview = preview,
            onPreviewChange = onPreviewChange,
            lightCanvas = lightCanvas,
        )
        SettingsRetentionSection(state, draft, onIntent, visible = matchedSections.retention.isNotEmpty())
        if (matchedSections.about.isNotEmpty()) SettingsSection("about", copy.helpAbout, matchedSections.about)
        if (!matchedSections.hasVisibleSections) {
            BasicText(copy.noMatches, style = tokens.typography.body)
        }
        if (query.isBlank()) {
            BasicText(
                text = SETTINGS_ROUTE_VERSION,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(SettingsRouteSemantics.VERSION)
                    .padding(vertical = tokens.spacing.card),
                style = tokens.typography.caption.copy(color = tokens.colors.contentSecondary),
            )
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

/**
 * Local-only language preview choices. The native settings seam has no locale
 * command or read-back yet, so this list must not be persisted through the
 * frozen settings draft or reported as applied to the dock, title or menu.
 */
private data class SettingsRouteUiLanguage(val id: String, val label: String)

private val settingsRouteUiLanguages: List<SettingsRouteUiLanguage> = listOf(
    SettingsRouteUiLanguage("en", "English"),
    SettingsRouteUiLanguage("zh", "中文"),
)

/**
 * Parallel labels for the fixed canvas enum. The selected index stays local
 * until the native canvas persistence seam lands; it is not written to the
 * host appearance model from this section.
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
    // Accent, canvas and locale have no native persistence command or read-back
    // seam yet (r2-native-seams §4, #68). The indices live in the host-provided
    // preview holder; they are section-local UI previews only, and nothing here
    // is reported as saved or applied to the dock, title or menu globally.
    val systemChinese = java.util.Locale.getDefault().language.startsWith("zh")
    val chinese = preview.languageTag?.let { it == "zh" } ?: systemChinese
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
                                if (state.canEdit) onPreviewChange(preview.copy(accentIndex = index))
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
                    onSelect = { if (state.canEdit) onPreviewChange(preview.copy(canvasIndex = it)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SettingsRouteSemantics.row("canvas")),
                )
            }
        }
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            OpenLessListRow(
                title = copy.interfaceLanguage,
                enabled = state.canEdit,
                trailing = {
                    BasicText(
                        text = language?.label ?: copy.languageDefault,
                        style = tokens.typography.body.copy(color = tokens.colors.contentSecondary),
                    )
                },
                onClick = {
                    if (state.canEdit) {
                        val current = if (languageIndex >= 0) languageIndex else -1
                        val next = (current + 1).mod(settingsRouteUiLanguages.size)
                        onPreviewChange(preview.copy(languageIndex = next))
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
    val inputVoice: String,
    val helpAbout: String,
    val noMatches: String,
    val previewNote: String,
    val themeSaved: String,
    val settingsSaved: String,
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
    inputVoice = "输入与语音",
    helpAbout = "帮助与关于",
    noMatches = "没有匹配的设置。",
    previewNote = "强调色、底布和语言为本地预览；在原生设置接口落地前不会持久化或全局应用。",
    themeSaved = "主题已保存（修订 %1\$s）。",
    settingsSaved = "设置已保存（修订 %1\$s）。",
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
    inputVoice = "Input & voice",
    helpAbout = "Help & about",
    noMatches = "No settings match this search.",
    previewNote = "Accent color, background and language are local previews. They are not persisted or applied globally until the native settings seam lands.",
    themeSaved = "Theme saved (revision %1\$s).",
    settingsSaved = "Settings saved (revision %1\$s).",
)

@Composable
private fun SettingsSection(
    id: String,
    title: String,
    rows: List<SettingsRouteSearchRow>,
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
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(SettingsRouteSemantics.row(row.id))
                            .semantics { contentDescription = "${row.title}; ${row.destination.name}" }
                            .padding(tokens.spacing.card),
                        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                    ) {
                        BasicText(row.title, modifier = Modifier.weight(1f), style = tokens.typography.body)
                        row.value?.let { BasicText(it, style = tokens.typography.footnote) }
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
        SettingsRouteFeedback.Saving -> "Saving settings…"
        is SettingsRouteFeedback.Saved -> if (feedback.themeOnly) {
            copy.themeSaved.format(feedback.revision)
        } else {
            copy.settingsSaved.format(feedback.revision)
        }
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