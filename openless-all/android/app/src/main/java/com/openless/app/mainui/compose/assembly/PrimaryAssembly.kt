package com.openless.app.mainui.compose.assembly

import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import android.animation.ValueAnimator
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openless.app.mainui.components.DockLabels
import com.openless.app.mainui.compose.components.fab.GlobalFabSemantics
import com.openless.app.mainui.compose.designsystem.*
import com.openless.app.mainui.compose.host.ComposeHostIntent
import com.openless.app.mainui.compose.host.ComposeHostState
import com.openless.app.mainui.compose.navigation.*
import com.openless.app.mainui.compose.routes.settings.*
import com.openless.app.mainui.compose.routes.styles.StyleRouteIntent

@Composable
internal fun shellAppearance(
    settings: SettingsRouteState,
    lightCanvas: OpenLessLightCanvas,
    preview: OpenLessAppearancePreview = OpenLessAppearancePreview(),
    accentSeed: Color = Color.Unspecified,
    languageTag: String? = preview.languageTag,
): OpenLessAppearance {
    val inherited = OpenLessTheme.tokens
    // Observe above the canvas theme: its own true override would mask system recovery.
    val systemReduced = currentReducedMotion()
    val snapshotTheme = (settings.load as? SettingsRouteLoad.Ready)?.snapshot?.theme
    // A definitive Error/Conflict failure was not written, so the presentation
    // falls back to the authoritative snapshot theme; the retained draft still
    // allows a later retry. An Uncertain outcome keeps the draft behind the
    // unresolved fence until an authoritative read arrives.
    val definitiveFailure = settings.feedback is SettingsRouteFeedback.Error ||
        settings.feedback is SettingsRouteFeedback.Conflict
    val resolvedTheme = if (definitiveFailure) {
        snapshotTheme ?: settings.draft?.theme
    } else {
        settings.draft?.theme ?: snapshotTheme
    }
    val dark = when (resolvedTheme) {
        SettingsRouteTheme.LIGHT -> false
        SettingsRouteTheme.DARK -> true
        else -> isSystemInDarkTheme()
    }
    // Preview canvas/seed/language are read back at this authorized shell
    // consumption point for the current composition only. They remain
    // section-local previews until the native appearance persistence and
    // read-back seam lands; they do not ride a save intent or the frozen draft.
    // Edit permission (canEdit) gates whether an edit may ride an intent; it
    // must not revert the visible preview value. An unset preview canvas resolves
    // to null and falls back to the incoming [lightCanvas]; an explicit preview
    // canvas wins, including when the incoming value was already PLAIN.
    val previewCanvas = preview.canvas
    return OpenLessAppearance(
        dark = dark,
        lightCanvas = previewCanvas ?: lightCanvas,
        accentSeed = accentSeed,
        languageTag = languageTag,
        accessibility = inherited.appearance.accessibility.copy(
            reduceMotion = inherited.motion.reduced || systemReduced || !ValueAnimator.areAnimatorsEnabled(),
            reduceTransparency = inherited.motion.reducedTransparency,
        ),
    )
}

internal fun shellAccessibility(inherited: OpenLessTokens, systemReduced: Boolean) =
    inherited.appearance.accessibility.copy(
        reduceMotion = inherited.motion.reduced || systemReduced,
        reduceTransparency = inherited.motion.reducedTransparency,
    )

@Composable
internal fun PrimaryBack(state: ComposeHostState, send: (ComposeHostIntent) -> Unit) {
    val route = state.primaryNavigation.route.id
    val dismiss = when {
        state.primaryNavigation.fabMenuOpen -> null // Activity closes the host-owned menu first.
        route == PrimaryRouteId.STYLES && state.style.reader != null ->
            ComposeHostIntent.Style(StyleRouteIntent.Close(state.style.reader.session))
        route == PrimaryRouteId.STYLES && state.style.editMode -> ComposeHostIntent.Style(StyleRouteIntent.ToggleEdit)
        route == PrimaryRouteId.STYLES && state.style.query.isNotEmpty() ->
            ComposeHostIntent.Style(StyleRouteIntent.SearchChanged(""))
        route == PrimaryRouteId.SETTINGS && state.settings.query.isNotEmpty() ->
            ComposeHostIntent.Settings(SettingsRouteIntent.SearchChanged(""))
        else -> null
    }
    if (dismiss != null) LocalBack(true) { send(dismiss) }
}

internal fun primaryLayer(masked: Boolean): Modifier = if (!masked) Modifier.fillMaxSize() else
    Modifier.fillMaxSize().focusProperties { canFocus = false }
        .onPreviewKeyEvent { true }.clearAndSetSemantics { invisibleToUser() }

internal fun FocusProperties.fabTraversal(targets: List<FocusRequester>, index: Int) {
    canFocus = true
    previous = targets[if (index == 0) targets.lastIndex else index - 1]
    next = targets[if (index == targets.lastIndex) 0 else index + 1]
    up = previous
    down = next
    left = previous
    right = next
}

@Composable
private fun FabAction(
    label: String,
    targets: List<FocusRequester>,
    index: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    OpenLessSemanticButton(
        label, state = OpenLessComponentState(enabled = enabled, focused = focused), onClick = onClick,
        modifier = modifier.focusRequester(targets[index]).onFocusChanged { focused = it.isFocused }
            .focusProperties { fabTraversal(targets, index) },
    )
}

/** The fixed FAB slot cannot measure or hit-test a full flyout. Mount it at viewport scope. */
@Composable
internal fun FabPortal(
    labels: DockLabels,
    accessibilityLabels: GlobalNavigationAccessibilityLabels,
    enabled: Boolean,
    languageTag: String? = null,
    send: (PrimaryNavigationIntent) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val chineseMenu = openlessIsChinese(languageTag)
    val menuRoutes = remember { FabRoute.entries }
    val targets = remember { List(menuRoutes.size + 1) { FocusRequester() } }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(tokens.motion.reduced) {
        if (tokens.motion.reduced) progress.snapTo(1f)
        else progress.animateTo(1f, tween(tokens.motion.panelMillis))
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(tokens.colors.canvas.copy(alpha =
            if (tokens.motion.reducedTransparency) 1f else 0.72f,
        )).focusProperties { canFocus = false }
            .clickable(onClickLabel = accessibilityLabels.closeFab) { send(PrimaryNavigationIntent.CloseFab) }
            .semantics { invisibleToUser() })
        OpenLessGlassSurface(
            modifier = Modifier.align(Alignment.BottomEnd).padding(tokens.spacing.page).graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * tokens.spacing.fab.toPx()
            },
            contentDescription = accessibilityLabels.fabMenu,
            role = OpenLessFloatingRole.MENU,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                menuRoutes.forEachIndexed { index, route ->
                    val label = when (route) {
                        FabRoute.CURRENT_PAGE -> labels.currentPage
                        FabRoute.MARKET -> labels.marketplace
                        FabRoute.TRANSLATION -> labels.translation
                        FabRoute.HISTORY -> labels.history
                    }
                    val localizedLabel = if (chineseMenu) when (route) {
                        FabRoute.CURRENT_PAGE -> "当前页面"
                        FabRoute.MARKET -> "市场"
                        FabRoute.TRANSLATION -> "翻译"
                        FabRoute.HISTORY -> "历史"
                    } else label
                    FabAction(
                        label = localizedLabel,
                        targets = targets,
                        index = index,
                        modifier = Modifier.testTag(GlobalFabSemantics.route(route)),
                        enabled = enabled,
                    ) {
                        send(PrimaryNavigationIntent.OpenFabRoute(route))
                    }
                }
                FabAction(accessibilityLabels.closeFab, targets, targets.lastIndex) {
                    send(PrimaryNavigationIntent.CloseFab)
                }
            }
        }
    }
    // A newly mounted portal also receives ON_RESUME when the Activity is already resumed.
    val lifecycle = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()?.lifecycle
    if (LocalWindowInfo.current.isWindowFocused) {
        DisposableEffect(lifecycle, targets) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) targets.first().requestFocus()
            }
            if (lifecycle == null) targets.first().requestFocus() else lifecycle.addObserver(observer)
            onDispose { lifecycle?.removeObserver(observer) }
        }
    }
}
