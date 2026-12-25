package com.openless.app.mainui.compose.routes.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessBrandBar
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessHomeShortcutCard
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessStatistic
import com.openless.app.mainui.compose.designsystem.OpenLessStatisticsCard
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.navigation.ScrollPositionPx
import com.openless.app.mainui.compose.overview.OverviewBackendState
import com.openless.app.mainui.compose.overview.OverviewCapabilityState
import com.openless.app.mainui.compose.overview.OverviewDistributionState
import com.openless.app.mainui.compose.overview.OverviewIntent
import com.openless.app.mainui.compose.overview.OverviewShortcutDestination
import com.openless.app.mainui.compose.overview.OverviewStatisticsState
import com.openless.app.mainui.compose.overview.OverviewUiState
import com.openless.app.mainui.compose.overview.overviewErrorDisplay
import com.openless.app.mainui.compose.overview.overviewStatisticsState

/** Stable semantics for the P01 overview root route. */
object HomeRouteSemantics {
    const val ROOT = "home.route"
    const val BRAND = "home.brand"
    const val HERO = "home.hero"
    const val STAGE = "home.hero.stage"
    const val PAGES = "home.hero.pages"
    const val AVAILABILITY = "home.availability"
    const val STATISTICS_CARD = "home.statistics.card"
    const val STATISTICS_EMPTY = "home.statistics.empty"
    const val STATISTICS_UNAVAILABLE = "home.statistics.unavailable"
    const val SHORTCUTS = "home.shortcuts"
    const val RETRY_STARTUP = "home.retry.startup"
    const val RETRY_HISTORY = "home.retry.history"

    fun shortcut(destination: OverviewShortcutDestination): String =
        "home.shortcut.${destination.stableId}"
}

@Composable
fun HomeRoute(
    state: OverviewUiState,
    onIntent: (OverviewIntent) -> Unit,
    onShortcut: (OverviewShortcutDestination) -> Unit = {},
    initialScrollPosition: ScrollPositionPx = ScrollPositionPx(0),
    onScrollPositionChanged: (ScrollPositionPx) -> Unit = {},
    modifier: Modifier = Modifier,
    reserveDockClearance: Boolean = true,
    languageTag: String? = null,
    shortcutOwner: Any? = Unit,
) {
    val tokens = OpenLessTheme.tokens
    // The preview language chosen in settings owns the empty-state copy; an unset
    // preview defers to the system locale instead of pinning Chinese.
    val chinese = openlessIsChinese(languageTag)
    val scroll = rememberScrollState(initialScrollPosition.value)
    val currentScrollPositionChanged by rememberUpdatedState(onScrollPositionChanged)
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value }.collect { position ->
            currentScrollPositionChanged(ScrollPositionPx(position))
        }
    }
    Column(modifier.fillMaxSize().testTag(HomeRouteSemantics.ROOT)) {
        OpenLessBrandBar(Modifier.testTag(HomeRouteSemantics.BRAND))
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
        ) {
            HomePosters()
            HomeAvailability(state, onIntent, chinese)
            HomeStatistics(state, onIntent, onShortcut, chinese, shortcutOwner)
            HomeShortcutGrid(onShortcut, chinese, shortcutOwner)
            if (reserveDockClearance) Spacer(modifier = Modifier.height(tokens.spacing.dockClearance))
        }
    }
}

internal fun homeStartupRetryIntent(backend: OverviewBackendState): OverviewIntent? =
    (backend as? OverviewBackendState.Error)
        ?.takeIf { it.canRetry }
        ?.let { OverviewIntent.RetryStartup }

/** Only actionable or degraded states belong here; the recording owner handles capture. */
@Composable
private fun HomeAvailability(
    state: OverviewUiState,
    onIntent: (OverviewIntent) -> Unit,
    chinese: Boolean,
) {
    val startup = state.backend as? OverviewBackendState.Error
    val voice = state.capability as? OverviewCapabilityState.Unavailable
    val limited = state.distribution is OverviewDistributionState.Warning
    if (startup == null && voice == null && !limited) return

    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(HomeRouteSemantics.AVAILABILITY),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val warning = tokens.typography.footnote.copy(color = tokens.colors.error)
        if (startup != null) {
            val fallback = if (chinese) "请稍后再试。" else "Please try again later."
            val message = overviewErrorDisplay(startup.message, fallback)
            BasicText(
                if (chinese) "暂时无法加载概览：$message" else "Overview unavailable: $message",
                style = warning,
            )
            homeStartupRetryIntent(startup)?.let { retry ->
                OpenLessSemanticButton(
                    label = if (chinese) "重新加载概览" else "Reload overview",
                    modifier = Modifier.testTag(HomeRouteSemantics.RETRY_STARTUP),
                    onClick = { onIntent(retry) },
                )
            }
        }
        if (voice != null) {
            val fallback = if (chinese) "请检查语音设置。" else "Check voice settings."
            BasicText(
                if (chinese) "语音输入不可用：${overviewErrorDisplay(voice.reason, fallback)}"
                else "Voice input unavailable: ${overviewErrorDisplay(voice.reason, fallback)}",
                style = warning,
            )
        }
        if (limited) BasicText(
            if (chinese) "此版本尚未就绪，部分功能可能不可用。" else "This build is not ready; some features may be unavailable.",
            style = warning,
        )
    }
}

/**
 * P01 lower half: one statistics card with three equal columns. Only the retained-record
 * column has an authoritative snapshot; lifetime characters and saved time stay visibly
 * unavailable rather than borrowing today's row or the wireframe sample values.
 */
@Composable
private fun HomeStatistics(
    state: OverviewUiState,
    onIntent: (OverviewIntent) -> Unit,
    onShortcut: (OverviewShortcutDestination) -> Unit,
    chinese: Boolean,
    shortcutOwner: Any?,
) {
    when (val statistics = overviewStatisticsState(state)) {
        OverviewStatisticsState.Loading -> OpenLessStatisticsCard(
            statistics = homeStatisticsColumns(null, loading = true, chinese = chinese),
            onClick = { onIntent(OverviewIntent.OpenHistory) },
            modifier = Modifier.testTag(HomeRouteSemantics.STATISTICS_CARD),
        )
        is OverviewStatisticsState.Error -> HomeStatisticsUnavailable(statistics, onIntent, chinese)
        OverviewStatisticsState.FirstUse -> OpenLessEmptyState(
            title = if (chinese) "还没有输入数据" else "No input yet",
            iconName = "chart-column",
            actionLabel = if (chinese) "开始使用" else "Get started",
            actionKey = shortcutOwner,
            onAction = key(shortcutOwner) { rememberFirstUseAction(onShortcut) },
            modifier = Modifier.testTag(HomeRouteSemantics.STATISTICS_EMPTY),
        )
        is OverviewStatisticsState.Loaded -> OpenLessStatisticsCard(
            statistics = homeStatisticsColumns(statistics.statistics.records, chinese = chinese),
            onClick = { onIntent(OverviewIntent.OpenHistory) },
            modifier = Modifier.testTag(HomeRouteSemantics.STATISTICS_CARD),
        )
    }
}

// The grid's Installation action remains valid when the empty state disappears.
@Composable
internal fun rememberFirstUseAction(onShortcut: (OverviewShortcutDestination) -> Unit): () -> Unit {
    val current = remember { mutableStateOf(true) }
    DisposableEffect(current) { onDispose { current.value = false } }
    return { if (current.value) onShortcut(OverviewShortcutDestination.Installation) }
}

private fun homeStatisticsColumns(
    records: Long?,
    loading: Boolean = false,
    chinese: Boolean,
): List<OpenLessStatistic> = listOf(
    OpenLessStatistic(
        label = if (chinese) "输入总字数" else "Characters typed",
        value = null,
        unit = if (chinese) "字" else "chars",
        loading = loading,
    ),
    OpenLessStatistic(
        label = if (chinese) "累计记录" else "Saved records",
        value = records,
        unit = if (chinese) "条" else "items",
        loading = loading,
    ),
    OpenLessStatistic(
        label = if (chinese) "节省时间" else "Time saved",
        value = null,
        unit = if (chinese) "分钟" else "min",
        loading = loading,
    ),
)

@Composable
private fun HomeStatisticsUnavailable(
    state: OverviewStatisticsState.Error,
    onIntent: (OverviewIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(HomeRouteSemantics.STATISTICS_UNAVAILABLE),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            overviewErrorDisplay(
                state.message,
                if (chinese) "统计数据暂不可用。" else "Statistics are unavailable.",
            ),
            style = tokens.typography.footnote.copy(color = tokens.colors.error),
        )
        if (state.canRetry) {
            OpenLessSemanticButton(
                label = if (chinese) "重新加载统计" else "Reload statistics",
                state = OpenLessComponentState(
                    contentDescription = if (chinese) "重新加载统计" else "Reload statistics",
                ),
                modifier = Modifier.testTag(HomeRouteSemantics.RETRY_HISTORY),
                onClick = { onIntent(OverviewIntent.RetryHistory) },
            )
        }
    }
}

/** P01 settings group: four independent shortcut cards in a two-column grid. */
@Composable
private fun HomeShortcutGrid(
    onShortcut: (OverviewShortcutDestination) -> Unit,
    chinese: Boolean,
    shortcutOwner: Any?,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(HomeRouteSemantics.SHORTCUTS),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(
            if (chinese) "设置" else "Settings",
            style = tokens.typography.subhead.copy(
                color = tokens.colors.contentSecondary,
                fontWeight = FontWeight.Medium,
            ),
            modifier = Modifier.padding(start = 6.dp),
        )
        OverviewShortcutDestination.entries.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                row.forEach { destination ->
                    OpenLessHomeShortcutCard(
                        actionKey = shortcutOwner,
                        label = homeShortcutLabelLocalized(destination, chinese),
                        icon = { tint -> OpenLessGlyph(homeShortcutIcon(destination), 24.dp, tint) },
                        onClick = { onShortcut(destination) },
                        modifier = Modifier.weight(1f).testTag(HomeRouteSemantics.shortcut(destination)),
                    )
                }
            }
        }
    }
}

internal fun homeShortcutLabel(destination: OverviewShortcutDestination): String {
    val zh = java.util.Locale.getDefault().language.equals("zh", ignoreCase = true)
    return when (destination) {
        OverviewShortcutDestination.SpeechMethod -> if (zh) "语音设置" else "Voice settings"
        OverviewShortcutDestination.KeyboardPrefs -> if (zh) "键盘设置" else "Keyboard settings"
        OverviewShortcutDestination.TypingPrefs -> if (zh) "打字设置" else "Typing settings"
        OverviewShortcutDestination.Installation -> if (zh) "添加键盘" else "Add keyboard"
    }
}

internal fun homeShortcutLabelLocalized(destination: OverviewShortcutDestination, chinese: Boolean): String = when (destination) {
    OverviewShortcutDestination.SpeechMethod -> if (chinese) "语音设置" else "Voice settings"
    OverviewShortcutDestination.KeyboardPrefs -> if (chinese) "键盘设置" else "Keyboard settings"
    OverviewShortcutDestination.TypingPrefs -> if (chinese) "打字设置" else "Typing settings"
    OverviewShortcutDestination.Installation -> if (chinese) "添加键盘" else "Add keyboard"
}

/** Fork Lucide ids for the wireframe shortcut glyphs; keyboardPlus resolves to add-circle. */
internal fun homeShortcutIcon(destination: OverviewShortcutDestination): String = when (destination) {
    OverviewShortcutDestination.SpeechMethod -> "mic"
    OverviewShortcutDestination.KeyboardPrefs -> "keyboard"
    OverviewShortcutDestination.TypingPrefs -> "pencil"
    OverviewShortcutDestination.Installation -> "circle-plus"
}
