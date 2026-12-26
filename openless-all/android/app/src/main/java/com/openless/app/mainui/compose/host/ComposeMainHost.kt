package com.openless.app.mainui.compose.host

import android.content.Context
import com.openless.app.mainui.compose.bridge.GatewayIssue14NativePort
import com.openless.app.mainui.compose.bridge.Issue14LifecycleAdapter
import com.openless.app.mainui.compose.bridge.Issue14NativePort
import com.openless.app.mainui.compose.bridge.Issue14Restoration
import com.openless.app.mainui.compose.bridge.Issue14UiIntent
import com.openless.app.mainui.compose.bridge.Issue14UiState
import com.openless.app.mainui.compose.bridge.LifecycleState
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.bridge.MutationState
import com.openless.app.mainui.compose.history.GatewayHistoryPort
import com.openless.app.mainui.compose.history.HistoryEffect
import com.openless.app.mainui.compose.history.HistoryIntent
import com.openless.app.mainui.compose.history.HistoryListPhase
import com.openless.app.mainui.compose.history.HistoryPort
import com.openless.app.mainui.compose.history.HistoryRecordUi
import com.openless.app.mainui.compose.history.HistoryRestoration
import com.openless.app.mainui.compose.history.HistoryStateHolder
import com.openless.app.mainui.compose.history.HistoryUiState
import com.openless.app.mainui.compose.account.AccountPageState
import com.openless.app.mainui.compose.account.AccountSettingsEffect
import com.openless.app.mainui.compose.account.AccountSettingsIntent
import com.openless.app.mainui.compose.account.AccountCapabilityPort
import com.openless.app.mainui.compose.account.AndroidAccountCapabilityPort
import com.openless.app.mainui.compose.account.applyRecords
import com.openless.app.mainui.compose.account.reduceAccountSettings
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.keyboard.AndroidKeyboardCapabilityPort
import com.openless.app.mainui.compose.keyboard.KeyboardCapabilityPort
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsEffect
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsIntent
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsState
import com.openless.app.mainui.compose.keyboard.applyCapability
import com.openless.app.mainui.compose.keyboard.applyTypingPreferences
import com.openless.app.mainui.compose.keyboard.reduceKeyboardSettings
import com.openless.app.mainui.compose.secondary.history.QUERY_CODE_POINT_LIMIT
import com.openless.app.mainui.compose.navigation.FabRoute
import com.openless.app.mainui.compose.navigation.PrimaryNavigationIntent
import com.openless.app.mainui.compose.navigation.PrimaryNavigationState
import com.openless.app.mainui.compose.navigation.toFabRouteOrNull
import com.openless.app.mainui.compose.overview.OverviewIntent
import com.openless.app.mainui.compose.routes.settings.SettingsRouteEffect
import com.openless.app.mainui.compose.routes.settings.SettingsRouteIntent
import com.openless.app.mainui.compose.routes.settings.SettingsRouteLoad
import com.openless.app.mainui.compose.routes.settings.SettingsRouteState
import com.openless.app.mainui.compose.routes.styles.StyleRouteEffect
import com.openless.app.mainui.compose.routes.styles.StyleRouteIntent
import com.openless.app.mainui.compose.routes.styles.StyleRouteState
import com.openless.app.mainui.compose.routes.vocab.VocabularyRouteIntent
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryEntry
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryEffect
import com.openless.app.mainui.compose.secondary.history.HistoryPeelOperation
import com.openless.app.mainui.compose.secondary.history.HistorySelectionOperation
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryRouteContract
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryUiState
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryRestoration
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryRoute
import com.openless.app.mainui.compose.secondary.history.HistorySelectionState
import com.openless.app.mainui.compose.secondary.history.historyVisibleRecords
import com.openless.app.mainui.core.NativeUiGateway
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/** Marker stored in [ComposeHostState.migrationNotice]; the bilingual body is resolved at render time. */
internal const val MIGRATION_NOTICE_FLAG = "migration-notice:voice-edit"

sealed interface ComposeHostIntent {
    data object Retry : ComposeHostIntent
    data object ReturnToViews : ComposeHostIntent
    data object DismissMigrationNotice : ComposeHostIntent
    data class PrimaryNavigation(val value: com.openless.app.mainui.compose.navigation.PrimaryNavigationIntent) : ComposeHostIntent
    data class Overview(val value: OverviewIntent) : ComposeHostIntent
    data class Vocabulary(val value: VocabularyRouteIntent) : ComposeHostIntent
    data class Style(val value: StyleRouteIntent) : ComposeHostIntent
    data class Settings(val value: SettingsRouteIntent) : ComposeHostIntent
    data class HistorySecondary(val value: com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent) : ComposeHostIntent
    data class History(val value: HistoryIntent) : ComposeHostIntent
    data class HistoryQueryChanged(val value: String) : ComposeHostIntent
    data class HistoryRecordOpened(val recordId: String) : ComposeHostIntent
    data class Bridge(val value: Issue14UiIntent) : ComposeHostIntent
    data class Keyboard(val value: KeyboardSettingsIntent) : ComposeHostIntent
    data class Account(val value: AccountSettingsIntent) : ComposeHostIntent
    /** Update the selected interface preview tag; presentation copy and a11y labels resolve through it instead of the device Locale. */
    data class AccountLanguageTag(val languageTag: String?) : ComposeHostIntent
}

sealed interface ComposeHostHistoryEffect {
    data class History(val value: HistoryEffect) : ComposeHostHistoryEffect
    data class PerformSelection(
        val operation: HistorySelectionOperation,
        val ids: Set<String>,
        val copyText: String? = null,
    ) : ComposeHostHistoryEffect
    data class PerformPeel(
        val operation: HistoryPeelOperation,
        val recordId: String,
        val copyText: String? = null,
    ) : ComposeHostHistoryEffect
}

internal fun composeHostHistoryEffectFor(
    effect: HistorySecondaryEffect,
    records: List<HistoryRecordUi> = emptyList(),
): ComposeHostHistoryEffect? = when (effect) {
    is HistorySecondaryEffect.PerformSelection -> ComposeHostHistoryEffect.PerformSelection(
        operation = effect.operation,
        ids = effect.ids,
        copyText = if (effect.operation == HistorySelectionOperation.COPY) {
            historyCopyText(effect.ids, records)
        } else null,
    )
    is HistorySecondaryEffect.PerformPeel -> ComposeHostHistoryEffect.PerformPeel(
        operation = effect.operation,
        recordId = effect.recordId,
        copyText = if (effect.operation == HistoryPeelOperation.COPY) {
            records.firstOrNull { it.id == effect.recordId }?.displayText?.takeIf(String::isNotEmpty)
        } else null,
    )
    is HistorySecondaryEffect.OpenDetail,
    HistorySecondaryEffect.NavigateBack -> null
}

private fun historyCopyText(ids: Set<String>, records: List<HistoryRecordUi>): String? =
    ids.mapNotNull { id ->
        records.firstOrNull { it.id == id }?.displayText?.takeIf(String::isNotEmpty)
    }.takeIf { it.isNotEmpty() }?.joinToString("\n")

/**
 * Retryable launch failure announcement for one keyboard entry. The visible message and its
 * screen-reader copy follow the current UI language; the failed action identity stays typed in
 * [KeyboardSettingsIntent.SystemSettingsUnavailable] and the reducer, so retry still replays the
 * original entry regardless of the message text.
 */
private fun keyboardLaunchFailureMessage(action: KeyboardSettingsIntent): String {
    val zh = java.util.Locale.getDefault().language.equals("zh", ignoreCase = true)
    val (zhText, enText) = when (action) {
        KeyboardSettingsIntent.OpenSystemSettings ->
            "系统设置页面暂时无法打开，请重试" to "System settings could not be opened; please retry"
        KeyboardSettingsIntent.ChooseDefaultKeyboard ->
            "输入法选择器暂时无法打开，请重试" to "Input method picker could not be opened; please retry"
        KeyboardSettingsIntent.OpenKeyboardSettings ->
            "键盘设置页面暂时无法打开，请重试" to "Keyboard settings page could not be opened; please retry"
        else -> "页面暂时无法打开，请重试" to "Page could not be opened; please retry"
    }
    return if (zh) zhText else enText
}

private fun accountBlockedMessage(action: AccountSettingsIntent, languageTag: String?): String {
    val zh = openlessIsChinese(languageTag)
    val (zhText, enText) = when (action) {
        AccountSettingsIntent.SignIn ->
            "当前没有可用的账户登录服务，登录暂不可用" to "No account sign-in service is available; sign in is unavailable"
        AccountSettingsIntent.SyncNow ->
            "当前没有连接的同步服务，同步暂不可用" to "No sync service is connected; sync is unavailable"
        AccountSettingsIntent.OpenMigration ->
            "原生迁移页面暂时无法打开，请重试" to "The native migration page could not be opened; please retry"
        else -> "操作暂不可用" to "Action unavailable"
    }
    return if (zh) zhText else enText
}

data class ComposeHostState(
    val bridge: Issue14UiState = Issue14UiState(),
    val primaryNavigation: com.openless.app.mainui.compose.navigation.PrimaryNavigationState =
        com.openless.app.mainui.compose.navigation.PrimaryNavigationState.initial(),
    val historySecondary: HistorySecondaryUiState? = null,
    val history: com.openless.app.mainui.compose.history.HistoryUiState =
        com.openless.app.mainui.compose.history.HistoryUiState(),
    val vocabularyFilter: com.openless.app.mainui.compose.routes.vocab.VocabularyFilter =
        com.openless.app.mainui.compose.routes.vocab.VocabularyFilter.ALL,
    val style: StyleRouteState = StyleRouteState.initial(),
    val settings: SettingsRouteState = SettingsRouteState.initial(),
    val keyboard: KeyboardSettingsState = KeyboardSettingsState(),
    val account: AccountPageState = AccountPageState(),
    /** Selected interface preview tag for the shell; device Locale must not decide this presentation copy. */
    val interfaceLanguageTag: String? = null,
    val hostError: String? = null,
    val migrationNotice: String? = null,
    val nativeControlsUnavailableNotice: String =
        "Recording, microphone permission, and overlay controls are unavailable in this shell candidate. Return to Views for the existing native surface.",
    val recoveryClosed: Boolean = false,
)

/** Owns only the Compose candidate's lifecycle-bound typed presentation adapter. */
class ComposeMainHost(
    context: Context,
    gateway: NativeUiGateway,
    private val initialRestoration: Issue14Restoration,
    private val initialStyleRestoration: ComposeActivityRestoration? = null,
    private val initialHistoryRestoration: HistoryRestoration = HistoryRestoration("history", 0L, null),
    private val initialHistorySecondaryRestoration: HistorySecondaryRestoration? = null,
    private val initialPrimaryFabMenuOpen: Boolean = false,
    private val initialHistorySecondaryMenuOpen: Boolean = false,
    private val initialHistorySecondaryLiftedRecordId: String? = null,
    private val initialHistorySecondarySelectionMode: Boolean = false,
    initialMigrationNotice: String? = null,
    private val onReturnToViews: (String) -> Unit,
    private val onOverviewIntent: (OverviewIntent) -> Unit = {},
    private val onVocabularyIntent: (VocabularyRouteIntent) -> Unit = {},
    private val onStyleIntent: (StyleRouteIntent) -> Unit = {},
    private val onSettingsIntent: (SettingsRouteIntent) -> Unit = {},
    private val onStyleEffect: (StyleRouteEffect) -> Unit = {},
    private val onSettingsEffect: (SettingsRouteEffect) -> Unit = {},
    private val onHistoryEffect: (ComposeHostHistoryEffect) -> Unit = {},
    private val keyboardPortOverride: KeyboardCapabilityPort? = null,
    // Internal test seams: the production wiring still constructs the gateway-backed bridge and
    // history ports; these optional overrides let a host-level exercise drive the keyboard
    // launch/return state boundary without touching native queue, JNI, or the started lifecycle.
    internal val bridgePortOverride: Issue14NativePort? = null,
    internal val historyPortOverride: HistoryPort? = null,
) : AutoCloseable {
    private val normalizedActivityRestoration = composeRestorationForInitialFrame(
        initialRestoration,
        initialStyleRestoration,
    )
    private val normalizedInitialRestoration = ComposeActivityRestoration.toCompose(
        Issue14Restoration(
            route = normalizedActivityRestoration.route,
            section = normalizedActivityRestoration.section,
            scrollPositions = normalizedActivityRestoration.scrollPositions,
            backStack = normalizedActivityRestoration.backStack,
            uncertainMutation = normalizedActivityRestoration.uncertainMutation,
        ),
    )
    private val stateHolder: MutableState<ComposeHostState> = mutableStateOf(
        composeHostStateForInitialFrame(
            restoration = normalizedInitialRestoration,
            migrationNotice = initialMigrationNotice,
            restored = normalizedActivityRestoration,
            historySecondaryRestoration = initialHistorySecondaryRestoration,
            primaryFabMenuOpen = initialPrimaryFabMenuOpen,
            historySecondaryMenuOpen = initialHistorySecondaryMenuOpen,
            historySecondaryLiftedRecordId = initialHistorySecondaryLiftedRecordId,
            historySecondarySelectionMode = initialHistorySecondarySelectionMode,
        ),
    )
    private val adapter = Issue14LifecycleAdapter(
        context = context.applicationContext,
        port = bridgePortOverride ?: GatewayIssue14NativePort(gateway),
        stateSink = { next ->
            val previousBridge = stateHolder.value.bridge
            stateHolder.value = stateHolder.value.copy(
                bridge = next,
                primaryNavigation = primaryNavigationStateForBridge(next, stateHolder.value.primaryNavigation),
            )
            if (started) syncHistoryStateActivation()
            if (shouldActivateRegisteredRoute(previousBridge, next)) {
                activateRegisteredRoute(next.route)
            }
        },
    )
    private val historyHolder = HistoryStateHolder(
        port = historyPortOverride ?: GatewayHistoryPort(gateway),
        stateSink = { next ->
            val currentSecondary = stateHolder.value.historySecondary
            val reconciledSecondary = reconcileHistorySecondaryForHistoryState(currentSecondary, next)
            stateHolder.value = stateHolder.value.copy(
                history = next,
                historySecondary = reconciledSecondary,
            )
        },
        effectSink = { effect -> onHistoryEffect(ComposeHostHistoryEffect.History(effect)) },
    )
    private val keyboardPort: KeyboardCapabilityPort = keyboardPortOverride ?: AndroidKeyboardCapabilityPort(context.applicationContext)
    private val accountPort: AccountCapabilityPort = AndroidAccountCapabilityPort(context.applicationContext)
    private val restorationLedger = ComposeHostRestorationLedger(
        initial = normalizedInitialRestoration,
        initialHistory = initialHistoryRestoration,
        initialHistorySecondary = initialHistorySecondaryRestoration,
        initialPrimaryFabMenuOpen = initialPrimaryFabMenuOpen,
        initialHistorySecondaryMenuOpen = initialHistorySecondaryMenuOpen,
        initialHistorySecondaryLiftedRecordId = initialHistorySecondaryLiftedRecordId,
        initialHistorySecondarySelectionMode = initialHistorySecondarySelectionMode,
    )
    private var started = false
    private var closed = false
    /**
     * True while a portal/picker/native-settings launch has an unresolved return. The system
     * picker can dismiss without an Activity result: either `onResume` fires again, or only
     * the window regains focus. Both callbacks consume this flag once, so the busy flag is
     * cleared and capability is re-queried exactly once per launch instead of repeating.
     */
    private var pendingPortalReturn = false
    /**
     * True when the pending portal return for the current launch cycle has already been
     * settled by the focus-only callback. The same cycle's later `onResume` callback then
     * stays idle instead of dispatching a second plain [KeyboardSettingsIntent.Refresh]; the
     * next independent foreground wake starts a fresh cycle and refreshes once as usual.
     */
    private var portalReturnFocusHandled = false
    private var historyRouteInstance = initialHistoryRestoration.routeInstance
    // Generation of the settings read whose native queue scope was cancelled when
    // the host stopped. A still-Loading request on this generation owns no live
    // callback: on the next start the host re-dispatches a single replacement read;
    // older callbacks are already dropped by the reducer generation fence, and the
    // replacement path never re-sends an outstanding save.
    private var settingsLoadCancelledGeneration: Long = -1L

    val state: ComposeHostState get() = stateHolder.value

    fun onStart() {
        if (closed || started) return
        started = true
        try {
            reconcileStoppedSettingsSave()
            adapter.onStart()
            val restored = restorationLedger.hostCurrent()
            historyHolder.dispatch(HistoryIntent.Restore(restored.history))
            historyHolder.dispatch(HistoryIntent.Start)
            adapter.dispatch(Issue14UiIntent.Restore(restored.bridge))
            stateHolder.value = stateHolder.value.afterSuccessfulStart()
        } catch (error: Throwable) {
            val stopFailure = runCatching { adapter.onStop() }.exceptionOrNull()
            val closeFailure = if (stopFailure != null) closeAdapterWithFallback() else null
            started = false
            if (stopFailure != null) {
                restorationLedger.capture(restorationLedger.current.copy(uncertainMutation = true))
            }
            if (!canRetryAfterStartFailure(stopFailure)) closed = true
            stateHolder.value = stateHolder.value.copy(
                hostError = diagnostic(error, closeFailure ?: stopFailure),
                recoveryClosed = closed,
            )
        }
    }

    /**
     * Re-query IME capability after the app returns to the foreground. Two cases are kept
     * separate:
     *
     * - An initiated portal/picker/native-settings return: [pendingPortalReturn] is true. The
     *   flag is consumed once and [KeyboardSettingsIntent.SystemSettingsReturned] clears the
     *   busy flag and re-queries the capability record. The system picker can dismiss without
     *   an Activity result (cancel, or a close that only restores focus); the focus-only
     *   counterpart [onWindowFocusReturned] consumes the same flag so the return path runs
     *   exactly once.
     * - A plain re-foreground with no initiated portal: the guidance page stayed composed, so
     *   the first-entry `LaunchedEffect(Unit)` does not run again after the user enabled or
     *   switched the IME from system settings themselves. A plain
     *   [KeyboardSettingsIntent.Refresh] refreshes enabled/default and mirrored preferences in
     *   that case. The focus-only callback does not repeat this requery, so the resume + focus
     *   pair does not dispatch a duplicate.
     *
     * The previous record stays visible until the seam supplies a fresh result.
     */
    fun onReturnToForeground() {
        if (closed) return
        if (pendingPortalReturn) {
            pendingPortalReturn = false
            portalReturnFocusHandled = false
            dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.SystemSettingsReturned))
        } else if (portalReturnFocusHandled) {
            // The current launch cycle was already settled by the focus callback; this resume
            // callback is the second half of the same return and must not run a plain refresh.
            portalReturnFocusHandled = false
        } else {
            dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.Refresh))
        }
    }

    /**
     * Focus-only counterpart to [onReturnToForeground]. A system window that returns focus
     * without pausing the Activity does not fire `onResume`; regaining window focus still
     * means the unresolved portal/picker launch settled, so the same single-shot return and
     * requery path runs here. With no pending portal return this callback stays idle: a
     * focus-only wake must not repeat the resume-time requery.
     */
    fun onWindowFocusReturned() {
        if (closed || !pendingPortalReturn) return
        pendingPortalReturn = false
        portalReturnFocusHandled = true
        dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.SystemSettingsReturned))
    }

    fun onStop() {
        if (!started) return
        // The focus-handled marker belongs to a single launch/return cycle. Once the Activity
        // actually stops it must be cleared: a later independent foreground wake after
        // onStop/onStart reaches onResume as a plain refresh instead of reusing the stale
        // marker from the previous focus-only return.
        portalReturnFocusHandled = false
        val restorationFailure = captureTrustedActiveRestoration()
        started = false
        try {
            val savedHistory = historyHolder.saveRestoration()
            val savedSecondary = state.historySecondary?.toHistorySecondaryRestoration()
            val savedPrimaryNavigation = state.primaryNavigation
            val savedHistorySecondaryState = state.historySecondary
            historyHolder.dispatch(HistoryIntent.Stop)
            // Record a read still in flight when its queue scope closes: the stopped
            // host will never receive that callback, so the restart path must treat the
            // generation as cancelled instead of waiting for it. Only a read is marked;
            // an in-flight save keeps its Uncertain reconciliation path below.
            if (state.settings.load is SettingsRouteLoad.Loading) {
                settingsLoadCancelledGeneration = state.settings.requestGeneration
            }
            adapter.onStop()
            restorationLedger.captureHost(
                composeHostRestorationForStop(
                    bridge = snapshot(),
                    history = savedHistory,
                    historySecondary = savedSecondary,
                    primaryNavigation = savedPrimaryNavigation,
                    historySecondaryState = savedHistorySecondaryState,
                ),
            )
        } catch (error: Throwable) {
            val closeFailure = closeAdapterWithFallback()
            restorationLedger.capture(restorationLedger.current.copy(uncertainMutation = true))
            if (shouldFailClosedAfterStopFailure(error)) closed = true
            stateHolder.value = stateHolder.value.copy(
                hostError = diagnostic(error, closeFailure, restorationFailure),
                recoveryClosed = closed,
            )
        }
    }

    fun reconcileStoppedSettingsSave() {
        val settings = state.settings
        if (settings.feedback is com.openless.app.mainui.compose.routes.settings.SettingsRouteFeedback.Saving &&
            settings.pendingSave != null
        ) {
            dispatch(ComposeHostIntent.Settings(
                SettingsRouteIntent.SaveFailed(
                    generation = settings.pendingSave.generation,
                    failure = com.openless.app.mainui.compose.routes.settings.SettingsRouteSaveFailure.Uncertain(
                        "Settings save was interrupted before its outcome was delivered.",
                    ),
                ),
            ))
        }
    }

    /**
     * True while a dispatched settings save has no confirmed outcome: still saving, or
     * already reconciled as uncertain. A host switch must not read this boundary as
     * "nothing was ever written".
     */
    fun hasUnresolvedSettingsSave(): Boolean {
        return state.settings.hasUnresolvedSaveFence
    }

    fun dispatch(intent: ComposeHostIntent) {
        if (closed && !allowsClosedHostIntent(intent)) return
        when (intent) {
            ComposeHostIntent.Retry -> {
                if (!state.canRetryConnection) return
                stateHolder.value = stateHolder.value.copy(hostError = null)
                if (started) {
                    val restorationFailure = captureTrustedActiveRestoration()
                    try {
                        adapter.dispatch(Issue14UiIntent.RetryStartup)
                    } catch (error: Throwable) {
                        failClosedAfterAdapterFailure(error, restorationFailure)
                    }
                } else {
                    onStart()
                }
            }
            ComposeHostIntent.ReturnToViews -> onReturnToViews(state.hostError ?: "Explicit candidate rollback")
            ComposeHostIntent.DismissMigrationNotice -> stateHolder.value = stateHolder.value.copy(migrationNotice = null)
            is ComposeHostIntent.PrimaryNavigation -> {
                if (intent.value is PrimaryNavigationIntent.OpenFabRoute &&
                    intent.value.route == FabRoute.HISTORY
                ) {
                    stateHolder.value = stateHolder.value.copy(
                        primaryNavigation = state.primaryNavigation.copy(fabMenuOpen = false),
                    )
                    openHistorySecondary(HistorySecondaryEntry.GLOBAL_FAB)
                } else {
                    val previousPrimaryRoute = state.primaryNavigation.route
                    val reduction = com.openless.app.mainui.compose.navigation.reducePrimaryNavigation(
                        state.primaryNavigation,
                        intent.value,
                    )
                    stateHolder.value = stateHolder.value.copy(primaryNavigation = reduction.state)
                    when {
                        shouldRestartHistoryRoute(previousPrimaryRoute, reduction.state.route) -> {
                            historyRouteInstance++
                            historyHolder.dispatch(
                                HistoryIntent.RouteActivated("history", historyRouteInstance),
                            )
                            historyHolder.dispatch(HistoryIntent.Start)
                        }
                        reduction.state.route !is com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute.History -> {
                            historyHolder.dispatch(HistoryIntent.Stop)
                        }
                    }
                    bridgeIntentForPrimaryRoute(reduction.state.route)?.let(adapter::dispatch)
                }
            }
            is ComposeHostIntent.Overview -> {
                if (intent.value == OverviewIntent.RetryStartup) {
                    if (started && state.canRetryHomeStartup) dispatch(ComposeHostIntent.Retry)
                    return
                }
                onOverviewIntent(intent.value)
                if (intent.value == OverviewIntent.OpenHistory) {
                    openHistorySecondary(HistorySecondaryEntry.STATISTIC_CARD)
                } else {
                    historyIntentForOverviewIntent(intent.value)?.let(historyHolder::dispatch)
                        ?: bridgeIntentForOverviewIntent(intent.value, state.bridge.section)?.let(adapter::dispatch)
                }
            }
            is ComposeHostIntent.Vocabulary -> {
                onVocabularyIntent(intent.value)
                val nextFilter = when (val value = intent.value) {
                    is VocabularyRouteIntent.SetFilter -> value.filter
                    else -> state.vocabularyFilter
                }
                stateHolder.value = stateHolder.value.copy(vocabularyFilter = nextFilter)
                when (intent.value) {
                    VocabularyRouteIntent.Refresh -> adapter.dispatch(Issue14UiIntent.RefreshVocabulary)
                    is VocabularyRouteIntent.ToggleEnabled -> adapter.dispatch(
                        Issue14UiIntent.SetVocabularyEnabled(
                            intent.value.row.id,
                            intent.value.row.enabled.not(),
                        ),
                    )
                    VocabularyRouteIntent.Add,
                    VocabularyRouteIntent.Menu,
                    is VocabularyRouteIntent.SetFilter -> Unit
                }
            }
            is ComposeHostIntent.Style -> {
                onStyleIntent(intent.value)
                val reduction = com.openless.app.mainui.compose.routes.styles.reduceStyleRoute(
                    state.style,
                    intent.value,
                )
                stateHolder.value = stateHolder.value.copy(style = reduction.state)
                reduction.effect?.let(onStyleEffect)
            }
            is ComposeHostIntent.Settings -> {
                onSettingsIntent(intent.value)
                val reduction = com.openless.app.mainui.compose.routes.settings.reduceSettingsRoute(
                    state.settings,
                    intent.value,
                )
                stateHolder.value = stateHolder.value.copy(settings = reduction.state)
                reduction.effect?.let(onSettingsEffect)
            }
            is ComposeHostIntent.Keyboard -> {
                val reduction = reduceKeyboardSettings(state.keyboard, intent.value)
                stateHolder.value = stateHolder.value.copy(keyboard = reduction.state)
                when (reduction.effect) {
                    KeyboardSettingsEffect.QueryState -> {
                        val enabled = keyboardPort.queryEnabled()
                        val default = keyboardPort.queryDefault()
                        val preferences = keyboardPort.queryTypingPreferences()
                        // Both the capability record and the mirrored preferences are applied to
                        // the same immutable [KeyboardSettingsState] snapshot: the preference
                        // extension receives the typed settings state (not the host state holder),
                        // and the merged result is written back once so enabled/default and the
                        // four mirrored preferences survive a single query.
                        val capabilityApplied = stateHolder.value.keyboard.applyCapability(enabled, default)
                        val merged = capabilityApplied.applyTypingPreferences(
                            hapticEnabled = preferences.hapticEnabled,
                            cloudPinyinEnabled = preferences.cloudPinyinEnabled,
                            publicDictionaryUpdates = preferences.publicDictionaryUpdates,
                            englishSuggestionsEnabled = preferences.englishSuggestionsEnabled,
                            available = preferences.readable,
                            hapticReadability = preferences.hapticReadability,
                            cloudPinyinReadability = preferences.cloudPinyinReadability,
                            publicDictionaryReadability = preferences.publicDictionaryReadability,
                            englishSuggestionsReadability = preferences.englishSuggestionsReadability,
                        )
                        stateHolder.value = stateHolder.value.copy(keyboard = merged)
                    }
                    KeyboardSettingsEffect.OpenSystemSettings -> {
                        val opened = keyboardPort.openSystemSettings()
                        if (opened) {
                            pendingPortalReturn = true
                            portalReturnFocusHandled = false
                        } else {
                            stateHolder.value = stateHolder.value.copy(
                                keyboard = reduceKeyboardSettings(
                                    stateHolder.value.keyboard,
                                    KeyboardSettingsIntent.SystemSettingsUnavailable(
                                        message = keyboardLaunchFailureMessage(
                                            KeyboardSettingsIntent.OpenSystemSettings,
                                        ),
                                        failedAction = KeyboardSettingsIntent.OpenSystemSettings,
                                    ),
                                ).state,
                            )
                        }
                    }
                    KeyboardSettingsEffect.ChooseDefaultKeyboard -> {
                        val opened = keyboardPort.openDefaultKeyboardPicker()
                        if (opened) {
                            pendingPortalReturn = true
                            portalReturnFocusHandled = false
                        } else {
                            stateHolder.value = stateHolder.value.copy(
                                keyboard = reduceKeyboardSettings(
                                    stateHolder.value.keyboard,
                                    KeyboardSettingsIntent.SystemSettingsUnavailable(
                                        message = keyboardLaunchFailureMessage(
                                            KeyboardSettingsIntent.ChooseDefaultKeyboard,
                                        ),
                                        failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
                                    ),
                                ).state,
                            )
                        }
                    }
                    KeyboardSettingsEffect.OpenKeyboardSettings -> {
                        val opened = keyboardPort.openKeyboardSettingsActivity()
                        if (opened) {
                            pendingPortalReturn = true
                            portalReturnFocusHandled = false
                        } else {
                            stateHolder.value = stateHolder.value.copy(
                                keyboard = reduceKeyboardSettings(
                                    stateHolder.value.keyboard,
                                    KeyboardSettingsIntent.SystemSettingsUnavailable(
                                        message = keyboardLaunchFailureMessage(
                                            KeyboardSettingsIntent.OpenKeyboardSettings,
                                        ),
                                        failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
                                    ),
                                ).state,
                            )
                        }
                    }
                    null -> Unit
                }
            }
            is ComposeHostIntent.Account -> {
                val reduction = reduceAccountSettings(state.account, intent.value)
                stateHolder.value = stateHolder.value.copy(
                    account = reduction.state.copy(interfaceLanguageTag = state.interfaceLanguageTag),
                )
                when (reduction.effect) {
                    AccountSettingsEffect.QueryState -> {
                        val auth = accountPort.queryAuth()
                        val sync = accountPort.querySync()
                        val migration = accountPort.queryMigration()
                        stateHolder.value = stateHolder.value.copy(
                            account = stateHolder.value.account.applyRecords(auth, sync, migration),
                        )
                    }
                    AccountSettingsEffect.SignInUnavailable -> {
                        // No backend session seam ships with the Compose candidate: keep the
                        // signed-out/unknown record and retain an accessible blocked message.
                        val message = accountBlockedMessage(
                            AccountSettingsIntent.SignIn,
                            state.interfaceLanguageTag,
                        )
                        stateHolder.value = stateHolder.value.copy(
                            account = reduceAccountSettings(
                                stateHolder.value.account,
                                AccountSettingsIntent.Blocked(message, AccountSettingsIntent.SignIn),
                            ).state,
                        )
                    }
                    AccountSettingsEffect.SyncUnavailable -> {
                        val message = accountBlockedMessage(
                            AccountSettingsIntent.SyncNow,
                            state.interfaceLanguageTag,
                        )
                        stateHolder.value = stateHolder.value.copy(
                            account = reduceAccountSettings(
                                stateHolder.value.account,
                                AccountSettingsIntent.Blocked(message, AccountSettingsIntent.SyncNow),
                            ).state,
                        )
                    }
                    AccountSettingsEffect.OpenNativeMigration -> {
                        val opened = accountPort.openMigrationActivity()
                        if (!opened) {
                            val message = accountBlockedMessage(
                                AccountSettingsIntent.OpenMigration,
                                state.interfaceLanguageTag,
                            )
                            stateHolder.value = stateHolder.value.copy(
                                account = reduceAccountSettings(
                                    stateHolder.value.account,
                                    AccountSettingsIntent.Blocked(message, AccountSettingsIntent.OpenMigration),
                                ).state,
                            )
                        } else {
                            // Explicit successful launch: clear the retained blocked message and its
                            // retry entry for this action. A failure above keeps them; no success
                            // state is written and the blocked action is not replayed here.
                            stateHolder.value = stateHolder.value.copy(
                                account = reduceAccountSettings(
                                    stateHolder.value.account,
                                    AccountSettingsIntent.MigrationOpened,
                                ).state.copy(interfaceLanguageTag = state.interfaceLanguageTag),
                            )
                        }
                    }
                    null -> Unit
                }
            }
            is ComposeHostIntent.AccountLanguageTag -> {
                stateHolder.value = stateHolder.value.copy(
                    interfaceLanguageTag = intent.languageTag,
                    account = state.account.copy(interfaceLanguageTag = intent.languageTag),
                )
            }
            is ComposeHostIntent.HistoryQueryChanged -> state.historySecondary?.let { current ->
                val next = constrainHistorySecondaryToVisibleRecords(
                    current.copy(query = truncateHistoryQuery(intent.value)),
                    state.history.items,
                )
                stateHolder.value = stateHolder.value.copy(historySecondary = next)
                if (current.route is HistorySecondaryRoute.Detail && next.route is HistorySecondaryRoute.List) {
                    historyHolder.dispatch(HistoryIntent.CloseDetail)
                }
            }
            is ComposeHostIntent.History -> {
                historyHolder.dispatch(intent.value)
                if (intent.value == HistoryIntent.CloseDetail || intent.value == HistoryIntent.Back) {
                    val current = state.historySecondary ?: return
                    stateHolder.value = stateHolder.value.copy(
                        historySecondary = current.copy(
                            route = HistorySecondaryRoute.List(current.route.entry),
                            detailOpen = false,
                        ),
                    )
                }
            }
            is ComposeHostIntent.HistoryRecordOpened -> {
                val current = state.historySecondary ?: return
                if (historyVisibleRecords(current, state.history.items).none { it.id == intent.recordId }) return
                stateHolder.value = stateHolder.value.copy(
                    historySecondary = current.copy(
                        route = com.openless.app.mainui.compose.secondary.history.HistorySecondaryRouteContract.detail(
                            current.route.entry,
                            intent.recordId,
                        ),
                        detailOpen = true,
                    ),
                )
                historyHolder.dispatch(HistoryIntent.SelectRecord(intent.recordId))
            }
            is ComposeHostIntent.HistorySecondary -> {
                val current = reconcileHistorySecondaryForHistoryState(
                    state.historySecondary,
                    state.history,
                ) ?: return
                val reduced = com.openless.app.mainui.compose.secondary.history.reduceHistorySecondary(
                    current,
                    intent.value,
                    state.history.items,
                )
                stateHolder.value = stateHolder.value.copy(historySecondary = reduced.state)
                when (val effect = reduced.effect) {
                    is com.openless.app.mainui.compose.secondary.history.HistorySecondaryEffect.OpenDetail ->
                        dispatch(ComposeHostIntent.HistoryRecordOpened(effect.route.recordId))
                    com.openless.app.mainui.compose.secondary.history.HistorySecondaryEffect.NavigateBack -> handleBack()
                    is HistorySecondaryEffect.PerformSelection,
                    is HistorySecondaryEffect.PerformPeel -> composeHostHistoryEffectFor(
                        effect,
                        state.history.items,
                    )
                        ?.let(onHistoryEffect)
                    null -> Unit
                }
            }
            is ComposeHostIntent.Bridge -> adapter.dispatch(intent.value)
        }
    }

    fun showMigrationNotice() {
        // The flag only records that the migration notice should be shown; its
        // bilingual body is rendered by HostRecovery from the current preview
        // language, so a late-arriving notice follows the active UI language
        // instead of staying pinned to a fixed English string.
        if (!closed) stateHolder.value = stateHolder.value.copy(migrationNotice = MIGRATION_NOTICE_FLAG)
    }

    /** External NativeEntryPoints replace the route without creating navigation history. */
    fun replaceRoute(route: String, section: String) {
        if (closed) return
        val historyRouteActive = state.bridge.route.equals("history", ignoreCase = true)
        if (state.historySecondary != null || historyRouteActive) {
            stateHolder.value = stateHolder.value.copy(
                historySecondary = null,
                history = com.openless.app.mainui.compose.history.HistoryUiState(),
            )
            historyHolder.dispatch(HistoryIntent.Stop)
        }
        val current = state.bridge
        val replacement = Issue14Restoration(
            route = route,
            section = section,
            scrollPositions = current.scrollPositions,
            backStack = current.backStack,
            uncertainMutation = current.uncertainMutation,
        )
        if (started) {
            if (route.equals("history", ignoreCase = true)) {
                historyRouteInstance++
                historyHolder.dispatch(
                    HistoryIntent.RouteActivated("history", historyRouteInstance),
                )
            }
            adapter.dispatch(Issue14UiIntent.Restore(replacement))
            if (route.equals("history", ignoreCase = true)) historyHolder.dispatch(HistoryIntent.Start)
        } else {
            restorationLedger.capture(replacement)
        }
    }

    fun handleBack(): Boolean {
        val secondary = state.historySecondary
        if (secondary != null) {
            if (secondary.detailOpen) {
                stateHolder.value = stateHolder.value.copy(historySecondary = secondary.copy(
                    route = com.openless.app.mainui.compose.secondary.history.HistorySecondaryRoute.List(secondary.route.entry),
                    detailOpen = false,
                ))
                historyHolder.dispatch(HistoryIntent.CloseDetail)
                return true
            }
            secondaryBackIntent(secondary)?.let {
                dispatch(ComposeHostIntent.HistorySecondary(it))
                return true
            }
            stateHolder.value = stateHolder.value.copy(historySecondary = null)
            syncHistoryStateActivation()
            return true
        }
        val current = state.bridge
        if (current.mutation == MutationState.IN_FLIGHT) return true
        if (current.route.equals("history", ignoreCase = true) &&
            state.history.detail != com.openless.app.mainui.compose.history.HistoryDetailPhase.Closed
        ) {
            historyHolder.dispatch(HistoryIntent.CloseDetail)
            return true
        }
        val currentNavigation = state.primaryNavigation
        val reduction = com.openless.app.mainui.compose.navigation.reducePrimaryNavigation(
            currentNavigation,
            PrimaryNavigationIntent.Back,
        )
        if (reduction.consumed) {
            val next = reduction.state
            stateHolder.value = stateHolder.value.copy(primaryNavigation = next)
            dispatchPrimaryRoute(next)
            return true
        }
        val previous = current.backStack.lastOrNull()
        if (previous != null) {
            val parts = previous.split(':', limit = 2)
            adapter.dispatch(Issue14UiIntent.Restore(Issue14Restoration(
                route = parts.firstOrNull().orEmpty().ifBlank { "overview" },
                section = parts.getOrNull(1).orEmpty().ifBlank { "my-styles" },
                scrollPositions = current.scrollPositions,
                backStack = current.backStack.dropLast(1),
                uncertainMutation = current.uncertainMutation,
            )))
            return true
        }
        if (current.route != "overview") {
            adapter.dispatch(Issue14UiIntent.Restore(restorationForOverviewBack(current)))
            return true
        }
        return false
    }

    fun saveRestoration(): Issue14Restoration = saveHostRestoration().bridge

    fun saveHostRestoration(): ComposeHostRestoration {
        if (started) restorationLedger.captureHost(hostSnapshot())
        return restorationLedger.hostCurrent()
    }

    fun savePresentationRestoration(): ComposeActivityRestoration {
        val bridgeRestoration = saveRestoration()
        return ComposeActivityRestoration.from(bridgeRestoration).copy(
            uncertainMutation = bridgeRestoration.uncertainMutation ||
                hasUnresolvedSettingsSave(),
            styleQuery = state.style.query,
            styleEditMode = state.style.editMode,
            activeStyleId = state.style.activeStyleId,
            settingsQuery = state.settings.query,
            settingsSnapshot = state.settings.baseline
                ?: (state.settings.load as? SettingsRouteLoad.Ready)?.snapshot,
            settingsDraft = state.settings.draft,
            settingsPendingSave = state.settings.pendingSave,
        )
    }

    override fun close() {
        if (closed) return
        val wasStarted = started
        started = false
        val closeFailure = closeAdapterWithFallback()
        historyHolder.close()
        val outcome = closeOutcome(wasStarted, closeFailure == null)
        closed = outcome.closed
        val snapshotFailure = if (outcome.captureSnapshot) {
            runCatching { restorationLedger.capture(snapshot()) }.exceptionOrNull()
        } else {
            null
        }
        (closeFailure ?: snapshotFailure)?.let {
            stateHolder.value = stateHolder.value.copy(
                hostError = "Compose host cleanup failed: ${it.message ?: it::class.java.simpleName}",
                recoveryClosed = closed,
            )
        }
    }

    private fun diagnostic(
        error: Throwable,
        cleanupFailure: Throwable? = null,
        restorationFailure: Throwable? = null,
    ): String = buildString {
        append("Compose host initialization failed: ${error.message ?: error::class.java.simpleName}")
        cleanupFailure?.let {
            append("; cleanup failed: ${it.message ?: it::class.java.simpleName}")
        }
        restorationFailure?.let {
            append("; restoration capture failed: ${it.message ?: it::class.java.simpleName}")
        }
    }

    private fun failClosedAfterAdapterFailure(error: Throwable, restorationFailure: Throwable? = null) {
        val trusted = restorationLedger.current
        started = false
        val stopFailure = runCatching { adapter.onStop() }.exceptionOrNull()
        val closeFailure = closeAdapterWithFallback()
        val cleanupFailure = closeFailure ?: stopFailure
        if (shouldRetainTrustedRestoration(restorationFailure, cleanupFailure)) {
            restorationLedger.capture(trusted.copy(uncertainMutation = true))
        }
        closed = true
        stateHolder.value = stateHolder.value.copy(
            recoveryClosed = closed,
            hostError = diagnostic(
                error,
                cleanupFailure = cleanupFailure,
                restorationFailure = restorationFailure,
            ),
        )
    }

    private fun captureTrustedActiveRestoration(): Throwable? = runCatching {
        check(adapter.state.lifecycle == LifecycleState.STARTED) {
            "Adapter state is not active during restoration capture"
        }
        check(adapter.state.mutation == MutationState.IDLE) {
            "Adapter mutation is uncertain during retry failure"
        }
        restorationLedger.capture(snapshot())
    }.exceptionOrNull()

    private fun closeAdapterWithFallback(): Throwable? {
        val firstFailure = runCatching { adapter.close() }.exceptionOrNull() ?: return null
        if (!shouldAttemptSecondClose(firstFailure)) return firstFailure
        val secondFailure = runCatching { adapter.close() }.exceptionOrNull()
        return secondFailure ?: firstFailure
    }

    private fun snapshot(): Issue14Restoration {
        val saved = adapter.saveRestoration()
        return if (adapter.state.mutation == MutationState.IN_FLIGHT) {
            saved.copy(uncertainMutation = true)
        } else {
            saved
        }
    }

    /** Keep the typed navigation reducer's bounded stack authoritative at the bridge boundary. */
    private fun dispatchPrimaryRoute(navigation: PrimaryNavigationState) {
        val navigate = bridgeIntentForPrimaryRoute(navigation.route) as Issue14UiIntent.Navigate
        val backStack = navigation.backStack.map { route ->
            val previous = bridgeIntentForPrimaryRoute(route) as Issue14UiIntent.Navigate
            "${previous.route}:${previous.section}"
        }
        val current = state.bridge
        adapter.dispatch(Issue14UiIntent.Restore(Issue14Restoration(
            route = navigate.route,
            section = primaryRouteBackSection(navigation.route, current.section),
            scrollPositions = current.scrollPositions,
            backStack = backStack,
            uncertainMutation = current.uncertainMutation,
        )))
    }

    private fun activateRegisteredRoute(route: String) {
        // Bridge-ready bootstrap: read the persisted settings snapshot, including the
        // global theme, through the existing RetryLoad -> Load effect chain even when
        // the restored cold-start route is not the settings page. The guard below only
        // refreshes while the route has no verified snapshot yet; a retained Ready
        // snapshot and a preserved pending-save fence are left untouched. A late
        // result on a stale generation is rejected by the reducer generation fence,
        // so it cannot overwrite a newer draft edit.
        // The single bootstrap dispatch above covers both the overview and the
        // settings cold start. The SETTINGS branch must not issue a second RetryLoad:
        // while the first request is still Loading, a second call advances the
        // generation and the first successful read-back would be dropped by the
        // reducer generation fence.
        dispatchSettingsRouteIfLoading()
        when (ComposeHostRouteRegistry.registrationFor(route)?.id) {
            com.openless.app.mainui.compose.navigation.PrimaryRouteId.STYLES ->
                dispatch(ComposeHostIntent.Style(StyleRouteIntent.Refresh))
            com.openless.app.mainui.compose.navigation.PrimaryRouteId.SETTINGS -> Unit
            else -> Unit
        }
    }

    private fun dispatchSettingsRouteIfLoading() {
        // The settings route starts in Loading on a cold start with no restored
        // snapshot. Once the bridge is READY the registered-route activation refreshes
        // it through the existing RetryLoad -> Load effect chain, so the persisted
        // theme is read back before the shell can follow the system theme on the first
        // frame. A retained authoritative snapshot (Ready) and a preserved pending-save
        // fence are left untouched.
        //
        // requestGeneration == 0 distinguishes "the first read has never been
        // dispatched" from "a read was already dispatched". A read whose queue scope was
        // cancelled on stop carries no live callback, so its recorded generation is
        // eligible for one replacement read on restart; other in-flight generations
        // must not dispatch a duplicate that advances the reducer generation and drops
        // the first successful read-back. Stale callbacks are rejected by the reducer
        // generation fence, and this path emits a Load effect only, never a re-sent
        // save. Only a failed read (Error) may be retried on a later activation.
        when (state.settings.load) {
            is SettingsRouteLoad.Error -> dispatch(ComposeHostIntent.Settings(SettingsRouteIntent.RetryLoad))
            SettingsRouteLoad.Loading -> {
                val generation = state.settings.requestGeneration
                val cancelledRestart = generation == settingsLoadCancelledGeneration
                if (generation == 0L || cancelledRestart) {
                    settingsLoadCancelledGeneration = -1L
                    dispatch(ComposeHostIntent.Settings(SettingsRouteIntent.RetryLoad))
                }
            }
            else -> Unit
        }
    }

    private fun hostSnapshot(): ComposeHostRestoration = composeHostRestorationForStop(
        bridge = snapshot(),
        history = historyHolder.saveRestoration(),
        historySecondary = state.historySecondary?.toHistorySecondaryRestoration(),
        primaryNavigation = state.primaryNavigation,
        historySecondaryState = state.historySecondary,
    )

    private fun syncHistoryStateActivation() {
        if (!started) return
        val current = stateHolder.value
        val historyStateShouldBeActive = historyStateShouldBeActive(
            current.historySecondary,
            current.bridge.route,
        )
        if (historyStateShouldBeActive) historyHolder.dispatch(HistoryIntent.Start)
        else historyHolder.dispatch(HistoryIntent.Stop)
    }

    private fun openHistorySecondary(entry: HistorySecondaryEntry) {
        val route = when (entry) {
            HistorySecondaryEntry.GLOBAL_FAB -> HistorySecondaryRouteContract.fromFab()
            HistorySecondaryEntry.STATISTIC_CARD -> HistorySecondaryRouteContract.fromStatisticCard()
        }
        historyRouteInstance++
        stateHolder.value = stateHolder.value.copy(historySecondary = HistorySecondaryUiState(route = route))
        historyHolder.dispatch(HistoryIntent.RouteActivated(route.stableId, historyRouteInstance))
        historyHolder.dispatch(HistoryIntent.Start)
    }
}

/**
 * Route feature effects may use the native gateway only after the bridge has completed
 * initialization and capability loading. A restored route can arrive while the bridge is
 * still connecting, so activation is retried by the first READY state publication.
 */
internal fun shouldActivateRegisteredRoute(
    previous: Issue14UiState,
    next: Issue14UiState,
): Boolean {
    if (
        next.lifecycle != LifecycleState.STARTED ||
        next.connection != ConnectionState.READY ||
        next.capabilities == null
    ) return false

    return previous.connection != ConnectionState.READY ||
        previous.capabilities == null ||
        !previous.route.equals(next.route, ignoreCase = true)
}

internal fun truncateHistoryQuery(value: String): String {
    if (value.codePointCount(0, value.length) <= QUERY_CODE_POINT_LIMIT) return value
    val end = value.offsetByCodePoints(0, QUERY_CODE_POINT_LIMIT)
    return value.substring(0, end)
}

internal fun composeHostRestorationForStop(
    bridge: Issue14Restoration,
    history: HistoryRestoration,
    historySecondary: HistorySecondaryRestoration?,
    primaryNavigation: com.openless.app.mainui.compose.navigation.PrimaryNavigationState,
    historySecondaryState: HistorySecondaryUiState?,
): ComposeHostRestoration = ComposeHostRestoration(
    bridge = bridge,
    history = history,
    historySecondary = historySecondary,
    primaryFabMenuOpen = primaryNavigation.fabMenuOpen,
    historySecondaryMenuOpen = historySecondaryState?.menuOpen == true,
    historySecondaryLiftedRecordId = historySecondaryState?.liftedRecordId,
    historySecondarySelectionMode = historySecondaryState?.selection?.isSelecting == true,
)

internal fun shouldRestartHistoryRoute(
    previous: com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute,
    next: com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute,
): Boolean = next is com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute.History &&
    previous != next

internal fun historyStateShouldBeActive(
    historySecondary: HistorySecondaryUiState?,
    route: String,
): Boolean = historySecondary != null ||
    route.equals("overview", ignoreCase = true) ||
    route.equals("history", ignoreCase = true)

internal fun canRetryAfterStartFailure(stopFailure: Throwable?): Boolean = stopFailure == null

internal fun shouldFailClosedAfterStopFailure(stopFailure: Throwable?): Boolean = stopFailure != null

internal fun shouldAttemptSecondClose(firstFailure: Throwable?): Boolean = firstFailure != null

internal fun shouldRetainTrustedRestoration(
    restorationFailure: Throwable?,
    cleanupFailure: Throwable?,
): Boolean = restorationFailure != null || cleanupFailure != null

internal fun restorationForOverviewBack(current: Issue14UiState): Issue14Restoration =
    Issue14Restoration(
        route = "overview",
        section = current.section,
        scrollPositions = current.scrollPositions,
        backStack = current.backStack,
        uncertainMutation = current.uncertainMutation,
    )

/**
 * Back to overview keeps the active bridge section, matching [restorationForOverviewBack],
 * while a Style destination still dispatches its own subsection.
 */
internal fun primaryRouteBackSection(
    destination: com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute,
    currentSection: String,
): String = when (destination) {
    com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute.Home -> currentSection
    is com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute.Styles ->
        styleSectionBridgeValue(destination.section)
    else -> (bridgeIntentForPrimaryRoute(destination) as Issue14UiIntent.Navigate).section
}

private fun styleSectionBridgeValue(
    section: com.openless.app.mainui.components.StyleSection,
): String = when (section) {
    com.openless.app.mainui.components.StyleSection.MY_STYLES -> "my-styles"
    com.openless.app.mainui.components.StyleSection.MARKETPLACE -> "marketplace"
    com.openless.app.mainui.components.StyleSection.TRANSLATION -> "translation"
}

internal fun allowsClosedHostIntent(intent: ComposeHostIntent): Boolean =
    intent == ComposeHostIntent.ReturnToViews

internal data class ComposeHostCloseOutcome(
    val started: Boolean,
    val closed: Boolean,
    val captureSnapshot: Boolean,
)

internal fun closeOutcome(wasStarted: Boolean, closeSucceeded: Boolean): ComposeHostCloseOutcome =
    ComposeHostCloseOutcome(started = false, closed = true, captureSnapshot = wasStarted && closeSucceeded)

internal fun ComposeHostState.afterSuccessfulStart(): ComposeHostState = copy(hostError = null)

/**
 * The Activity creates the Compose tree before onStart(). Seed the presentation
 * state from the restored snapshot so the first frame already has the restored
 * route, section, scroll positions, and back stack. The lifecycle adapter may
 * refresh that state later, but it must not introduce a visible overview frame.
 */
internal fun composeHostStateForInitialFrame(
    restoration: Issue14Restoration,
    migrationNotice: String?,
    restored: ComposeActivityRestoration? = null,
    historySecondaryRestoration: HistorySecondaryRestoration? = null,
    primaryFabMenuOpen: Boolean = false,
    historySecondaryMenuOpen: Boolean = false,
    historySecondaryLiftedRecordId: String? = null,
    historySecondarySelectionMode: Boolean = false,
): ComposeHostState {
    val normalized = restored ?: composeRestorationForInitialFrame(restoration)
    val normalizedBridge = ComposeActivityRestoration.toCompose(
        Issue14Restoration(
            route = normalized.route,
            section = normalized.section,
            scrollPositions = normalized.scrollPositions,
            backStack = normalized.backStack,
            uncertainMutation = normalized.uncertainMutation,
        ),
    )
    val styleRestored = com.openless.app.mainui.compose.routes.styles.reduceStyleRoute(
        StyleRouteState.initial(),
        StyleRouteIntent.Restore(normalized.styleQuery, normalized.styleEditMode, normalized.activeStyleId),
    ).state
    val settingsRestored = com.openless.app.mainui.compose.routes.settings.reduceSettingsRoute(
        SettingsRouteState.initial(),
        SettingsRouteIntent.Restore(
            query = normalized.settingsQuery,
            draft = normalized.settingsDraft,
            snapshot = normalized.settingsSnapshot,
            pendingSave = normalized.settingsPendingSave,
            uncertain = normalized.uncertainMutation,
        ),
    ).state
    return ComposeHostState(
        bridge = Issue14UiState(
            lifecycle = LifecycleState.STOPPED,
            connection = ConnectionState.IDLE,
            uncertainMutation = normalizedBridge.uncertainMutation,
            route = normalizedBridge.route,
            section = normalizedBridge.section,
            scrollPositions = normalizedBridge.scrollPositions.toMap(),
            backStack = normalizedBridge.backStack.toList(),
        ),
        primaryNavigation = primaryNavigationStateForBridge(
            Issue14UiState(
                route = normalizedBridge.route,
                section = normalizedBridge.section,
                backStack = normalizedBridge.backStack,
            ),
            PrimaryNavigationState.initial().copy(
                fabMenuOpen = primaryFabMenuOpen,
            ),
        ),
        historySecondary = historySecondaryRestoration?.toHistorySecondaryUiState(
            menuOpen = historySecondaryMenuOpen,
            liftedRecordId = historySecondaryLiftedRecordId,
            selectionMode = historySecondarySelectionMode,
        ),
        style = styleRestored,
        settings = settingsRestored,
        migrationNotice = migrationNotice,
    )
}

internal fun constrainHistorySecondaryToVisibleRecords(
    state: HistorySecondaryUiState,
    records: List<HistoryRecordUi>,
): HistorySecondaryUiState {
    val visibleIds = historyVisibleRecords(state, records).mapTo(linkedSetOf()) { it.id }
    val visibleRoute = when (val route = state.route) {
        is HistorySecondaryRoute.Detail -> if (route.recordId in visibleIds) route
        else HistorySecondaryRoute.List(route.source)
        is HistorySecondaryRoute.List -> route
    }
    return state.copy(
        route = visibleRoute,
        selection = state.selection.copy(selectedIds = state.selection.selectedIds intersect visibleIds),
        liftedRecordId = state.liftedRecordId?.takeIf { it in visibleIds },
        detailOpen = state.detailOpen && visibleRoute is HistorySecondaryRoute.Detail,
    )
}

internal fun reconcileHistorySecondaryForHistoryState(
    secondary: HistorySecondaryUiState?,
    history: HistoryUiState,
): HistorySecondaryUiState? = if (
    secondary != null && (
        history.listPhase == HistoryListPhase.Empty ||
            (history.listPhase == HistoryListPhase.Ready && !history.hasMore) ||
            (history.listPhase is HistoryListPhase.Error && !history.listPhase.retryable)
        )
) {
    constrainHistorySecondaryToVisibleRecords(secondary, history.items)
} else {
    secondary
}

internal fun secondaryBackIntent(
    state: HistorySecondaryUiState,
): com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent? = when {
    state.liftedRecordId != null -> com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent.DismissPeel
    state.menuOpen -> com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent.ToggleMenu
    state.selection.isSelecting -> com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent.ExitSelection
    else -> null
}

internal fun HistorySecondaryRestoration.toHistorySecondaryUiState(
    menuOpen: Boolean = false,
    liftedRecordId: String? = null,
    selectionMode: Boolean = false,
): HistorySecondaryUiState =
    HistorySecondaryUiState(
        route = route,
        query = truncateHistoryQuery(query),
        menuOpen = menuOpen,
        selection = HistorySelectionState(
            selectedIds = selectedIds,
            isSelecting = selectionMode || selectedIds.isNotEmpty(),
        ),
        liftedRecordId = liftedRecordId,
        detailOpen = route is HistorySecondaryRoute.Detail,
    )

private fun HistorySecondaryUiState.toHistorySecondaryRestoration(): HistorySecondaryRestoration =
    HistorySecondaryRestoration(
        route = route,
        query = query,
        selectedIds = selection.selectedIds,
    )

private fun composeRestorationForInitialFrame(
    restoration: Issue14Restoration,
    restored: ComposeActivityRestoration? = null,
): ComposeActivityRestoration {
    val source = restored ?: ComposeActivityRestoration.from(restoration)
    val normalized = ComposeActivityRestoration.toCompose(
        Issue14Restoration(
            route = source.route,
            section = source.section,
            scrollPositions = source.scrollPositions,
            backStack = source.backStack,
            uncertainMutation = source.uncertainMutation,
        ),
    )
    return ComposeActivityRestoration(
        route = normalized.route,
        section = normalized.section,
        scrollPositions = normalized.scrollPositions,
        backStack = normalized.backStack,
        uncertainMutation = normalized.uncertainMutation,
        styleQuery = source.styleQuery,
        styleEditMode = source.styleEditMode,
        activeStyleId = source.activeStyleId,
        settingsQuery = source.settingsQuery,
        settingsSnapshot = source.settingsSnapshot,
        settingsDraft = source.settingsDraft,
        settingsPendingSave = source.settingsPendingSave,
    )
}

/** Latest presentation snapshot across Activity stop/start; not a backend or UI state owner. */
internal class ComposeHostRestorationLedger(
    initial: Issue14Restoration,
    initialHistory: HistoryRestoration = HistoryRestoration("history", 0L, null),
    initialHistorySecondary: HistorySecondaryRestoration? = null,
    initialPrimaryFabMenuOpen: Boolean = false,
    initialHistorySecondaryMenuOpen: Boolean = false,
    initialHistorySecondaryLiftedRecordId: String? = null,
    initialHistorySecondarySelectionMode: Boolean = false,
) {
    var current: Issue14Restoration = initial
        private set
    private var history: HistoryRestoration = initialHistory
    private var historySecondary: HistorySecondaryRestoration? = initialHistorySecondary
    private var primaryFabMenuOpen: Boolean = initialPrimaryFabMenuOpen
    private var historySecondaryMenuOpen: Boolean = initialHistorySecondaryMenuOpen
    private var historySecondaryLiftedRecordId: String? = initialHistorySecondaryLiftedRecordId
    private var historySecondarySelectionMode: Boolean = initialHistorySecondarySelectionMode

    fun capture(value: Issue14Restoration) {
        current = value
    }

    fun captureHost(value: ComposeHostRestoration) {
        current = value.bridge
        history = value.history
        historySecondary = value.historySecondary
        primaryFabMenuOpen = value.primaryFabMenuOpen
        historySecondaryMenuOpen = value.historySecondaryMenuOpen
        historySecondaryLiftedRecordId = value.historySecondaryLiftedRecordId
        historySecondarySelectionMode = value.historySecondarySelectionMode
    }

    fun forStart(): Issue14Restoration = current

    fun hostCurrent(): ComposeHostRestoration = ComposeHostRestoration(
        bridge = current,
        history = history,
        historySecondary = historySecondary,
        primaryFabMenuOpen = primaryFabMenuOpen,
        historySecondaryMenuOpen = historySecondaryMenuOpen,
        historySecondaryLiftedRecordId = historySecondaryLiftedRecordId,
        historySecondarySelectionMode = historySecondarySelectionMode,
    )
}
