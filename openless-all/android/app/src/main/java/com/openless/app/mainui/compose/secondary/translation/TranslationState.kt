package com.openless.app.mainui.compose.secondary.translation

import androidx.compose.runtime.Immutable
import java.util.Collections

const val TRANSLATION_MAX_QUERY_LENGTH = 120
const val TRANSLATION_MAX_LANGUAGES = 100
const val TRANSLATION_MAX_TEXT_LENGTH = 120
const val TRANSLATION_SWIPE_DELETE_THRESHOLD_PX = 72f
const val TRANSLATION_MAX_SWIPE_OFFSET_PX = 160f

/** P12 geometry and transition promises owned by the translation secondary surface. */
object TranslationRouteContract {
    const val DOCK_IS_VISIBLE: Boolean = false
    const val SEARCH_CLEARANCE_DP: Int = 48
    const val USES_PORTAL_MENU: Boolean = true
    const val KEEPS_LIST_MOUNTED_DURING_REFLOW: Boolean = true
    const val AVOIDS_WHITE_FLASH_DURING_REFLOW: Boolean = true
}

@Immutable
data class TranslationLanguage(
    val id: String,
    val name: String,
    val nativeName: String = "",
) {
    init {
        require(id.length <= TRANSLATION_MAX_TEXT_LENGTH && id.isNotBlank()) { "Invalid language identity" }
        require(name.length <= TRANSLATION_MAX_TEXT_LENGTH && name.isNotBlank()) { "Invalid language name" }
        require(nativeName.length <= TRANSLATION_MAX_TEXT_LENGTH) { "Language name is too long" }
    }
}

@Immutable
sealed interface TranslationSwipeState {
    data object Idle : TranslationSwipeState

    @Immutable
    data class Dragging(val languageId: String, val offsetPx: Float) : TranslationSwipeState {
        init {
            require(languageId.isNotBlank()) { "Swipe language identity is required" }
            require(offsetPx.isFinite()) { "Swipe offset must be finite" }
        }
    }

    @Immutable
    data class Open(val languageId: String) : TranslationSwipeState {
        init {
            require(languageId.isNotBlank()) { "Open swipe language identity is required" }
        }
    }
}

@Immutable
class TranslationState(
    languages: List<TranslationLanguage> = emptyList(),
    defaultOutputLanguageId: String? = null,
    val query: String = "",
    val menuOpen: Boolean = false,
    val swipe: TranslationSwipeState = TranslationSwipeState.Idle,
    val pendingDeleteLanguageId: String? = null,
    val searchExpanded: Boolean = false,
) {
    val languages: List<TranslationLanguage>
    val defaultOutputLanguageId: String?

    init {
        require(languages.size <= TRANSLATION_MAX_LANGUAGES) { "Too many translation languages" }
        this.languages = Collections.unmodifiableList(languages.toList())
        this.defaultOutputLanguageId = defaultOutputLanguageId ?: this.languages.firstOrNull()?.id
        require(this.languages.map(TranslationLanguage::id).distinct().size == this.languages.size) {
            "Translation language identities must be unique"
        }
        require(query.length <= TRANSLATION_MAX_QUERY_LENGTH) { "Translation query is too long" }
        require(defaultOutputLanguageId == null || this.languages.any { it.id == defaultOutputLanguageId }) {
            "Default output language must be present"
        }
        pendingDeleteLanguageId?.let {
            require(this.languages.any { language -> language.id == it }) {
                "Pending delete language must be present"
            }
        }
    }

    val visibleLanguages: List<TranslationLanguage>
        get() {
            val term = query.trim()
            if (term.isEmpty()) return languages
            return languages.filter { language ->
                language.id.contains(term, ignoreCase = true) || language.name.contains(term, ignoreCase = true) ||
                    language.nativeName.contains(term, ignoreCase = true)
            }
        }

    val emptyGuidanceVisible: Boolean get() = languages.isEmpty()
    val menuOptions: List<TranslationLanguage> get() = languages
    val outputAction: TranslationIntent get() = if (emptyGuidanceVisible) {
        TranslationIntent.RequestAddLanguage
    } else {
        TranslationIntent.ToggleOutputMenu
    }

    internal val backIntent: TranslationIntent?
        get() = when {
            menuOpen -> TranslationIntent.DismissOutputMenu
            swipe is TranslationSwipeState.Open -> TranslationIntent.RowHidden(swipe.languageId)
            swipe is TranslationSwipeState.Dragging -> TranslationIntent.CancelSwipe(swipe.languageId)
            searchExpanded || query.isNotEmpty() -> TranslationIntent.SearchExpandedChanged(false)
            else -> null
        }

    /**
     * Identity of the row currently being dragged or opened, or null when idle. Exposed so the
     * host Back handler can collapse the expanded row through the reducer instead of copying a
     * cleared swipe state directly over the preview.
     */
    val activeRowLanguageId: String?
        get() = when (val active = swipe) {
            TranslationSwipeState.Idle -> null
            is TranslationSwipeState.Dragging -> active.languageId
            is TranslationSwipeState.Open -> active.languageId
        }

    operator fun component1(): List<TranslationLanguage> = languages
    operator fun component2(): String? = defaultOutputLanguageId
    operator fun component3(): String = query
    operator fun component4(): Boolean = menuOpen
    operator fun component5(): TranslationSwipeState = swipe
    operator fun component6(): String? = pendingDeleteLanguageId

    fun copy(
        languages: List<TranslationLanguage> = this.languages,
        defaultOutputLanguageId: String? = this.defaultOutputLanguageId,
        query: String = this.query,
        menuOpen: Boolean = this.menuOpen,
        swipe: TranslationSwipeState = this.swipe,
        pendingDeleteLanguageId: String? = this.pendingDeleteLanguageId,
        searchExpanded: Boolean = this.searchExpanded,
    ): TranslationState = TranslationState(
        languages = languages,
        defaultOutputLanguageId = defaultOutputLanguageId,
        query = query,
        menuOpen = menuOpen,
        swipe = swipe,
        pendingDeleteLanguageId = pendingDeleteLanguageId,
        searchExpanded = searchExpanded,
    )

    override fun equals(other: Any?): Boolean = other is TranslationState &&
        languages == other.languages &&
        defaultOutputLanguageId == other.defaultOutputLanguageId &&
        query == other.query &&
        menuOpen == other.menuOpen &&
        searchExpanded == other.searchExpanded &&
        swipe == other.swipe &&
        pendingDeleteLanguageId == other.pendingDeleteLanguageId

    override fun hashCode(): Int {
        var result = languages.hashCode()
        result = 31 * result + (defaultOutputLanguageId?.hashCode() ?: 0)
        result = 31 * result + query.hashCode()
        result = 31 * result + menuOpen.hashCode()
        result = 31 * result + searchExpanded.hashCode()
        result = 31 * result + swipe.hashCode()
        result = 31 * result + (pendingDeleteLanguageId?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "TranslationState(languages=$languages, " +
        "defaultOutputLanguageId=$defaultOutputLanguageId, query=$query, menuOpen=$menuOpen, " +
        "swipe=$swipe, pendingDeleteLanguageId=$pendingDeleteLanguageId, searchExpanded=$searchExpanded)"

    companion object {
        fun initial(): TranslationState = TranslationState()
    }
}

sealed interface TranslationIntent {
    data class SearchChanged(val value: String) : TranslationIntent
    data class SearchExpandedChanged(val expanded: Boolean) : TranslationIntent
    data object ToggleOutputMenu : TranslationIntent
    data object DismissOutputMenu : TranslationIntent
    data object RequestModelSettings : TranslationIntent
    data class SelectDefaultOutput(val languageId: String) : TranslationIntent
    data class StartSwipe(val languageId: String) : TranslationIntent
    data class UpdateSwipe(val languageId: String, val deltaPx: Float) : TranslationIntent
    data class CommitSwipe(val languageId: String) : TranslationIntent
    data class CancelSwipe(val languageId: String) : TranslationIntent
    /**
     * Publish the pinned row's real reveal state to the reducer for one matching row. The row
     * component owns the drag, snap and open/close machine; this intent mirrors that state
     * instead of synthesising an open transition inside the delete callback.
     */
    data class RowRevealed(val languageId: String) : TranslationIntent
    /** Publish that the pinned row's real reveal state collapsed back to idle for one row. */
    data class RowHidden(val languageId: String) : TranslationIntent
    data class DeleteLanguage(val languageId: String) : TranslationIntent
    data class DeleteSucceeded(val languageId: String) : TranslationIntent
    data class DeleteFailed(val languageId: String, val message: String) : TranslationIntent
    data object RequestAddLanguage : TranslationIntent
    data class LanguageAdded(val language: TranslationLanguage) : TranslationIntent
}

sealed interface TranslationEffect {
    data class DeleteLanguage(val languageId: String) : TranslationEffect
    data object RequestAddLanguage : TranslationEffect
    data object RequestModelSettings : TranslationEffect
}

@Immutable
data class TranslationReduction(
    val state: TranslationState,
    val effect: TranslationEffect? = null,
)

fun reduceTranslation(
    state: TranslationState,
    intent: TranslationIntent,
): TranslationReduction = when (intent) {
    is TranslationIntent.SearchChanged -> if (state.menuOpen) TranslationReduction(state) else TranslationReduction(
        state.copy(query = intent.value.take(TRANSLATION_MAX_QUERY_LENGTH), swipe = TranslationSwipeState.Idle),
    )
    is TranslationIntent.SearchExpandedChanged -> if (state.menuOpen) TranslationReduction(state) else TranslationReduction(
        state.copy(searchExpanded = intent.expanded, query = if (intent.expanded) state.query else "",
            swipe = TranslationSwipeState.Idle),
    )
    TranslationIntent.ToggleOutputMenu -> TranslationReduction(
        state.copy(menuOpen = !state.menuOpen, searchExpanded = false, swipe = TranslationSwipeState.Idle),
    )
    TranslationIntent.DismissOutputMenu -> TranslationReduction(state.copy(menuOpen = false))
    TranslationIntent.RequestModelSettings -> if (state.menuOpen) TranslationReduction(state) else TranslationReduction(
        state.copy(searchExpanded = false, swipe = TranslationSwipeState.Idle), TranslationEffect.RequestModelSettings,
    )
    is TranslationIntent.SelectDefaultOutput -> if (state.menuOpen && state.languages.any { it.id == intent.languageId }) {
        TranslationReduction(state.copy(defaultOutputLanguageId = intent.languageId, menuOpen = false))
    } else {
        TranslationReduction(state)
    }
    is TranslationIntent.StartSwipe -> if (
        !state.menuOpen && state.pendingDeleteLanguageId == null && state.visibleLanguages.any { it.id == intent.languageId }
    ) {
        TranslationReduction(
            state.copy(swipe = TranslationSwipeState.Dragging(intent.languageId, 0f), menuOpen = false),
        )
    } else {
        TranslationReduction(state)
    }
    is TranslationIntent.UpdateSwipe -> {
        val active = state.swipe as? TranslationSwipeState.Dragging
        if (active == null || active.languageId != intent.languageId) {
            TranslationReduction(state)
        } else {
            val delta = intent.deltaPx.takeIf(Float::isFinite) ?: 0f
            val offset = (active.offsetPx + delta).coerceIn(-TRANSLATION_MAX_SWIPE_OFFSET_PX, 0f)
            TranslationReduction(state.copy(swipe = active.copy(offsetPx = offset)))
        }
    }
    is TranslationIntent.CommitSwipe -> {
        val active = state.swipe as? TranslationSwipeState.Dragging
        if (active == null || active.languageId != intent.languageId) {
            TranslationReduction(state)
        } else if (active.offsetPx <= -TRANSLATION_SWIPE_DELETE_THRESHOLD_PX) {
            TranslationReduction(state.copy(swipe = TranslationSwipeState.Open(intent.languageId)))
        } else {
            TranslationReduction(state.copy(swipe = TranslationSwipeState.Idle))
        }
    }
    is TranslationIntent.CancelSwipe -> if (state.activeRowLanguageId == intent.languageId) {
        TranslationReduction(state.copy(swipe = TranslationSwipeState.Idle))
    } else {
        TranslationReduction(state)
    }
    // A different row's late notification cannot take ownership of a drag in progress.
    is TranslationIntent.RowRevealed -> if (
        !state.menuOpen && state.pendingDeleteLanguageId == null &&
            state.visibleLanguages.any { it.id == intent.languageId } &&
            (state.swipe !is TranslationSwipeState.Dragging || state.swipe.languageId == intent.languageId)
    ) {
        TranslationReduction(state.copy(swipe = TranslationSwipeState.Open(intent.languageId)))
    } else {
        TranslationReduction(state)
    }
    is TranslationIntent.RowHidden -> if (
        (state.swipe as? TranslationSwipeState.Open)?.languageId == intent.languageId
    ) {
        TranslationReduction(state.copy(swipe = TranslationSwipeState.Idle))
    } else {
        TranslationReduction(state)
    }
    is TranslationIntent.DeleteLanguage -> if (
        !state.menuOpen && state.pendingDeleteLanguageId == null &&
            (state.swipe as? TranslationSwipeState.Open)?.languageId == intent.languageId &&
            state.visibleLanguages.any { it.id == intent.languageId }
    ) {
        TranslationReduction(
            state.copy(
                swipe = TranslationSwipeState.Idle,
                pendingDeleteLanguageId = intent.languageId,
            ),
            TranslationEffect.DeleteLanguage(intent.languageId),
        )
    } else {
        TranslationReduction(state)
    }
    is TranslationIntent.DeleteSucceeded -> if (state.pendingDeleteLanguageId != intent.languageId) {
        TranslationReduction(state)
    } else {
        val remaining = state.languages.filterNot { it.id == intent.languageId }
        val nextDefault = if (state.defaultOutputLanguageId == intent.languageId) {
            remaining.firstOrNull()?.id
        } else {
            state.defaultOutputLanguageId
        }
        TranslationReduction(
            state.copy(
                languages = remaining,
                defaultOutputLanguageId = nextDefault,
                query = if (remaining.isEmpty()) "" else state.query,
                menuOpen = false,
                pendingDeleteLanguageId = null,
                swipe = TranslationSwipeState.Idle,
            ),
        )
    }
    is TranslationIntent.DeleteFailed -> if (state.pendingDeleteLanguageId != intent.languageId) {
        TranslationReduction(state)
    } else {
        TranslationReduction(state.copy(pendingDeleteLanguageId = null, swipe = TranslationSwipeState.Idle))
    }
    TranslationIntent.RequestAddLanguage -> if (state.languages.size >= TRANSLATION_MAX_LANGUAGES) {
        TranslationReduction(state)
    } else TranslationReduction(
        // Collapse the output menu before opening the add picker: the panel must not stay
        // mounted behind the picker or reappear after a cancel or successful add.
        state.copy(menuOpen = false, searchExpanded = false, swipe = TranslationSwipeState.Idle),
        TranslationEffect.RequestAddLanguage,
    )
    is TranslationIntent.LanguageAdded -> if (
        state.languages.any { it.id == intent.language.id } || state.languages.size >= TRANSLATION_MAX_LANGUAGES
    ) {
        TranslationReduction(state)
    } else {
        TranslationReduction(
            state.copy(
                languages = state.languages + intent.language,
                defaultOutputLanguageId = state.defaultOutputLanguageId ?: intent.language.id,
                query = "",
                menuOpen = false,
                searchExpanded = false,
                swipe = TranslationSwipeState.Idle,
            ),
        )
    }
}
