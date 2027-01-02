package com.openless.app.mainui.compose.account

import android.content.Intent
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.openless.app.OpenLessContentReader
import com.openless.app.OpenLessContentWriter
import com.openless.app.OpenLessNative
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.foundation.OpenLessTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Compose-owned migration surface. The legacy Views Activity remains registered as rollback. */
class OpenLessLocalMigrationActivity : ComponentActivity() {
    private val surface = mutableStateOf<MigrationSurfaceState>(MigrationSurfaceState.Ready)
    private val migrationScope = MainScope()
    private var migrationJob: kotlinx.coroutines.Job? = null
    @Volatile private var alive = false
    @Volatile private var lifecycleGeneration = 0L
    @Volatile private var activeOperation: MigrationOperation? = null
    private var nextOperationId = 0L

    private val exportPicker = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (!alive) return@registerForActivityResult
        if (uri == null) {
            surface.value = MigrationSurfaceState.Cancelled
        } else {
            startOperation { operation -> export(operation, uri.toString()) }
        }
    }

    private val importPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (!alive) return@registerForActivityResult
        if (uri == null) {
            surface.value = MigrationSurfaceState.Cancelled
        } else {
            startOperation { operation -> inspectImport(operation, uri.toString()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleGeneration++
        alive = true
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                OpenLessTheme { MigrationSurface(surface, ::dispatch) }
            }
        }
        setContentView(view)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when (surface.value) {
            MigrationSurfaceState.Working -> Unit
            is MigrationSurfaceState.Completed -> finishCompleted()
            MigrationSurfaceState.Cancelled,
            MigrationSurfaceState.Ready,
            is MigrationSurfaceState.Failed,
            is MigrationSurfaceState.ConfirmExport,
            is MigrationSurfaceState.ImportReview,
            -> cancelAndFinish()
        }
    }

    override fun onDestroy() {
        alive = false
        lifecycleGeneration++
        activeOperation = null
        migrationJob?.cancel()
        migrationJob = null
        migrationScope.cancel()
        super.onDestroy()
    }

    private fun dispatch(intent: MigrationIntent) {
        if (!alive) return
        if (activeOperation != null) return
        when (intent) {
            MigrationIntent.Cancel -> {
                if (surface.value !is MigrationSurfaceState.Working) {
                    surface.value = MigrationSurfaceState.Cancelled
                }
            }
            MigrationIntent.Close -> {
                if (surface.value is MigrationSurfaceState.Working) return
                if (surface.value is MigrationSurfaceState.Completed) finishCompleted() else cancelAndFinish()
            }
            MigrationIntent.ConfirmExport -> {
                when (surface.value) {
                    MigrationSurfaceState.Ready -> surface.value = MigrationSurfaceState.ConfirmExport()
                    is MigrationSurfaceState.ConfirmExport -> {
                        surface.value = MigrationSurfaceState.Working
                        try {
                            exportPicker.launch("openless-migration.omb")
                        } catch (_: RuntimeException) {
                            if (alive && activeOperation == null) {
                                surface.value = MigrationSurfaceState.Failed(
                                    MigrationError("picker_launch_failed", "The migration picker could not be opened."),
                                )
                            }
                        }
                    }
                    else -> return
                }
            }
            MigrationIntent.StartImport -> {
                if (surface.value !is MigrationSurfaceState.Ready) return
                surface.value = MigrationSurfaceState.Working
                try {
                    importPicker.launch(arrayOf("application/octet-stream", "application/omb", "*/*"))
                } catch (_: RuntimeException) {
                    if (alive && activeOperation == null) {
                        surface.value = MigrationSurfaceState.Failed(
                            MigrationError("picker_launch_failed", "The migration picker could not be opened."),
                        )
                    }
                }
            }
            MigrationIntent.ConfirmImport -> {
                val review = surface.value as? MigrationSurfaceState.ImportReview ?: return
                startOperation { operation -> import(operation, review) }
            }
            MigrationIntent.Retry -> if (surface.value is MigrationSurfaceState.Failed) {
                surface.value = MigrationSurfaceState.Ready
            }
        }
    }

    private fun cancelAndFinish() {
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_OUTCOME, OUTCOME_CANCELLED))
        finish()
    }

    private fun finishCompleted() {
        finish()
    }

    private fun startOperation(work: suspend (MigrationOperation) -> MigrationWorkResult) {
        if (!alive || activeOperation != null) return
        val operation = MigrationOperation(++nextOperationId, lifecycleGeneration)
        activeOperation = operation
        surface.value = MigrationSurfaceState.Working
        // Existing JNI entry points are synchronous and expose no cancellation token. Scope
        // cancellation fences every later state/native step; an already-entered JNI call may
        // still finish natively, but its result cannot publish or admit follow-up work.
        migrationJob = migrationScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { work(operation) }
            } catch (_: CancellationException) {
                null
            } catch (failure: MigrationFailure) {
                MigrationWorkResult.Failed(MigrationError(failure.code, failure.message ?: "Migration operation failed."))
            } catch (_: Throwable) {
                MigrationWorkResult.Failed(MigrationError("worker_failure", "Migration operation failed."))
            }
            if (result != null && isCurrent(operation)) applyResult(result)
            if (isCurrent(operation)) {
                activeOperation = null
                migrationJob = null
            }
        }
    }

    private fun isCurrent(operation: MigrationOperation): Boolean =
        alive && lifecycleGeneration == operation.lifecycleGeneration &&
            activeOperation?.id == operation.id && activeOperation?.lifecycleGeneration == operation.lifecycleGeneration

    private suspend fun ensureCurrent(operation: MigrationOperation) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent(operation)) throw CancellationException("migration operation is no longer current")
    }

    private fun applyResult(result: MigrationWorkResult) {
        when (result) {
            is MigrationWorkResult.Completed -> {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_OUTCOME, OUTCOME_COMPLETED))
                surface.value = MigrationSurfaceState.Completed(result.message)
            }
            is MigrationWorkResult.Failed -> surface.value = MigrationSurfaceState.Failed(result.error)
            is MigrationWorkResult.ImportReview -> {
                surface.value = MigrationSurfaceState.ImportReview(result.bundleBase64, result.inspection)
            }
        }
    }

    private suspend fun export(operation: MigrationOperation, uri: String): MigrationWorkResult {
        ensureCurrent(operation)
        val payload = nativePayload(
            OpenLessNative.nativeExportLocalMigrationBundle("share_redacted", false, ""),
        )
        ensureCurrent(operation)
        val bytes = runCatching {
            Base64.decode(payload.getString("bundleBase64"), Base64.DEFAULT)
        }.getOrElse { throw MigrationFailure("invalid_export_payload", "The native export result was invalid.") }
        ensureCurrent(operation)
        when (val written = OpenLessContentWriter.writeStrict(this, uri, bytes)) {
            is com.openless.app.OpenLessWriteResult.Success -> {
                ensureCurrent(operation)
                return MigrationWorkResult.Completed("Migration bundle exported.")
            }
            is com.openless.app.OpenLessWriteResult.Failure -> return MigrationWorkResult.Failed(
                MigrationError("write_${written.reason.name.lowercase()}", "The migration bundle could not be written."),
            )
        }
    }

    private suspend fun inspectImport(operation: MigrationOperation, uri: String): MigrationWorkResult {
        ensureCurrent(operation)
        val bytes = when (val read = OpenLessContentReader.readStrict(this, uri, MAX_BUNDLE_BYTES)) {
            is com.openless.app.OpenLessReadResult.Success -> read.bytes
            is com.openless.app.OpenLessReadResult.Failure -> return MigrationWorkResult.Failed(
                MigrationError("read_${read.reason.name.lowercase()}", "The migration bundle could not be read."),
            )
        }
        ensureCurrent(operation)
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        ensureCurrent(operation)
        val inspection = parseInspection(nativePayload(OpenLessNative.nativeInspectLocalMigrationBundle(encoded)))
        ensureCurrent(operation)
        return MigrationWorkResult.ImportReview(encoded, inspection)
    }

    private suspend fun import(
        operation: MigrationOperation,
        review: MigrationSurfaceState.ImportReview,
    ): MigrationWorkResult {
        ensureCurrent(operation)
        val preview = parsePreview(
            nativePayload(OpenLessNative.nativePreviewLocalMigrationBundle(review.bundleBase64, "", "merge")),
        )
        ensureCurrent(operation)
        if (preview.conflictCount != 0) {
            return MigrationWorkResult.Failed(
                MigrationError("conflicts_require_review", "Migration conflicts require the native review surface."),
            )
        }
        ensureCurrent(operation)
        nativePayload(
            OpenLessNative.nativeImportLocalMigrationBundle(
                review.bundleBase64,
                "",
                "merge",
                JSONArray().toString(),
                preview.observedGeneration,
                preview.observedAndroidRevision,
            ),
        )
        ensureCurrent(operation)
        return MigrationWorkResult.Completed("Migration completed; local backup retained.")
    }

    private fun nativePayload(raw: String): JSONObject {
        val envelope = runCatching { JSONObject(raw) }.getOrElse {
            throw MigrationFailure("invalid_native_envelope", "The native migration result was malformed.")
        }
        val ok = envelope.opt("ok")
        if (ok !is Boolean) {
            throw MigrationFailure("invalid_native_envelope", "The native migration result was malformed.")
        }
        if (!ok) {
            val error = envelope.opt("error") as? String
            throw MigrationFailure(
                error?.takeIf { it.isNotBlank() } ?: "native_migration_failed",
                "The native migration operation is unavailable or failed.",
            )
        }
        return envelope.opt("payload") as? JSONObject
            ?: throw MigrationFailure("invalid_native_payload", "The native migration payload was malformed.")
    }

    private fun parseInspection(payload: JSONObject): MigrationInspection = MigrationInspection(
        format = requiredString(payload, "format"),
        version = requiredInt(payload, "formatVersion", minimum = 1),
        documentCount = requiredInt(payload, "documentCount", minimum = 0),
        credentialsEncrypted = requiredBoolean(payload, "credentialsEncrypted"),
    )

    private fun parsePreview(payload: JSONObject): MigrationPreview {
        val generation = requiredString(payload, "observedGeneration")
        val revision = requiredString(payload, "observedAndroidRevision")
        val conflicts = payload.opt("conflicts") as? JSONArray
            ?: throw MigrationFailure("invalid_preview_payload", "The native migration preview was incomplete.")
        for (index in 0 until conflicts.length()) {
            val conflict = conflicts.opt(index) as? JSONObject
                ?: throw MigrationFailure("invalid_preview_payload", "The native migration conflicts were malformed.")
            requiredString(conflict, "conflictId")
            requiredString(conflict, "kind")
            requiredString(conflict, "reason")
            requiredString(conflict, "documentId")
            requiredBoolean(conflict, "isCredentialUnit")
        }
        return MigrationPreview(generation, revision, conflicts.length())
    }

    private fun requiredString(payload: JSONObject, key: String): String {
        val value = payload.opt(key) as? String
        if (value == null || value.isBlank()) {
            throw MigrationFailure("invalid_native_payload", "The native migration payload was malformed.")
        }
        return value
    }

    private fun requiredInt(payload: JSONObject, key: String, minimum: Int): Int {
        val value = payload.opt(key) as? Int
        if (value == null || value < minimum) {
            throw MigrationFailure("invalid_native_payload", "The native migration payload was malformed.")
        }
        return value
    }

    private fun requiredBoolean(payload: JSONObject, key: String): Boolean {
        val value = payload.opt(key) as? Boolean
        if (value == null) throw MigrationFailure("invalid_native_payload", "The native migration payload was malformed.")
        return value
    }

    companion object {
        private const val MAX_BUNDLE_BYTES = 16 * 1024 * 1024
        private const val EXTRA_OUTCOME = "openless.migration.outcome"
        private const val OUTCOME_CANCELLED = "cancelled"
        private const val OUTCOME_COMPLETED = "completed"
    }
}

private sealed interface MigrationSurfaceState {
    data object Ready : MigrationSurfaceState
    data object Working : MigrationSurfaceState
    data object Cancelled : MigrationSurfaceState
    data class Completed(val message: String) : MigrationSurfaceState
    data class ConfirmExport(val unused: Unit = Unit) : MigrationSurfaceState
    data class ImportReview(val bundleBase64: String, val inspection: MigrationInspection) : MigrationSurfaceState
    data class Failed(val error: MigrationError) : MigrationSurfaceState
}

private data class MigrationOperation(val id: Long, val lifecycleGeneration: Long)

private sealed interface MigrationWorkResult {
    data class Completed(val message: String) : MigrationWorkResult
    data class Failed(val error: MigrationError) : MigrationWorkResult
    data class ImportReview(val bundleBase64: String, val inspection: MigrationInspection) : MigrationWorkResult
}

private data class MigrationInspection(
    val format: String,
    val version: Int,
    val documentCount: Int,
    val credentialsEncrypted: Boolean,
)

private data class MigrationPreview(
    val observedGeneration: String,
    val observedAndroidRevision: String,
    val conflictCount: Int,
)

private data class MigrationError(val code: String, val message: String)
private class MigrationFailure(val code: String, message: String) : IllegalStateException(message)

private sealed interface MigrationIntent {
    data object ConfirmExport : MigrationIntent
    data object StartImport : MigrationIntent
    data object ConfirmImport : MigrationIntent
    data object Cancel : MigrationIntent
    data object Retry : MigrationIntent
    data object Close : MigrationIntent
}

@Composable
private fun MigrationSurface(state: MutableState<MigrationSurfaceState>, dispatch: (MigrationIntent) -> Unit) {
    val current = state.value
    val body: @Composable () -> Unit = {
        when (current) {
            MigrationSurfaceState.Ready -> {
                BasicText("Export or restore portable local configuration.")
                OpenLessListSection(header = "Migration") {
                    OpenLessListActionRow(
                        title = "Export migration bundle",
                        subtitle = "Redacted share bundle; credentials are never included.",
                        chevron = true,
                        onClick = { dispatch(MigrationIntent.ConfirmExport) },
                    )
                    OpenLessListActionRow(
                        title = "Import migration bundle",
                        subtitle = "Review the bundle before any local write.",
                        chevron = true,
                        onClick = { dispatch(MigrationIntent.StartImport) },
                    )
                }
                OpenLessSemanticButton("Cancel", onClick = { dispatch(MigrationIntent.Cancel) })
            }
            MigrationSurfaceState.Working -> {
                BasicText("Migration is in progress. No result is shown until the native operation returns.")
            }
            MigrationSurfaceState.Cancelled -> {
                BasicText("Migration cancelled. No migration result was committed.")
                OpenLessSemanticButton("Close", onClick = { dispatch(MigrationIntent.Close) })
            }
            is MigrationSurfaceState.Completed -> {
                BasicText(current.message)
                OpenLessSemanticButton("Close", onClick = { dispatch(MigrationIntent.Close) })
            }
            is MigrationSurfaceState.ConfirmExport -> {
                BasicText("Confirm a redacted export. Credentials and runtime state will not be included.")
                OpenLessSemanticButton("Confirm export", onClick = { dispatch(MigrationIntent.ConfirmExport) })
                OpenLessSemanticButton("Cancel", onClick = { dispatch(MigrationIntent.Cancel) })
            }
            is MigrationSurfaceState.ImportReview -> {
                BasicText("Review this migration bundle before applying it.")
                OpenLessListSection(header = "Bundle") {
                    OpenLessListActionRow("Format", value = current.inspection.format)
                    OpenLessListActionRow("Version", value = current.inspection.version.toString())
                    OpenLessListActionRow("Documents", value = current.inspection.documentCount.toString())
                    OpenLessListActionRow("Credentials", value = if (current.inspection.credentialsEncrypted) "Password protected" else "Not included")
                }
                OpenLessSemanticButton("Confirm import", onClick = { dispatch(MigrationIntent.ConfirmImport) })
                OpenLessSemanticButton("Cancel", onClick = { dispatch(MigrationIntent.Cancel) })
            }
            is MigrationSurfaceState.Failed -> {
                BasicText("Migration failed: ${current.error.message}")
                OpenLessSemanticButton("Retry", onClick = { dispatch(MigrationIntent.Retry) })
                OpenLessSemanticButton("Cancel", onClick = { dispatch(MigrationIntent.Cancel) })
            }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BasicText("Local configuration migration")
                body()
            }
        }
    }
}
