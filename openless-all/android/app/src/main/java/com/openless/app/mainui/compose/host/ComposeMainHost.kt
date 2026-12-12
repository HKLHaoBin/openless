package com.openless.app.mainui.compose.host

import android.content.Context
import com.openless.app.mainui.compose.bridge.GatewayIssue14NativePort
import com.openless.app.mainui.compose.bridge.Issue14LifecycleAdapter
import com.openless.app.mainui.compose.bridge.Issue14Restoration
import com.openless.app.mainui.compose.bridge.Issue14UiIntent
import com.openless.app.mainui.compose.bridge.Issue14UiState
import com.openless.app.mainui.compose.bridge.LifecycleState
import com.openless.app.mainui.compose.bridge.MutationState
import com.openless.app.mainui.compose.history.GatewayHistoryPort
import com.openless.app.mainui.compose.history.HistoryEffect
import com.openless.app.mainui.compose.history.HistoryIntent
import com.openless.app.mainui.compose.history.HistoryStateHolder
import com.openless.app.mainui.compose.navigation.FabRoute
import com.openless.app.mainui.compose.navigation.PrimaryNavigationIntent
import com.openless.app.mainui.compose.navigation.PrimaryNavigationState
import com.openless.app.mainui.compose.navigation.PrimaryNavigationRoute
import com.openless.app.mainui.compose.navigation.reducePrimaryNavigation
import com.openless.app.mainui.compose.navigation.toPrimaryNavigationRoute
import com.openless.app.mainui.compose.overview.OverviewIntent
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryEffect
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryIntent
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryRoute
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryRouteContract
import com.openless.app.mainui.compose.secondary.history.HistorySecondaryUiState
import com.openless.app.mainui.core.NativeUiGateway
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

sealed interface ComposeHostIntent {
    data object Retry : ComposeHostIntent
    data object ReturnToViews : ComposeHostIntent
    data object DismissMigrationNotice : ComposeHostIntent
    data class Bridge(val value: Issue14UiIntent) : ComposeHostIntent
    data class PrimaryNavigation(val value: PrimaryNavigationIntent) : ComposeHostIntent
    data class Overview(val value: OverviewIntent) : ComposeHostIntent
    data class SecondaryHistory(val value: HistorySecondaryIntent) : ComposeHostIntent
    data class SecondaryHistoryQueryChanged(val value: String) : ComposeHostIntent
    data class OpenSecondaryRecord(val recordId: String) : ComposeHostIntent
}

data class ComposeHostState(
    val bridge: Issue14UiState = Issue14UiState(),
    val hostError: String? = null,
    val migrationNotice: String? = null,
    val nativeControlsUnavailableNotice: String =
        "Recording, microphone permission, and overlay controls are unavailable in this shell candidate. Return to Views for the existing native surface.",
    val primaryNavigation: PrimaryNavigationState = PrimaryNavigationState.initial(),
    val overview: com.openless.app.mainui.compose.overview.OverviewUiState =
        com.openless.app.mainui.compose.overview.OverviewUiState(
            history = com.openless.app.mainui.compose.overview.OverviewHistoryState.Loaded(0),
        ),
    val history: com.openless.app.mainui.compose.history.HistoryUiState =
        com.openless.app.mainui.compose.history.HistoryUiState(),
    val secondaryHistory: HistorySecondaryUiState? = null,
    val secondaryReturnRoute: PrimaryNavigationRoute? = null,
)

/** Host-owned route boundary for primary chrome versus the dockless history surface. */
sealed interface ComposeHostRoute {
    data class Primary(val value: PrimaryNavigationRoute) : ComposeHostRoute
    data class SecondaryHistory(val value: HistorySecondaryRoute) : ComposeHostRoute
}

internal object ComposeHostHistoryRouteContract {
    fun fromPrimaryIntent(intent: PrimaryNavigationIntent): HistorySecondaryRoute? =
        (intent as? PrimaryNavigationIntent.OpenFabRoute)
            ?.takeIf { it.route == FabRoute.HISTORY }
            ?.let { HistorySecondaryRouteContract.fromFab() }

    fun fromOverviewIntent(intent: OverviewIntent): HistorySecondaryRoute? =
        intent.takeIf { it == OverviewIntent.OpenHistory }
            ?.let { HistorySecondaryRouteContract.fromStatisticCard() }

    fun route(state: ComposeHostState): ComposeHostRoute = state.secondaryHistory?.route?.let {
        ComposeHostRoute.SecondaryHistory(it)
    } ?: ComposeHostRoute.Primary(state.primaryNavigation.route)

    fun showsGlobalChrome(route: ComposeHostRoute): Boolean = route is ComposeHostRoute.Primary
}

/** Owns only the Compose candidate's lifecycle-bound typed presentation adapter. */
class ComposeMainHost(
    context: Context,
    gateway: NativeUiGateway,
    private val initialRestoration: Issue14Restoration,
    initialMigrationNotice: String? = null,
    private val onReturnToViews: (String) -> Unit,
) : AutoCloseable {
    private val normalizedInitialRestoration = ComposeActivityRestoration.toCompose(initialRestoration)
    private val stateHolder: MutableState<ComposeHostState> = mutableStateOf(
        composeHostStateForInitialFrame(normalizedInitialRestoration, initialMigrationNotice),
    )
    private val adapter = Issue14LifecycleAdapter(
        context = context.applicationContext,
        port = GatewayIssue14NativePort(gateway),
        stateSink = { next ->
            stateHolder.value = stateHolder.value.copy(
                bridge = next,
                primaryNavigation = primaryNavigationFromBridge(next),
            )
        },
    )
    private val historyHolder = HistoryStateHolder(
        port = GatewayHistoryPort(gateway),
        stateSink = { next -> stateHolder.value = stateHolder.value.copy(history = next) },
        effectSink = ::onHistoryEffect,
    )
    private val restorationLedger = ComposeHostRestorationLedger(normalizedInitialRestoration)
    private var started = false
    private var closed = false

    val state: ComposeHostState get() = stateHolder.value

    fun onStart() {
        if (closed || started) return
        started = true
        try {
            adapter.onStart()
            adapter.dispatch(Issue14UiIntent.Restore(restorationLedger.forStart()))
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
            )
        }
    }

    fun onStop() {
        if (!started) return
        val restorationFailure = captureTrustedActiveRestoration()
        started = false
        try {
            adapter.onStop()
            restorationLedger.capture(snapshot())
        } catch (error: Throwable) {
            val closeFailure = closeAdapterWithFallback()
            restorationLedger.capture(restorationLedger.current.copy(uncertainMutation = true))
            if (shouldFailClosedAfterStopFailure(error)) closed = true
            stateHolder.value = stateHolder.value.copy(
                hostError = diagnostic(error, closeFailure, restorationFailure),
            )
        }
    }

    fun dispatch(intent: ComposeHostIntent) {
        if (closed && !allowsClosedHostIntent(intent)) return
        when (intent) {
            ComposeHostIntent.Retry -> {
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
            is ComposeHostIntent.Bridge -> adapter.dispatch(intent.value)
            is ComposeHostIntent.PrimaryNavigation -> onPrimaryNavigation(intent.value)
            is ComposeHostIntent.Overview -> onOverviewIntent(intent.value)
            is ComposeHostIntent.SecondaryHistory -> onSecondaryHistoryIntent(intent.value)
            is ComposeHostIntent.SecondaryHistoryQueryChanged -> state.secondaryHistory?.let {
                stateHolder.value = stateHolder.value.copy(secondaryHistory = it.copy(query = intent.value))
            }
            is ComposeHostIntent.OpenSecondaryRecord -> onOpenSecondaryRecord(intent.recordId)
        }
    }

    fun showMigrationNotice() {
        if (!closed) stateHolder.value = stateHolder.value.copy(
            migrationNotice = "Voice edit is being migrated. No external text will be read, replaced, or written.",
        )
    }

    /** External NativeEntryPoints replace the route without creating navigation history. */
    fun replaceRoute(route: String, section: String) {
        if (closed) return
        val current = state.bridge
        val replacement = Issue14Restoration(
            route = route,
            section = section,
            scrollPositions = current.scrollPositions,
            backStack = current.backStack,
            uncertainMutation = current.uncertainMutation,
        )
        if (started) {
            adapter.dispatch(Issue14UiIntent.Restore(replacement))
        } else {
            restorationLedger.capture(replacement)
        }
    }

    fun handleBack(): Boolean {
        if (state.secondaryHistory != null) {
            closeSecondaryHistory()
            return true
        }
        val current = state.bridge
        if (current.mutation == MutationState.IN_FLIGHT) return true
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

    fun saveRestoration(): Issue14Restoration {
        if (started) restorationLedger.capture(snapshot())
        return restorationLedger.current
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

    private fun onPrimaryNavigation(intent: PrimaryNavigationIntent) {
        ComposeHostHistoryRouteContract.fromPrimaryIntent(intent)?.let { route ->
            openSecondaryHistory(route, state.primaryNavigation.route)
            return
        }
        val reduction = reducePrimaryNavigation(state.primaryNavigation, intent)
        stateHolder.value = stateHolder.value.copy(
            primaryNavigation = reduction.state,
            bridge = state.bridge.copy(
                route = reduction.state.route.mainRoute.destination.name.lowercase(),
                section = reduction.state.route.mainRoute.section.name.lowercase().replace('_', '-'),
                backStack = reduction.state.backStack.map { route ->
                    "${route.mainRoute.destination.name.lowercase()}:${route.mainRoute.section.name.lowercase().replace('_', '-')}"
                },
            ),
        )
    }

    private fun onOverviewIntent(intent: OverviewIntent) {
        ComposeHostHistoryRouteContract.fromOverviewIntent(intent)?.let(::openSecondaryHistory)
    }

    private fun onSecondaryHistoryIntent(intent: HistorySecondaryIntent) {
        val current = state.secondaryHistory ?: return
        val reduction = com.openless.app.mainui.compose.secondary.history.reduceHistorySecondary(
            state = current,
            intent = intent,
            records = state.history.items,
        )
        stateHolder.value = stateHolder.value.copy(secondaryHistory = reduction.state)
        when (val effect = reduction.effect) {
            null -> Unit
            is HistorySecondaryEffect.OpenDetail -> onOpenSecondaryRecord(effect.route.recordId)
            HistorySecondaryEffect.NavigateBack -> closeSecondaryHistory()
            is HistorySecondaryEffect.PerformSelection -> Unit
            is HistorySecondaryEffect.PerformPeel -> Unit
        }
    }

    private fun onOpenSecondaryRecord(recordId: String) {
        historyHolder.dispatch(HistoryIntent.SelectRecord(recordId))
    }

    private fun onHistoryEffect(effect: HistoryEffect) {
        when (effect) {
            HistoryEffect.NavigateBack -> closeSecondaryHistory()
            is HistoryEffect.CopyDetailResult -> Unit
        }
    }

    private fun openSecondaryHistory(
        route: HistorySecondaryRoute,
        returnRoute: PrimaryNavigationRoute = state.primaryNavigation.route,
    ) {
        historyHolder.dispatch(HistoryIntent.Start)
        stateHolder.value = stateHolder.value.copy(
            secondaryHistory = HistorySecondaryUiState(route = route),
            secondaryReturnRoute = returnRoute,
        )
    }

    private fun closeSecondaryHistory() {
        if (state.secondaryHistory == null) return
        historyHolder.dispatch(HistoryIntent.Stop)
        val restored = state.secondaryReturnRoute
        stateHolder.value = stateHolder.value.copy(
            primaryNavigation = restored ?: state.primaryNavigation,
            secondaryHistory = null,
            secondaryReturnRoute = null,
        )
    }
}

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
): ComposeHostState {
    val normalized = ComposeActivityRestoration.toCompose(restoration)
    val initialRoute = com.openless.app.mainui.compose.navigation.MainRoute(
        destination = com.openless.app.mainui.components.MainDestination.values().firstOrNull {
            it.name.equals(normalized.route, ignoreCase = true)
        } ?: com.openless.app.mainui.components.MainDestination.OVERVIEW,
        section = com.openless.app.mainui.components.StyleSection.values().firstOrNull {
            it.name.equals(normalized.section, ignoreCase = true)
        } ?: com.openless.app.mainui.components.StyleSection.MY_STYLES,
    ).toPrimaryNavigationRoute()
    return ComposeHostState(
        bridge = Issue14UiState(
            lifecycle = LifecycleState.STOPPED,
            connection = com.openless.app.mainui.compose.bridge.ConnectionState.IDLE,
            uncertainMutation = normalized.uncertainMutation,
            route = normalized.route,
            section = normalized.section,
            scrollPositions = normalized.scrollPositions.toMap(),
            backStack = normalized.backStack.toList(),
        ),
        primaryNavigation = PrimaryNavigationState(
            route = initialRoute,
            backStack = normalized.backStack.map { key ->
                com.openless.app.mainui.compose.navigation.MainRoute.fromRouteKey(
                    key.uppercase().replace('-', '_'),
                ).toPrimaryNavigationRoute()
            },
        ),
        migrationNotice = migrationNotice,
    )
}

private fun primaryNavigationFromBridge(state: Issue14UiState): PrimaryNavigationState {
    val route = com.openless.app.mainui.compose.navigation.MainRoute(
        destination = com.openless.app.mainui.components.MainDestination.values().firstOrNull {
            it.name.equals(state.route, ignoreCase = true)
        } ?: com.openless.app.mainui.components.MainDestination.OVERVIEW,
        section = com.openless.app.mainui.components.StyleSection.values().firstOrNull {
            it.name.equals(state.section, ignoreCase = true)
        } ?: com.openless.app.mainui.components.StyleSection.MY_STYLES,
    ).toPrimaryNavigationRoute()
    return PrimaryNavigationState(
        route = route,
        backStack = state.backStack.map { key ->
            com.openless.app.mainui.compose.navigation.MainRoute.fromRouteKey(
                key.uppercase().replace('-', '_'),
            ).toPrimaryNavigationRoute()
        },
    )
}

/** Latest presentation snapshot across Activity stop/start; not a backend or UI state owner. */
internal class ComposeHostRestorationLedger(initial: Issue14Restoration) {
    var current: Issue14Restoration = initial
        private set

    fun capture(value: Issue14Restoration) {
        current = value
    }

    fun forStart(): Issue14Restoration = current
}
