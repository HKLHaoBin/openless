package com.openless.app.mainui.compose.designsystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MochiSourceAdapterContractTest {
    private val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { it.resolve("app/build.gradle.kts").isFile }
    private val compose = root.resolve("app/src/main/java/com/openless/app/mainui/compose")
    private val design = compose.resolve("designsystem")
    private val api = design.resolve("OpenLessDesignSystem.kt").readText()
    private val controls = design.resolve("mochi/MochiControls.kt").readText()
    private val adapter = root.resolve("mochi-adapter/src/main/java/com/openless/app/mainui/compose/designsystem/mochi")
    private val actionsSource = adapter.resolve("ActionControls.kt").readText()
    private val text = design.resolve("mochi/MochiMeasuredText.kt").readText()

    private fun String.requireParts(vararg parts: String) {
        parts.forEach { assertTrue("Missing: $it", contains(it)) }
    }

    @Test
    fun productionControlsUseMeasuredLabelsWithoutReplacingCustomSlotsOrEditor() {
        compose.resolve("host/ComposeMochiShell.kt").readText().requireParts("SettingsRoute(", "GlobalDockAndFab(")
        compose.resolve("routes/settings/SettingsRoute.kt").readText().requireParts(
            "OpenLessSearchField(", "OpenLessSemanticButton(", "Save settings", "busy = state.feedback",
        )
        compose.resolve("components/dock/GlobalDock.kt").readText().requireParts("GlobalNavigationFab(")
        compose.resolve("components/fab/GlobalNavigationFab.kt").readText()
            .requireParts("OpenLessFloatingActionButton(")
        compose.resolve("assembly/PrimaryAssembly.kt").readText().requireParts(
            "OpenLessSemanticButton(", "OpenLessGlassSurface(", "FabRoute.CURRENT_PAGE",
            "accessibilityLabels.fabMenu", "accessibilityLabels.closeFab",
        )
        val button = api.substringAfter("fun OpenLessSemanticButton(").substringBefore("fun OpenLessSearchField(")
        button.requireParts("RowScope.()", "MochiButtonContent(label, state, content)", "tokens.spacing.touchTarget",
            "MochiTextAction(", "modifier.actionTarget(", "enabled = state.interactive", "onClick = onClick",
            "state.contentDescription", "MochiIconAction(", "if (state.busy && content == null)", "MochiProgress(")
        assertFalse(button.contains(".mochiAction("))
        val target = api.substringAfter("fun Modifier.actionTarget(").substringBefore("fun OpenLessSemanticButton(")
        target.requireParts("state.focused", "state.error", "state.stateDescription", "selected = state.selected",
            "mergeDescendants = true", "ProgressBarRangeInfo.Indeterminate", ".focusable(enabled = enabled)",
            "if (!enabled || !focused)", "KeyEventType.KeyUp && armed == event.key", "if (!focused) armed = null")
        assertFalse(target.contains(".clickable(") || target.contains(".pointerInput(") || target.contains(".mochiAction("))
        api.requireParts("OpenLessComponentState.interactive: Boolean get() = enabled && !busy",
            "state.selected || state.accent", "state.selected || state.accent -> colors.onAccentContainer",
            "disabledInk = colors.disabledContent")
        actionsSource.requireParts("MochiButton(", "MochiIconButton(", "MochiProgressRing(", "yieldToScroll = true")
        for (name in listOf("MochiTextAction", "MochiIconAction")) {
            val implementation = actionsSource.substringAfter("fun $name(").substringBefore("\n}")
            implementation.requireParts("enabled = enabled", "content = content", "yieldToScroll = true",
                "remember { ReleaseGate() }", "modifier.then(ObserveRelease(gate))", "MochiHapticSpec.Off",
                "onClick = {", "if (enabled && gate.allowed)", "feedback.tap()")
            assertEquals(1, implementation.split("onClick =").size - 1)
            assertEquals(1, implementation.split("onClick()").size - 1)
            assertFalse(implementation.contains("onClick = onClick"))
        }
        assertFalse(actionsSource.contains(".clickable(") || actionsSource.contains(".pointerInput("))
        val observer = actionsSource.substringAfter("internal class ReleaseObserver").substringBefore("@Composable")
        observer.requireParts("PointerEventPass.Initial", "it.id == owner", "!yielded && change.changedToUp()",
            "PointerEventPass.Final", "if (!change.pressed) reset()", "change.previousPressed && change.isConsumed",
            "onCancelPointerInput() = reset()", "owner = null", "gate.allowed = true")
        assertFalse(actionsSource.contains(".consume(") ||
            actionsSource.contains("detectTapGestures") || observer.contains("onClick"))
        // The segmented control's candidate helper may add its own semantics node; the
        // plain button/icon action implementations must not add a second interaction
        // takeover semantics node. Scope that check to those implementations instead of
        // banning `.semantics {` from the whole adapter file.
        listOf("MochiTextAction", "MochiIconAction").forEach { name ->
            val implementation = actionsSource.substringAfter("fun $name(").substringBefore("\n}")
            assertFalse(implementation.contains(".semantics {"))
        }
        target.requireParts("remember(enabled)", "event.nativeKeyEvent.repeatCount == 0",
            "if (!event.nativeKeyEvent.isCanceled) onClick()")
        val release = target.substringAfter("KeyEventType.KeyUp && armed == event.key")
        assertTrue(release.indexOf("armed = null") in 0 until release.indexOf("onClick()"))
        val label = controls.substringAfter("fun MochiButtonContent(")
        label.substringBefore("MochiMeasuredText(").requireParts("if (content != null)", "Row(content = content)", "return")
        label.requireParts("MochiMeasuredText(", "text = label", "tokens.colors.disabledContent",
            "state.selected || state.accent -> tokens.colors.onAccentContainer", "LocalDensity.current.fontScale <= 1f")
        val editor = api.substringAfter("fun OpenLessSearchField(").substringBefore("fun OpenLessFloatingActionButton(")
        editor.requireParts("if (topBar)", "MochiLiquidSearchBar(", "expanded = expanded",
            "onExpandedChange = onExpandedChange", "height = 44.dp", "collapseToIcon = true",
            "MochiSearchBar(", "height = tokens.spacing.searchBar", "expanded: Boolean = false",
            "contentDescription = contentDescription")
        assertFalse(editor.contains("BasicTextField(") || editor.contains("MochiSearchDecoration"))
        assertFalse(editor.contains("cancelText = contentDescription"))
        val liquid = actionsSource.substringAfter("fun MochiLiquidSearchBar(")
            .substringBefore("/** OpenLess-owned boundary over the pinned fork's non-liquid search bar. */")
        liquid.requireParts("PinnedMochiSearchBar(", "editorModifier = Modifier.semantics",
            "cancelText ?: stringResource(R.string.mochi_cancel)", "if (!enabled) disabled()")
        assertFalse(liquid.contains("openText = contentDescription") ||
            liquid.contains("clearText = contentDescription"))
        val passive = actionsSource.substringAfter("fun MochiSearchBar(")
        passive.requireParts("PinnedMochiSearchBar(", "editorModifier = Modifier.semantics",
            "if (!enabled) disabled()")
        text.requireParts("BasicText(", "autoSize = autoSize", "MochiScaleAutoSize(minFontSize",
            "performLayout(constraints, text, maxFontSize)", "minResult.hasAutoSizeOverflow",
            "while (low <= high)", "isLineEllipsized(line)", "TextOverflow.Ellipsis", "0.80f")
    }

    @Test
    fun actionsShareOneGuardedClickAndRespectMotionAndSemantics() {
        val actions = api.substringAfter("fun OpenLessSemanticButton(").substringBefore("fun OpenLessGlassSurface(")
        assertFalse(actions.contains(".clickable("))
        val fab = actions.substringAfter("fun OpenLessFloatingActionButton(")
        fab.requireParts(
            "BoxScope.()", "content = content", "tokens.spacing.fab", "MochiFabAction(",
            "state.enabled && !state.busy", "this.contentDescription = contentDescription",
            "role = Role.Button", "selected = state.selected",
            "if (!enabled) disabled()", "ProgressBarRangeInfo.Indeterminate",
        )
        assertFalse(fab.contains(".mochiAction(") || fab.contains(".clickable("))
        // The resident FAB no longer owns a Foundation click: mochiAction is gone, so the
        // only remaining click owner in app controls is none at all.
        assertEquals(0, controls.split(".clickable(").size - 1)
        assertFalse(controls.contains("fun Modifier.mochiAction("))
        val fabImpl = adapter.resolve("FabControls.kt").readText()
        fabImpl.requireParts(
            "MochiFloatingActionButton(", "remember { ReleaseGate() }", "modifier.then(ObserveRelease(gate))",
            "MochiHapticSpec.Off", "if (enabled && gate.allowed)", "enabled = enabled", "size = size",
        )
        assertFalse(fabImpl.contains(".clickable(") || fabImpl.contains("detectTapGestures") || fabImpl.contains(".pointerInput("))
        assertFalse(controls.contains("rememberInfiniteTransition"))
    }

    @Test
    fun vocabularyAddUsesVisualAccentWithoutSelectionSemantics() {
        val route = compose.resolve("routes/vocab/VocabularyRoute.kt").readText()
        val topButton = route.substringAfter("private fun VocabularyTopButton(")
            .substringBefore("private fun vocabularyError(")
        val addButton = route.substringAfter("label = \"+\"")
            .substringBefore("Spacer(modifier")
        addButton.requireParts("accent = true")
        topButton.requireParts("accent: Boolean = false", "accent = accent", "contentDescription = description")
        assertFalse(topButton.contains("selected = accent"))
        api.requireParts(
            "val accent: Boolean = false",
            "state.selected || state.accent",
            "state.selected || state.accent -> colors.onAccentContainer",
            "selected = state.selected",
        )
        controls.requireParts(
            "state.selected || state.accent -> tokens.colors.onAccentContainer",
        )
    }

    @Test
    fun segmentedControlAndListRowExposeAdapterLayerFocusAndKeyHandlingWithoutSecondTouchHandler() {
        actionsSource.requireParts(
            "fun OpenLessKeyboardFocusAction(",
            ".onFocusChanged {",
            ".onKeyEvent { event ->",
            "Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter",
            "event.nativeKeyEvent.repeatCount == 0",
            "KeyEventType.KeyUp && armedKey == event.key",
            "if (!event.nativeKeyEvent.isCanceled) onActivate()",
            "if (!focused) armedKey = null",
            ".focusable(enabled = enabled)",
        )
        // The direction-key branches live in the standalone focus action, which is
        // declared before the segmented control; extract it separately so the contract
        // can still detect a removed left/right key or a fixed (non-RTL-aware) delta.
        val focusAction = actionsSource.substringAfter("fun OpenLessSegmentedFocusAction(")
            .substringBefore("fun OpenLessSegmentedControl(")
        focusAction.requireParts(
            "Key.DirectionLeft",
            "Key.DirectionRight",
            "LocalLayoutDirection.current",
            "LayoutDirection.Rtl",
            "val rtl =",
            "val delta = if (rtl) -step else step",
            "var armedTarget by remember(enabled, resetIndex)",
            "armedTarget = candidate",
            "armedKey = null",
            "armedTarget = null",
            "onActivate(target)",
        )
        val segmented = actionsSource.substringAfter("fun OpenLessSegmentedControl(").substringBefore("fun OpenLessListRow(")
        segmented.requireParts(
            "OpenLessSegmentedFocusAction(",
            "var candidate by remember",
            "candidateSemantics",
            "val candidatePrefix =",
            "contentDescription = \"\$candidatePrefix\$candidateLabel\"",
            "onActivate = onSelect",
            "MochiSegmentedControl(",
        )
        val row = actionsSource.substringAfter("fun OpenLessListRow(").substringBefore("fun OpenLessSwitch(")
        row.requireParts(
            "OpenLessKeyboardFocusAction(enabled && onClick != null) { onClick?.invoke() }",
            "MochiListRow(",
        )
        // The adapter adds focus/key handling only; the pinned fork keeps its own
        // pointer action, and no second clickable or pointer handler is installed.
        assertFalse(actionsSource.contains(".clickable(") || actionsSource.contains(".pointerInput("))
    }

    @Test
    fun shellReadsMotionBeforeItsOwnThemeAndPassesTheResultToBothCanvasLayers() {
        fun String.function(name: String) = replace("\r\n", "\n")
            .substringAfter("fun $name(", "").substringBefore("\n}")
        val shell = compose.resolve("host/ComposeMochiShell.kt").readText().function("ComposeMochiShell")
        shell.requireParts("OpenLessCanvas(\n        appearance = shellAppearance(state.settings, lightCanvas),")
        val beforeCanvas = shell.substringBefore("OpenLessCanvas(")
        assertFalse(beforeCanvas.contains("OpenLessTheme(") || beforeCanvas.contains("CompositionLocalProvider("))

        val appearance = compose.resolve("assembly/PrimaryAssembly.kt").readText().function("shellAppearance")
        appearance.requireParts("val inherited = OpenLessTheme.tokens", "val systemReduced = currentReducedMotion()",
            "return OpenLessAppearance(", "accessibility = shellAccessibility(inherited, systemReduced),")
        assertFalse(appearance.contains("ValueAnimator") || appearance.contains("remember") ||
            appearance.contains("CompositionLocalProvider(") || appearance.contains("OpenLessTheme("))

        val bridge = adapter.resolve("OpenLessMochi.kt").readText()
        bridge.requireParts("import ui.feice.mochi.anim.mochiReduceMotion",
            "fun currentMochiReduceMotion(): Boolean = mochiReduceMotion()")
        api.requireParts("import com.openless.app.mainui.compose.designsystem.mochi.currentMochiReduceMotion",
            "fun currentReducedMotion(): Boolean = currentMochiReduceMotion()")
        val canvas = design.resolve("OpenLessCanvas.kt").readText().function("OpenLessCanvas")
        canvas.requireParts("val tokens = remember(appearance, available) {",
            "OpenLessMochiAdapter.tokens(appearance, backdropAvailable = available)",
            "val body = remember(appearance) { OpenLessMochiAdapter.tokens(appearance) }",
            "OpenLessTheme(tokens)", "LocalOpenLessTokens provides body")
        api.substringAfter("object OpenLessTheme {", "").function("invoke")
            .requireParts("MochiRoot(", "reducedMotion = tokens.motion.reduced,")
        val provider = bridge.function("MochiRoot")
        provider.requireParts("CompositionLocalProvider(", "LocalMochiReduceMotion provides if (reducedMotion) true else null,")
        assertFalse(provider.contains("mochiReduceMotion()") || provider.contains("currentMochiReduceMotion()"))
    }

    @Test
    fun keyboardSlotObservesMotionAboveItsOwnThemeWithoutRekeyingInput() {
        val source = root.resolve("app/src/main/java/com/openless/app/ComposeImeControls.kt")
            .readText().replace("\r\n", "\n")
        source.requireParts("import com.openless.app.mainui.compose.designsystem.currentReducedMotion",
            "KeyboardSlot(context, palette.surface == ImePalette.resolve(true).surface)")
        assertFalse(source.contains("ValueAnimator") || source.contains("designsystem.mochi.") ||
            source.contains("ui.feice.mochi."))

        val slot = source.substringAfter("private class KeyboardSlot(", "").substringBefore("\n}", "")
        val attach = slot.substringAfter("override fun onAttachedToWindow() {", "").substringBefore("\n    }", "")
        val view = attach.substringAfter("val view = ComposeView(context).apply {", "")
            .substringBefore("\n        }", "")
        attach.requireParts("addView(view, LayoutParams(")
        val content = view.substringAfter("\n            setContent {\n", "").substringBefore("\n            }", "")
        // A nested read would see the slot's own true override and miss recovery from zero.
        assertEquals(
            """
            val ticket = generation
            val reduced = currentReducedMotion()
            val tokens = androidx.compose.runtime.remember(reduced) {
                OpenLessMochiAdapter.tokens(OpenLessAppearance(
                    dark = dark,
                    accessibility = OpenLessAccessibilityPreferences(reduceMotion = reduced, flatDark = dark),
                ), backdropAvailable = false)
            }
            OpenLessTheme(tokens) {
                key(ticket) {
                    this@KeyboardSlot.content?.let { model ->
                        OpenLessImeControls(model) {
                            owner === attachment && generation == ticket && isShown && windowVisibility == VISIBLE
                        }
                    }
                }
            }
            """.trimIndent(),
            content.trimIndent(),
        )
    }

    @Test
    fun persistentSceneRecordsOnlyTheBackgroundAndPageBeforeFloatingChrome() {
        val shell = compose.resolve("host/ComposeMochiShell.kt").readText()
        val rootCall = shell.substringAfter("fun ComposeMochiShell(").substringBefore("fun ComposeHostFallbackNotice(")
        rootCall.requireParts("OpenLessCanvas(", "shellAppearance(", "settings = state.settings",
            "lightCanvas = lightCanvas",
            "LocalView.current.isHardwareAccelerated", "receded = detail", "HistoryDetailPhase.Closed",
            "floating = { if (primary) FloatingChrome(state, onIntent, appearancePreview.value) }",
            "key(state.bridge.route", "safeDrawingPadding()")
        assertTrue(rootCall.indexOf("OpenLessCanvas(") < rootCall.indexOf("key(state.bridge.route"))
        assertTrue(rootCall.indexOf("key(state.bridge.route") < rootCall.indexOf("safeDrawingPadding()"))
        assertFalse(rootCall.contains("fabMenuOpen") || rootCall.contains("graphicsLayer") || rootCall.contains("220.dp"))
        shell.substringAfter("private fun FloatingChrome(").requireParts("GlobalDockAndFab(", "FabPortal(")
        compose.resolve("components/dock/GlobalDock.kt").readText().requireParts("OpenLessPrimaryDock(",
            "GlobalDockContract.label", "GlobalDockSemantics.item", "if (action.enabled) onClick")
        design.resolve("OpenLessPrimaryDock.kt").readText().requireParts("MochiDockBar(",
            "height = PrimaryDockLayout.height", "sampled = tokens.glass.enabled", "itemWidth = maxWidth / labels.size")
        val bar = adapter.resolve("DockBar.kt").readText()
        bar.requireParts("MochiTabBar(", "MochiTabItem(label = label)", "MochiLucideIcon(",
            "items = items", "selectedIndex = selectedIndex ?: 0", "onSelect = select", "enabled = enabled",
            "indicator = if (selectedIndex == null) Color.Transparent else selection", "showLabels = true",
            "windowInsets = WindowInsets(0, 0, 0, 0)", "sampled && hasBackdropSource()", "MochiTheme.materials.bar",
            "enabled && release.allowed", "change.id == release.owner && change.changedToUp()",
            "PointerEventPass.Initial", "PointerEventPass.Final", "onCancelPointerInput()")
        assertFalse(bar.contains("rememberMochiTabScaffoldState") || bar.contains(".clickable("))
        shell.substringAfter("private fun FloatingChrome(").requireParts("start = PrimaryDockLayout.side",
            "end = PrimaryDockLayout.side", "bottom = PrimaryDockLayout.bottom")
        compose.resolve("assembly/PrimaryAssembly.kt").readText().requireParts("OpenLessGlassSurface(",
            "OpenLessFloatingRole.MENU", "inherited.motion.reducedTransparency",
            "lightCanvas = previewCanvas ?: lightCanvas")
        val canvas = design.resolve("OpenLessCanvas.kt").readText()
        canvas.requireParts("OpenLessTheme(tokens)", "MochiBackdropLayers(", "CanvasBackground(tokens, receded || portal.recessed)",
            "val portal = remember { OpenLessPortalHost() }", "LocalOpenLessPortal provides portal",
            "floating = { portal.Render(floating = floating) }",
            "LocalCanvasBody provides true", "LocalOpenLessTokens provides body", "floating = floating",
            "Brush.radialGradient(", "drawRect(Color.Black, alpha = mask)", "motion.backdropMillis",
            "motion.skyExitMillis", "motion.skyMillis", "if (motion.reduced) blackTarget", "if (motion.reduced) skyTarget")
        rootCall.requireParts("rememberPageEntry(state, WordEntry.entries)", "rememberPageEntry(state, SettingsEntry.entries)",
            "listOf(state.bridge.route, state.bridge.section, (state.historySecondary != null).toString())",
            "ArrayList(owner + it.name)", "fields.dropLast(1) != owner", "rememberSaveable(owner, saver = saver)",
            "OpenLessPageLayer(transparent = !wordPage)", "PrimaryRouteId.HISTORY")
        assertFalse(rootCall.contains("!wordPage && !detail"))
        canvas.requireParts("canvas = tokens.colors.canvas.copy(alpha = 0f)", "if (receded) 1f else 0f")
        shell.requireParts("val detailMounted = state.history.detail != HistoryDetailPhase.Closed",
            "detailMounted -> primaryLayer(masked = true).alpha(0f)", "!detailMounted && !secondaryDetailOpen",
            "if (detailMounted) {", "else -> Modifier.fillMaxSize()")
        assertTrue(shell.indexOf("HistorySecondaryScreen(") in 0 until shell.indexOf("if (detailMounted) {"))
        compose.resolve("history/HistoryScreen.kt").readText().requireParts(".background(tokens.colors.canvas)",
            "blocked = state.detail != HistoryDetailPhase.Closed", ".matchParentSize()", "HistoryIntent.CloseDetail",
            ".background(tokens.colors.surface, tokens.shapes.card)", ".verticalScroll(rememberScrollState())")
        assertFalse(canvas.contains("safeDrawingPadding") || canvas.contains("panelMillis"))
        val layers = adapter.resolve("BackdropLayers.kt").readText().replace("\r\n", "\n")
        layers.requireParts("MochiGraphics.blur", "MochiGraphicsLevel.High", "rememberMochiBackdrop(background = canvas)",
            "mochiBackdropSource(backdrop)", "LocalMochiBackdrop provides null, content = source",
            "LocalMochiBackdrop provides backdrop, content = floating", "MochiGlassSurface(",
            "backdrop = LocalMochiBackdrop.current")
        assertEquals(1, layers.split(".mochiBackdropSource(").size - 1)
        assertTrue(layers.contains("content = source)\n        }\n        CompositionLocalProvider(LocalMochiBackdrop provides backdrop"))
        api.requireParts("!body && tokens.glass.enabled && hasBackdropSource()", "MochiFloatingMaterial(",
            "background(tokens.colors.surface, shape)")
        adapter.resolve("OpenLessMochi.kt").readText().requireParts("MochiTheme(", "mochiGlassMaterials(",
            "MochiGlassStyle.Frosted", "MochiNoGlassShadow", "LocalMochiReduceMotion", "scrollEdge = null")
    }

    @Test
    fun vocabularyUsesRealOverlayControlsOutsideTheRecordedPage() {
        fun File.source() = readText().replace("\r\n", "\n")
        val fork = adapter.resolve("OverlayControls.kt").source()
        fork.requireParts("MochiSheet(\n        state = state", "MochiDropdown(\n        expanded = expanded",
            "MochiToastHost(state = host, modifier = modifier)", "host.showPassive(title = title, durationMillis = 2200L)",
            "if (choices.any { !it.enabled })", "enabled = enabled && item.enabled", "MochiConfirmationDialogBox(")
        val disabled = fork.substringAfter("MochiConfirmationDialogBox(").substringBefore(") { button() }")
        assertFalse(disabled.contains("menuWidth")) // Only the normal dropdown accepts this argument.
        assertFalse(fork.contains(".itemEnabled ="))
        val controls = design.resolve("OpenLessOverlayControls.kt").source()
        controls.requireParts("OverlayDropdown(", "OverlaySheet(", "OverlayToast(", "index !in available",
            "!chosen && open != expanded", "if (currentEvent === event) expire()", "if (onUndo == null)")
        val passiveNotice = controls.substringAfter("if (onUndo == null) {")
            .substringBefore("if (event != null && onUndo != null) {")
        passiveNotice.requireParts("OverlayToast(event, message,", "inset.then(enter).clearAndSetSemantics")
        assertFalse(passiveNotice.contains("56.dp - 8.dp"))
        val undoNotice = controls.substringAfter("if (event != null && onUndo != null) {")
        undoNotice.requireParts("inset.padding(top = 56.dp)")
        val portal = design.resolve("OpenLessPortal.kt").source()
        portal.requireParts("owners.lastOrNull()", "onDispose { host?.detach(slot) }", "host.isTop(slot)")
        OpenLessOverlay.entries.forEach { assertEquals(it == OpenLessOverlay.Configuration, it.recessesPage) }
        assertEquals(2200L, noticeLifetime(false))
        assertEquals(4500L, noticeLifetime(true))
        val vocabulary = compose.resolve("secondary/vocabulary")
        vocabulary.resolve("VocabularyGallery.kt").source().requireParts("OpenLessOverlayPage(",
            "floating = { VocabularyOverlays(", "list.layoutInfo.visibleItemsInfo", "Modifier.deletionTrack(")
        vocabulary.resolve("VocabularyOverlays.kt").source().requireParts("OpenLessCornerMenu(", "OpenLessSheet(",
            "OpenLessActionSheet(", "OpenLessTopNotice(", "onUndo = if (state.canUndo)")
        vocabulary.resolve("VocabularyOverlays.kt").source().requireParts(
            "val syncLabel = if (syncAvailable) \"Sync to keyboard\" else \"Sync to keyboard (unavailable)\"",
            "MenuAction(syncLabel, syncAvailable && !state.locked)",
            "1 -> if (syncAvailable) send(VocabularyAction.Sync)",
        )
        val port = compose.resolve("assembly/VocabularyPort.kt").source()
        port.requireParts("supportsUndo = false", "is VocabularyEffect.Delete -> \"remove_vocab\"",
            "is VocabularyEffect.Share, is VocabularyEffect.Sync, is VocabularyEffect.Undo ->\n                return VocabularyResult.RejectedBeforeDispatch")
    }

    @Test
    fun settingsTitleUsesLinearHandoffWithDecoupledOpaqueBar() {
        // The settings root is the only ScrollingTitle caller; its canvas may be alpha-zeroed
        // by the page layer, so the adapter must keep the page background transparent for the
        // persistent canvas while feeding the opaque form only to the bar fill.
        val navigation = design.resolve("OpenLessNavigation.kt").readText()
        navigation.requireParts(
            "barColor = tokens.colors.canvas.copy(alpha = 1f)",
            "scroll = scroll",
        )
        val scrolling = adapter.resolve("NavigationControls.kt").readText()
        scrolling.requireParts(
            "MochiTitleHandoff(distance = 36.dp, snapEnabled = false, barBackground = barColor)",
            "handoff = handoff",
            "background = canvas",
            "MochiLargeTitleScaffold(",
        )
        assertFalse(scrolling.contains("background = barColor"))
    }

    @Test
    fun pinnedSubsetStaysInternalAndCarriesDistributionNotices() {
        val resources = root.resolve("app/src/main/resources/META-INF/openless-mochi")
        resources.resolve("LICENSE.txt").readText().requireParts("Apache License", "END OF TERMS AND CONDITIONS")
        val notice = resources.resolve("NOTICE.txt").readText()
        val ledger = root.resolve("docs/mochi/SOURCE_ADAPTER.md").readText()
        listOf(OpenLessMochiAdapter.PINNED_SOURCE_REVISION,
            "4b0c26fe7b31073a9ad03fdc24a0bb2e0d04156a  mochi-compose tree",
            "25ee6810336be2bab00d489fed078b41e8ddfd10  mochi-compose/src/main/java/ui/feice/mochi/basic/Text.kt",
            "b26c3566be26acdefbd373984537e714bd6406fd  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiButtonDefaults.kt",
            "53c23f39dfd3b566daac66ea495e75564477bea8  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiButton.kt",
            "27376d88d41658cddcd4079d0b2544af7f0bfd58  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiSearchBar.kt",
            "51ac41bf754c73f231b1fc337034f72af1c691aa  mochi-compose/src/main/java/ui/feice/mochi/basic/MochiFloatingActionButton.kt",
        ).forEach { entry ->
            notice.requireParts(entry)
            ledger.requireParts(entry)
        }
        listOf(text, controls, notice).forEach {
            it.requireParts("Copyright 2026, mochi-compose contributors", "SPDX-License-Identifier: Apache-2.0",
                "Modified by OpenLess")
        }
        for (source in listOf(text, controls)) {
            assertFalse(source.lineSequence().any { it.startsWith("fun ") || it.startsWith("public ") })
            assertFalse(source.lineSequence().filter { it.startsWith("import ") }.any {
                !it.startsWith("import androidx.compose.") && !it.startsWith("import kotlin.math.") &&
                    !it.startsWith("import com.openless.app.mainui.compose.designsystem.")
            })
        }
        compose.walkTopDown().onEnter { it != design }.filter { it.extension == "kt" }.forEach {
            assertFalse(it.path, it.readText().contains("designsystem.mochi."))
        }
    }

    @Test
    fun vocabularyKeysDoNotReplaceForkGesturesOrEditableActions() {
        val keys = actionsSource.substringAfter("fun Modifier.controlKeys(").substringBefore("\n}")
        keys.requireParts("remember(enabled, value)", "if (!focused) armed = null", ".focusable(enabled = enabled)",
            "if (!enabled || !focused)", "native.isCanceled -> armed = null", "native.repeatCount == 0",
            "KeyEventType.KeyUp", "armed == event.key")
        val release = keys.substringAfter("val commit =")
        assertTrue(release.indexOf("armed = null") in 0 until release.indexOf("activate(event.key)"))
        val controls = actionsSource.substringAfter("fun OpenLessSegmentedControl(")
        controls.requireParts("MochiSegmentedControl(", "onSelect = select", "horizontal = true",
            "MochiSwitch(", "onCheckedChange = change", "controlKeys(enabled, checked) { change(!checked) }",
            "MochiTextField(", "onValueChange = onValueChange")
        for (owner in listOf(".clickable(", ".pointerInput(", "ObserveRelease(", "onClick {", "setText {")) {
            assertFalse(owner, owner in keys || owner in controls)
        }
    }

    @Test
    fun vocabularyVisibleControlsCrossTheOpenLessBoundaryIntoThePinnedFork() {
        val route = compose.resolve("routes/vocab/VocabularyRoute.kt").readText()
        route.requireParts("OpenLessSegmentedControl(", "OpenLessListRow(", "OpenLessSwitch(")
        api.requireParts("OpenLessListRow", "OpenLessSegmentedControl", "OpenLessSwitch")
        actionsSource.requireParts(
            "MochiSegmentedControl(", "MochiListRow(", "MochiSwitch(",
            "fun OpenLessSegmentedControl(", "fun OpenLessListRow(", "fun OpenLessSwitch(",
        )
        // Review item 2: the adapter-boundary action row adds its own keyboard focus target and
        // key-event activation on top of the pinned fork's pointer/accessibility tap; the
        // operable condition matches the fork (onClick owner supplied and enabled), disabled
        // rows stay non-focusable, and the arm clears on focus loss or a cancelled press.
        val rowTarget = actionsSource.substringAfter("private fun rowKeyboardTarget(").substringBefore("@Composable\nfun OpenLessListActionRow(")
        rowTarget.requireParts(
            "val operable = enabled && onClick != null",
            "var focused by remember(identity) { mutableStateOf(false) }",
            "var armed by remember(identity, operable) { mutableStateOf<Key?>(null) }",
            "Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter",
            "event.nativeKeyEvent.repeatCount == 0",
            "armed = event.key",
            "armed == event.key",
            "armed = null",
            "if (!event.nativeKeyEvent.isCanceled) onClick!!()",
            ".focusable(enabled = operable)",
            "if (!focused) armed = null",
        )
        assertFalse(rowTarget.contains(".clickable(") || rowTarget.contains(".pointerInput(") ||
            rowTarget.contains("detectTapGestures"))
        // Review 6477740990 item 3: the wrapper keys the vendor row on its stable id so a list
        // reorder disposes the previous row subtree (and its retained pointer gesture) before
        // the slot binds to the replacement row; the key arm/focus state restart on identity
        // change instead of firing on the replacement row's retained callback.
        val actionRow = actionsSource.substringAfter("fun OpenLessListActionRow(").substringBefore("fun OpenLessSwitch(")
        actionRow.requireParts(
            "MochiListRow(",
            "key(rowId) {",
            ".then(rowKeyboardTarget(identity = rowId, enabled = enabled, onClick = onClick))",
            "onClick = onClick,",
            "enabled = enabled,",
        )
        // The arm clears before the retained onClick fires, so a matching key-up activates
        // once; blur and a cancelled press already clear the arm in the rowTarget guard above.
        assertTrue(rowTarget.indexOf("armed = null") <
            rowTarget.indexOf("if (!event.nativeKeyEvent.isCanceled) onClick!!()"))
        // Review item 7: the clear belongs to the matching key-up branch only. The match test
        // (`armed == event.key`) appears before the `armed = null` clear, and the non-matching
        // key-up case, a cancelled press, blur and the disabled/non-operable guard each keep the
        // arm behavior distinct; the retained onClick fires once on the matching, non-cancelled
        // key-up, so a repeated release or a mismatched key cannot re-trigger the row.
        val keyUpGuard = rowTarget.indexOf("event.type == KeyEventType.KeyUp && armed == event.key")
        val clearIndex = rowTarget.indexOf("armed = null", rowTarget.indexOf("KeyUp"))
        val onClickIndex = rowTarget.indexOf("if (!event.nativeKeyEvent.isCanceled) onClick!!()")
        assertTrue(keyUpGuard in 0 until clearIndex && clearIndex < onClickIndex)
        assertTrue(rowTarget.contains("if (!operable || !focused) return@onKeyEvent false"))
        assertTrue(rowTarget.contains("if (!focused) armed = null"))
        // Review 6475213595 item 4: the press-once boundary is asserted from the actual key
        // branches rather than by counting `onClick!!()` occurrences in source text, which a
        // `repeat(2) { onClick!!() }` wrapper would hide. The retained callback still has a
        // single invocation site; the matching non-cancelled key-up fires it once, the
        // repeatCount == 0 key-down guard blocks repeated key-downs, a mismatched key falls
        // through to `else -> false`, a cancelled press skips the callback, blur clears the
        // arm, and a disabled/non-operable row returns false before focus or key handling
        // reaches the retained onClick.
        val onClickSites = rowTarget.split("onClick!!()").size - 1
        assertEquals(1, onClickSites)
        val keyDownBranch = rowTarget.substringAfter("KeyEventType.KeyDown")
        val keyUpBranch = rowTarget.substringAfter("KeyEventType.KeyUp")
        // The repeated key-down (repeatCount > 0) never reaches the arm assignment; the arm
        // assignment lives only inside the repeatCount == 0 guard.
        assertTrue(keyDownBranch.indexOf("armed = event.key") > keyDownBranch.indexOf("repeatCount == 0"))
        // The callback fires only on the matching, non-cancelled key-up branch; the mismatched
        // and cancelled branches contain no second callback site.
        assertTrue(keyUpBranch.indexOf("if (!event.nativeKeyEvent.isCanceled) onClick!!()") in
            0 until keyUpBranch.indexOf("else -> false"))
        assertTrue(rowTarget.contains("else -> false"))
        assertTrue(rowTarget.contains("if (!event.nativeKeyEvent.isCanceled) onClick!!()"))
        // Review 6475213595 item 3: the adapter layer draws its own focus outline on the row
        // (border, focus color, rounded shape) without adding a second touch/pointer handler;
        // the outline is suppressed on blur and on a disabled/non-operable row.
        rowTarget.requireParts(
            "val focusOutline = MochiTheme.colorScheme.primary",
            ".border(",
            "if (operable && focused) focusOutline else Color.Transparent",
            "RoundedCornerShape(12.dp)",
        )
        assertFalse(rowTarget.contains(".pointerInput(") || rowTarget.contains("detectTapGestures"))
        assertEquals("afc2511e2d3527916d25bea641d1f724f47b3d1b", OpenLessMochiAdapter.PINNED_SOURCE_REVISION)
    }

    @Test
    fun seedSwatchKeepsPerOptionSeedPreviewConsistentAcrossEnabledAndDisabledStates() {
        val seedSource = adapter.resolve("SeedControls.kt").readText()
        val enabledBranch = seedSource.substringAfter("if (enabled) {").substringBefore("} else {")
        enabledBranch.requireParts("MochiSeedSwatch(", "seed = seed,", "selected = selected,", "onClick = onClick,")
        // The disabled/non-interactive preview keeps the option's own seed container at a
        // reduced alpha, the selected ring still marks the current choice, and the
        // interactive library swatch is not mounted behind the fence.
        val disabledBranch = seedSource.substringAfter("} else {")
        disabledBranch.requireParts("container.copy(alpha = SwatchDisabledSeedAlpha)", "CircleShape",
            "selected", "clearAndSetSemantics {}")
        assertFalse(disabledBranch.contains("MochiSeedSwatch("))
        // The public facade passes the actual option seed through as its own disabled
        // container, so the preview and the applied color stay tied to the same option.
        val facade = api.substringAfter("fun OpenLessSeedSwatch(")
        facade.requireParts("PinnedOpenLessSeedSwatch(", "seed = seed,", "container = seed,")
    }

    @Test
    fun keyboardFeedbackControlsCrossTheOpenLessBoundaryIntoThePinnedFork() {
        val screen = compose.resolve("secondary/settings/SettingsSecondaryScreen.kt").readText()
        screen.requireParts(
            "OpenLessSegmentedControl(", "OpenLessSwitch(", "OpenLessSlider(", "OpenLessStepSlider(",
        )
        api.requireParts("OpenLessSlider", "OpenLessStepSlider")
        actionsSource.requireParts(
            "MochiSlider(", "MochiStepSlider(",
            "fun OpenLessSlider(", "fun OpenLessStepSlider(",
        )
        assertFalse(screen.contains("import ui.feice.mochi"))
    }
}
