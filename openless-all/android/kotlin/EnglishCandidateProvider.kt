package com.openless.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * English word suggestions backed by Rime's `melt_eng` schema.
 *
 * The word list lives in Rime (rime-ice's `en_dicts/en.dict.yaml`, already a
 * dependency), so this class no longer loads or indexes a bundled corpus. What
 * stays here is what Rime cannot know:
 *
 * * the user's own picks and their ranking weight ([EnglishUserFrequency]);
 * * words the user typed that are not in any dictionary — they are kept as a
 *   small in-memory set and matched by prefix ahead of Rime's candidates;
 * * long-pressed "forget" words, hidden from the row.
 */
internal class EnglishCandidateProvider(context: Context) {
    private val appContext = context.applicationContext
    private val userFrequency = EnglishUserFrequency(context)
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "openless-english-candidate").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val callbackLock = Any()
    private data class PendingCallbackOwners(
        val operationId: String?,
        val terminalOperationId: String?,
    )
    private val pendingMainCallbacks = LinkedHashMap<Runnable, PendingCallbackOwners>()
    @Volatile private var shutdownRequested = false

    private var session = ""
    private var sessionGeneration = -1L
    private var loaded = false
    /** Words the user typed that are not in Rime's dictionary (prefix-matched locally). */
    private val customWords = HashSet<String>()
    /** Long-pressed away via forgetCustomWord(); never suggested again. */
    private val excludedWords = HashSet<String>()

    init {
        OpenLessIssue1527Diagnostics.configure(appContext)
    }

    /** Off the caller's thread; posts [callback] back to the main looper. */
    fun queryTopN(
        prefix: String,
        limit: Int = 3,
        callback: (List<String>) -> Boolean,
        diagnosticOperationId: String? = null,
        terminalOperationId: String? = null,
    ) {
        val normalized = prefix.trim().lowercase()
        if (normalized.isEmpty()) {
            callback(emptyList())
            return
        }
        fun isDiagnosticsEnabled() = OpenLessIssue1527Diagnostics.isEnabled()
        val operationId = if (isDiagnosticsEnabled()) {
            diagnosticOperationId ?: OpenLessIssue1527Diagnostics.newOperationId()
        } else null
        fun finishDiagnostic(terminalOutcome: String, terminalSafe: Map<String, Any?> = emptyMap()) {
            if (terminalOperationId != null) {
                OpenLessIssue1527Diagnostics.emit(
                    operationId = terminalOperationId,
                    probeId = "P5",
                    hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                    event = "backspace_terminal",
                    outcome = terminalOutcome,
                    safe = mapOf("path" to "english", "operation_continues" to false) + terminalSafe,
                )
                OpenLessIssue1527Diagnostics.finishOperation(terminalOperationId)
            }
            if (operationId != null && operationId != terminalOperationId) {
                OpenLessIssue1527Diagnostics.finishOperation(operationId)
            }
        }
        try {
            executor.execute {
                val startedAt = if (isDiagnosticsEnabled()) OpenLessIssue1527Diagnostics.nowNanos() else 0L
                var failed = false
            val result = runCatching {
                ensureLoaded()
                val fromRime = queryRime(normalized, operationId, createDiagnosticOperation = operationId != null)
                val fromCustom = customWords.filter { it.startsWith(normalized) }
                (fromCustom + fromRime)
                    .filter { it !in excludedWords }
                    .distinct()
                    .sortedByDescending { userFrequency.score(it) }
                    .take(limit)
            }.getOrElse { failure ->
                failed = true
                if (isDiagnosticsEnabled()) {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = operationId,
                        probeId = "P4",
                        hypothesisIds = listOf("H1", "H4"),
                        event = "candidate_refresh",
                        outcome = "failed",
                        safe = mapOf(
                            "mode" to "english",
                            "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                            "error_code" to "exception",
                        ),
                    )
                }
                android.util.Log.w(
                    "OpenLessEnglish",
                    "rime english query failed: ${failure.javaClass.simpleName}",
                )
                emptyList()
            }
            lateinit var delivery: Runnable
            delivery = Runnable {
                val deliveryState = synchronized(callbackLock) {
                    val wasPending = pendingMainCallbacks.containsKey(delivery)
                    pendingMainCallbacks.remove(delivery)
                    wasPending to (wasPending && !shutdownRequested)
                }
                val wasPending = deliveryState.first
                if (!deliveryState.second) {
                    if (wasPending && operationId != null && isDiagnosticsEnabled()) {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = operationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = "superseded",
                            safe = mapOf(
                                "mode" to "english",
                                "reason" to "provider_shutdown",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                                "candidate_count" to result.size.coerceIn(0, 64),
                                "query_failed" to failed,
                            ),
                        )
                        finishDiagnostic("superseded", mapOf("reason" to "provider_shutdown"))
                    }
                    return@Runnable
                }
                try {
                    val applied = callback(result)
                    if (operationId != null) {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = operationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = if (applied) "applied" else "superseded",
                            safe = mapOf(
                                "mode" to "english",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                                "candidate_count" to result.size.coerceIn(0, 64),
                                "query_failed" to failed,
                                "error_code" to if (failed) "exception" else null,
                            ),
                        )
                        finishDiagnostic(
                            terminalOutcome = when {
                                !applied -> "superseded"
                                failed -> "error"
                                else -> "completed"
                            },
                            terminalSafe = mapOf(
                                "candidate_count" to result.size.coerceIn(0, 64),
                                "query_failed" to failed,
                            ),
                        )
                    }
                } catch (error: Throwable) {
                    if (isDiagnosticsEnabled()) {
                        OpenLessIssue1527Diagnostics.emit(
                            operationId = operationId,
                            probeId = "P4",
                            hypothesisIds = listOf("H1", "H4"),
                            event = "candidate_refresh",
                            outcome = "callback_error",
                            safe = mapOf(
                                "mode" to "english",
                                "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                                "error_code" to "exception",
                            ),
                        )
                    }
                    finishDiagnostic("error", mapOf("error_code" to "exception"))
                    throw error
                }
            }
            val posted = synchronized(callbackLock) {
                if (shutdownRequested) {
                    false
                } else {
                    pendingMainCallbacks[delivery] = PendingCallbackOwners(operationId, terminalOperationId)
                    val accepted = main.post(delivery)
                    if (!accepted) pendingMainCallbacks.remove(delivery)
                    accepted
                }
            }
            if (!posted && operationId != null) {
                val teardown = synchronized(callbackLock) { shutdownRequested }
                OpenLessIssue1527Diagnostics.emit(
                    operationId = operationId,
                    probeId = "P4",
                    hypothesisIds = listOf("H1", "H4"),
                    event = "candidate_refresh",
                    outcome = if (teardown) "superseded" else "main_post_rejected",
                    safe = mapOf(
                        "mode" to "english",
                        "reason" to if (teardown) "provider_shutdown" else "handler_rejected",
                        "duration_ms" to OpenLessIssue1527Diagnostics.elapsedMs(startedAt),
                        "candidate_count" to result.size.coerceIn(0, 64),
                    ),
                )
                finishDiagnostic(
                    terminalOutcome = if (teardown) "superseded" else "main_post_rejected",
                    terminalSafe = mapOf(
                        "reason" to if (teardown) "provider_shutdown" else "handler_rejected",
                        "candidate_count" to result.size.coerceIn(0, 64),
                    ),
                )
            }
            }
        } catch (error: Throwable) {
            if (operationId != null || terminalOperationId != null) {
                if (operationId != null) {
                    OpenLessIssue1527Diagnostics.emit(
                        operationId = operationId,
                        probeId = "P4",
                        hypothesisIds = listOf("H1", "H4"),
                        event = "candidate_refresh",
                        outcome = "executor_rejected",
                        safe = mapOf("mode" to "english", "reason" to "provider_shutdown"),
                    )
                }
                finishDiagnostic("executor_rejected", mapOf("reason" to "provider_shutdown"))
            }
        }
    }

    /** True only for a word the user's own typing added (see recordCommit()). */
    fun isCustomWord(word: String): Boolean = userFrequency.hasCustomWord(word)

    /**
     * "Forget" a word this keyboard only knows because the user typed it once
     * (long-press on an English candidate). Un-marks it as custom so a future
     * cold start will not re-add it, and hides it immediately.
     */
    fun forgetCustomWord(word: String) {
        val normalized = word.trim().lowercase()
        if (normalized.isEmpty()) return
        executor.execute {
            userFrequency.removeCustomWord(normalized)
            customWords.remove(normalized)
            excludedWords.add(normalized)
        }
    }

    /**
     * Call once a word is actually committed: boosts its ranking for next time
     * and — when no dictionary contains it — remembers it so future prefixes of
     * it are offered at all.
     */
    fun recordCommit(word: String) {
        val normalized = word.trim().lowercase()
        if (normalized.length < 2) return
        executor.execute {
            ensureLoaded()
            userFrequency.record(normalized)
            if (normalized !in customWords && !rimeKnows(normalized)) {
                userFrequency.addCustomWord(normalized)
                customWords.add(normalized)
            }
        }
    }

    fun shutdown() {
        val cancelled = synchronized(callbackLock) {
            shutdownRequested = true
            pendingMainCallbacks.map { (runnable, owners) -> runnable to owners }
                .also { pendingMainCallbacks.clear() }
        }
        cancelled.forEach { (runnable, owners) ->
            main.removeCallbacks(runnable)
            if (owners.operationId != null) {
                OpenLessIssue1527Diagnostics.emit(
                    operationId = owners.operationId,
                    probeId = "P4",
                    hypothesisIds = listOf("H1", "H4"),
                    event = "candidate_refresh",
                    outcome = "superseded",
                    safe = mapOf("mode" to "english", "reason" to "provider_shutdown"),
                )
            }
            if (owners.terminalOperationId != null) {
                OpenLessIssue1527Diagnostics.emit(
                    operationId = owners.terminalOperationId,
                    probeId = "P5",
                    hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                    event = "backspace_terminal",
                    outcome = "superseded",
                    safe = mapOf(
                        "path" to "english",
                        "reason" to "provider_shutdown",
                        "operation_continues" to false,
                    ),
                )
                OpenLessIssue1527Diagnostics.finishOperation(owners.terminalOperationId)
            }
            if (owners.operationId != null && owners.operationId != owners.terminalOperationId) {
                OpenLessIssue1527Diagnostics.finishOperation(owners.operationId)
            }
        }
        executor.execute {
            if (session.isNotEmpty()) {
                runCatching { RimeTaskQueue.run { OpenLessRime.request("destroy", session) } }
            }
            session = ""
        }
        executor.shutdown()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            // Custom words from a previous session are not in any dictionary.
            runCatching { customWords.addAll(userFrequency.customWords()) }
            loaded = true
        }
    }

    private fun ensureSession(diagnosticOperationId: String? = null) {
        if (session.isNotEmpty() && sessionGeneration == OpenLessRime.sessionGeneration) return
        OpenLessRime.initialize(appContext)
        // Same reasoning as StrokeInputRepository: creation and the generation
        // stamp must be one step on the maintenance queue, otherwise a redeploy
        // that closes sessions in between leaves a dead handle marked current
        // and this provider answers nothing until the service restarts.
        val created = OpenLessRime.createSession("english", diagnosticOperationId)
        session = created.first
        sessionGeneration = created.second
    }

    /** Types [word] into the English session and returns its candidates in Rime's order. */
    private fun queryRime(
        word: String,
        diagnosticOperationId: String? = null,
        createDiagnosticOperation: Boolean = true,
    ): List<String> {
        val operationId = diagnosticOperationId ?: if (createDiagnosticOperation) {
            OpenLessIssue1527Diagnostics.newOperationId()
        } else null
        return RimeTaskQueue.run("english_candidate_query", operationId) {
            ensureSession(operationId)
            OpenLessRime.request("clear", session)
            for (letter in word) {
                if (letter !in 'a'..'z') return@run emptyList()
                OpenLessRime.request("key", session, letter.code.toString())
            }
            var state = OpenLessRime.request("candidates", session)
            val rows = mutableListOf<String>()
            rows += strings(state)
            val revision = state.optLong("revision")
            if (state.optBoolean("candidateHasNext")) {
                state = OpenLessRime.request("candidates", session, "8@$revision")
                rows += strings(state)
            }
            rows
        }
    }

    /** True when Rime itself offers [word] for its own prefix (i.e. it is in a dictionary). */
    private fun rimeKnows(word: String): Boolean =
        runCatching { queryRime(word, createDiagnosticOperation = false).any { it.equals(word, ignoreCase = true) } }.getOrDefault(false)

    private fun strings(state: org.json.JSONObject): List<String> {
        val rows = state.optJSONArray("candidates") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { rows.optString(it).takeIf(String::isNotEmpty) }
    }
}
