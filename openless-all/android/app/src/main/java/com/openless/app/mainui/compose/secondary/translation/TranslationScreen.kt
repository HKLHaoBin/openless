package com.openless.app.mainui.compose.secondary.translation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.openless.app.mainui.compose.designsystem.MenuAction
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessCornerMenu
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessOverlay
import com.openless.app.mainui.compose.designsystem.OpenLessOverlayPage
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSwipeRow
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

object TranslationSemantics {
    const val ROOT = "openless.translation.secondary"
    const val TITLE = "$ROOT.title"
    const val LIST = "$ROOT.list"
    const val SEARCH = "$ROOT.search"
    const val OUTPUT = "$ROOT.output"
    const val OUTPUT_MENU = "$ROOT.output.menu"
    const val EMPTY = "$ROOT.empty"
    const val ADD = "$ROOT.add"
    const val DELETE_ACTION_REQUIRES_OPEN_ROW = "$ROOT.delete.requires_open_row"
    fun language(id: String): String = "$ROOT.language.$id"
    fun delete(id: String): String = "${language(id)}.delete"
}

@Composable
fun TranslationScreen(
    state: TranslationState,
    onIntent: (TranslationIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    OpenLessOverlayPage(
        kind = if (state.menuOpen) OpenLessOverlay.Menu else OpenLessOverlay.None,
        modifier = Modifier.background(tokens.colors.canvas),
        floating = {
            val anchorSnapshot = anchor
            if (anchorSnapshot != null) {
                TranslationOutputMenu(
                    anchor = anchorSnapshot,
                    options = state.menuOptions,
                    selectedId = state.defaultOutputLanguageId,
                    onIntent = onIntent,
                )
            }
        },
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag(TranslationSemantics.ROOT),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                BasicText(
                    "Translation",
                    modifier = Modifier
                        .padding(top = tokens.spacing.page)
                        .testTag(TranslationSemantics.TITLE)
                        .semantics { heading() },
                    style = tokens.typography.largeTitle,
                )
                TranslationOutputSelector(
                    state = state,
                    onIntent = onIntent,
                    onAnchor = { anchor = it },
                )
                if (state.emptyGuidanceVisible) {
                    TranslationEmpty(onAdd = { onIntent(TranslationIntent.RequestAddLanguage) })
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().testTag(TranslationSemantics.LIST),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                    ) {
                        items(state.visibleLanguages, key = { it.id }) { language ->
                            TranslationLanguageRow(
                                language = language,
                                swipe = state.swipe,
                                busy = state.pendingDeleteLanguageId == language.id,
                                onIntent = onIntent,
                            )
                        }
                        if (state.visibleLanguages.isEmpty()) {
                            item {
                                BasicText("No target languages match this search.", style = tokens.typography.body)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(TranslationRouteContract.SEARCH_CLEARANCE_DP.dp))
            }
            OpenLessGlassSurface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = tokens.spacing.page, vertical = 12.dp)
                    .testTag(TranslationSemantics.SEARCH),
                contentDescription = "Target language search",
            ) {
                OpenLessSearchField(
                    query = state.query,
                    onQueryChange = { onIntent(TranslationIntent.SearchChanged(it)) },
                    placeholder = "Search target languages…",
                    contentDescription = "Search target languages",
                )
            }
        }
    }
}

@Composable
private fun TranslationOutputSelector(
    state: TranslationState,
    onIntent: (TranslationIntent) -> Unit,
    onAnchor: (IntOffset) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val selected = state.languages.firstOrNull { it.id == state.defaultOutputLanguageId }
    OpenLessGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TranslationSemantics.OUTPUT)
            .semantics {
                contentDescription = "Default output language"
                stateDescription = selected?.name ?: "Add a target language first"
            }
            .padding(tokens.spacing.card),
        contentDescription = "Default output language",
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                BasicText("Default output language", style = tokens.typography.headline)
                BasicText(selected?.name ?: "Add a target language first", style = tokens.typography.subhead)
            }
            OpenLessSemanticButton(
                label = "Choose",
                state = OpenLessComponentState(
                    contentDescription = "Choose default output language",
                ),
                onClick = { onIntent(TranslationIntent.ToggleOutputMenu) },
            )
            Spacer(
                Modifier
                    .size(tokens.spacing.touchTarget)
                    .onGloballyPositioned { onAnchor(it.positionInRoot().round()) },
            )
        }
    }
}

@Composable
private fun TranslationOutputMenu(
    anchor: IntOffset,
    options: List<TranslationLanguage>,
    selectedId: String?,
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
            label = "Default output language",
            expanded = true,
            // The empty-list panel stays open and dismissible: closing is a plain navigation
            // exit, not a language choice, so the menu host must not gate on whether any
            // enabled choice exists. The add entry below forwards to RequestAddLanguage.
            enabled = true,
            actions = if (empty) {
                listOf(
                    MenuAction(
                        label = "Add target language / 添加目标语言",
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
                if (!open) onIntent(TranslationIntent.ToggleOutputMenu)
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
    busy: Boolean,
    onIntent: (TranslationIntent) -> Unit,
) {
    val active = when (swipe) {
        is TranslationSwipeState.Dragging -> swipe.languageId == language.id
        is TranslationSwipeState.Open -> swipe.languageId == language.id
        TranslationSwipeState.Idle -> false
    }
    // The pinned MochiSwipeRow exposes no public on-reveal/on-hide callback, so the adapter
    // seam remains unwired (see the note on OpenLessSwipeRow in the mochi-adapter module). The
    // reducer exposes RowRevealed/RowHidden to mirror the real row machine as soon as the fork
    // publishes one; the delete callback itself never synthesises an open transition.
    OpenLessSwipeRow(
        title = language.name,
        rowId = language.id,
        subtitle = language.nativeName.ifBlank { null },
        enabled = true,
        deleteEnabled = !busy,
        deleteLabel = "Delete ${language.name}".trim(),
        semanticsModifier = Modifier
            .testTag(TranslationSemantics.language(language.id))
            .semantics {
                contentDescription = "${language.name} ${language.nativeName}".trim()
                stateDescription = if (active) "Delete actions revealed" else "Target language"
            },
        fullSwipe = false,
        onDelete = {
            // The reducer guard only accepts DeleteLanguage from the already-open row. The fork
            // owns the reveal gesture; this callback must not synthesize an open transition.
            onIntent(TranslationIntent.DeleteLanguage(language.id))
        },
    )
}

@Composable
private fun TranslationEmpty(onAdd: () -> Unit) {
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TranslationSemantics.EMPTY),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText("Add a target language to start translating.", style = tokens.typography.body)
        OpenLessSemanticButton(
            label = "Add target language",
            state = OpenLessComponentState(contentDescription = "Add target language"),
            modifier = Modifier.testTag(TranslationSemantics.ADD),
            onClick = onAdd,
        )
    }
}
