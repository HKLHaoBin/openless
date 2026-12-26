package com.openless.app.mainui.compose.routes.styles

import androidx.compose.runtime.Immutable
import java.util.Collections

const val STYLE_ROUTE_MAX_ITEMS = 100
const val STYLE_ROUTE_MAX_QUERY_LENGTH = 120
const val STYLE_ROUTE_MAX_ERROR_LENGTH = 240

/**
 * The Android native contract exposes `list_style_packs` only: there is no ported
 * activation command, and `update_setting_fields` accepts the theme, retention and
 * debug-audio fields only. A selection therefore has to fail closed instead of
 * showing an "In use" state that the backend never accepted.
 */
const val STYLE_ROUTE_SELECTION_UNAVAILABLE =
    "Switching or disabling styles is unavailable in this native slice; nothing was changed."

/** Removal has no verified native command in this slice; the loaded page must stay visible. */
const val STYLE_ROUTE_REMOVAL_UNAVAILABLE =
    "Removing styles is unavailable in this native slice; nothing was changed."

/** Import has no verified native command or SAF read-back in this slice; the list stays unchanged. */
const val STYLE_ROUTE_IMPORT_UNAVAILABLE =
    "Importing style packs is unavailable in this native slice; nothing was changed."

/**
 * Presentation-layer translation for the fail-closed slice notices. The reducer
 * keeps the typed English constants so reducer equality and contract tests stay
 * unchanged; only the rendered notice follows the effective interface language.
 * Unknown notices pass through verbatim so an unreleased diagnostic is not swallowed.
 */
internal fun styleRouteNoticeCopy(notice: String?, chinese: Boolean): String? = when (notice) {
    null -> null
    STYLE_ROUTE_SELECTION_UNAVAILABLE -> if (chinese) {
        "当前原生切片无法切换活动风格；未做任何更改。"
    } else {
        notice
    }
    STYLE_ROUTE_REMOVAL_UNAVAILABLE -> if (chinese) {
        "当前原生切片无法移除风格；未做任何更改。"
    } else {
        notice
    }
    STYLE_ROUTE_IMPORT_UNAVAILABLE -> if (chinese) {
        "当前原生切片无法导入风格包；未做任何更改。"
    } else {
        notice
    }
    else -> notice
}

/**
 * Maps known native load-failure and unavailable reason codes to localized display
 * body text. The reducer keeps its English outcome message; only the rendered body is
 * translated. An unrecognized engineering diagnostic falls back to a generic localized
 * failure message instead of leaking the raw native detail into the Chinese/English
 * notice.
 */
internal fun styleRouteReasonCopy(message: String, chinese: Boolean): String {
    val normalized = message.trim().lowercase()
    val mapped = when {
        message.isBlank() -> if (chinese) "风格响应无效。" else "Invalid style response"
        normalized.contains("invalid style response") ->
            if (chinese) "风格响应无效。" else "Invalid style response"
        normalized.contains("invalid native list") ->
            if (chinese) "本地列表数据无效。" else "The local list data is invalid."
        normalized.contains("invalid settings snapshot") ->
            if (chinese) "本地设置快照无效。" else "The local settings snapshot is invalid."
        else -> null
    }
    val generic = if (chinese) "本地操作失败。" else "A local operation failed."
    return mapped ?: generic
}

private val BUILT_IN_STYLE_IDS = setOf(
    "builtin.raw",
    "builtin.light",
    "builtin.structured",
    "builtin.formal",
    "openless.intent-reconstruction",
)

/** The root style-library route intentionally has no invented marketplace write port. */
enum class StyleRootRoute(val title: String, val chineseTitle: String) {
    LIBRARY("Styles", "风格"),
}

@Immutable
data class StyleRouteItem(
    val id: String,
    val name: String,
    val description: String,
    val enabled: Boolean,
    // The pack's kind, not permission to dispatch a removal.
    val removable: Boolean = false,
    // Verbatim from the native `active` flag; never set by a local selection.
    val active: Boolean = false,
    val version: String? = null,
    val prompt: String? = null,
    val examples: StyleExamples? = null,
) {
    init {
        require(id.length <= MAX_STYLE_ID && id.isNotBlank())
        require(name.length <= MAX_STYLE_NAME && name.isNotBlank())
        require(description.length <= MAX_STYLE_DESCRIPTION)
        require((version?.length ?: 0) <= MAX_STYLE_VERSION)
        require((prompt?.length ?: 0) <= MAX_STYLE_BODY)
    }

    // A conflicting imported kind must not expose a reserved built-in ID to removal.
    // Keep the native kind and active flag intact for the reader and the use state.
    internal val removalProtected: Boolean get() = !removable || id in BUILT_IN_STYLE_IDS

    override fun toString() = "StyleRouteItem(redacted)"
}

@Immutable
class StyleRoutePage(val total: Int, values: List<StyleRouteItem>) {
    val items: List<StyleRouteItem>

    init {
        require(total in 0..MAX_STYLE_ROWS && values.size == minOf(total, STYLE_ROUTE_MAX_ITEMS))
        items = Collections.unmodifiableList(ArrayList(values))
        require(items.map { it.id }.toSet().size == items.size)
        require(items.count { it.active } <= 1)
    }

    val hasMore: Boolean get() = items.size < total

    override fun equals(other: Any?): Boolean =
        other is StyleRoutePage && total == other.total && items == other.items

    override fun hashCode(): Int = 31 * total + items.hashCode()

    override fun toString(): String = "StyleRoutePage(total=$total)"
}

sealed interface StyleRouteContent {
    data object Loading : StyleRouteContent

    @Immutable
    data class Ready(val page: StyleRoutePage) : StyleRouteContent

    @Immutable
    data class Empty(val total: Int = 0) : StyleRouteContent

    @Immutable
    data class Error(val reason: StyleReadFailure) : StyleRouteContent {
        val retryable get() = reason == StyleReadFailure.TRANSPORT
    }
}

enum class StylePart { PROMPT, EXAMPLES }
enum class StyleCopyNotice { SUBMITTED, FAILED, EMPTY, TOO_LARGE }

/** Reference identities are deliberate. Reopening the same pack or returning to the
 * same tab does not revive a previous click. Neither token is saveable. */
@Immutable
class StyleSession(val id: String, val generation: Long)

@Immutable
class StyleReader(val session: StyleSession, val part: StylePart = StylePart.PROMPT)

@Immutable
data class StyleRouteState(
    val route: StyleRootRoute = StyleRootRoute.LIBRARY,
    val content: StyleRouteContent = StyleRouteContent.Loading,
    val query: String = "",
    val editMode: Boolean = false,
    val reader: StyleReader? = null,
    val pendingCopy: StyleRouteEffect.Copy? = null,
    val copyNotice: StyleCopyNotice? = null,
    val requestGeneration: Long = 0L,
    // Bounded, user-visible rejection for a control this slice cannot perform.
    val selectionNotice: String? = null,
) {
    init {
        require(requestGeneration >= 0L) { "Style request generation must be non-negative" }
        require(query.length <= STYLE_ROUTE_MAX_QUERY_LENGTH) { "Style query is too long" }
        require(selectionNotice.orEmpty().length <= STYLE_ROUTE_MAX_ERROR_LENGTH) {
            "Style selection notice is too long"
        }
    }

    internal val hasSnapshot: Boolean
        get() = content is StyleRouteContent.Ready || content is StyleRouteContent.Empty

    val activeStyleId: String?
        get() = (content as? StyleRouteContent.Ready)?.page?.items?.singleOrNull { it.active }?.id

    val detail: StyleRouteItem?
        get() {
            val session = reader?.session ?: return null
            if (session.generation != requestGeneration) return null
            return visibleItems.singleOrNull { it.id == session.id }
        }

    val visibleItems: List<StyleRouteItem>
        get() = (content as? StyleRouteContent.Ready)?.page?.items.orEmpty().filter { item ->
            query.isBlank() || item.name.contains(query, ignoreCase = true) ||
                item.description.contains(query, ignoreCase = true)
        }

    companion object {
        fun initial(): StyleRouteState = StyleRouteState()
    }
}

sealed interface StyleRouteIntent {
    data class SearchChanged(val value: String) : StyleRouteIntent
    data object ToggleEdit : StyleRouteIntent
    data class SelectStyle(val id: String) : StyleRouteIntent
    data class RequestRemoveStyle(val id: String) : StyleRouteIntent
    data class Open(val id: String, val generation: Long) : StyleRouteIntent
    data class Close(val session: StyleSession) : StyleRouteIntent
    data class Switch(val reader: StyleReader, val part: StylePart) : StyleRouteIntent
    data class Copy(val reader: StyleReader) : StyleRouteIntent
    data class CopyFinished(val request: StyleRouteEffect.Copy, val submitted: Boolean) : StyleRouteIntent
    data object Retry : StyleRouteIntent
    data object Refresh : StyleRouteIntent
    data class LoadSucceeded(val generation: Long, val page: StyleRoutePage) : StyleRouteIntent
    data class LoadFailed(val generation: Long, val reason: StyleReadFailure) : StyleRouteIntent
    /** Host-local rejection for a removal request with no verified native command. */
    data class RemovalUnavailable(val id: String) : StyleRouteIntent
    /**
     * User tapped the import entry. There is no verified SAF result channel, ZIP
     * validation or import read-back command in this slice, so the host keeps the
     * request local and fail-closed; the list must not change and no success state
     * may be shown.
     */
    data object RequestImport : StyleRouteIntent
    data class Restore(val query: String, val editMode: Boolean, val activeStyleId: String?) : StyleRouteIntent
}

sealed interface StyleRouteEffect {
    data class Load(val generation: Long) : StyleRouteEffect
    @Immutable
    class Copy(val reader: StyleReader) : StyleRouteEffect
    data class RequestRemoval(val id: String) : StyleRouteEffect
}

@Immutable
data class StyleRouteReduction(
    val state: StyleRouteState,
    val effect: StyleRouteEffect? = null,
)

private fun StyleRouteState.closeReader() = copy(reader = null, pendingCopy = null, copyNotice = null)

private fun StyleRouteState.visibleTarget(id: String): StyleRouteItem? {
    if (reader != null || id.length !in 1..MAX_STYLE_ID) return null
    return visibleItems.firstOrNull { it.id == id }
}

// Never use the preview, description or a default prompt as a clipboard payload.
private fun StyleRouteItem.copyText(part: StylePart): String = when (part) {
    StylePart.PROMPT -> prompt.orEmpty()
    StylePart.EXAMPLES -> examples?.entries.orEmpty().joinToString("\n\n") { example ->
        buildString {
            example.title?.let { append(it).append('\n') }
            append(example.input).append('\n').append(example.output)
        }
    }
}

internal fun StyleRouteItem.copyBlock(part: StylePart): StyleCopyNotice? {
    val text = copyText(part)
    return when {
        text.length > MAX_STYLE_COPY -> StyleCopyNotice.TOO_LARGE
        text.isBlank() -> StyleCopyNotice.EMPTY
        else -> null
    }
}

private fun requestStyleCopy(state: StyleRouteState, reader: StyleReader): StyleRouteReduction {
    if (state.reader !== reader || state.pendingCopy != null) return StyleRouteReduction(state)
    val item = state.detail ?: return StyleRouteReduction(state)
    val reason = item.copyBlock(reader.part)
    if (reason != null) return StyleRouteReduction(state.copy(copyNotice = reason))
    val request = StyleRouteEffect.Copy(reader)
    return StyleRouteReduction(state.copy(pendingCopy = request, copyNotice = null), request)
}

/** Synchronous host boundary: only the current request may reach the platform writer. */
internal fun submitStyleCopy(
    state: StyleRouteState,
    request: StyleRouteEffect.Copy,
    write: (String) -> Boolean,
): StyleRouteIntent.CopyFinished {
    val item = state.detail
    val valid = state.pendingCopy === request && state.reader === request.reader
    val submitted = if (!valid || item == null || item.copyBlock(request.reader.part) != null) false else try {
        write(item.copyText(request.reader.part))
    } catch (_: Exception) {
        false
    }
    return StyleRouteIntent.CopyFinished(request, submitted)
}

fun reduceStyleRoute(
    state: StyleRouteState,
    intent: StyleRouteIntent,
): StyleRouteReduction = when (intent) {
    is StyleRouteIntent.SearchChanged -> {
        val query = intent.value.take(STYLE_ROUTE_MAX_QUERY_LENGTH)
        StyleRouteReduction(if (query == state.query) state else state.closeReader().copy(query = query))
    }
    StyleRouteIntent.ToggleEdit -> StyleRouteReduction(
        // Back is also the host-owned dismiss action while a reader is open. Close
        // the reader and leave edit mode in the same reducer transition so a reader
        // cannot trap the route in edit mode.
        when {
            state.reader != null -> state.closeReader().copy(editMode = !state.editMode, selectionNotice = null)
            !state.editMode && !state.hasSnapshot -> state
            else -> state.copy(editMode = !state.editMode, selectionNotice = null)
        },
    )
    is StyleRouteIntent.Open -> {
        val admitted = state.reader == null && intent.generation == state.requestGeneration &&
            intent.id.length <= MAX_STYLE_ID && state.visibleItems.any { it.id == intent.id }
        StyleRouteReduction(if (!admitted) state else state.copy(
            reader = StyleReader(StyleSession(intent.id, intent.generation)),
            selectionNotice = null,
        ))
    }
    is StyleRouteIntent.Close -> StyleRouteReduction(
        if (state.reader?.session === intent.session) state.closeReader() else state,
    )
    is StyleRouteIntent.Switch -> StyleRouteReduction(
        if (state.reader !== intent.reader || state.detail == null || intent.reader.part == intent.part) state
        else state.closeReader().copy(reader = StyleReader(intent.reader.session, intent.part)),
    )
    is StyleRouteIntent.Copy -> requestStyleCopy(state, intent.reader)
    is StyleRouteIntent.CopyFinished -> {
        val reader = intent.request.reader
        if (state.pendingCopy !== intent.request || state.reader !== reader || state.detail == null) {
            StyleRouteReduction(state)
        } else StyleRouteReduction(state.copy(
            reader = StyleReader(reader.session, reader.part),
            pendingCopy = null,
            copyNotice = if (intent.submitted) StyleCopyNotice.SUBMITTED else StyleCopyNotice.FAILED,
        ))
    }
    is StyleRouteIntent.SelectStyle -> {
        when {
            state.editMode || state.visibleTarget(intent.id) == null -> StyleRouteReduction(state)
            /*
             * Activation has no verified native command in this slice, so a local
             * selection would only fabricate an "In use" state. Reject it visibly and
             * leave `activeStyleId` bound to the last native snapshot.
             */
            else -> StyleRouteReduction(
                state.copy(selectionNotice = STYLE_ROUTE_SELECTION_UNAVAILABLE.take(STYLE_ROUTE_MAX_ERROR_LENGTH)),
            )
        }
    }
    is StyleRouteIntent.RequestRemoveStyle -> {
        if (state.editMode && state.visibleTarget(intent.id)?.removalProtected == false) {
            StyleRouteReduction(state.copy(selectionNotice = STYLE_ROUTE_REMOVAL_UNAVAILABLE))
        } else {
            StyleRouteReduction(state)
        }
    }
    is StyleRouteIntent.RemovalUnavailable -> StyleRouteReduction(
        if (state.visibleTarget(intent.id)?.removalProtected == false) {
            state.copy(selectionNotice = STYLE_ROUTE_REMOVAL_UNAVAILABLE)
        } else state,
    )
    // Import has no verified native command or SAF read-back in this slice. Reject
    // visibly and leave the loaded page, query and active identity untouched; no
    // effect leaves the reducer, so nothing can fabricate an imported pack.
    StyleRouteIntent.RequestImport -> StyleRouteReduction(
        if (state.reader == null && !state.editMode && state.hasSnapshot) {
            state.copy(selectionNotice = STYLE_ROUTE_IMPORT_UNAVAILABLE)
        } else state,
    )
    StyleRouteIntent.Retry -> if ((state.content as? StyleRouteContent.Error)?.retryable == true) {
        reduceStyleRoute(state, StyleRouteIntent.Refresh)
    } else StyleRouteReduction(state)
    StyleRouteIntent.Refresh -> {
        val generation = state.requestGeneration + 1L
        StyleRouteReduction(
            state.closeReader().copy(
                content = StyleRouteContent.Loading,
                requestGeneration = generation,
                selectionNotice = null,
            ),
            StyleRouteEffect.Load(generation),
        )
    }
    is StyleRouteIntent.LoadSucceeded -> if (intent.generation != state.requestGeneration ||
        state.content != StyleRouteContent.Loading) {
        StyleRouteReduction(state)
    } else {
        val content = if (intent.page.items.isEmpty()) {
            StyleRouteContent.Empty(intent.page.total)
        } else {
            StyleRouteContent.Ready(intent.page)
        }
        // The active identity is read from the native snapshot, never inferred locally.
        StyleRouteReduction(
            state.copy(
                content = content,
                selectionNotice = null,
            ),
        )
    }
    is StyleRouteIntent.LoadFailed -> if (intent.generation != state.requestGeneration ||
        state.content != StyleRouteContent.Loading) {
        StyleRouteReduction(state)
    } else {
        StyleRouteReduction(
            state.copy(content = StyleRouteContent.Error(intent.reason)),
        )
    }
    is StyleRouteIntent.Restore -> StyleRouteReduction(
        state.closeReader().copy(
            query = intent.query.take(STYLE_ROUTE_MAX_QUERY_LENGTH),
            editMode = intent.editMode,
            selectionNotice = null,
        ),
    )
}
