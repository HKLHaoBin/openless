package com.openless.app.mainui.compose.secondary.translation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.openless.app.mainui.compose.designsystem.MenuAction
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessCornerMenu
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessFixedGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessOverlay
import com.openless.app.mainui.compose.designsystem.OpenLessOverlayPage
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSheet
import com.openless.app.mainui.compose.designsystem.OpenLessSwipeRow
import com.openless.app.mainui.compose.designsystem.OpenLessSwipeRowState
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.OpenLessTranslationSearchBar
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.designsystem.rememberOpenLessSwipeRowState

object TranslationSemantics {
    const val ROOT = "openless.translation.secondary"
    const val TITLE = "$ROOT.title"
    const val LIST = "$ROOT.list"
    const val SEARCH = "$ROOT.search"
    const val OUTPUT = "$ROOT.output"
    const val OUTPUT_MENU = "$ROOT.output.menu"
    const val EMPTY = "$ROOT.empty"
    const val ADD = "$ROOT.add"
    const val PICKER = "$ROOT.picker"
    const val MODEL = "$ROOT.model"
    const val DELETE_ACTION_REQUIRES_OPEN_ROW = "$ROOT.delete.requires_open_row"
    fun language(id: String): String = "$ROOT.language.$id"
    fun delete(id: String): String = "${language(id)}.delete"
}

/** Shared by the page, its portal and the locale regressions. Language ids never come from copy. */
internal class TranslationLabels(languageTag: String?) {
    val chinese = openlessIsChinese(languageTag)
    val title = if (chinese) "翻译" else "Translation"
    val outputGroup = if (chinese) "输出语言" else "Output language"
    val output = if (chinese) "默认输出语言" else "Default output language"
    val choose = if (chinese) "选择" else "Choose"
    val chooseOutput = if (chinese) "选择默认输出语言" else "Choose default output language"
    val emptyOutput = if (chinese) "请先添加目标语言" else "Add a target language first"
    val targets = if (chinese) "目标语言" else "Target languages"
    val empty = if (chinese) "暂未添加目标语言" else "No target languages yet"
    val add = if (chinese) "添加语言" else "Add language"
    val addTarget = if (chinese) "添加目标语言" else "Add target language"
    val search = if (chinese) "搜索目标语言…" else "Search target languages…"
    val clear = if (chinese) "清空搜索" else "Clear search"
    val cancel = if (chinese) "取消" else "Cancel"
    val close = if (chinese) "关闭" else "Close"
    val reset = if (chinese) "重置预览" else "Reset preview"
    val modelGroup = if (chinese) "模型" else "Model"
    val model = if (chinese) "翻译模型" else "Translation model"
    val modelDestination = if (chinese) "开发者设置 · 暂无法读取翻译模型" else "Developer settings · Translation model unavailable"
    val preview = if (chinese) "仅供本地预览，无法应用或保存翻译设置。" else
        "Local preview only. Translation settings cannot be applied or saved."
    val deleteUnavailable = if (chinese) "暂不支持删除目标语言，可重置预览。" else
        "Target deletion unavailable. Reset the preview instead."
    val revealed = if (chinese) "删除操作已展开" else "Delete actions revealed"
    val idle = if (chinese) "目标语言" else "Target language"

    fun delete(language: TranslationLanguage) = if (chinese) "删除 ${language.name}" else "Delete ${language.name}"
    fun describe(language: TranslationLanguage): String = when {
        language.nativeName.isBlank() || language.nativeName == language.name -> language.name
        chinese -> "${language.nativeName} ${language.name}"
        else -> "${language.name} ${language.nativeName}"
    }
    fun noResults(query: String) = if (chinese) "未找到「$query」" else "No matches for “$query”"
}

@Composable
fun TranslationScreen(
    state: TranslationState,
    onIntent: (TranslationIntent) -> Unit,
    modifier: Modifier = Modifier,
    languageTag: String? = null,
    pickerChoices: List<TranslationLanguage>? = null,
    onDismissPicker: () -> Unit = {},
    foreground: Boolean = true,
) {
    val tokens = OpenLessTheme.tokens
    val labels = TranslationLabels(languageTag)
    val term = state.query.trim()
    val visible = state.visibleLanguages
    val overlay = when {
        !foreground -> OpenLessOverlay.None
        pickerChoices != null -> OpenLessOverlay.Configuration
        state.menuOpen -> OpenLessOverlay.Menu
        else -> OpenLessOverlay.None
    }
    val interactive = foreground && overlay == OpenLessOverlay.None
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    OpenLessOverlayPage(
        kind = overlay,
        modifier = modifier.testTag(TranslationSemantics.ROOT),
        floating = {
            // The global outlet draws its top slot even for None. A measured anchor is not an open event.
            val anchorSnapshot = anchor
            if (overlay == OpenLessOverlay.Menu && anchorSnapshot != null) {
                TranslationOutputMenu(
                    anchor = anchorSnapshot,
                    options = state.menuOptions,
                    selectedId = state.defaultOutputLanguageId,
                    labels = labels,
                    onIntent = onIntent,
                )
            }
            OpenLessSheet(overlay, busy = false, onDismiss = onDismissPicker) { enabled ->
                TranslationPicker(
                    choices = pickerChoices.orEmpty(), targets = state.languages, labels = labels,
                    enabled = enabled && overlay == OpenLessOverlay.Configuration,
                    onDismiss = onDismissPicker, onIntent = onIntent,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag(TranslationSemantics.LIST),
                userScrollEnabled = interactive,
                contentPadding = PaddingValues(vertical = tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                item(key = TranslationSemantics.TITLE) {
                    BasicText(labels.title, Modifier.testTag(TranslationSemantics.TITLE).semantics { heading() },
                        style = tokens.typography.largeTitle)
                }
                if (labels.output.contains(term, ignoreCase = true) || labels.title.contains(term, ignoreCase = true)) {
                    item(key = TranslationSemantics.OUTPUT) {
                        TranslationOutputSelector(state, onIntent, { anchor = it }, labels, interactive)
                    }
                }
                item(key = TranslationSemantics.LIST) {
                    if (visible.isEmpty() && term.isNotEmpty()) {
                        OpenLessEmptyState(
                            title = labels.noResults(term),
                            actionLabel = labels.clear,
                            actionKey = term.takeIf { interactive },
                            onAction = { if (interactive) onIntent(TranslationIntent.SearchChanged("")) },
                        )
                    } else {
                        OpenLessListSection(
                            header = labels.targets,
                            modifier = if (state.emptyGuidanceVisible) Modifier.testTag(TranslationSemantics.EMPTY) else Modifier,
                        ) {
                            visible.forEach { language ->
                                key(language.id) {
                                    TranslationLanguageRow(language, state.swipe, interactive,
                                        state.pendingDeleteLanguageId != null, labels, onIntent)
                                }
                            }
                            if (term.isEmpty() && state.languages.size < TRANSLATION_MAX_LANGUAGES) {
                                OpenLessListActionRow(
                                    title = "+ ${labels.add}", rowId = TranslationSemantics.ADD,
                                    subtitle = labels.empty.takeIf { state.emptyGuidanceVisible },
                                    modifier = Modifier.testTag(TranslationSemantics.ADD),
                                    semanticsModifier = Modifier.semantics { contentDescription = labels.addTarget },
                                    enabled = interactive,
                                    onClick = { onIntent(TranslationIntent.RequestAddLanguage) },
                                )
                            }
                        }
                    }
                }
                if (labels.model.contains(term, ignoreCase = true)) {
                    item(key = TranslationSemantics.MODEL) {
                        OpenLessListSection(header = labels.modelGroup) {
                            OpenLessListActionRow(
                                title = labels.model, rowId = TranslationSemantics.MODEL,
                                subtitle = labels.modelDestination, chevron = true, enabled = interactive,
                                modifier = Modifier.testTag(TranslationSemantics.MODEL),
                                onClick = { onIntent(TranslationIntent.RequestModelSettings) },
                            )
                        }
                    }
                }
            }
            // This revision has no editor enabled flag. Dispose it under cover, not merely its semantics.
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                if (interactive) {
                    OpenLessTranslationSearchBar(
                        query = state.query,
                        onQueryChange = { onIntent(TranslationIntent.SearchChanged(it)) },
                        expanded = state.searchExpanded,
                        onExpandedChange = { onIntent(TranslationIntent.SearchExpandedChanged(it)) },
                        placeholder = labels.search, cancelText = labels.cancel,
                        modifier = Modifier.testTag(TranslationSemantics.SEARCH),
                    )
                } else Spacer(Modifier.height(tokens.spacing.searchBar))
            }
        }
    }
}

@Composable
private fun TranslationOutputSelector(
    state: TranslationState,
    onIntent: (TranslationIntent) -> Unit,
    onAnchor: (IntOffset) -> Unit,
    labels: TranslationLabels,
    enabled: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val selected = state.languages.firstOrNull { it.id == state.defaultOutputLanguageId }
    val value = selected?.name ?: labels.emptyOutput
    val focus = remember { FocusRequester() }
    var restore by remember { mutableStateOf(false) }
    LaunchedEffect(state.menuOpen, enabled) {
        if (state.menuOpen) restore = true else if (enabled && restore) {
            restore = false
            focus.requestFocus()
        }
    }
    OpenLessListSection(header = labels.outputGroup) {
        // One operable row; its trailing label and chevron have no independent gesture detector.
        OpenLessListActionRow(
            title = labels.output, rowId = TranslationSemantics.OUTPUT,
            subtitle = value, enabled = enabled,
            modifier = Modifier.testTag(TranslationSemantics.OUTPUT).focusRequester(focus),
            semanticsModifier = Modifier.semantics {
                contentDescription = if (selected == null) labels.addTarget else labels.chooseOutput
                stateDescription = value
            },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(labels.choose, style = tokens.typography.subhead.copy(color = tokens.colors.accent))
                    Box(Modifier.size(tokens.spacing.touchTarget).onGloballyPositioned {
                        onAnchor(it.positionInRoot().round())
                    }, contentAlignment = Alignment.Center) {
                        OpenLessFixedGlyph("chevron-down", 14.dp, tokens.colors.accent)
                    }
                }
            },
            onClick = { onIntent(state.outputAction) },
        )
    }
}

@Composable
private fun TranslationOutputMenu(
    anchor: IntOffset,
    options: List<TranslationLanguage>,
    selectedId: String?,
    labels: TranslationLabels,
    onIntent: (TranslationIntent) -> Unit,
) {
    val empty = options.isEmpty()
    Box(
        Modifier
            .fillMaxSize()
            .testTag(TranslationSemantics.OUTPUT_MENU),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        OpenLessCornerMenu(
            anchor = anchor,
            label = labels.output,
            anchorGlyph = "chevron-down",
            expanded = true,
            // The empty-list panel stays open and dismissible: closing is a plain navigation
            // exit, not a language choice, so the menu host must not gate on whether any
            // enabled choice exists. The add entry below forwards to RequestAddLanguage.
            enabled = true,
            actions = if (empty) {
                listOf(
                    MenuAction(
                        label = labels.addTarget,
                        enabled = true,
                    ),
                )
            } else {
                options.map { language ->
                    MenuAction(
                        label = language.name,
                        enabled = true,
                        checked = language.id == selectedId,
                    )
                }
            },
            onExpandedChange = { open ->
                if (!open) onIntent(TranslationIntent.DismissOutputMenu)
            },
            onChoice = { index ->
                if (empty) {
                    onIntent(TranslationIntent.RequestAddLanguage)
                } else {
                    options.getOrNull(index)?.let { language ->
                        onIntent(TranslationIntent.SelectDefaultOutput(language.id))
                    }
                }
            },
        )
    }
}

@Composable
private fun TranslationLanguageRow(
    language: TranslationLanguage,
    swipe: TranslationSwipeState,
    enabled: Boolean,
    busy: Boolean,
    labels: TranslationLabels,
    onIntent: (TranslationIntent) -> Unit,
) {
    val active = (swipe as? TranslationSwipeState.Open)?.languageId == language.id
    val rowState: OpenLessSwipeRowState = rememberOpenLessSwipeRowState()
    LaunchedEffect(active) {
        if (!active) rowState.close()
    }
    OpenLessSwipeRow(
        title = language.name,
        rowId = language.id,
        subtitle = language.nativeName.takeIf { it.isNotBlank() && it != language.name },
        enabled = enabled,
        deleteEnabled = enabled && !busy,
        deleteLabel = labels.delete(language),
        semanticsModifier = Modifier
            .testTag(TranslationSemantics.language(language.id))
            .semantics {
                contentDescription = labels.describe(language)
                stateDescription = if (active) labels.revealed else labels.idle
            },
        fullSwipe = false,
        state = rowState,
        onOpenChanged = { opened ->
            onIntent(
                if (opened) TranslationIntent.RowRevealed(language.id)
                else TranslationIntent.RowHidden(language.id),
            )
        },
        onDelete = {
            // The reducer guard only accepts DeleteLanguage from the already-open row. The fork
            // owns the reveal gesture; this callback must not synthesize an open transition.
            onIntent(TranslationIntent.DeleteLanguage(language.id))
        },
    )
}

@Composable
private fun TranslationPicker(
    choices: List<TranslationLanguage>,
    targets: List<TranslationLanguage>,
    labels: TranslationLabels,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onIntent: (TranslationIntent) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val selected = remember(targets) { targets.map { it.id }.toSet() }
    val rows = remember(choices) { choices.chunked(2) }
    Column(
        Modifier.fillMaxSize().navigationBarsPadding().padding(tokens.spacing.page)
            .testTag(TranslationSemantics.PICKER).semantics { paneTitle = labels.addTarget },
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
            OpenLessIconButton(labels.close, onDismiss, state = OpenLessComponentState(enabled = enabled)) {
                OpenLessFixedGlyph("x", 18.dp, it)
            }
            BasicText(labels.addTarget, Modifier.weight(1f).semantics { heading() }, style = tokens.typography.headline)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
            items(rows, key = { it.first().id }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                    row.forEach { language ->
                        val present = language.id in selected
                        OpenLessSemanticButton(
                            label = language.name,
                            modifier = Modifier.weight(1f),
                            state = OpenLessComponentState(
                                enabled = enabled && !present, selected = present,
                                contentDescription = labels.describe(language),
                            ),
                            onClick = { if (enabled && !present) onIntent(TranslationIntent.LanguageAdded(language)) },
                        )
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
