package com.openless.app.mainui.compose.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.components.DockLabels
import com.openless.app.mainui.compose.assembly.*
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.components.dock.DockRootPage
import com.openless.app.mainui.compose.components.dock.GlobalDockAndFab
import com.openless.app.mainui.compose.designsystem.PrimaryDockLayout
import com.openless.app.mainui.compose.designsystem.OpenLessAppearancePreview
import com.openless.app.mainui.compose.designsystem.OpenLessCanvas
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessLightCanvas
import com.openless.app.mainui.compose.designsystem.OpenLessPageLayer
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.history.HistoryDetailPhase
import com.openless.app.mainui.compose.history.HistoryIntent
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryScreen
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsIntent
import com.openless.app.mainui.compose.navigation.FabRoute
import com.openless.app.mainui.compose.navigation.GlobalNavigationAccessibilityLabels
import com.openless.app.mainui.compose.navigation.PrimaryRouteId
import com.openless.app.mainui.compose.navigation.ScrollPositionPx
import com.openless.app.mainui.compose.navigation.toFabRouteOrNull
import com.openless.app.mainui.compose.overview.OverviewIntent
import com.openless.app.mainui.compose.routes.home.HomeRoute
import com.openless.app.mainui.compose.routes.settings.SettingsRoute
import com.openless.app.mainui.compose.routes.styles.StyleRoute
import com.openless.app.mainui.compose.routes.vocab.VocabularyRoute
import com.openless.app.mainui.compose.routes.vocab.VocabularyRouteIntent
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryEntry
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryScreen

internal object ComposeHostGlobalNavigationContract {
    val labels = DockLabels(
        overview = "Overview",
        history = "History",
        vocabulary = "Vocabulary",
        settings = "Settings",
        style = "Styles",
        myStyles = "My styles",
        marketplace = "Market",
        translation = "Translate",
    )
    val accessibilityLabels = GlobalNavigationAccessibilityLabels(
        dock = "Primary navigation",
        openFab = "Open navigation actions",
        closeFab = "Close navigation actions",
        fabMenu = "Navigation actions",
    )
}

/**
 * The explicit Compose candidate shell owns presentation only. Android
 * capabilities stay with native owners and Views remains selectable.
 *
 * The shared canvas and atmosphere are siblings of the safe-area content. They
 * therefore remain fixed when a future shell surface applies a transition.
 */
@Composable
fun ComposeMochiShell(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    modifier: Modifier = Modifier,
    lightCanvas: OpenLessLightCanvas = OpenLessTheme.tokens.appearance.lightCanvas,
) {
    // Share the page's visibility decision with the sibling chrome, not its transform.
    val words = rememberPageEntry(state, WordEntry.entries)
    val preferences = rememberPageEntry(state, SettingsEntry.entries)
    val route = state.primaryNavigation.route
    val wordPage = route.id == PrimaryRouteId.VOCABULARY && words.value != null
    val settingsPage = preferences.value != null && (route.id == PrimaryRouteId.SETTINGS || route.id == PrimaryRouteId.HOME)
    val primary = !state.recoveryClosed && state.historySecondary == null && !wordPage && !settingsPage &&
        route.toFabRouteOrNull() != FabRoute.MARKET && route.toFabRouteOrNull() != FabRoute.TRANSLATION
    // HistoryDetailSheet is a real 82%-height sheet. The FAB flyout is not.
    val detail = !state.recoveryClosed && state.history.detail != HistoryDetailPhase.Closed && (state.historySecondary != null ||
        (primary && ComposeHostRouteRegistry.registrationFor(state.bridge.route)?.id == PrimaryRouteId.HISTORY))
    // Session-scope preview holder. The indices survive a configuration-change
    // recreation through the saved instance bundle. Within the running session
    // the preview drives the shell canvas and navigation appearance, but it
    // never rides the frozen settings draft, a save intent, or persisted storage;
    // choices that were never saved do not reappear after a restart. Saved
    // settings state lives independently in the settings reducer.
    val appearancePreview = rememberSaveable(saver = AppearancePreviewStateSaver) {
        mutableStateOf(OpenLessAppearancePreview())
    }
    OpenLessCanvas(
        appearance = shellAppearance(
            settings = state.settings,
            lightCanvas = lightCanvas,
            preview = appearancePreview.value,
            accentSeed = appearancePreview.value.accent?.seed ?: Color.Unspecified,
            languageTag = appearancePreview.value.languageTag,
        ),
        hardwareAccelerated = LocalView.current.isHardwareAccelerated,
        modifier = modifier,
        receded = detail,
        floating = { if (primary) FloatingChrome(state, onIntent, appearancePreview.value) },
    ) {
        OpenLessPageLayer(transparent = !wordPage) {
            DockRootPage(state.primaryNavigation.selectedDockItem.takeIf { primary }) {
                ShellStage {
                    key(state.bridge.route, state.bridge.section, state.historySecondary != null) {
                        val safe = Modifier.fillMaxSize().safeDrawingPadding()
                        val source = if (route.id == PrimaryRouteId.SETTINGS) {
                            Modifier.fillMaxSize().windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                            )
                        } else safe
                        ComposeMochiShellContent(
                            state, onIntent, safe, source, words, preferences, primary, detail,
                            appearancePreview,
                        )
                    }
                }
            }
        }
    }
}

// rememberSaveable inputs invalidate live state, but do not validate a restored
// value. Save the owning route alongside the enum, never an editor draft.
@Composable
private fun <T : Enum<T>> rememberPageEntry(state: ComposeHostState, entries: List<T>): MutableState<T?> {
    val owner = listOf(state.bridge.route, state.bridge.section, (state.historySecondary != null).toString())
    val saver = Saver<MutableState<T?>, Any>(
        save = { page -> page.value?.let { ArrayList(owner + it.name) } },
        restore = { saved ->
            val fields = saved as? List<*>
            if (fields == null || fields.size != owner.size + 1 || fields.dropLast(1) != owner) null
            else mutableStateOf<T?>(entries.firstOrNull { it.name == fields.last() })
        },
    )
    return rememberSaveable(owner, saver = saver) { mutableStateOf<T?>(null) }
}

@Composable
private fun ComposeHostFallbackNotice(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    modifier: Modifier,
    languageTag: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val history = state.historySecondary
    val covered = state.history.detail != HistoryDetailPhase.Closed ||
        history?.detailOpen == true || history?.menuOpen == true ||
        history?.liftedRecordId != null || history?.selection?.isSelecting == true
    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth(), content = content)
        if (!covered) ComposeHostChrome(state, onIntent, secondary = true, languageTag = languageTag)
    }
}

@Composable
private fun ComposeMochiShellContent(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    modifier: Modifier,
    sourceModifier: Modifier,
    wordState: MutableState<WordEntry?>,
    preferencesState: MutableState<SettingsEntry?>,
    primary: Boolean,
    detail: Boolean,
    appearancePreview: MutableState<OpenLessAppearancePreview>,
) {
    // A terminal host only accepts ReturnToViews. A restored sheet or FAB must not trap focus.
    if (state.recoveryClosed) {
        Box(modifier.padding(vertical = OpenLessTheme.tokens.spacing.section)) {
            ComposeHostChrome(
                state = state,
                onIntent = onIntent,
                languageTag = appearancePreview.value.languageTag,
            )
        }
        return
    }
    var words by wordState
    var preferences by preferencesState
    val section = preferences
    val entry = words
    val route = state.primaryNavigation.route
    val wordList = rememberSaveableStateHolder()
    val history = state.historySecondary != null
    val settings = route.id == PrimaryRouteId.SETTINGS
    // A statistic card, dictionary overlay or detail sheet owns its own transform.
    // Only an actual hierarchy is allowed to translate both layers.
    val fromFab = state.historySecondary?.route?.entry == HistorySecondaryEntry.GLOBAL_FAB
    val stylePage = route.toFabRouteOrNull() == FabRoute.MARKET || route.toFabRouteOrNull() == FabRoute.TRANSLATION
    val hierarchy = !detail && (settings || fromFab || stylePage || (route.id == PrimaryRouteId.HOME && section != null))
    ShellLevel(open = !primary, push = hierarchy, source = {
        // Keep the exact settings scroll/focus subtree, not a second copy of its business state.
        // Other host destinations own their own saveable list/route restoration.
        if (primary || settings || (route.id == PrimaryRouteId.HOME && (section != null || fromFab))) {
            Box(sourceModifier) {
                if (primary) PrimaryBack(state, onIntent)
                PrimaryContent(
                    state, onIntent, primary, detail,
                    { words = it }, { preferences = it }, wordList,
                    appearancePreview.value, { appearancePreview.value = it },
                )
            }
        }
    }) {
        key(state.bridge.route, state.bridge.section, history, section, entry) {
            Box(modifier = modifier) {
                if (state.historySecondary != null) {
                    ComposeHostFallbackNotice(
                        state,
                        onIntent,
                        Modifier.fillMaxSize(),
                        languageTag = appearancePreview.value.languageTag,
                    ) {
                        val tokens = OpenLessTheme.tokens
                        HistoryFrame(
                        state = state.historySecondary,
                        items = state.history.items,
                        detailMounted = detail,
                        clearQuery = { onIntent(ComposeHostIntent.HistoryQueryChanged("")) },
                        dispatch = { onIntent(ComposeHostIntent.HistorySecondary(it)) },
                    ) { records, dispatch ->
                        val secondaryDetailOpen = state.historySecondary.detailOpen
                        val detailMounted = state.history.detail != HistoryDetailPhase.Closed
                        HistorySecondaryScreen(
                            state = state.historySecondary,
                            history = state.history,
                            records = records,
                            onQueryChange = { value -> onIntent(ComposeHostIntent.HistoryQueryChanged(value)) },
                            onRetry = { onIntent(ComposeHostIntent.History(HistoryIntent.Retry)) },
                            onIntent = dispatch,
                            onOpenRecord = { value -> onIntent(ComposeHostIntent.HistoryRecordOpened(value)) },
                            modifier = when {
                                // Keep the filtered list and scroll position mounted. Only the later
                                // HistoryScreen draws a list; its full-size scrim owns dismissal.
                                detailMounted -> primaryLayer(masked = true).alpha(0f)
                                secondaryDetailOpen -> Modifier.fillMaxSize()
                                    .semantics(mergeDescendants = true) { invisibleToUser() }
                                else -> Modifier.fillMaxSize()
                            },
                        )
                        if (state.history.listPhase == HistoryListPhase.Ready && state.history.hasMore &&
                            !detailMounted && !secondaryDetailOpen && !state.historySecondary.menuOpen &&
                            state.historySecondary.liftedRecordId == null && !state.historySecondary.selection.isSelecting
                        ) {
                            OpenLessSemanticButton(
                                label = "Load more",
                                state = OpenLessComponentState(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = tokens.spacing.dockClearance),
                                onClick = { onIntent(ComposeHostIntent.History(HistoryIntent.LoadMore)) },
                            )
                        }
                        if (detailMounted) {
                            HistoryScreen(
                                state = state.history,
                                onIntent = { onIntent(ComposeHostIntent.History(it)) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        }
                    }
                    return@Box
                }
                when {
                    route.id == PrimaryRouteId.VOCABULARY && entry != null -> {
                        val refresh = { onIntent(ComposeHostIntent.Vocabulary(VocabularyRouteIntent.Refresh)) }
                        VocabularyPage(state, entry, refresh) { words = null; refresh() }
                    }
                    section != null && (route.id == PrimaryRouteId.SETTINGS || route.id == PrimaryRouteId.HOME) ->
                        SecondarySettings(
                            section,
                            keyboardState = state.keyboard,
                            onKeyboardIntent = { onIntent(ComposeHostIntent.Keyboard(it)) },
                            returnToViews = { onIntent(ComposeHostIntent.ReturnToViews) },
                            close = { preferences = null },
                            languageTag = appearancePreview.value.languageTag,
                        )
                    route.toFabRouteOrNull() == FabRoute.MARKET -> MarketPage()
                    route.toFabRouteOrNull() == FabRoute.TRANSLATION -> TranslationPage()
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun PrimaryContent(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    primary: Boolean,
    detail: Boolean,
    openWords: (WordEntry) -> Unit,
    openSettings: (SettingsEntry) -> Unit,
    wordList: SaveableStateHolder,
    appearancePreview: OpenLessAppearancePreview,
    onAppearancePreviewChange: (OpenLessAppearancePreview) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val connectionCopy = when (state.bridge.connection) {
        ConnectionState.IDLE -> "Compose host is idle."
        ConnectionState.CONNECTING -> "Connecting native presentation bridge…"
        ConnectionState.READY -> "Typed native bridge is ready. Views remains available."
        ConnectionState.FAILED -> "Native presentation bridge failed; no silent fallback was performed."
    }
    Box(primaryLayer(state.primaryNavigation.fabMenuOpen)) {
        val registeredRoute = state.primaryNavigation.route.id
        // A retained source is not the foreground, even if its notice is still current.
        val showRecovery = primary && !state.primaryNavigation.fabMenuOpen
        if (registeredRoute == com.openless.app.mainui.compose.navigation.PrimaryRouteId.STYLES) {
            Column(modifier = Modifier.fillMaxSize()) {
                StyleRoute(
                    reserveDockClearance = false,
                    state = state.style,
                    onIntent = { value -> onIntent(ComposeHostIntent.Style(value)) },
                    modifier = Modifier.weight(1f),
                    languageTag = appearancePreview.languageTag,
                )
                if (showRecovery) ComposeHostChrome(
                    state = state, onIntent = onIntent, languageTag = appearancePreview.languageTag,
                )
            }
        } else if (registeredRoute == com.openless.app.mainui.compose.navigation.PrimaryRouteId.SETTINGS) {
            Column(modifier = Modifier.fillMaxSize()) {
                SettingsRoute(
                    reserveDockClearance = false,
                    state = state.settings,
                    onIntent = { value -> onIntent(ComposeHostIntent.Settings(value)) },
                    openEntry = { entry -> openSettings(entry) },
                    modifier = Modifier.weight(1f),
                    appearancePreview = appearancePreview,
                    onAppearancePreviewChange = onAppearancePreviewChange,
                    onOpenAboutEntry = { entry -> openSettings(entry.toSettingsEntry()) },
                    linksContent = {
                        SettingsLinks(
                            openSettings,
                            { onIntent(ComposeHostIntent.Overview(OverviewIntent.OpenHistory)) },
                            languageTag = appearancePreview.languageTag,
                        )
                    },
                )
                // Keep the recovery chrome row's layout slot mounted while a notice exists, even
                // when the Help/About detail covers the source: the weight(1f) settings body then
                // keeps the same viewport height and its scroll range does not shrink and clamp the
                // retained offset. The covered chrome stays non-operable instead of exiting the
                // layout; the destination hit surface and LocalFront exclusion already shield it
                // from pointer, focus and keyboard activation.
                // The recovery row shares the Column as a bounded weight sibling rather than an
                // unrestricted non-weight child: under compact heights or large fonts the notice
                // cards and return button cannot measure away the whole body slot, so the Help/About
                // entries and the Voice/Keyboard/Developer/History shortcuts stay reachable inside
                // their own scrollable body region while the recovery region scrolls separately.
                if (state.connectionNotice != null || state.migrationNotice != null) {
                    ComposeHostChrome(
                        state = state,
                        onIntent = onIntent,
                        languageTag = appearancePreview.languageTag,
                        operable = showRecovery,
                        modifier = Modifier.weight(0.35f, fill = false),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = tokens.spacing.page,
                        top = tokens.spacing.section,
                        end = tokens.spacing.page,
                        bottom = if (registeredRoute == PrimaryRouteId.HISTORY) tokens.spacing.dockClearance else 0.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                when (ComposeHostRouteRegistry.registrationFor(state.bridge.route)?.id) {
                    PrimaryRouteId.HOME -> key(state.bridge.route, state.bridge.section) {
                        HomeRoute(
                            reserveDockClearance = false,
                            state = overviewUiStateForHost(state.bridge, state.history),
                            onIntent = { value -> onIntent(ComposeHostIntent.Overview(value)) },
                            onShortcut = { destination -> openSettings(settingsEntryForShortcut(destination)) },
                            initialScrollPosition = scrollPositionForRoute(state.bridge),
                            onScrollPositionChanged = { position ->
                                onIntent(ComposeHostIntent.Bridge(scrollPositionRestoreIntent(state.bridge, position)))
                            },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            languageTag = appearancePreview.languageTag,
                        )
                    }
                    PrimaryRouteId.HISTORY -> key(state.bridge.route, state.bridge.section) {
                        HistoryScreen(
                            state = state.history,
                            onIntent = { value -> onIntent(ComposeHostIntent.History(value)) },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                    PrimaryRouteId.VOCABULARY -> key(state.bridge.route, state.bridge.section) {
                        // Close refreshes the dictionary. Never let the short loading layout
                        // consume and clamp the saved LazyColumn index and row offset.
                        val placeholder = state.bridge.vocabularyLoading ||
                            state.bridge.connection == ConnectionState.CONNECTING || state.bridge.vocabulary.isEmpty()
                        val render: @Composable (ScrollPositionPx) -> Unit = { initial ->
                            VocabularyRoute(
                                reserveDockClearance = false,
                                state = state.bridge,
                                filter = state.vocabularyFilter,
                                onIntent = { value ->
                                    when (value) {
                                        VocabularyRouteIntent.Add -> openWords(WordEntry.Add)
                                        VocabularyRouteIntent.Menu -> openWords(WordEntry.Menu)
                                        else -> {
                                            if (placeholder && value is VocabularyRouteIntent.SetFilter &&
                                                value.filter != state.vocabularyFilter
                                            ) wordList.removeState("words")
                                            onIntent(ComposeHostIntent.Vocabulary(value))
                                        }
                                    }
                                },
                                onBridgeIntent = { value -> onIntent(ComposeHostIntent.Bridge(value)) },
                                initialScrollPosition = initial,
                                onScrollPositionChanged = { position ->
                                    onIntent(ComposeHostIntent.Bridge(scrollPositionRestoreIntent(state.bridge, position)))
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                languageTag = appearancePreview.languageTag,
                            )
                        }
                        if (placeholder) {
                            render(ScrollPositionPx(0))
                        } else wordList.SaveableStateProvider("words") {
                            val initial = rememberSaveable(saver = InitialWordScroll) {
                                scrollPositionForRoute(state.bridge)
                            }
                            render(initial)
                        }
                    }
                    else -> {
                        BasicText(
                            text = "OpenLess",
                            modifier = Modifier.semantics { heading() },
                            style = tokens.typography.largeTitle,
                        )
                        BasicText(
                            text = "Compose host candidate",
                            style = tokens.typography.title,
                        )
                        OpenLessGlassSurface(
                            modifier = Modifier.fillMaxWidth(),
                            contentDescription = "Compose host status",
                        ) {
                            Column(
                                modifier = Modifier.padding(tokens.spacing.card),
                                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                            ) {
                                BasicText(
                                    text = "${state.bridge.route} · ${state.bridge.section}",
                                    style = tokens.typography.headline,
                                )
                                BasicText(
                                    text = connectionCopy,
                                    style = tokens.typography.body,
                                )
                                BasicText(
                                    text = state.nativeControlsUnavailableNotice,
                                    style = tokens.typography.footnote,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
                // Only this branch mounts the primary HistoryScreen and its scrim.
                if (showRecovery && !detail) ComposeHostChrome(
                    state = state, onIntent = onIntent, languageTag = appearancePreview.languageTag,
                )
            }
        }
    }
}

@Composable
private fun FloatingChrome(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    appearancePreview: OpenLessAppearancePreview,
) {
    // An explicit preview language owns the chrome labels. When the preview has
    // not chosen a language (null), defer to the system locale instead of
    // pinning English; an explicit English choice still renders English. The
    // platform locale list is an android.os.LocaleList, not a Kotlin List: its
    // public count/empty APIs are size()/isEmpty() and its lookup is get(int),
    // not Kotlin List properties; guard an empty list and a missing first entry
    // instead of calling a missing firstOrNull() member.
    val locales = LocalConfiguration.current.locales
    val systemZh = if (locales.isEmpty()) {
        false
    } else {
        locales[0]?.language?.startsWith("zh") ?: false
    }
    val chinese = openlessIsChinese(appearancePreview.languageTag)
    val labels = ComposeHostGlobalNavigationContract.labels
    val descriptions = ComposeHostGlobalNavigationContract.accessibilityLabels
    val fabFocusRequester = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(state.primaryNavigation.fabMenuOpen) {
        if (!state.primaryNavigation.fabMenuOpen) fabFocusRequester.requestFocus()
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(primaryLayer(state.primaryNavigation.fabMenuOpen)) {
            GlobalDockAndFab(
                state = state.primaryNavigation.copy(
                    fabMenuOpen = false,
                    enabled = state.primaryNavigation.enabled && !state.primaryNavigation.fabMenuOpen,
                ),
                labels = if (chinese) labels.copy(
                    overview = "概览", vocabulary = "词典", style = "风格", settings = "设置",
                    currentPage = "当前页面", marketplace = "市场", translation = "翻译", history = "历史",
                ) else labels,
                accessibilityLabels = if (chinese) descriptions.copy(
                    dock = "主导航", openFab = "打开更多菜单", closeFab = "关闭更多菜单",
                ) else descriptions,
                onIntent = { value -> onIntent(ComposeHostIntent.PrimaryNavigation(value)) },
                fabFocusRequester = fabFocusRequester,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = PrimaryDockLayout.side,
                        end = PrimaryDockLayout.side,
                        bottom = PrimaryDockLayout.bottom,
                    ),
            )
        }
        if (state.primaryNavigation.fabMenuOpen) {
            FabPortal(
                labels = if (chinese) labels.copy(
                    overview = "概览", vocabulary = "词典", style = "风格", settings = "设置",
                    currentPage = "当前页面", marketplace = "市场", translation = "翻译", history = "历史",
                ) else labels,
                accessibilityLabels = if (chinese) descriptions.copy(
                    dock = "主导航", openFab = "打开更多菜单", closeFab = "关闭更多菜单",
                    fabMenu = "更多导航操作",
                ) else descriptions,
                enabled = state.primaryNavigation.enabled,
                languageTag = appearancePreview.languageTag,
            ) { value ->
                onIntent(ComposeHostIntent.PrimaryNavigation(value))
            }
        }
    }
}

// A restored LazyListState already owns the position. Never scrollBy bridge pixels again.
private val InitialWordScroll = Saver<ScrollPositionPx, Int>(save = { 0 }, restore = { ScrollPositionPx(it) })

/**
 * Bundle-only restore for the appearance preview indices. Restoring across a
 * configuration change does not make the choice a persisted setting; the preview
 * still never leaves the session composition or rides a settings save intent.
 */
private val AppearancePreviewStateSaver = Saver<MutableState<OpenLessAppearancePreview>, Any>(
    save = { state ->
        listOf(state.value.accentIndex, state.value.canvasIndex, state.value.languageIndex)
    },
    restore = { saved ->
        val fields = saved as? List<*>
        mutableStateOf(
            OpenLessAppearancePreview(
                accentIndex = (fields?.getOrNull(0) as? Int) ?: OpenLessAppearancePreview.UNSET,
                canvasIndex = (fields?.getOrNull(1) as? Int) ?: OpenLessAppearancePreview.UNSET,
                languageIndex = (fields?.getOrNull(2) as? Int) ?: OpenLessAppearancePreview.UNSET,
            ),
        )
    },
)

@Composable
private fun ComposeHostChrome(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    secondary: Boolean = false,
    languageTag: String? = null,
    operable: Boolean = true,
    modifier: Modifier = Modifier,
) {
    // CLOSED is itself a notice, even when a restored sheet or FAB is still in state.
    if (state.connectionNotice == null && state.migrationNotice == null) return
    val tokens = OpenLessTheme.tokens
    // The restore button follows the preview language instead of the system Locale:
    // an English system with a Chinese preview must not render an English restore label.
    val chinese = openlessIsChinese(languageTag)
    Column(
        modifier = modifier
            .testTag("host.recovery")
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.page, vertical = if (secondary) tokens.spacing.page else 0.dp),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        HostRecovery(state, onIntent, languageTag = languageTag, enabled = operable)
        OpenLessSemanticButton(
            label = if (chinese) "返回原界面" else "Return to original interface",
            state = OpenLessComponentState(enabled = operable),
            modifier = if (secondary) Modifier else Modifier.fillMaxWidth(),
            onClick = { onIntent(ComposeHostIntent.ReturnToViews) },
        )
    }
}