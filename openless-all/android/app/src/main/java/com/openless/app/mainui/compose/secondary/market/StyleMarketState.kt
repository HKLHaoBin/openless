package com.openless.app.mainui.compose.secondary.market

import androidx.compose.runtime.Immutable
import java.util.Collections

const val STYLE_MARKET_MAX_QUERY_LENGTH = 120
const val STYLE_MARKET_MAX_ITEMS = 100
const val STYLE_MARKET_MAX_TEXT_LENGTH = 240

/** P11 geometry and transition promises owned by the market secondary surface. */
object StyleMarketRouteContract {
    const val DOCK_IS_VISIBLE: Boolean = false
    const val SEARCH_CLEARANCE_DP: Int = 48
    // A requirement, not a claim that the current style window implements the morph.
    const val REQUIRES_CONTAINER_TRANSFORM: Boolean = true
    const val KEEPS_LIST_MOUNTED_DURING_INSTALL: Boolean = true
    const val AVOIDS_WHITE_FLASH_DURING_REFLOW: Boolean = true
}

@Immutable
data class StyleMarketItem(
    val id: String,
    val name: String,
    val description: String,
    val downloads: Int,
    val installed: Boolean = false,
    val author: String = "",
    val likes: Int = 0,
    val prompt: String = "",
) {
    init {
        require(id.isNotBlank()) { "Market style identity is required" }
        require(name.isNotBlank()) { "Market style name is required" }
        require(downloads >= 0) { "Market download count must be non-negative" }
        require(likes >= 0) { "Market like count must be non-negative" }
    }

    /**
     * The card row renders an author caption only when the catalog entry carries a
     * non-blank author. The loading skeleton must mirror this conditional row so a
     * no-author card keeps the same vertical footprint as the real card (MKT-01).
     */
    val hasAuthorRow: Boolean get() = author.isNotBlank()
}

@Immutable
class StyleMarketPage(val total: Int, values: List<StyleMarketItem>) {
    val items: List<StyleMarketItem>

    init {
        require(values.size <= total && values.size <= STYLE_MARKET_MAX_ITEMS) { "Invalid market page size" }
        items = Collections.unmodifiableList(ArrayList(values))
        require(items.map(StyleMarketItem::id).distinct().size == items.size) {
            "Market style identities must be unique"
        }
    }

    val hasMore: Boolean get() = items.size < total

    override fun equals(other: Any?): Boolean =
        other is StyleMarketPage && total == other.total && items == other.items

    override fun hashCode(): Int = 31 * total + items.hashCode()

    override fun toString(): String = "StyleMarketPage(total=$total)"
}

sealed interface StyleMarketContent {
    data object Loading : StyleMarketContent

    @Immutable
    data class Ready(val page: StyleMarketPage) : StyleMarketContent

    @Immutable
    data class Empty(val total: Int = 0) : StyleMarketContent

    @Immutable
    data class Error(val message: String) : StyleMarketContent
}

@Immutable
data class StyleMarketState(
    val content: StyleMarketContent = StyleMarketContent.Loading,
    val query: String = "",
    val detailStyleId: String? = null,
    val requestGeneration: Long = 0L,
    val installGeneration: Long = 0L,
    val pendingInstallStyleId: String? = null,
    val cachedPage: StyleMarketPage? = null,
) {
    init {
        require(query.length <= STYLE_MARKET_MAX_QUERY_LENGTH) { "Market query is too long" }
        require(requestGeneration >= 0L) { "Market request generation must be non-negative" }
        require(installGeneration >= 0L) { "Market install generation must be non-negative" }
        detailStyleId?.let { require(it.isNotBlank()) { "Market detail identity is required" } }
        pendingInstallStyleId?.let { require(it.isNotBlank()) { "Market install identity is required" } }
    }

    /**
     * The last successfully loaded catalog page, retained across a refresh Loading turn so the
     * existing cards and their keys stay mounted while the next page arrives. The visible list
     * and detail resolution fall back to this cached page when the current content is not Ready;
     * a cold first load (no cache yet) still renders the loading skeleton placeholders.
     */
    internal val sourcePage: StyleMarketPage?
        get() = (content as? StyleMarketContent.Ready)?.page ?: cachedPage

    val visibleItems: List<StyleMarketItem>
        get() {
            val normalizedQuery = query.trim()
            return sourcePage?.items.orEmpty().filter { item ->
                normalizedQuery.isBlank() || item.name.contains(normalizedQuery, ignoreCase = true) ||
                    item.description.contains(normalizedQuery, ignoreCase = true) ||
                    item.author.trim().contains(normalizedQuery, ignoreCase = true)
            }
        }

    val detailItem: StyleMarketItem?
        get() = sourcePage?.items?.firstOrNull { it.id == detailStyleId }

    companion object {
        fun initial(): StyleMarketState = StyleMarketState()
    }
}

sealed interface StyleMarketIntent {
    data class SearchChanged(val value: String) : StyleMarketIntent
    data object Refresh : StyleMarketIntent
    data object Retry : StyleMarketIntent
    data class LoadSucceeded(val generation: Long, val page: StyleMarketPage) : StyleMarketIntent
    data class LoadFailed(val generation: Long, val message: String) : StyleMarketIntent
    data class OpenDetail(val styleId: String) : StyleMarketIntent
    data object CloseDetail : StyleMarketIntent
    data class Install(val styleId: String) : StyleMarketIntent
    data class InstallSucceeded(val generation: Long, val item: StyleMarketItem) : StyleMarketIntent
    data class InstallFailed(val generation: Long, val message: String) : StyleMarketIntent
}

sealed interface StyleMarketEffect {
    data class Load(val generation: Long) : StyleMarketEffect
    data class Install(val generation: Long, val styleId: String) : StyleMarketEffect
}

/**
 * Pure product copy for the market card and detail surface. The Composable boundary resolves
 * the active interface language through `openlessIsChinese(languageTag)` and passes the
 * resulting Boolean here; this formatter never reads the device Locale itself.
 */
internal class StyleMarketCopy(private val chinese: Boolean) {
    fun getLabel(): String = if (chinese) "获取" else "Get"

    fun installLabel(): String = if (chinese) "下载并安装" else "Download and install"

    fun installingLabel(): String = if (chinese) "正在安装" else "Installing"

    /** Done label for the install capsule once the style is installed. */
    fun installedLabel(): String = if (chinese) "已安装" else "Installed"

    /** State description announced for the card/detail surface by installation status. */
    fun installStateDescription(installed: Boolean): String =
        if (installed) installedLabel() else if (chinese) "未安装" else "Not installed"

    /** Accessibility description for the install action, qualified by installation status and name. */
    fun installActionDescription(installed: Boolean, name: String): String =
        if (installed) {
            if (chinese) "$name 已安装" else "$name installed"
        } else {
            if (chinese) "安装 $name" else "Install $name"
        }

    fun authorLabel(): String = if (chinese) "作者" else "Author"

    fun downloadsLabel(count: Int): String = if (chinese) {
        "$count 次下载"
    } else {
        if (count == 1) "1 download" else "$count downloads"
    }

    fun likesLabel(count: Int): String = if (chinese) {
        "$count 个点赞"
    } else {
        if (count == 1) "1 like" else "$count likes"
    }

    fun metadataSummary(author: String, downloads: Int): String =
        if (author.isBlank()) downloadsLabel(downloads) else "${author.trim()} · ${downloadsLabel(downloads)}"

    fun promptLabel(): String = if (chinese) "语音提示词" else "Voice prompt"

    /** Placeholder shown in the detail panel when the catalog entry carries no prompt. */
    fun emptyPromptLabel(): String =
        if (chinese) "提示词暂未收录于市场目录。" else "Prompt unavailable in market catalog."

    /** Screen title shown above the catalog list. */
    fun marketTitle(): String = if (chinese) "风格市场" else "Style market"

    /** Toolbar refresh action label and its read-screen description. */
    fun refreshDescription(): String = if (chinese) "刷新风格市场" else "Refresh style market"

    /** Search field placeholder text and its read-screen description. */
    fun searchPlaceholder(): String = if (chinese) "搜索风格市场…" else "Search style market…"

    fun searchDescription(): String = if (chinese) "搜索风格市场" else "Search style market"

    fun clearSearchLabel(): String = if (chinese) "清空搜索" else "Clear search"

    fun cancelSearchLabel(): String = if (chinese) "取消搜索" else "Cancel search"

    fun openDetailsDescription(name: String): String =
        if (chinese) "打开 $name 详情" else "Open $name details"

    /** Detail panel close action label and its read-screen description. */
    fun closeLabel(): String = if (chinese) "关闭" else "Close"

    fun closeDetailsDescription(): String = if (chinese) "关闭风格详情" else "Close style details"

    /** Loading state read-screen description announced for the catalog list. */
    fun loadingDescription(): String = if (chinese) "正在加载风格市场" else "Loading style market"

    /** Empty catalog, filtered-empty and error fallback visible copy. */
    fun marketEmptyLabel(): String =
        if (chinese) "暂无可用风格，请稍后再试。" else "No styles available. Try again later."

    fun filteredEmptyLabel(): String =
        if (chinese) "没有符合搜索条件的风格。" else "No styles match this search."

    fun unavailableLabel(): String =
        if (chinese) "风格市场暂不可用。" else "Style market unavailable."

    fun retryLabel(): String = if (chinese) "重试" else "Retry"

    /** Fail-closed install denial shown when the native installation seam is unconnected. */
    fun installUnavailableLabel(): String =
        if (chinese) "安装暂不可用，未做更改。" else "Installation unavailable. No changes made."

    /**
     * Detail prompt display: a blank prompt falls back to the localized placeholder; a non-blank
     * prompt is passed through unchanged. The Composable row delegates this decision here so the
     * placeholder language matches the active interface language.
     */
    fun promptDisplay(prompt: String): String =
        if (prompt.isBlank()) emptyPromptLabel() else prompt
}

@Immutable
data class StyleMarketReduction(
    val state: StyleMarketState,
    val effect: StyleMarketEffect? = null,
)

fun reduceStyleMarket(
    state: StyleMarketState,
    intent: StyleMarketIntent,
): StyleMarketReduction = when (intent) {
    is StyleMarketIntent.SearchChanged -> StyleMarketReduction(
        if (state.detailItem != null) state else state.copy(query = intent.value.take(STYLE_MARKET_MAX_QUERY_LENGTH)),
    )
    StyleMarketIntent.Refresh,
    StyleMarketIntent.Retry -> if (state.detailItem != null ||
        (intent == StyleMarketIntent.Retry && state.content !is StyleMarketContent.Error)
    ) {
        StyleMarketReduction(state)
    } else {
        val generation = state.requestGeneration + 1L
        StyleMarketReduction(
            state.copy(
                content = StyleMarketContent.Loading,
                cachedPage = state.sourcePage,
                detailStyleId = null,
                requestGeneration = generation,
                installGeneration = state.installGeneration + 1L,
                pendingInstallStyleId = null,
            ),
            StyleMarketEffect.Load(generation),
        )
    }
    is StyleMarketIntent.LoadSucceeded -> if (!state.awaitsLoad(intent.generation)) {
        StyleMarketReduction(state)
    } else {
        val content = if (intent.page.items.isEmpty()) {
            StyleMarketContent.Empty(intent.page.total)
        } else {
            StyleMarketContent.Ready(intent.page)
        }
        StyleMarketReduction(state.copy(content = content, cachedPage = intent.page, detailStyleId = null))
    }
    is StyleMarketIntent.LoadFailed -> if (!state.awaitsLoad(intent.generation)) {
        StyleMarketReduction(state)
    } else {
        StyleMarketReduction(
            state.copy(content = StyleMarketContent.Error(intent.message.take(STYLE_MARKET_MAX_TEXT_LENGTH))),
        )
    }
    is StyleMarketIntent.OpenDetail -> if (
        state.content !is StyleMarketContent.Ready || state.detailItem != null ||
        state.visibleItems.none { it.id == intent.styleId }
    ) {
        StyleMarketReduction(state)
    } else {
        StyleMarketReduction(state.copy(detailStyleId = intent.styleId))
    }
    StyleMarketIntent.CloseDetail -> StyleMarketReduction(state.copy(detailStyleId = null))
    is StyleMarketIntent.Install -> {
        val item = state.visibleItems.firstOrNull { it.id == intent.styleId }
        if (
            item == null || item.installed || state.pendingInstallStyleId != null ||
            (state.detailStyleId != null && state.detailStyleId != item.id) ||
            state.content !is StyleMarketContent.Ready
        ) {
            StyleMarketReduction(state)
        } else {
            val generation = state.installGeneration + 1L
            StyleMarketReduction(
                state.copy(
                    installGeneration = generation,
                    pendingInstallStyleId = item.id,
                ),
                StyleMarketEffect.Install(generation, item.id),
            )
        }
    }
    is StyleMarketIntent.InstallSucceeded -> {
        val pending = state.pendingInstallStyleId
        if (pending == null || pending != intent.item.id || intent.generation != state.installGeneration) {
            StyleMarketReduction(state)
        } else {
            val page = state.sourcePage
            if (!intent.item.installed || page == null || page.items.none { it.id == pending }) {
                StyleMarketReduction(state.copy(pendingInstallStyleId = null))
            } else {
                // The acknowledgement owns only these two fields. It may omit the
                // author's name, prompt, etc. that the current search/detail depend on.
                val updatedPage = StyleMarketPage(
                    total = page.total,
                    values = page.items.map { row ->
                        if (row.id == pending) row.copy(downloads = intent.item.downloads, installed = intent.item.installed)
                        else row
                    },
                )
                val content = if (state.content is StyleMarketContent.Ready) {
                    StyleMarketContent.Ready(updatedPage)
                } else {
                    state.content
                }
                StyleMarketReduction(
                    state.copy(
                        content = content,
                        cachedPage = updatedPage,
                        pendingInstallStyleId = null,
                    ),
                )
            }
        }
    }
    is StyleMarketIntent.InstallFailed -> if (
        intent.generation != state.installGeneration || state.pendingInstallStyleId == null
    ) {
        StyleMarketReduction(state)
    } else {
        StyleMarketReduction(state.copy(pendingInstallStyleId = null))
    }
}

private fun StyleMarketState.awaitsLoad(generation: Long): Boolean =
    content is StyleMarketContent.Loading && generation > 0 && generation == requestGeneration
