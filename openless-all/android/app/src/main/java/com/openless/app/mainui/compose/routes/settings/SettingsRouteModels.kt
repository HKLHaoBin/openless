package com.openless.app.mainui.compose.routes.settings

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.screens.NativeSettingsSnapshot

const val SETTINGS_ROUTE_MAX_QUERY_LENGTH = 120
const val SETTINGS_ROUTE_MAX_ERROR_LENGTH = 240
const val SETTINGS_ROUTE_VERSION = "OpenLess 0.1.0"

@Immutable
data class SettingsRouteSnapshot(
    val theme: SettingsRouteTheme,
    val retentionDays: Int,
    val debugAudio: Boolean,
    val revision: Long,
) {
    init {
        require(retentionDays >= 0) { "Retention days must be non-negative" }
        require(revision >= 0L) { "Settings revision must be non-negative" }
    }

    companion object {
        fun fromNative(value: NativeSettingsSnapshot): SettingsRouteSnapshot? = runCatching {
            SettingsRouteSnapshot(
                theme = SettingsRouteTheme.fromWire(value.preferences.theme) ?: error("Unknown theme"),
                retentionDays = value.preferences.retentionDays,
                debugAudio = value.preferences.debugAudio,
                revision = value.revision,
            )
        }.getOrNull()
    }
}

enum class SettingsRouteTheme(val wireValue: String, val label: String, val chineseLabel: String) {
    SYSTEM("system", "System", "系统"),
    LIGHT("light", "Light", "浅色"),
    DARK("dark", "Dark", "深色");

    fun displayLabel(chinese: Boolean): String = if (chinese) chineseLabel else label

    companion object {
        fun fromWire(value: String): SettingsRouteTheme? = values().firstOrNull { it.wireValue == value }
    }
}

@Immutable
data class SettingsRouteSearchRow(
    val id: String,
    val title: String,
    val value: String? = null,
    val keywords: String = "",
    val destination: SettingsRowDestination = SettingsRowDestination.Appearance,
) {
    fun matches(query: String): Boolean {
        val normalizedQuery = query.trim()
        return normalizedQuery.isBlank() ||
            "$title $keywords ${value.orEmpty()}".contains(normalizedQuery, ignoreCase = true)
    }
}

enum class SettingsRowDestination {
    Keyboard, Voice, Typing, Appearance, Retention, DebugAudio,
    Help, ReleaseNotes, Privacy, Licenses,
}

@Immutable
data class SettingsRouteSearchSections(
    val input: List<SettingsRouteSearchRow>,
    val appearance: List<SettingsRouteSearchRow>,
    val retention: List<SettingsRouteSearchRow>,
    val about: List<SettingsRouteSearchRow>,
) {
    val hasVisibleSections: Boolean
        get() = input.isNotEmpty() || appearance.isNotEmpty() || retention.isNotEmpty() || about.isNotEmpty()
}

fun settingsRouteSearchSections(
    snapshot: SettingsRouteSnapshot,
    query: String,
    draft: SettingsRouteDraft = SettingsRouteDraft.from(snapshot),
    chinese: Boolean = java.util.Locale.getDefault().language.startsWith("zh"),
): SettingsRouteSearchSections {
    fun row(
        id: String,
        englishTitle: String,
        chineseTitle: String,
        value: String? = null,
        keywords: String,
        destination: SettingsRowDestination,
    ) = SettingsRouteSearchRow(
        id = id,
        title = if (chinese) chineseTitle else englishTitle,
        value = value,
        keywords = keywords,
        destination = destination,
    )

    fun matched(rows: List<SettingsRouteSearchRow>): List<SettingsRouteSearchRow> = rows.filter { it.matches(query) }

    val onOffValue = if (draft.debugAudio) {
        if (chinese) "开" else "On"
    } else {
        if (chinese) "关" else "Off"
    }

    return SettingsRouteSearchSections(
        input = matched(
            listOf(
                row("keyboard", "Add OpenLess Keyboard", "添加 OpenLess 键盘", keywords = "install enable keyboard", destination = SettingsRowDestination.Keyboard),
                row("voice", "Voice settings", "语音设置", keywords = "voice microphone speech", destination = SettingsRowDestination.Voice),
                row("typing", "Typing settings", "打字设置", keywords = "typing dictionary layout", destination = SettingsRowDestination.Typing),
            ),
        ),
        appearance = matched(
            listOf(
                row(
                    "appearance",
                    "Language & appearance",
                    "语言与外观",
                    value = draft.theme.displayLabel(chinese),
                    // Review 6491982321 item 4: the visible Chinese control names (accent color,
                    // background canvas) must be searchable on this row; the English keywords
                    // stay intact so an English query keeps matching the appearance entry.
                    // Review 6494678643 item 5: the remaining visible Chinese row labels (theme,
                    // light canvas, interface language, follow-system) and the theme option labels
                    // (system/light/dark) are added as row-local keywords; the shared matcher and
                    // other rows are unchanged.
                    keywords = "theme language accent background wallpaper 强调色 底布 主题 浅色底布 界面语言 跟随系统 系统 浅色 深色",
                    destination = SettingsRowDestination.Appearance,
                ),
            ),
        ),
        retention = matched(
            listOf(
                row(
                    "retention",
                    "History retention days",
                    "历史保留天数",
                    value = draft.retentionDaysText,
                    keywords = "history retention records",
                    destination = SettingsRowDestination.Retention,
                ),
                row(
                    "debug-audio",
                    "Retain debug audio",
                    "保留调试音频",
                    value = onOffValue,
                    keywords = "debug recording audio",
                    destination = SettingsRowDestination.DebugAudio,
                ),
            ),
        ),
        about = matched(
            listOf(
                row("help", "Help center", "帮助中心", keywords = "help documentation", destination = SettingsRowDestination.Help),
                row("release-notes", "Release notes", "版本更新", keywords = "release updates", destination = SettingsRowDestination.ReleaseNotes),
                row("privacy", "Privacy & data", "隐私与数据", keywords = "privacy security", destination = SettingsRowDestination.Privacy),
                row("license", "Open source licenses", "开源许可", keywords = "license", destination = SettingsRowDestination.Licenses),
            ),
        ),
    )
}

@Immutable
data class SettingsRouteDraft(
    val baseRevision: Long,
    val theme: SettingsRouteTheme,
    val retentionDaysText: String,
    val debugAudio: Boolean,
) {
    init {
        require(baseRevision >= 0L) { "Draft revision must be non-negative" }
    }

    val retentionDays: Int? get() = retentionDaysText.toIntOrNull()?.takeIf { it >= 0 }
    val validationMessage: String?
        get() = when {
            retentionDaysText.isBlank() -> RETENTION_REQUIRED_MESSAGE
            retentionDays == null -> RETENTION_INVALID_MESSAGE
            else -> null
        }

    companion object {
        const val MAX_RETENTION_INPUT_LENGTH = 10
        const val RETENTION_REQUIRED_MESSAGE = "Retention days are required."
        const val RETENTION_INVALID_MESSAGE = "Retention days must be a non-negative integer."

        fun from(snapshot: SettingsRouteSnapshot): SettingsRouteDraft = SettingsRouteDraft(
            baseRevision = snapshot.revision,
            theme = snapshot.theme,
            retentionDaysText = snapshot.retentionDays.toString(),
            debugAudio = snapshot.debugAudio,
        )
    }
}

@Immutable
data class SettingsRouteEdits(
    val theme: SettingsRouteTheme? = null,
    val retentionDays: Int? = null,
    val debugAudio: Boolean? = null,
) {
    val isEmpty: Boolean get() = theme == null && retentionDays == null && debugAudio == null

    /** True when every requested field is represented by the returned authoritative document. */
    fun isReflectedIn(snapshot: SettingsRouteSnapshot): Boolean =
        (theme == null || theme == snapshot.theme) &&
            (retentionDays == null || retentionDays == snapshot.retentionDays) &&
            (debugAudio == null || debugAudio == snapshot.debugAudio)

    companion object {
        fun between(snapshot: SettingsRouteSnapshot, draft: SettingsRouteDraft): SettingsRouteEdits? {
            if (snapshot.revision != draft.baseRevision) return null
            val days = draft.retentionDays ?: return null
            return SettingsRouteEdits(
                theme = draft.theme.takeIf { it != snapshot.theme },
                retentionDays = days.takeIf { it != snapshot.retentionDays },
                debugAudio = draft.debugAudio.takeIf { it != snapshot.debugAudio },
            )
        }
    }
}

@Immutable
data class SettingsRouteSaveRequest(
    val expectedRevision: Long,
    val edits: SettingsRouteEdits,
) {
    init {
        require(!edits.isEmpty) { "At least one settings edit is required" }
    }

    /**
     * True only when the returned document can belong to this request. The native
     * `update_setting_fields` contract is a strict compare-and-swap on
     * [expectedRevision], so an accepted commit always lands on a later revision;
     * the exact delta is not typed, so require a strict advance. The document must
     * also reflect every field this request asked to change.
     */
    fun acceptsCompletion(snapshot: SettingsRouteSnapshot): Boolean =
        snapshot.revision > expectedRevision && edits.isReflectedIn(snapshot)
}

/** Save request context retained while a [SettingsRouteEffect.Save] is in flight. */
@Immutable
data class SettingsRoutePendingSave(
    val generation: Long,
    val request: SettingsRouteSaveRequest,
) {
    init {
        require(generation >= 0L) { "Pending save generation must be non-negative" }
    }
}

sealed interface SettingsRouteLoad {
    data object Loading : SettingsRouteLoad

    @Immutable
    data class Ready(val snapshot: SettingsRouteSnapshot) : SettingsRouteLoad

    @Immutable
    data class Error(val message: String) : SettingsRouteLoad

    @Immutable
    data class Unavailable(val reason: String) : SettingsRouteLoad
}

sealed interface SettingsRouteFeedback {
    data object Idle : SettingsRouteFeedback
    data object Saving : SettingsRouteFeedback
    data class Saved(val revision: Long, val themeOnly: Boolean = false) : SettingsRouteFeedback
    data class Error(val message: String, val generation: Long = -1L) : SettingsRouteFeedback
    data class Conflict(val expectedRevision: Long, val actualRevision: Long?) : SettingsRouteFeedback
    data class Validation(val message: String) : SettingsRouteFeedback
    data object NoChanges : SettingsRouteFeedback
    data class Uncertain(val message: String) : SettingsRouteFeedback
}

@Immutable
data class SettingsRouteState(
    val load: SettingsRouteLoad = SettingsRouteLoad.Loading,
    val draft: SettingsRouteDraft? = null,
    val feedback: SettingsRouteFeedback = SettingsRouteFeedback.Idle,
    val query: String = "",
    val requestGeneration: Long = 0L,
    val saveGeneration: Long = 0L,
    val pendingSave: SettingsRoutePendingSave? = null,
    // The authoritative snapshot the current draft derives from. Retained across a
    // reload (Loading and LoadFailed) so a reload can still tell a genuine uncommitted
    // edit apart from a field the user never touched; the latter follows the read-back
    // instead of being pinned to a stale draft value.
    val baseline: SettingsRouteSnapshot? = null,
) {
    init {
        require(query.length <= SETTINGS_ROUTE_MAX_QUERY_LENGTH) { "Settings query is too long" }
        require(requestGeneration >= 0L) { "Settings request generation must be non-negative" }
        require(saveGeneration >= 0L) { "Settings save generation must be non-negative" }
        require(pendingSave == null || pendingSave.generation == saveGeneration) {
            "Pending save must match the save generation"
        }
        require(pendingSave == null || feedback is SettingsRouteFeedback.Saving ||
            feedback is SettingsRouteFeedback.Uncertain
        ) {
            "Pending save requires saving or unresolved uncertain feedback"
        }
    }

    val canEdit: Boolean
        get() = load is SettingsRouteLoad.Ready && feedback !is SettingsRouteFeedback.Saving &&
            feedback !is SettingsRouteFeedback.Uncertain

    /** True until a successful authoritative read resolves the last unconfirmed save. */
    val hasUnresolvedSaveFence: Boolean
        get() = pendingSave != null || feedback is SettingsRouteFeedback.Uncertain

    fun saveRequest(): SettingsRouteSaveRequest? {
        val snapshot = (load as? SettingsRouteLoad.Ready)?.snapshot ?: return null
        val currentDraft = draft ?: return null
        if (!canEdit) return null
        val edits = SettingsRouteEdits.between(snapshot, currentDraft) ?: return null
        return edits.takeUnless { it.isEmpty }?.let { SettingsRouteSaveRequest(snapshot.revision, it) }
    }

    companion object {
        fun initial(): SettingsRouteState = SettingsRouteState()
        fun ready(snapshot: SettingsRouteSnapshot): SettingsRouteState = SettingsRouteState(
            load = SettingsRouteLoad.Ready(snapshot),
            draft = SettingsRouteDraft.from(snapshot),
            baseline = snapshot,
        )
    }
}

sealed interface SettingsRouteIntent {
    data class SearchChanged(val value: String) : SettingsRouteIntent
    data class SetTheme(val theme: SettingsRouteTheme) : SettingsRouteIntent
    data class SetRetentionDaysText(val value: String) : SettingsRouteIntent
    data class SetDebugAudio(val enabled: Boolean) : SettingsRouteIntent
    data object Save : SettingsRouteIntent
    data object RetryLoad : SettingsRouteIntent
    data class LoadSucceeded(val generation: Long, val snapshot: SettingsRouteSnapshot) : SettingsRouteIntent
    data class LoadFailed(val generation: Long, val message: String) : SettingsRouteIntent
    data class SaveSucceeded(val generation: Long, val snapshot: SettingsRouteSnapshot) : SettingsRouteIntent
    data class SaveFailed(val generation: Long, val failure: SettingsRouteSaveFailure) : SettingsRouteIntent
    data class Restore(
        val query: String,
        val draft: SettingsRouteDraft?,
        val snapshot: SettingsRouteSnapshot? = null,
        val pendingSave: SettingsRoutePendingSave? = null,
        val uncertain: Boolean = false,
        // True when this Restore only clears a stale Saved/Idle feedback message and
        // must leave the current draft, baseline snapshot and pending save fence
        // untouched. Recreation restores pass false so persisted state is rebuilt.
        val feedbackOnly: Boolean = false,
        // Marks this dismissal as the current feedback's own close action. A late
        // stale Saved-dismiss callback omits this flag, so the reducer can tell the
        // definitive Error being closed now apart from an older clear callback that
        // must not erase a newer failure.
        val clearError: Boolean = false,
        // Save generation of the failure this dismissal targets. A close callback for
        // an older failure carries its own generation; it must not clear a newer Error
        // that shares the same message text. -1L means no error identity was supplied.
        val errorGeneration: Long = -1L,
    ) : SettingsRouteIntent
}

sealed interface SettingsRouteSaveFailure {
    data class Error(val message: String) : SettingsRouteSaveFailure
    data class Conflict(val expectedRevision: Long, val actualRevision: Long?) : SettingsRouteSaveFailure
    data class Uncertain(val message: String) : SettingsRouteSaveFailure
}

sealed interface SettingsRouteEffect {
    data class Load(val generation: Long) : SettingsRouteEffect
    data class Save(val request: SettingsRouteSaveRequest, val generation: Long) : SettingsRouteEffect
}

@Immutable
data class SettingsRouteReduction(
    val state: SettingsRouteState,
    val effect: SettingsRouteEffect? = null,
)

fun reduceSettingsRoute(
    state: SettingsRouteState,
    intent: SettingsRouteIntent,
): SettingsRouteReduction = when (intent) {
    is SettingsRouteIntent.SearchChanged -> SettingsRouteReduction(
        state.copy(query = intent.value.take(SETTINGS_ROUTE_MAX_QUERY_LENGTH)),
    )
    is SettingsRouteIntent.SetTheme -> setThemeWithAutoSave(state, intent.theme)
    is SettingsRouteIntent.SetRetentionDaysText -> editSettingsRoute(state) {
        copy(retentionDaysText = intent.value.take(SettingsRouteDraft.MAX_RETENTION_INPUT_LENGTH))
    }
    is SettingsRouteIntent.SetDebugAudio -> editSettingsRoute(state) { copy(debugAudio = intent.enabled) }
    SettingsRouteIntent.Save -> beginSettingsRouteSave(state)
    SettingsRouteIntent.RetryLoad -> {
        // A reload issued while a write is still in flight (Saving) is a stale
        // operation: accepting it would advance the read generation, and an early
        // read-back would otherwise clear the pending save and drop the later write
        // completion. The Uncertain fence keeps its explicit reconciliation reload
        // entry; only the in-flight Saving fence rejects the old reload.
        val savingInFlight = state.pendingSave != null &&
            state.feedback is SettingsRouteFeedback.Saving
        if (savingInFlight) {
            SettingsRouteReduction(state)
        } else {
            val generation = state.requestGeneration + 1L
            val preserveSaveFence = state.hasUnresolvedSaveFence
            SettingsRouteReduction(
                state.copy(
                    load = SettingsRouteLoad.Loading,
                    feedback = if (preserveSaveFence) state.feedback else SettingsRouteFeedback.Idle,
                    requestGeneration = generation,
                    pendingSave = if (preserveSaveFence) state.pendingSave else null,
                ),
                SettingsRouteEffect.Load(generation),
            )
        }
    }
    is SettingsRouteIntent.LoadSucceeded -> if (intent.generation != state.requestGeneration) {
        SettingsRouteReduction(state)
    } else {
        // An authoritative read that reconciles an unresolved pending save keeps the
        // retained non-submitted draft edits at the new revision instead of replacing
        // the whole draft with the read-back. A definitive-conflict reload carries no
        // pending request but still keeps the draft's genuine uncommitted edits against
        // the retained baseline; fields the user never touched follow the read-back.
        val pending = state.pendingSave
        val submitted = pending?.request?.edits ?: SettingsRouteEdits()
        val mergedDraft = retainUncommittedEdits(
            state.baseline,
            state.draft,
            submitted,
            intent.snapshot,
        )
        // While a write is still Saving, an early authoritative read reconciles the
        // draft/baseline but must not consume the pending save: clearing it here would
        // leave the later SaveSucceeded/SaveFailed completion unmatched. The Uncertain
        // fence is the case an authoritative read resolves, so its pending save clears.
        val writeInFlight = pending != null && state.feedback is SettingsRouteFeedback.Saving
        SettingsRouteReduction(
            state.copy(
                load = SettingsRouteLoad.Ready(intent.snapshot),
                draft = mergedDraft,
                feedback = if (writeInFlight) state.feedback else SettingsRouteFeedback.Idle,
                pendingSave = if (writeInFlight) pending else null,
                baseline = intent.snapshot,
            ),
        )
    }
    is SettingsRouteIntent.LoadFailed -> if (intent.generation != state.requestGeneration) {
        SettingsRouteReduction(state)
    } else {
        val preserveSaveFence = state.hasUnresolvedSaveFence
        SettingsRouteReduction(
            state.copy(
                load = SettingsRouteLoad.Error(intent.message.take(SETTINGS_ROUTE_MAX_ERROR_LENGTH)),
                feedback = if (preserveSaveFence) state.feedback else SettingsRouteFeedback.Idle,
                pendingSave = if (preserveSaveFence) state.pendingSave else null,
            ),
        )
    }
    is SettingsRouteIntent.SaveSucceeded -> {
        val pending = state.pendingSaveFor(intent.generation)
        if (pending == null || !pending.request.acceptsCompletion(intent.snapshot)) {
            SettingsRouteReduction(state)
        } else {
            // The completion snapshot must reflect the committed request on a newer
            // revision. A stale same-generation read-back that still carries the old
            // theme/revision is rejected above; the retained draft keeps the requested
            // choice instead of being overwritten by the rejected snapshot.
            val completionSnapshot = intent.snapshot
            val themeOnly = pending.request.edits.retentionDays == null &&
                pending.request.edits.debugAudio == null
            SettingsRouteReduction(
                state.copy(
                    load = SettingsRouteLoad.Ready(completionSnapshot),
                    draft = retainUncommittedEdits(
                        state.baseline,
                        state.draft,
                        pending.request.edits,
                        completionSnapshot,
                    ),
                    feedback = SettingsRouteFeedback.Saved(completionSnapshot.revision, themeOnly),
                    pendingSave = null,
                    baseline = completionSnapshot,
                ),
            )
        }
    }
    is SettingsRouteIntent.SaveFailed -> if (state.pendingSaveFor(intent.generation) == null) {
        SettingsRouteReduction(state)
    } else {
        // A definitive Error/Conflict was not written: roll back every field this
        // request actually submitted to the authoritative snapshot, so the control
        // and the shell appearance agree on the last read value. A theme-only
        // auto-save request submitted only the theme and rolls back only that field;
        // a manual full-page Save submitted theme, retention days and debug audio and
        // rolls all three back. Fields the request never submitted keep their pending
        // draft edit for a later retry. An Uncertain outcome keeps the pending save
        // and the mixed draft behind the unresolved fence: it waits for an
        // authoritative read instead of clearing the request, reloading over the
        // draft, or allowing a blind duplicate write.
        val snapshot = (state.load as? SettingsRouteLoad.Ready)?.snapshot
        val pending = state.pendingSaveFor(intent.generation)
        val definitiveFailure = intent.failure is SettingsRouteSaveFailure.Error ||
            intent.failure is SettingsRouteSaveFailure.Conflict
        val keepPending = intent.failure is SettingsRouteSaveFailure.Uncertain
        val draft = state.draft
        val rolledBackDraft = if (snapshot != null && draft != null && definitiveFailure && pending != null) {
            val submitted = pending.request.edits
            draft.copy(
                theme = submitted.theme?.let { snapshot.theme } ?: draft.theme,
                retentionDaysText = submitted.retentionDays?.let { snapshot.retentionDays.toString() }
                    ?: draft.retentionDaysText,
                debugAudio = submitted.debugAudio?.let { snapshot.debugAudio } ?: draft.debugAudio,
            )
        } else {
            draft
        }
        SettingsRouteReduction(
            state.copy(
                draft = rolledBackDraft,
                feedback = intent.failure.toFeedback(intent.generation),
                pendingSave = if (keepPending) state.pendingSave else null,
            ),
        )
    }
    is SettingsRouteIntent.Restore -> {
        // A feedback-only dismissal (clearing a stale Saved message after a preview
        // change) rewrites nothing else: the draft, verified baseline snapshot and
        // pending save fence stay as they are. This prevents a late pre-recomposition
        // Restore callback from overwriting a newly edited draft or dropping the
        // pending save, which would otherwise discard the new write and allow a
        // duplicate submission. Recreation restores keep the full rebuild path.
        // The current definitive Error is a real failure rather than a stale Saved
        // message: its own "close" action clears the feedback only, while a late
        // old Saved-dismiss callback must leave the newer Error untouched.
        val dismissingCurrentError = intent.clearError &&
            state.feedback is SettingsRouteFeedback.Error &&
            (state.feedback as SettingsRouteFeedback.Error).generation == intent.errorGeneration
        if (intent.feedbackOnly) {
            // A feedback-only dismissal clears a stale Saved/Idle message but must
            // not rewrite a save fence: while a pending save or an Uncertain
            // outcome is outstanding, the write remains Saving/Uncertain. Forcing
            // Idle here would break the pending-save constructor constraint and
            // let the host re-open submission on a stale pre-recomposition
            // callback, risking a duplicate write. The draft, verified baseline
            // snapshot, query and save generation stay untouched. The dismissal
            // carries the query captured before recomposition; it must not be
            // written back, so a newer query typed after the stale callback was
            // scheduled survives the late arrival.
            val retainedFeedback: SettingsRouteFeedback = when {
                // A definitive Conflict is a real outcome, not a stale Saved message:
                // it stays Conflict instead of being downgraded to Idle, otherwise the
                // reload entry would disappear while the revision still conflicts.
                state.feedback is SettingsRouteFeedback.Conflict -> state.feedback
                // The real outcome wins over a late stale clear callback: an Uncertain
                // outcome stays Uncertain instead of being revived to an in-flight Saving
                // state. Only a genuine pending write still Saving maps back to Saving.
                state.feedback is SettingsRouteFeedback.Uncertain -> state.feedback
                // A definitive Error is a real outcome, not a stale Saved message: a
                // late old Saved-dismiss callback must not clear a newer failure. The
                // current error's own explicit close clears it; that dismissal also
                // keeps the retained draft and pending fence intact.
                state.feedback is SettingsRouteFeedback.Error ->
                    if (dismissingCurrentError) SettingsRouteFeedback.Idle else state.feedback
                state.pendingSave != null -> SettingsRouteFeedback.Saving
                else -> SettingsRouteFeedback.Idle
            }
            SettingsRouteReduction(
                state.copy(
                    feedback = retainedFeedback,
                ),
            )
        } else {
            // Dismissing feedback clears the feedback only. The current draft stays
            // intact: retention-day and debug-audio edits made before a definitive
            // failure are retained for a later retry, and the theme already rolled
            // back to the authoritative snapshot by the failed Save handler must not
            // be resurrected. An Uncertain handoff keeps the retained draft behind the
            // unresolved fence instead of rebuilding anything from the snapshot.
            //
            // The verified snapshot (state baseline) and the draft baseline
            // (draft.baseRevision) are kept separate: a persisted document that no
            // unresolved write still references has not been reconciled by an
            // authoritative read on this host, so it must not be promoted to
            // Ready/Idle. That would otherwise re-open submission on the old
            // revision after a conflict reload. The route stays Loading until the
            // bridge-ready RetryLoad chain performs the authoritative read-back;
            // retained uncommitted draft fields survive that read behind the fence.
            val unresolvedFence = intent.pendingSave != null || intent.uncertain
            // A late pre-recomposition Restore must not replace an in-flight write or
            // an unresolved/conflict outcome already recorded in the current state.
            // The pending write generation and its matching draft stay owned by the
            // current reducer state; an old snapshot carried by the stale callback
            // cannot clear pendingSave (which would leave the later write result
            // unmatched) or revive an older draft over the newer edits.
            val currentFence = state.pendingSave != null ||
                state.feedback is SettingsRouteFeedback.Uncertain ||
                state.feedback is SettingsRouteFeedback.Conflict ||
                state.feedback is SettingsRouteFeedback.Saving
            val restoredLoad = when {
                intent.snapshot == null -> state.load
                unresolvedFence -> SettingsRouteLoad.Ready(intent.snapshot)
                else -> SettingsRouteLoad.Loading
            }
            val restoredFeedback = when {
                // A definitive Conflict or Uncertain outcome wins over the stale
                // recreation payload; the reload entry and unresolved fence stay put.
                state.feedback is SettingsRouteFeedback.Conflict -> state.feedback
                state.feedback is SettingsRouteFeedback.Uncertain -> state.feedback
                // A write still in flight keeps its Saving feedback, pending request
                // and save generation across a recreation Restore; downgrading to
                // Idle here would break the pending-save constructor constraint and
                // make the later completion unreachable.
                state.feedback is SettingsRouteFeedback.Saving -> state.feedback
                intent.uncertain -> SettingsRouteFeedback.Uncertain(
                    "The last settings save is unconfirmed. Reload before editing.",
                )
                intent.pendingSave != null -> SettingsRouteFeedback.Saving
                else -> SettingsRouteFeedback.Idle
            }
            SettingsRouteReduction(
                state.copy(
                    load = restoredLoad,
                    // Keep the retained snapshot as a read-only merge basis so an
                    // unedited field is not mistaken for a draft edit after a
                    // conflict-recreation reload. The route still stays Loading and
                    // non-editable until the authoritative read-back; retaining this
                    // reference does not restore write permission on the old revision.
                    baseline = intent.snapshot ?: state.baseline,
                    query = if (currentFence) state.query else
                        intent.query.take(SETTINGS_ROUTE_MAX_QUERY_LENGTH),
                    draft = if (currentFence) state.draft else intent.draft,
                    feedback = restoredFeedback,
                    saveGeneration = intent.pendingSave?.generation ?: state.saveGeneration,
                    pendingSave = if (currentFence) state.pendingSave else intent.pendingSave,
                ),
            )
        }
    }
}

/**
 * The completion fence: only the save issued for [generation] that is still
 * saving may be completed, and the retained request decides which returned
 * document corresponds to it.
 */
private fun SettingsRouteState.pendingSaveFor(generation: Long): SettingsRoutePendingSave? {
    if (feedback !is SettingsRouteFeedback.Saving) return null
    val pending = pendingSave ?: return null
    if (generation != saveGeneration || generation != pending.generation) return null
    return pending
}

private fun editSettingsRoute(
    state: SettingsRouteState,
    update: SettingsRouteDraft.() -> SettingsRouteDraft,
): SettingsRouteReduction {
    if (!state.canEdit) return SettingsRouteReduction(state)
    val draft = state.draft ?: return SettingsRouteReduction(state)
    return SettingsRouteReduction(state.copy(draft = draft.update(), feedback = SettingsRouteFeedback.Idle))
}

/**
 * Theme selection starts the existing Save effect for the theme field alone. The
 * request carries only the selected theme: retention-day and debug-audio edits
 * already sitting in the draft stay unconfirmed and must not be submitted by this
 * write. An unchanged theme issues no write at all. On a definitive Error/Conflict
 * failure the SaveFailed handler rolls the draft theme back to the authoritative
 * snapshot; an Uncertain outcome keeps the draft behind the unresolved fence
 * until an authoritative read arrives.
 */
private fun setThemeWithAutoSave(
    state: SettingsRouteState,
    theme: SettingsRouteTheme,
): SettingsRouteReduction {
    if (!state.canEdit) return SettingsRouteReduction(state)
    val snapshot = (state.load as? SettingsRouteLoad.Ready)?.snapshot ?: return SettingsRouteReduction(state)
    val draft = state.draft ?: return SettingsRouteReduction(state)
    if (draft.theme == theme) return SettingsRouteReduction(state)
    val edits = SettingsRouteEdits(theme = theme)
    val request = SettingsRouteSaveRequest(snapshot.revision, edits)
    val generation = state.saveGeneration + 1L
    // The selected theme enters the draft immediately so the control and the shell
    // appearance show the choice before the write completes; retention-day and
    // debug-audio edits already sitting in the draft stay untouched and unconfirmed.
    return SettingsRouteReduction(
        state.copy(
            draft = draft.copy(theme = theme),
            feedback = SettingsRouteFeedback.Saving,
            saveGeneration = generation,
            pendingSave = SettingsRoutePendingSave(generation, request),
        ),
        SettingsRouteEffect.Save(request, generation),
    )
}

/**
 * After an accepted commit the authoritative read-back owns every submitted field.
 * A field the request did not submit keeps a pending user edit only when that edit
 * still differs from the retained [baseline] authoritative document; a field already
 * matching the baseline follows the read-back instead of pinning a stale draft value.
 * The baseline survives a reload (Loading / LoadFailed), so an unedited field does not
 * get mistaken for an edit once the old snapshot has left [SettingsRouteState.load].
 * The draft revision advances to the new snapshot revision. An Uncertain outcome never
 * reaches this merge: its draft stays behind the unresolved fence untouched.
 */
private fun retainUncommittedEdits(
    baseline: SettingsRouteSnapshot?,
    draft: SettingsRouteDraft?,
    submitted: SettingsRouteEdits,
    snapshot: SettingsRouteSnapshot,
): SettingsRouteDraft {
    if (draft == null) return SettingsRouteDraft.from(snapshot)
    val authoritative = SettingsRouteDraft.from(snapshot)
    val retainedDaysText = if (submitted.retentionDays == null &&
        (baseline == null || draft.retentionDays != baseline.retentionDays)
    ) {
        draft.retentionDaysText
    } else {
        authoritative.retentionDaysText
    }
    val retainedAudio = if (submitted.debugAudio == null &&
        (baseline == null || draft.debugAudio != baseline.debugAudio)
    ) {
        draft.debugAudio
    } else {
        authoritative.debugAudio
    }
    val retainedTheme = if (submitted.theme == null &&
        (baseline == null || draft.theme != baseline.theme)
    ) {
        draft.theme
    } else {
        authoritative.theme
    }
    return authoritative.copy(
        theme = retainedTheme,
        retentionDaysText = retainedDaysText,
        debugAudio = retainedAudio,
    )
}

private fun beginSettingsRouteSave(state: SettingsRouteState): SettingsRouteReduction {
    val snapshot = (state.load as? SettingsRouteLoad.Ready)?.snapshot ?: return SettingsRouteReduction(state)
    val draft = state.draft ?: return SettingsRouteReduction(state)
    if (!state.canEdit) return SettingsRouteReduction(state)
    if (draft.baseRevision != snapshot.revision) {
        return SettingsRouteReduction(state.copy(feedback = SettingsRouteFeedback.Conflict(draft.baseRevision, snapshot.revision)))
    }
    draft.validationMessage?.let { return SettingsRouteReduction(state.copy(feedback = SettingsRouteFeedback.Validation(it))) }
    val edits = SettingsRouteEdits.between(snapshot, draft) ?: return SettingsRouteReduction(state)
    if (edits.isEmpty) return SettingsRouteReduction(state.copy(feedback = SettingsRouteFeedback.NoChanges))
    val request = SettingsRouteSaveRequest(snapshot.revision, edits)
    val generation = state.saveGeneration + 1L
    return SettingsRouteReduction(
        state.copy(
            feedback = SettingsRouteFeedback.Saving,
            saveGeneration = generation,
            pendingSave = SettingsRoutePendingSave(generation, request),
        ),
        SettingsRouteEffect.Save(request, generation),
    )
}

private fun SettingsRouteSaveFailure.toFeedback(generation: Long): SettingsRouteFeedback = when (this) {
    is SettingsRouteSaveFailure.Error -> SettingsRouteFeedback.Error(message.take(SETTINGS_ROUTE_MAX_ERROR_LENGTH), generation)
    is SettingsRouteSaveFailure.Conflict -> SettingsRouteFeedback.Conflict(expectedRevision, actualRevision)
    is SettingsRouteSaveFailure.Uncertain -> SettingsRouteFeedback.Uncertain(message.take(SETTINGS_ROUTE_MAX_ERROR_LENGTH))
}
