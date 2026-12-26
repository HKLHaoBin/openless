package com.openless.app.mainui.compose.routes.settings

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import com.openless.app.mainui.screens.NativeSettingsSnapshot
import java.util.Locale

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
    /** Locale-specific title shown on sighted rows; the internal [id] and [destination] stay unchanged. */
    val localizedTitle: String? = null,
) {
    /**
     * Visible row label for the requested UI language. The row keeps the English base title
     * plus an optional localized override: a Chinese request reads the localized override,
     * an English request reads the English base title, and the override falls back to the
     * base title when absent.
     */
    fun displayTitle(zh: Boolean): String {
        val localized = localizedTitle?.takeIf { it.isNotEmpty() } ?: return title
        return if (zh) localized else title
    }

    /**
     * Shared substring match for non-about snapshot rows: the trimmed query hits the English
     * base title, keywords or value as a continuous substring, or the localized override title.
     */
    fun matches(query: String): Boolean {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return true
        // The English base title, keywords and value stay one contiguous haystack so a
        // continuous English manuscript phrase (for example "keyboard install" inside
        // "Add OpenLess Keyboard install enable keyboard") still reaches the row; inserting
        // the localized title between English tokens would break that substring. The localized
        // display title participates as a separate alternate target, so a Chinese query such
        // as "打字设置" or "添加 OpenLess 键盘" reaches the same destination row.
        val baseMatchable = listOfNotNull(title, keywords, value).joinToString(" ")
        val localized = localizedTitle?.takeIf { it.isNotEmpty() }
        return baseMatchable.contains(normalizedQuery, ignoreCase = true) ||
            (localized != null && localized.contains(normalizedQuery, ignoreCase = true))
    }

    /**
     * About-only tokenized match: every whitespace-separated token must hit title, keywords or the
     * displayed value, so a multi-word query such as "licenses license" matches across fields. The
     * baseline substring behavior above stays confined to the non-about rows; this match does not
     * apply to appearance, voice, keyboard, typing or retention rows.
     */
    fun matchesAbout(query: String): Boolean {
        val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true
        val corpus = "$title $keywords ${value.orEmpty()}".lowercase()
        return tokens.all { token -> corpus.contains(token.lowercase()) }
    }
}

enum class SettingsRowDestination {
    Keyboard, Installation, Voice, Typing, Appearance, Retention, DebugAudio,
    Help, ReleaseNotes, Privacy, Licenses, Account,
}

/**
 * Shared search keywords for an about destination, reused by the ready snapshot rows and the
 * load-state fallback group. English terms keep English-language search working; the Chinese
 * terms keep localized queries (帮助中心 / 协议 / 安全) matching the same destination. Legacy
 * English row aliases ("Help center", "Privacy & data", "Release notes") and the continuous
 * Chinese release-notes wording stay in the corpus so the original direct queries still hit.
 */
internal fun aboutEntrySearchKeywords(entry: AboutSettingsEntry): String = when (entry) {
    AboutSettingsEntry.Help -> "help guidance keyboard documentation 帮助中心 文档 键盘"
    AboutSettingsEntry.ReleaseNotes -> "release notes version changelog updates 发布日志 更新日志 更新 日志 版本说明"
    AboutSettingsEntry.Privacy -> "privacy data handling permission security privacy and data 隐私 权限 协议 安全 数据 隐私与数据"
    AboutSettingsEntry.Licenses -> "license notice attribution third-party components 许可 开源 协议 组件"
}

/**
 * Accessible-name suffix bound to the typed row destination. The raw enum `name`
 * leaks an internal identifier into the screen-reader announcement; this helper
 * exposes only the stable destination locator token already shared with the
 * secondary settings search, so the visible title and accessible name follow the
 * UI locale while the internal row identity stays unchanged.
 */
internal fun settingsRouteRowDestinationSuffix(destination: SettingsRowDestination): String =
    when (destination) {
        SettingsRowDestination.Keyboard -> "keyboard"
        SettingsRowDestination.Installation -> "installation"
        SettingsRowDestination.Voice -> "voice"
        SettingsRowDestination.Typing -> "typing"
        SettingsRowDestination.Appearance -> "appearance"
        SettingsRowDestination.Retention -> "retention"
        SettingsRowDestination.DebugAudio -> "debug-audio"
        SettingsRowDestination.Account -> "account"
        SettingsRowDestination.Help -> "help"
        SettingsRowDestination.ReleaseNotes -> "release-notes"
        SettingsRowDestination.Privacy -> "privacy"
        SettingsRowDestination.Licenses -> "licenses"
    }

@Immutable
data class SettingsRouteSearchSections(
    val input: List<SettingsRouteSearchRow>,
    val appearance: List<SettingsRouteSearchRow>,
    val retention: List<SettingsRouteSearchRow>,
    val account: List<SettingsRouteSearchRow>,
    val about: List<SettingsRouteSearchRow>,
) {
    val hasVisibleSections: Boolean
        get() = input.isNotEmpty() || appearance.isNotEmpty() || retention.isNotEmpty() ||
            account.isNotEmpty() || about.isNotEmpty()
}

fun settingsRouteSearchSections(
    snapshot: SettingsRouteSnapshot,
    query: String,
    draft: SettingsRouteDraft = SettingsRouteDraft.from(snapshot),
    chinese: Boolean = Locale.getDefault().language.startsWith("zh"),
): SettingsRouteSearchSections {
    fun matched(rows: List<SettingsRouteSearchRow>): List<SettingsRouteSearchRow> = rows.filter { it.matches(query) }
    val zh = chinese
    val onOffValue = if (draft.debugAudio) (if (zh) "开" else "On") else (if (zh) "关" else "Off")
    return SettingsRouteSearchSections(
        input = matched(
            listOf(
                SettingsRouteSearchRow(
                    id = "keyboard",
                    title = "Add OpenLess Keyboard",
                    localizedTitle = if (zh) "添加 OpenLess 键盘" else "Add OpenLess Keyboard",
                    // Review 6482422247 item 3: the manuscript continuous phrases "install keyboard"
                    // and "安装 keyboard" are retained as adjacent keyword pairs so the whole-phrase
                    // substring match reaches this row; the shared section matching algorithm and
                    // the typing row data are unchanged.
                    // Review 6485727644 item 2: the manuscript adjacent phrase "keyboard 启用" is
                    // kept as a contiguous pair on this row; only this row's keyword data changes.
                    // Review 6489390805 item 2: the full manuscript installation key
                    // `添加键盘 安装 keyboard 启用` is retained as one contiguous substring so
                    // the whole-phrase query reaches this row; English aliases and the shared
                    // matching algorithm are unchanged.
                    keywords = "install enable keyboard 添加键盘 安装 keyboard 启用 install keyboard 安装 keyboard keyboard 启用",
                    destination = SettingsRowDestination.Installation,
                ),
                SettingsRouteSearchRow(
                    id = "voice",
                    title = "Voice settings",
                    localizedTitle = if (zh) "语音设置" else "Voice settings",
                    keywords = "voice microphone speech",
                    destination = SettingsRowDestination.Voice,
                ),
                SettingsRouteSearchRow(
                    id = "typing",
                    title = "Typing settings",
                    localizedTitle = if (zh) "打字设置" else "Typing settings",
                    // Review 6470236728 item 2: the original typing manuscript keywords (default
                    // layout, full pinyin, English, translation output, auto-learning, dictionary
                    // sync) live only on this row; the shared section-matching algorithm and the
                    // installation row data are unchanged.
                    // Review 6482422247 item 3: the manuscript continuous phrase "typing default
                    // layout" is retained as an adjacent keyword pair so the whole-phrase substring
                    // match reaches this row; only this row's keyword data changes, not the shared
                    // search matching.
                    // Review 6485727644 item 2: the manuscript adjacent phrase "typing 默认布局" is
                    // kept as a contiguous pair on this row; other English and Chinese typing
                    // keywords and the installation row data are unchanged.
                    // Review 6489390805 item 2: the full manuscript typing key
                    // `打字设置 typing 默认布局 全拼 英文 翻译输出 自动学习 词库同步` is kept
                    // contiguous so the whole-phrase query reaches this row; English aliases and
                    // the shared matching algorithm are unchanged.
                    keywords = "typing dictionary layout full pinyin english translation output auto-learning dictionary sync typing default layout 打字设置 typing 默认布局 全拼 英文 翻译输出 自动学习 词库同步",
                    destination = SettingsRowDestination.Typing,
                ),
            ),
        ),
        appearance = matched(
            listOf(
                SettingsRouteSearchRow(
                    id = "appearance",
                    title = "Language & appearance",
                    localizedTitle = if (zh) "语言与外观" else "Language & appearance",
                    value = draft.theme.displayLabel(zh),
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
                SettingsRouteSearchRow(
                    id = "retention",
                    title = "History retention days",
                    localizedTitle = if (zh) "历史保留天数" else "History retention days",
                    value = draft.retentionDaysText,
                    keywords = "history retention records",
                    destination = SettingsRowDestination.Retention,
                ),
                SettingsRouteSearchRow(
                    id = "debug-audio",
                    title = "Retain debug audio",
                    localizedTitle = if (zh) "保留调试音频" else "Retain debug audio",
                    value = onOffValue,
                    keywords = "debug recording audio",
                    destination = SettingsRowDestination.DebugAudio,
                ),
            ),
        ),
        account = accountSearchRows(query, zh),
        // Help & about destinations appear in the same shared search as the snapshot rows, so the
        // about list visibility and the empty "no match" state stay consistent (Issue #74, review 3).
        about = aboutSearchRows(query),
    )
}

/** #71 Account & sync search row, kept separate from the snapshot retention/debug-audio rows. */
internal fun accountSearchRows(query: String, chinese: Boolean): List<SettingsRouteSearchRow> = listOf(
    SettingsRouteSearchRow(
        id = "account",
        title = "Account & Cloud Sync",
        localizedTitle = if (chinese) "账户与云同步" else "Account & Cloud Sync",
        keywords = "github 登录 账户 云同步 e2ee account & sync sign-in sign in login local migration backup export import 账户与同步 账号 备份 本地迁移 导出 导入",
        destination = SettingsRowDestination.Account,
    ),
).filter { it.matches(query) }

/**
 * Static about destination rows, independent of the loaded snapshot. Shared by the Ready snapshot
 * content and the load-state fallback group so the clickable entry list and the filtered rows use
 * the same matching result instead of two separate filters. Only about rows use the tokenized
 * [SettingsRouteSearchRow.matchesAbout] matcher; non-about rows keep their baseline substring match.
 */
internal fun aboutSearchRows(query: String): List<SettingsRouteSearchRow> =
    AboutSettingsEntry.entries.map { entry ->
        SettingsRouteSearchRow(
            id = entry.routeKey,
            title = entry.title,
            // Both localized full titles enter the search corpus alongside the English identity
            // retained for English-language queries, so a continuous full-title phrase such as
            // "开源许可" matches even when the UI resolves the row title to English, and the
            // English full title matches under a Chinese UI. The split keyword tokens stay as
            // additional aliases (review 6444747813 item 1).
            keywords = "${entry.titleZh} ${entry.titleEn} ${entry.englishTitle} " +
                aboutEntrySearchKeywords(entry),
            destination = when (entry) {
                AboutSettingsEntry.Help -> SettingsRowDestination.Help
                AboutSettingsEntry.ReleaseNotes -> SettingsRowDestination.ReleaseNotes
                AboutSettingsEntry.Privacy -> SettingsRowDestination.Privacy
                AboutSettingsEntry.Licenses -> SettingsRowDestination.Licenses
            },
        )
    }.filter { it.matchesAbout(query) }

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
            retentionDaysText.isBlank() -> "Retention days are required."
            retentionDays == null -> "Retention days must be a non-negative integer."
            else -> null
        }

    companion object {
        const val MAX_RETENTION_INPUT_LENGTH = 10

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
    data class Saved(val revision: Long) : SettingsRouteFeedback
    data class Error(val message: String) : SettingsRouteFeedback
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
) {
    init {
        require(query.length <= SETTINGS_ROUTE_MAX_QUERY_LENGTH) { "Settings query is too long" }
        require(requestGeneration >= 0L) { "Settings request generation must be non-negative" }
        require(saveGeneration >= 0L) { "Settings save generation must be non-negative" }
        require(pendingSave == null || pendingSave.generation == saveGeneration) {
            "Pending save must match the save generation"
        }
        require(pendingSave == null || feedback is SettingsRouteFeedback.Saving) {
            "Pending save requires saving feedback"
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
    is SettingsRouteIntent.SetTheme -> editSettingsRoute(state) { copy(theme = intent.theme) }
    is SettingsRouteIntent.SetRetentionDaysText -> editSettingsRoute(state) {
        copy(retentionDaysText = intent.value.take(SettingsRouteDraft.MAX_RETENTION_INPUT_LENGTH))
    }
    is SettingsRouteIntent.SetDebugAudio -> editSettingsRoute(state) { copy(debugAudio = intent.enabled) }
    SettingsRouteIntent.Save -> beginSettingsRouteSave(state)
    SettingsRouteIntent.RetryLoad -> {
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
    is SettingsRouteIntent.LoadSucceeded -> if (intent.generation != state.requestGeneration) {
        SettingsRouteReduction(state)
    } else {
        SettingsRouteReduction(
            state.copy(
                load = SettingsRouteLoad.Ready(intent.snapshot),
                draft = SettingsRouteDraft.from(intent.snapshot),
                feedback = SettingsRouteFeedback.Idle,
                pendingSave = null,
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
            SettingsRouteReduction(
                state.copy(
                    load = SettingsRouteLoad.Ready(intent.snapshot),
                    draft = SettingsRouteDraft.from(intent.snapshot),
                    feedback = SettingsRouteFeedback.Saved(intent.snapshot.revision),
                    pendingSave = null,
                ),
            )
        }
    }
    is SettingsRouteIntent.SaveFailed -> if (state.pendingSaveFor(intent.generation) == null) {
        SettingsRouteReduction(state)
    } else {
        SettingsRouteReduction(
            state.copy(feedback = intent.failure.toFeedback(), pendingSave = null),
        )
    }
    is SettingsRouteIntent.Restore -> SettingsRouteReduction(
        state.copy(
            load = intent.snapshot?.let(SettingsRouteLoad::Ready) ?: state.load,
            query = intent.query.take(SETTINGS_ROUTE_MAX_QUERY_LENGTH),
            draft = intent.draft,
            feedback = when {
                intent.pendingSave != null -> SettingsRouteFeedback.Saving
                intent.uncertain -> SettingsRouteFeedback.Uncertain(
                    "The last settings save is unconfirmed. Reload before editing.",
                )
                else -> SettingsRouteFeedback.Idle
            },
            saveGeneration = intent.pendingSave?.generation ?: state.saveGeneration,
            pendingSave = intent.pendingSave,
        ),
    )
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

private fun SettingsRouteSaveFailure.toFeedback(): SettingsRouteFeedback = when (this) {
    is SettingsRouteSaveFailure.Error -> SettingsRouteFeedback.Error(message.take(SETTINGS_ROUTE_MAX_ERROR_LENGTH))
    is SettingsRouteSaveFailure.Conflict -> SettingsRouteFeedback.Conflict(expectedRevision, actualRevision)
    is SettingsRouteSaveFailure.Uncertain -> SettingsRouteFeedback.Uncertain(message.take(SETTINGS_ROUTE_MAX_ERROR_LENGTH))
}
