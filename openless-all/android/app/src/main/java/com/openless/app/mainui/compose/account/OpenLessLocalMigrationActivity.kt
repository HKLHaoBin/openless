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
import org.json.JSONArray
import org.json.JSONObject

/** Compose-owned migration surface. The legacy Views Activity remains registered as rollback. */
class OpenLessLocalMigrationActivity : ComponentActivity() {
    private val surface = mutableStateOf<MigrationSurfaceState>(MigrationSurfaceState.Ready)
    private var alive = false

    private val exportPicker = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri == null) {
            surface.value = MigrationSurfaceState.Cancelled
        } else {
            runMigrationWork { export(uri.toString()) }
        }
    }

    private val importPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            surface.value = MigrationSurfaceState.Cancelled
        } else {
            runMigrationWork { inspectImport(uri.toString()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            is MigrationSurfaceState.Completed,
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
        super.onDestroy()
    }

    private fun dispatch(intent: MigrationIntent) {
        when (intent) {
            MigrationIntent.Cancel -> {
                if (surface.value !is MigrationSurfaceState.Working) surface.value = MigrationSurfaceState.Cancelled
            }
            MigrationIntent.Close -> cancelAndFinish()
            MigrationIntent.ConfirmExport -> {
                surface.value = MigrationSurfaceState.Working
                exportPicker.launch("openless-migration.omb")
            }
            MigrationIntent.StartImport -> {
                surface.value = MigrationSurfaceState.Working
                importPicker.launch(arrayOf("application/octet-stream", "application/omb", "*/*"))
            }
            MigrationIntent.ConfirmImport -> {
                val review = surface.value as? MigrationSurfaceState.ImportReview ?: return
                runMigrationWork { import(review) }
            }
            MigrationIntent.Retry -> surface.value = MigrationSurfaceState.Ready
        }
    }

    private fun cancelAndFinish() {
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_OUTCOME, OUTCOME_CANCELLED))
        finish()
    }

    private fun complete(message: String) {
        if (!alive) return
        runOnUiThread {
            if (!alive) return@runOnUiThread
            setResult(RESULT_OK, Intent().putExtra(EXTRA_OUTCOME, OUTCOME_COMPLETED))
            surface.value = MigrationSurfaceState.Completed(message)
        }
    }

    private fun fail(error: MigrationError) {
        if (alive) runOnUiThread {
            if (alive) surface.value = MigrationSurfaceState.Failed(error)
        }
    }

    private fun runMigrationWork(work: () -> Unit) {
        Thread {
            runCatching(work).onFailure { error ->
                val failure = error as? MigrationFailure
                fail(MigrationError(failure?.code ?: "worker_failure", failure?.message ?: "Migration operation failed."))
            }
        }.start()
    }

    private fun export(uri: String) {
        val payload = nativePayload(
            OpenLessNative.nativeExportLocalMigrationBundle("share_redacted", false, ""),
        )
        val bytes = runCatching {
            Base64.decode(payload.getString("bundleBase64"), Base64.DEFAULT)
        }.getOrElse { throw MigrationFailure("invalid_export_payload", "The native export result was invalid.") }
        when (val written = OpenLessContentWriter.writeStrict(this, uri, bytes)) {
            is com.openless.app.OpenLessWriteResult.Success -> complete("Migration bundle exported.")
            is com.openless.app.OpenLessWriteResult.Failure -> fail(
                MigrationError("write_${written.reason.name.lowercase()}", "The migration bundle could not be written."),
            )
        }
    }

    private fun inspectImport(uri: String) {
        val bytes = when (val read = OpenLessContentReader.readStrict(this, uri, MAX_BUNDLE_BYTES)) {
            is com.openless.app.OpenLessReadResult.Success -> read.bytes
            is com.openless.app.OpenLessReadResult.Failure -> {
                fail(MigrationError("read_${read.reason.name.lowercase()}", "The migration bundle could not be read."))
                return
            }
        }
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val inspection = parseInspection(nativePayload(OpenLessNative.nativeInspectLocalMigrationBundle(encoded)))
        surface.value = MigrationSurfaceState.ImportReview(encoded, inspection)
    }

    private fun import(review: MigrationSurfaceState.ImportReview) {
        val preview = parsePreview(
            nativePayload(OpenLessNative.nativePreviewLocalMigrationBundle(review.bundleBase64, "", "merge")),
        )
        if (preview.conflictCount != 0) {
            fail(MigrationError("conflicts_require_review", "Migration conflicts require the native review surface."))
            return
        }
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
        complete("Migration completed; local backup retained.")
    }

    private fun nativePayload(raw: String): JSONObject {
        val envelope = JSONObject(raw)
        if (!envelope.optBoolean("ok", false)) {
            throw MigrationFailure(
                envelope.optString("error", "native_migration_failed"),
                "The native migration operation is unavailable or failed.",
            )
        }
        return envelope.optJSONObject("payload") ?: JSONObject()
    }

    private fun parseInspection(payload: JSONObject): MigrationInspection = MigrationInspection(
        format = payload.optString("format", "unknown"),
        version = payload.optInt("formatVersion", -1),
        documentCount = payload.optInt("documentCount", -1),
        credentialsEncrypted = payload.optBoolean("credentialsEncrypted", false),
    )

    private fun parsePreview(payload: JSONObject): MigrationPreview {
        val generation = payload.optString("observedGeneration")
        val revision = payload.optString("observedAndroidRevision")
        if (generation.isBlank() || revision.isBlank()) {
            throw MigrationFailure("invalid_preview_payload", "The native migration preview was incomplete.")
        }
        return MigrationPreview(generation, revision, payload.optJSONArray("conflicts")?.length() ?: 0)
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
