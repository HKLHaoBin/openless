package com.openless.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The common Rime engine owns composition; the host owns target-editor writes. */
internal class RimePinyinController(context: Context) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val cloudWorker = Executors.newSingleThreadExecutor()
    @Volatile private var generation = 0L
    @Volatile private var requestId = 0L
    @Volatile private var learning = false
    @Volatile private var encoding = ""
    @Volatile private var preeditText = ""
    @Volatile private var statusHint: String? = null
    @Volatile private var candidates: List<String> = emptyList()
    @Volatile private var cloudChoices: Set<String> = emptySet()
    @Volatile private var candidateRevision = 0L
    private var session = ""
    private var sessionGeneration = 0L
    private var pending = ""
    private var pendingOperationId: String? = null
    private var pendingLiteral = ""
    private var pendingLiteralOperationId: String? = null
    private var commit: (String) -> Boolean = { false }
    @Volatile private var predictionContext = ""
    fun bindCommit(handler: (String) -> Boolean) { commit = handler }
    fun currentEncoding(): String = encoding
    fun currentPreedit(): String = preeditText.ifEmpty { encoding }
    fun statusHint(): String? = statusHint
    fun isEmpty(): Boolean = encoding.isEmpty()
    fun preload() { OpenLessRime.preloadAsync(context) }
    fun setLearningAllowed(allowed: Boolean) { learning = allowed; clear(); resetAssociationContext() }
    fun refresh(update: (List<String>) -> Unit) { submit("state", "", update) }
    private fun deliver(text: String, epoch: Long, operationId: String?): Boolean =
        onEditor(epoch, operationId, "rime_commit") { commit(text) }
    private fun onEditor(
        epoch: Long,
        operationId: String?,
        route: String,
        observe: Boolean = true,
        observationOnlyResult: Boolean = false,
        action: () -> Boolean,
    ): Boolean {
        if (!observe || !OpenLessIssue1527Diagnostics.isEnabled()) {
            val ready = CountDownLatch(1)
            val delivery = AtomicInteger(0)
            var accepted = false
            var actionError = false
            if (!main.post {
                if (!delivery.compareAndSet(0, 1)) { ready.countDown(); return@post }
                try {
                    if (epoch == generation) {
                        accepted = try { action() } catch (_: Throwable) {
                            actionError = true
                            false
                        }
                    }
                }
                finally { delivery.set(2); ready.countDown() }
            }) return false
            if (!ready.await(5, TimeUnit.SECONDS)) {
                if (delivery.compareAndSet(0, 3)) return false
                ready.await()
            }
            val controlAccepted = if (observationOnlyResult && !actionError) true else accepted
            return controlAccepted && epoch == generation
        }
        val startedAt = OpenLessIssue1527Diagnostics.nowNanos()
        val ready = CountDownLatch(1)
        val delivery = AtomicInteger(0) // waiting, executing, complete, cancelled
        var accepted = false
        var actionError = false
        if (!main.post {
            if (!delivery.compareAndSet(0, 1)) { ready.countDown(); return@post }
            try {
                if (epoch == generation) {
                    accepted = try { action() } catch (_: Throwable) {
                        actionError = true
                        false
                    }
                }
            }
            finally { delivery.set(2); ready.countDown() }
        }) {
            OpenLessIssue1527Diagnostics.ifEnabled {
                OpenLessIssue1527Diagnostics.emit(
                    operationId = operationId,
                    probeId = "P3",
                    hypothesisIds = listOf("H3", "H5"),
                    event = "editor_write",
                    outcome = "rejected",
                    safe = mapOf("route" to route, "reason" to "main_post_rejected"),
                )
            }
            return false
        }
        if (!ready.await(5, TimeUnit.SECONDS)) {
            if (delivery.compareAndSet(0, 3)) {
                OpenLessIssue1527Diagnostics.ifEnabled {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = operationId,
                        probeId = "P3",
                        hypothesisIds = listOf("H3", "H5"),
                        event = "editor_write",
                        outcome = "timeout",
                        safe = mapOf("route" to route, "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt)),
                    )
                }
                return false
            }
            // A write already executing must finish before allowing a retry.
            ready.await()
        }
        OpenLessIssue1527Diagnostics.ifEnabled {
            OpenLessIssue1527Diagnostics.emit(
                operationId = operationId,
                probeId = "P3",
                hypothesisIds = listOf("H3", "H5"),
                event = "editor_write",
                outcome = when {
                    actionError -> "error"
                    accepted && epoch == generation -> "accepted"
                    else -> "rejected"
                },
                safe = mapOf(
                    "route" to route,
                    "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                    "accepted" to accepted,
                    "error_code" to if (actionError) "exception" else null,
                ),
            )
        }
        val controlAccepted = if (observationOnlyResult && !actionError) true else accepted
        return controlAccepted && epoch == generation
    }
    private fun emitUncorrelatedCallbackError(source: String, operation: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val callbackOperationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = callbackOperationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "callback_error",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "error_code" to "exception",
            ),
        )
        if (operation == "backspace" && !source.startsWith("cloud_")) {
            OpenLessIssue1527Diagnostics.emit(
                operationId = callbackOperationId,
                probeId = "P5",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "backspace_terminal",
                outcome = "callback_error",
                safe = mapOf(
                    "path" to "pinyin",
                    "callback_source" to source,
                    "correlation" to "unavailable",
                    "candidate_rendered" to false,
                    "error_code" to "exception",
                ),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(callbackOperationId)
    }

    private fun emitUncorrelatedCallbackSuperseded(source: String, operation: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val callbackOperationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = callbackOperationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "superseded",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "error_code" to "superseded",
            ),
        )
        if (operation == "backspace" && !source.startsWith("cloud_")) {
            OpenLessIssue1527Diagnostics.emit(
                operationId = callbackOperationId,
                probeId = "P5",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "backspace_terminal",
                outcome = "superseded",
                safe = mapOf(
                    "path" to "pinyin",
                    "callback_source" to source,
                    "correlation" to "unavailable",
                    "candidate_rendered" to false,
                ),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(callbackOperationId)
    }

    private fun emitUncorrelatedRefreshError(source: String, operation: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val operationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = operationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "callback_error",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "error_code" to "exception",
            ),
        )
        if (operation == "backspace") {
            OpenLessIssue1527Diagnostics.emit(
                operationId = operationId,
                probeId = "P5",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "backspace_terminal",
                outcome = "callback_error",
                safe = mapOf(
                    "path" to "pinyin",
                    "callback_source" to source,
                    "correlation" to "unavailable",
                    "candidate_rendered" to false,
                    "operation_continues" to true,
                    "terminal_scope" to "initialization_placeholder",
                    "error_code" to "exception",
                ),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(operationId)
    }

    private fun emitUncorrelatedRefreshSuperseded(source: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val operationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = operationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "superseded",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "error_code" to "superseded",
            ),
        )
        OpenLessIssue1527Diagnostics.finishOperation(operationId)
    }

    private fun emitUncorrelatedRefreshApplied(source: String, operation: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val operationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = operationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "applied",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "candidate_count" to 0,
            ),
        )
        if (operation == "backspace") {
            OpenLessIssue1527Diagnostics.emit(
                operationId = operationId,
                probeId = "P5",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "backspace_terminal",
                outcome = "placeholder",
                safe = mapOf(
                    "path" to "pinyin",
                    "callback_source" to source,
                    "candidate_rendered" to true,
                    "operation_continues" to false,
                    "terminal_scope" to "initialization_placeholder",
                ),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(operationId)
    }

    private fun emitUncorrelatedCandidateFailure(source: String, operation: String) {
        if (!OpenLessIssue1527Diagnostics.isEnabled()) return
        val callbackOperationId = OpenLessIssue1527Diagnostics.newOperationId()
        OpenLessIssue1527Diagnostics.emit(
            operationId = callbackOperationId,
            probeId = "P4",
            hypothesisIds = listOf("H1", "H4"),
            event = "candidate_refresh",
            outcome = "failed",
            safe = mapOf(
                "mode" to "pinyin",
                "callback_source" to source,
                "correlation" to "unavailable",
                "error_code" to "exception",
            ),
        )
        if (operation == "backspace" && !source.startsWith("cloud_")) {
            OpenLessIssue1527Diagnostics.emit(
                operationId = callbackOperationId,
                probeId = "P5",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "backspace_terminal",
                outcome = "error",
                safe = mapOf(
                    "path" to "pinyin",
                    "callback_source" to source,
                    "candidate_rendered" to false,
                    "operation_continues" to false,
                    "error_code" to "exception",
                ),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(callbackOperationId)
    }

    private fun cancelPendingOperation(operationId: String?, route: String) {
        if (operationId == null) return
        if (OpenLessIssue1527Diagnostics.isEnabled()) {
            OpenLessIssue1527Diagnostics.emit(
                operationId = operationId,
                probeId = "P3",
                hypothesisIds = listOf("H3", "H5"),
                event = "editor_write",
                outcome = "cancelled",
                safe = mapOf("route" to route, "reason" to "controller_clear"),
            )
        }
        OpenLessIssue1527Diagnostics.finishOperation(operationId)
    }

    private fun nextPendingRetryOperationId(previousId: String?, currentId: String?): String? {
        if (previousId != null && previousId != currentId) {
            OpenLessIssue1527Diagnostics.finishOperation(previousId)
        }
        return OpenLessIssue1527Diagnostics.newOperationId()
    }

    private fun rotatePendingRetryOwners(previousId: String?, currentId: String?) {
        pendingOperationId = nextPendingRetryOperationId(previousId, currentId)
        if (pendingLiteral.isNotEmpty() && pendingLiteralOperationId == previousId) {
            pendingLiteralOperationId = nextPendingRetryOperationId(previousId, currentId)
        }
    }

    private fun submit(
        operation: String,
        argument: String,
        update: (List<String>) -> Unit,
        emptyAction: (() -> Boolean)? = null,
        diagnosticOperationId: String? = null,
        uncorrelatedUpdate: ((List<String>) -> Unit)? = null,
        postTerminalDiagnosticsOwned: Boolean = false,
        initializationUpdate: ((List<String>) -> Unit)? = null,
    ) {
        val postTerminalUpdate = uncorrelatedUpdate ?: update
        val initializationRender = initializationUpdate ?: update
        fun isDiagnosticsEnabled() = OpenLessIssue1527Diagnostics.isEnabled()
        val epoch = generation
        val revision = ++requestId
        if (!OpenLessRime.isReady && operation != "state") {
            statusHint = "词库初始化中…"
            val posted = main.post {
                try {
                    if (epoch == generation && revision == requestId && !OpenLessRime.isReady) {
                        initializationRender(candidates)
                        emitUncorrelatedRefreshApplied("initialization_placeholder", operation)
                    } else {
                        emitUncorrelatedRefreshSuperseded("initialization_stale")
                    }
                } catch (error: Throwable) {
                    emitUncorrelatedRefreshError("initialization_placeholder", operation)
                    throw error
                }
            }
            if (!posted) emitUncorrelatedRefreshError("initialization_post_rejected", operation)
        }
        RimeTaskQueue.execute(if (operation == "backspace") "rime_backspace" else "rime_input", diagnosticOperationId) {
            val taskStartedAt = if (isDiagnosticsEnabled()) OpenLessIssue1527Diagnostics.nowNanos() else 0L
            var beforeInputChars = 0
            var afterInputChars = 0
            var usedEditorFallback = false
            var usePostTerminalUpdate = false
            var candidateOperationId = diagnosticOperationId
            var candidateRefreshStartedAt = 0L
            try {
                if (epoch != generation) {
                    if (isDiagnosticsEnabled() && operation == "backspace") {
                                            OpenLessIssue1527Diagnostics.emit(
                                                operationId = candidateOperationId,
                            probeId = "P5",
                            hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                            event = "backspace_terminal",
                            outcome = "superseded",
                            safe = mapOf("path" to "pinyin", "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt)),
                        )
                    }
                    return@execute
                }
                OpenLessRime.initialize(context)
                // A dictionary import/export or a fuzzy-pinyin redeploy closed every native session.
                if (session.isNotEmpty() && sessionGeneration != OpenLessRime.sessionGeneration) {
                    // A failed editor write still belongs to this editor even if
                    // maintenance closed the native session before its retry.
                    session = ""
                }
                if (session.isEmpty()) {
                    sessionGeneration = OpenLessRime.sessionGeneration
                    session = OpenLessRime.request("create", "", if (learning) "learning" else "private").getString("session")
                }
                if (pending.isNotEmpty()) {
                    val pendingId = pendingOperationId
                    if (!deliver(pending, epoch, pendingId)) {
                        rotatePendingRetryOwners(pendingId, diagnosticOperationId)
                        error("Editor write failed")
                    }
                    try {
                        OpenLessRime.request("ack", session)
                        pending = ""
                        pendingOperationId = null
                        if (pendingId != diagnosticOperationId) {
                            OpenLessIssue1527Diagnostics.finishOperation(pendingId)
                        }
                    } catch (error: Throwable) {
                        rotatePendingRetryOwners(pendingId, diagnosticOperationId)
                        throw error
                    }
                }
                if (pendingLiteral.isNotEmpty()) {
                    val pendingId = pendingLiteralOperationId
                    if (!deliver(pendingLiteral, epoch, pendingId)) {
                        pendingLiteralOperationId = nextPendingRetryOperationId(pendingId, diagnosticOperationId)
                        error("Editor write failed")
                    }
                    pendingLiteral = ""; pendingLiteralOperationId = null
                    if (pendingId != diagnosticOperationId) {
                        OpenLessIssue1527Diagnostics.finishOperation(pendingId)
                    }
                }
                // Inspect the native composition on the worker, after all earlier keys.
                // UI snapshots may lag behind fast typing or an in-flight commit.
                var state = OpenLessRime.request("state", session)
                beforeInputChars = if (isDiagnosticsEnabled()) state.optString("input").length else 0
                val composing = state.optString("input").isNotEmpty()
                usedEditorFallback = operation == "backspace" && !composing
                val nativeOperation = when (operation) {
                    "backspace", "space", "confirmFirst" -> if (composing) "key" else "state"
                    "literal" -> if (argument == "'" && composing) "key" else "confirm"
                    "commitRaw" -> if (composing) "clear" else "state"
                    else -> operation
                }
                val rawBeforeClear = if (operation == "commitRaw" && composing) state.optString("input") else ""
                val nativeArgument = when (operation) {
                    "backspace" -> "65288"
                    "space", "confirmFirst" -> "32"
                    "literal" -> if (argument == "'" && composing) "39" else argument
                    "commitRaw" -> ""
                    else -> argument
                }
                if (!composing && operation in listOf("backspace", "space", "confirmFirst", "commitRaw")) {
                    if (operation == "space") {
                        check(deliver(" ", epoch, diagnosticOperationId)) { "Editor write failed" }
                    } else {
                        val editorAccepted = onEditor(
                            epoch,
                            diagnosticOperationId,
                            if (operation == "backspace") "editor_delete_fallback" else "editor_action_fallback",
                            observe = operation == "backspace",
                            observationOnlyResult = operation == "backspace" && isDiagnosticsEnabled(),
                        ) {
                            emptyAction?.invoke() ?: false
                        }
                        if (!editorAccepted) {
                            error("Editor unavailable")
                        }
                        if (
                            operation == "backspace" &&
                            usedEditorFallback &&
                            diagnosticOperationId != null &&
                            !OpenLessIssue1527Diagnostics.isOperationOpen(diagnosticOperationId)
                        ) {
                            usePostTerminalUpdate = true
                        }
                    }
                } else {
                    state = OpenLessRime.request(nativeOperation, session, nativeArgument)
                }
                afterInputChars = if (isDiagnosticsEnabled()) state.optString("input").length else 0
                if (operation == "literal" && nativeOperation == "confirm") {
                    pendingLiteral = argument
                    pendingLiteralOperationId = diagnosticOperationId
                }
                if (rawBeforeClear.isNotEmpty()) {
                    pendingLiteral = rawBeforeClear
                    pendingLiteralOperationId = diagnosticOperationId
                }
                pending = state.optString("commit")
                pendingOperationId = diagnosticOperationId.takeIf { pending.isNotEmpty() }
                if (pending.isNotEmpty()) {
                    val pendingId = pendingOperationId
                    if (!deliver(pending, epoch, pendingId)) {
                        rotatePendingRetryOwners(pendingId, diagnosticOperationId)
                        error("Editor write failed")
                    }
                    try {
                        state = OpenLessRime.request("ack", session)
                        pending = ""
                        pendingOperationId = null
                        if (pendingId != diagnosticOperationId) {
                            OpenLessIssue1527Diagnostics.finishOperation(pendingId)
                        }
                    } catch (error: Throwable) {
                        rotatePendingRetryOwners(pendingId, diagnosticOperationId)
                        throw error
                    }
                }
                if (pendingLiteral.isNotEmpty()) {
                    val pendingId = pendingLiteralOperationId
                    if (!deliver(pendingLiteral, epoch, pendingId)) {
                        pendingLiteralOperationId = nextPendingRetryOperationId(pendingId, diagnosticOperationId)
                        error("Editor write failed")
                    }
                    pendingLiteral = ""; pendingLiteralOperationId = null
                    if (pendingId != diagnosticOperationId) {
                        OpenLessIssue1527Diagnostics.finishOperation(pendingId)
                    }
                }
                if (epoch != generation || revision != requestId) {
                    if (isDiagnosticsEnabled() && operation == "backspace") {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P5",
                            hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                            event = "backspace_terminal",
                            outcome = "superseded",
                            safe = mapOf("path" to "pinyin", "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt)),
                        )
                    }
                    return@execute
                }
                candidateRefreshStartedAt = if (isDiagnosticsEnabled()) OpenLessIssue1527Diagnostics.nowNanos() else 0L
                state = OpenLessRime.request("candidates", session)
                val input = state.optString("input")
                val preedit = state.optString("preedit").ifEmpty { input }
                val rows = state.optJSONArray("candidates")
                val result = if (rows == null) emptyList() else (0 until rows.length()).map { rows.getString(it) }
                val contextForPrediction = predictionContext
                val ranked = if (input.isNotEmpty() && learning &&
                    OpenLessAndroidPreferences.strokeAssociationEnabled(context)) {
                    RimePrediction.rank(result, contextForPrediction)
                } else result
                if (isDiagnosticsEnabled() && operation == "backspace" && !usedEditorFallback) {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = candidateOperationId,
                        probeId = "P5",
                        hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                        event = "backspace_terminal",
                        outcome = "render_enqueued",
                        safe = mapOf(
                            "path" to "pinyin",
                            "before_input_chars" to beforeInputChars.coerceIn(0, 128),
                            "after_input_chars" to afterInputChars.coerceIn(0, 128),
                            "candidate_count" to result.size.coerceIn(0, 64),
                            "candidate_rendered" to false,
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                        ),
                    )
                }
                val posted = main.post {
                    try {
                    if (epoch != generation || revision != requestId) {
                        if (usePostTerminalUpdate) {
                            emitUncorrelatedCallbackSuperseded("post_terminal_stale", operation)
                        } else if (isDiagnosticsEnabled()) {
                            OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = "superseded",
                            safe = mapOf(
                                "mode" to "pinyin",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(candidateRefreshStartedAt),
                                "candidate_count" to result.size.coerceIn(0, 64),
                            ),
                        )
                        if (isDiagnosticsEnabled() && operation == "backspace") {
                                                OpenLessIssue1527Diagnostics.emit(
                                                    operationId = candidateOperationId,
                                probeId = "P5",
                                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                                event = "backspace_terminal",
                                outcome = "superseded",
                                safe = mapOf("path" to "pinyin", "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt)),
                            )
                        }
                        }
                        return@post
                    }
                    val displayed = if (predictionContext == contextForPrediction) ranked else result
                    statusHint = null
                    // Keep the native order for selection indices; only reorder the visible list.
                    encoding = input; preeditText = preedit; candidates = result; cloudChoices = emptySet()
                    candidateRevision = state.optLong("revision")
                    val renderUpdate = if (usePostTerminalUpdate) postTerminalUpdate else update
                    renderUpdate(displayed)
                    if (isDiagnosticsEnabled() && operation == "backspace" && usedEditorFallback && !usePostTerminalUpdate) {
                        OpenLessIssue1527Diagnostics.takeEditorWriteOutcome(diagnosticOperationId)
                    }
                    if (!usePostTerminalUpdate) OpenLessIssue1527Diagnostics.ifEnabled {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = "applied",
                            safe = mapOf(
                                "mode" to "pinyin",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(candidateRefreshStartedAt),
                                "candidate_count" to result.size.coerceIn(0, 64),
                            ),
                        )
                    }
                    if (isDiagnosticsEnabled() && operation == "backspace" && usedEditorFallback && !usePostTerminalUpdate) {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P5",
                            hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                            event = "backspace_terminal",
                            outcome = "candidate_rendered_editor_fallback",
                            safe = mapOf(
                                "path" to "pinyin",
                                "candidate_rendered" to true,
                                "editor_write_observed" to false,
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                            ),
                        )
                    }
                    if (isDiagnosticsEnabled() && operation == "backspace" && !usedEditorFallback) {
                        val editorWriteAccepted = OpenLessIssue1527Diagnostics.takeEditorWriteOutcome(diagnosticOperationId)
                        val terminalOutcome = when {
                            editorWriteAccepted == false -> "candidate_rendered_editor_rejected"
                            editorWriteAccepted == null -> "candidate_rendered_editor_unknown"
                            afterInputChars < beforeInputChars -> "composition_changed"
                            else -> "composition_unchanged"
                        }
                        val terminalSafe = mutableMapOf<String, Any?>(
                            "path" to "pinyin",
                            "before_input_chars" to beforeInputChars.coerceIn(0, 128),
                            "after_input_chars" to afterInputChars.coerceIn(0, 128),
                            "candidate_rendered" to true,
                            "editor_write_observed" to (editorWriteAccepted != null),
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                        )
                        if (editorWriteAccepted != null) terminalSafe["editor_write_accepted"] = editorWriteAccepted
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P5",
                            hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                            event = "backspace_terminal",
                            outcome = terminalOutcome,
                            safe = terminalSafe,
                        )
                    }
                    scheduleCloud(input, displayed, epoch, revision, postTerminalUpdate, operation, postTerminalDiagnosticsOwned)
                    } catch (error: Throwable) {
                        if (isDiagnosticsEnabled() && !usePostTerminalUpdate) {
                            OpenLessIssue1527Diagnostics.emit(
                            operationId = candidateOperationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = "callback_error",
                            safe = mapOf(
                                "mode" to "pinyin",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(candidateRefreshStartedAt),
                                "error_code" to "exception",
                            ),
                        )
                        if (isDiagnosticsEnabled() && !usePostTerminalUpdate && operation == "backspace") {
                                                OpenLessIssue1527Diagnostics.emit(
                                                    operationId = candidateOperationId,
                                probeId = "P5",
                                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                                event = "backspace_terminal",
                                outcome = "callback_error",
                                safe = mapOf(
                                    "path" to "pinyin",
                                    "candidate_rendered" to false,
                                    "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                                    "error_code" to "exception",
                                ),
                            )
                        }
                        }
                        throw error
                    }
                }
                if (isDiagnosticsEnabled() && !usePostTerminalUpdate && !posted) {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = candidateOperationId,
                        probeId = "P4",
                        hypothesisIds = listOf("H1", "H4"),
                        event = "candidate_refresh",
                        outcome = "main_post_rejected",
                        safe = mapOf(
                            "mode" to "pinyin",
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(candidateRefreshStartedAt),
                            "candidate_count" to result.size.coerceIn(0, 64),
                        ),
                    )
                }
                if (isDiagnosticsEnabled() && usePostTerminalUpdate && !posted) {
                    emitUncorrelatedCallbackError("post_terminal_main_post_rejected", operation)
                }
                if (isDiagnosticsEnabled() && !usePostTerminalUpdate && !posted && operation == "backspace") {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = candidateOperationId,
                        probeId = "P5",
                        hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                        event = "backspace_terminal",
                        outcome = "main_post_rejected",
                        safe = mapOf(
                            "path" to "pinyin",
                            "candidate_rendered" to false,
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                        ),
                    )
                }
            } catch (error: Throwable) {
                val invalidated = epoch != generation || revision != requestId
                if (isDiagnosticsEnabled() && !usePostTerminalUpdate && candidateRefreshStartedAt != 0L) {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = candidateOperationId,
                        probeId = "P4",
                        hypothesisIds = listOf("H1", "H4"),
                        event = "candidate_refresh",
                        outcome = if (invalidated) "superseded" else "failed",
                        safe = mapOf(
                            "mode" to "pinyin",
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(candidateRefreshStartedAt),
                            "error_code" to if (invalidated) "superseded" else "exception",
                        ),
                    )
                }
                if (isDiagnosticsEnabled() && !usePostTerminalUpdate && operation == "backspace") {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = candidateOperationId,
                        probeId = "P5",
                        hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                        event = "backspace_terminal",
                        outcome = if (invalidated) "superseded" else "error",
                        safe = mapOf(
                            "path" to "pinyin",
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(taskStartedAt),
                            "error_code" to if (invalidated) "superseded" else "exception",
                        ),
                    )
                }
                Log.e("OpenLessRime", "engine request failed: ${error.javaClass.simpleName}: ${error.message}", error)
                // Retain the native composition on a rejected stale selection or
                // failed editor write, rather than presenting an empty candidate bar.
                val recovered = runCatching {
                    val state = OpenLessRime.request("candidates", session)
                    val rows = state.getJSONArray("candidates")
                    val result = (0 until rows.length()).map { rows.getString(it) }
                    val input = state.optString("input")
                    val preedit = state.optString("preedit").ifEmpty { input }
                    val posted = main.post {
                        try {
                            if (epoch == generation && revision == requestId) {
                                statusHint = null
                                encoding = input; preeditText = preedit; candidates = result
                                candidateRevision = state.optLong("revision"); postTerminalUpdate(result)
                            } else {
                                emitUncorrelatedCallbackSuperseded("recovery_stale", operation)
                            }
                        } catch (error: Throwable) {
                            if (!postTerminalDiagnosticsOwned) {
                                emitUncorrelatedCallbackError("recovery", operation)
                            }
                            throw error
                        }
                    }
                    if (!posted) emitUncorrelatedCallbackError("recovery_post_rejected", operation)
                }
                if (recovered.isFailure) {
                    val reason = error.message ?: error.javaClass.simpleName
                    val posted = main.post {
                        try {
                            if (epoch == generation && revision == requestId) {
                                statusHint = "拼音引擎异常：$reason"
                                postTerminalUpdate(emptyList())
                            } else {
                                emitUncorrelatedCallbackSuperseded("recovery_stale", operation)
                            }
                        } catch (error: Throwable) {
                            if (!postTerminalDiagnosticsOwned) {
                                emitUncorrelatedCallbackError("recovery", operation)
                            }
                            throw error
                        }
                    }
                    if (!posted) emitUncorrelatedCallbackError("recovery_post_rejected", operation)
                }
            }
        }
    }
    fun appendLetter(letter: Char, update: (List<String>) -> Unit) {
        submit("key", letter.code.toString(), update)
    }
    fun backspace(
        update: (List<String>) -> Unit,
        deleteFromEditor: () -> Unit,
        deleteFromEditorResult: (() -> Boolean)? = null,
        initializationUpdate: ((List<String>) -> Unit)? = null,
        diagnosticOperationId: String? = null,
        uncorrelatedUpdate: ((List<String>) -> Unit)? = null,
        postTerminalDiagnosticsOwned: Boolean = false,
    ) {
        val editorAction: () -> Boolean = {
            if (OpenLessIssue1527Diagnostics.isEnabled() && deleteFromEditorResult != null) {
                deleteFromEditorResult()
            } else {
                deleteFromEditor()
                true
            }
        }
        submit("backspace", "", update, editorAction, diagnosticOperationId, uncorrelatedUpdate, postTerminalDiagnosticsOwned, initializationUpdate)
    }
    fun selectCandidate(text: String, update: (List<String>) -> Unit) {
        if (cloudChoices.contains(text)) {
            submit("external", "$candidateRevision@$text", update)
            return
        }
        val index = candidates.indexOf(text)
        if (index >= 0) submit("select_absolute", "$index@$candidateRevision", update)
    }
    fun deleteCandidate(text: String, update: (List<String>) -> Unit, onResult: (Boolean) -> Unit = {}) {
        if (cloudChoices.contains(text)) { onResult(false); return }
        val index = candidates.indexOf(text)
        if (index < 0) { onResult(false); return }
        val epoch = generation
        val revision = ++requestId
        val targetRev = candidateRevision
        RimeTaskQueue.execute("rime_candidate_delete") {
            val deleted = runCatching {
                if (epoch != generation || session.isEmpty()) return@runCatching false
                OpenLessRime.request("delete_candidate", session, "$index@$targetRev")
                true
            }.getOrDefault(false)
            if (epoch != generation || revision != requestId) return@execute
            val refreshed = runCatching { OpenLessRime.request("candidates", session) }.getOrNull()
            main.post {
                if (epoch != generation || revision != requestId) return@post
                if (refreshed != null) {
                    val input = refreshed.optString("input")
                    val preedit = refreshed.optString("preedit").ifEmpty { input }
                    val rows = refreshed.optJSONArray("candidates")
                    val result = if (rows == null) emptyList() else (0 until rows.length()).map { rows.getString(it) }
                    encoding = input; preeditText = preedit; candidates = result
                    candidateRevision = refreshed.optLong("revision"); update(result)
                }
                onResult(deleted)
            }
        }
    }
    fun space(update: (List<String>) -> Unit) { submit("space", "", update) }
    fun confirmFirst(update: (List<String>) -> Unit, emptyAction: () -> Unit) {
        submit("confirmFirst", "", update, { emptyAction(); true })
    }
    fun commitRawInput(update: (List<String>) -> Unit, emptyAction: () -> Unit) {
        submit("commitRaw", "", update, { emptyAction(); true })
    }
    fun insertLiteral(text: String, update: (List<String>) -> Unit) { submit("literal", text, update) }
    fun clear() {
        generation++; requestId++; encoding = ""; preeditText = ""; candidates = emptyList(); cloudChoices = emptySet()
        RimeTaskQueue.execute("rime_session_clear") {
            try { if (session.isNotEmpty()) OpenLessRime.request("destroy", session) }
            catch (_: Throwable) {} finally {
                session = ""
                cancelPendingOperation(pendingOperationId, "rime_commit")
                cancelPendingOperation(pendingLiteralOperationId, "rime_literal")
                pending = ""
                pendingOperationId = null
                pendingLiteral = ""
                pendingLiteralOperationId = null
            }
        }
    }
    // The input queue also belongs to other controllers and dictionary maintenance.
    fun shutdown() { clear(); cloudWorker.shutdownNow() }
    private fun cloudEnabled(): Boolean = learning && context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE)
        .getBoolean("cloud_pinyin_enabled", false)

    private fun scheduleCloud(
        input: String,
        local: List<String>,
        epoch: Long,
        revision: Long,
        update: (List<String>) -> Unit,
        operation: String,
        postTerminalDiagnosticsOwned: Boolean,
    ) {
        if (!cloudEnabled() || !input.matches(Regex("[a-z']{2,64}"))) return
        val scheduled = main.postDelayed({
            if (!cloudEnabled() || epoch != generation || revision != requestId) {
                emitUncorrelatedCallbackSuperseded("cloud_debounce", operation)
                return@postDelayed
            }
            try {
                cloudWorker.execute {
                    if (!cloudEnabled() || epoch != generation || revision != requestId) {
                        emitUncorrelatedCallbackSuperseded("cloud_worker", operation)
                        return@execute
                    }
                    val cloudResult = runCatching {
                        val json = org.json.JSONArray(OpenLessNative.nativeCloudPinyin(input))
                        (0 until json.length()).map { json.getString(it) }.filterNot(local::contains)
                    }
                    if (cloudResult.isFailure) {
                        emitUncorrelatedCandidateFailure("cloud_response_invalid", operation)
                        return@execute
                    }
                    val rows = cloudResult.getOrDefault(emptyList())
                    val posted = main.post {
                        try {
                            if (!cloudEnabled() || epoch != generation || revision != requestId || encoding != input) {
                            emitUncorrelatedCallbackSuperseded("cloud_delivery", operation)
                            return@post
                        }
                            cloudChoices = rows.toSet()
                            update(local.take(1) + rows + local.drop(1))
                        } catch (error: Throwable) {
                            if (!postTerminalDiagnosticsOwned) {
                                emitUncorrelatedCallbackError("cloud", operation)
                            }
                            throw error
                        }
                    }
                    if (!posted) emitUncorrelatedCallbackError("cloud_post_rejected", operation)
                }
            } catch (error: Throwable) {
                emitUncorrelatedCallbackError("cloud_worker_rejected", operation)
                throw error
            }
        }, 180)
        if (!scheduled) emitUncorrelatedCallbackError("cloud_post_rejected", operation)
    }
    fun recordCommittedText(text: String) {
        if (learning) predictionContext = RimePrediction.append(predictionContext, text)
    }
    fun associationContext(): String = predictionContext
    fun resetAssociationContext() { predictionContext = "" }
}
