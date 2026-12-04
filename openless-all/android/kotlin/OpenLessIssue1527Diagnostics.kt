package com.openless.app

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Opt-in, privacy-safe NDJSON probes for Issue #1527.
 *
 * The existing "Debug features" preference is the explicit gate. Records are
 * emitted through Android logcat so the normal mobile-log export can collect
 * them without adding a new transport or persisting editor text.
 */
internal object OpenLessIssue1527Diagnostics {
    private const val PREFS = "openless_ime_ui"
    private const val ENABLED_KEY = "key_debug_features_enabled"
    private const val TAG = "OpenLessIssue1527"
    private const val MARKER = "[DEBUG-ISSUE-1527]"
    private const val RUN_ID = "issue-1527-observation"
    private const val TERMINAL_FENCE_LIMIT = 256

    private val eventSequence: AtomicLong by lazy { AtomicLong() }
    private val operationSequence: AtomicLong by lazy { AtomicLong() }
    private val operationGeneration: AtomicLong by lazy { AtomicLong() }
    private val terminalFenceLock = Any()
    private val editorWriteOutcomes: ConcurrentHashMap<String, Boolean> by lazy { ConcurrentHashMap() }
    private val activeOperations: MutableSet<String> by lazy { ConcurrentHashMap.newKeySet<String>() }
    private val finishedOperations: MutableSet<String> by lazy { ConcurrentHashMap.newKeySet<String>() }
    private val sessionId: String by lazy { "s" + UUID.randomUUID().toString().replace("-", "").take(12) }

    @Volatile
    private var enabled = false
    @Volatile
    private var diagnosticStateInitialized = false
    @Volatile
    private var configuredPreferences: SharedPreferences? = null

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
        if (key == null || key == ENABLED_KEY) refreshGate(preferences)
    }

    @Synchronized
    fun configure(context: Context) {
        val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (configuredPreferences !== preferences) {
            configuredPreferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
            preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
            configuredPreferences = preferences
        }
        refreshGate(preferences)
    }

    private fun refreshGate(preferences: SharedPreferences) {
        val becameEnabled = synchronized(terminalFenceLock) {
            val nextEnabled = preferences.getBoolean(ENABLED_KEY, false)
            if (nextEnabled) {
                val changed = !enabled
                enabled = true
                changed
            } else {
                disableLocked()
                false
            }
        }
        if (becameEnabled) {
            emit(
                operationId = null,
                probeId = "G0",
                hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
                event = "diagnostics_gate",
                outcome = "enabled",
                safe = mapOf("source" to "key_debug_features_enabled"),
            )
        }
    }

    private fun disableLocked() {
        enabled = false
        if (!diagnosticStateInitialized) return
        operationGeneration.incrementAndGet()
        activeOperations.clear()
        finishedOperations.clear()
        editorWriteOutcomes.clear()
    }

    fun isEnabled(): Boolean = enabled

    fun <T> withEnabled(block: () -> T): T? {
        if (!enabled) return null
        synchronized(terminalFenceLock) {
            if (!enabled) return null
            return block()
        }
    }

    fun ifEnabled(block: () -> Unit) {
        withEnabled { block() }
    }

    fun nowNanos(): Long = if (enabled) SystemClock.elapsedRealtimeNanos() else 0L

    fun elapsedMs(startNanos: Long): Long =
        if (!enabled || startNanos == 0L) 0L else ((nowNanos() - startNanos).coerceAtLeast(0L) / 1_000_000L)

    private fun isCurrentOperationLocked(operationId: String?): Boolean =
        operationId != null && (
            activeOperations.contains(operationId) ||
                operationId.startsWith("o${operationGeneration.get()}-")
            ) && !finishedOperations.contains(operationId)

    private fun isCurrentOperation(operationId: String?): Boolean =
        synchronized(terminalFenceLock) { isCurrentOperationLocked(operationId) }

    private fun rememberFinished(operationId: String?) {
        if (operationId == null) return
        synchronized(terminalFenceLock) {
            if (!isCurrentOperationLocked(operationId)) return
            activeOperations.remove(operationId)
            if (finishedOperations.size >= TERMINAL_FENCE_LIMIT) {
                operationGeneration.incrementAndGet()
                finishedOperations.clear()
                editorWriteOutcomes.keys.toList().forEach { operationId ->
                    if (!activeOperations.contains(operationId)) editorWriteOutcomes.remove(operationId)
                }
                return
            }
            finishedOperations.add(operationId)
            editorWriteOutcomes.remove(operationId)
        }
    }

    /** Returns an opaque operation label without emitting a request event. */
    fun newOperationId(): String? {
        if (!enabled) return null
        return synchronized(terminalFenceLock) {
            if (!enabled) return@synchronized null
            diagnosticStateInitialized = true
            val operationId = "o${operationGeneration.get()}-" + operationSequence.incrementAndGet()
            activeOperations.add(operationId)
            operationId
        }
    }

    /** Emits P1 and returns a run-local opaque operation label when enabled. */
    fun begin(mode: String, path: String): String? {
        val operationId = newOperationId() ?: return null
        emit(
            operationId = operationId,
            probeId = "P1",
            hypothesisIds = listOf("H1", "H2", "H3", "H4", "H5"),
            event = "backspace_request",
            outcome = "accepted",
            safe = mapOf(
                "mode" to mode,
                "path" to path,
            ),
        )
        return operationId
    }

    fun takeEditorWriteOutcome(operationId: String?): Boolean? =
        synchronized(terminalFenceLock) {
            operationId?.let { editorWriteOutcomes.remove(it) }
        }

    fun recordEditorWriteOutcome(operationId: String?, accepted: Boolean) {
        val id = operationId ?: return
        synchronized(terminalFenceLock) {
            if (!enabled || !isCurrentOperationLocked(id)) return
            editorWriteOutcomes[id] = accepted
        }
    }

    fun isOperationOpen(operationId: String?): Boolean =
        synchronized(terminalFenceLock) {
            isCurrentOperationLocked(operationId)
        }

    fun finishOperation(operationId: String?) {
        rememberFinished(operationId)
    }

    fun emit(
        operationId: String?,
        probeId: String,
        hypothesisIds: List<String>,
        event: String,
        outcome: String,
        safe: Map<String, Any?> = emptyMap(),
    ) {
        if (!enabled) {
            if (
                operationId != null &&
                probeId == "P5" &&
                event == "backspace_terminal" &&
                outcome != "render_enqueued" &&
                safe["operation_continues"] != true
            ) {
                rememberFinished(operationId)
            }
            return
        }
        synchronized(terminalFenceLock) {
            if (!enabled) return
            val recordOperationId = if (
                probeId == "P2" && operationId != null && !isCurrentOperationLocked(operationId)
            ) null else operationId
            if (recordOperationId != null && probeId != "P2" && !isCurrentOperationLocked(recordOperationId)) return
            if (recordOperationId != null && probeId != "P2" && finishedOperations.contains(recordOperationId)) return
            val record = JSONObject().apply {
                put("schema", "diagnosing-bugs.v1")
                put("session_id", sessionId)
                put("run_id", RUN_ID)
                put("probe_id", probeId)
                put("hypothesis_ids", JSONArray(hypothesisIds))
                if (recordOperationId != null) put("operation_id", recordOperationId)
                put("event", event)
                put("outcome", outcome)
                put("safe", JSONObject().apply {
                    put("event_seq", eventSequence.incrementAndGet())
                    safe.forEach { (key, value) -> if (value != null) put(key, value) }
                })
            }
            Log.i(TAG, "$MARKER $record")
            if (
                operationId != null &&
                probeId == "P5" &&
                event == "backspace_terminal" &&
                outcome != "render_enqueued" &&
                safe["operation_continues"] != true
            ) {
                rememberFinished(operationId)
            }
        }
    }
}
