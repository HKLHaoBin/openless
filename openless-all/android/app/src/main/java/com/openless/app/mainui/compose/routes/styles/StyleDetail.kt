package com.openless.app.mainui.compose.routes.styles

import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessStyleSurface
import com.openless.app.mainui.compose.designsystem.OpenLessStyleTabs
import com.openless.app.mainui.compose.designsystem.OpenLessStyleTile
import com.openless.app.mainui.compose.designsystem.OpenLessStyleWindow
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

/** A single read-only window with in-place sections. No source morph, push,
 * secondary Back callback, or persisted copy/request/reader state. */
@Composable
internal fun StyleDetail(
    pack: StyleRouteItem,
    reader: StyleReader,
    state: StyleRouteState,
    t: StyleLabels,
    onIntent: (StyleRouteIntent) -> Unit,
) {
    val session = reader.session
    val send by rememberUpdatedState(onIntent)
    val close = { send(StyleRouteIntent.Close(session)) }
    val lifecycle = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()?.lifecycle
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) close()
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            close() // route replacement; ignored after an explicit dismissal or a new admission
        }
    }
    val reason = remember(pack, reader.part) { pack.copyBlock(reader.part) }
    val tabs = listOf(t("语音提示词", "Voice prompt"), t("使用示例", "Examples"))
    val notice = when (state.copyNotice ?: reason) {
        StyleCopyNotice.EMPTY -> t("没有可复制的内容。", "Nothing to copy.")
        StyleCopyNotice.TOO_LARGE -> t("内容过长，无法完整复制。", "Content too long to copy in full.")
        StyleCopyNotice.FAILED -> t("复制失败，请重试。", "Copy failed. Try again.")
        StyleCopyNotice.SUBMITTED -> t("已提交到系统剪贴板。", "Sent to the system clipboard.")
        null -> null
    }
    OpenLessStyleWindow(pack.name, close) {
        val tokens = OpenLessTheme.tokens
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val target = remember { FocusRequester() }
        val window = LocalWindowInfo.current
        LaunchedEffect(session) { target.requestFocus() }
        Column(Modifier.fillMaxSize().padding(horizontal = tokens.spacing.page),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OpenLessIconButton(t("返回风格列表", "Back to styles"), close,
                    Modifier.testTag(StyleRouteSemantics.CLOSE).focusRequester(target)) {
                    OpenLessGlyph(if (rtl) "chevron-right" else "chevron-left", 20.dp, it)
                }
                BasicText(pack.name, Modifier.weight(1f).padding(horizontal = 12.dp).semantics { heading() },
                    style = tokens.typography.navTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Dispose an armed press instead of retargeting its release to a different tab.
                key(session, reader.part) {
                    val part = tabs[reader.part.ordinal]
                    OpenLessIconButton(
                        t("复制$part", "Copy $part"),
                        onClick = { if (window.isWindowFocused) send(StyleRouteIntent.Copy(reader)) },
                        modifier = Modifier.testTag(StyleRouteSemantics.COPY),
                        state = OpenLessComponentState(enabled = reason == null && state.pendingCopy == null,
                            stateDescription = notice),
                    ) { OpenLessGlyph("copy", 18.dp, it) }
                }
            }
            OpenLessStyleTabs(tabs, reader.part.ordinal) { index ->
                StylePart.entries.getOrNull(index)?.let { send(StyleRouteIntent.Switch(reader, it)) }
            }
            if (notice != null) BasicText(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = tokens.typography.footnote)
            val promptScroll = rememberLazyListState()
            val examplesScroll = rememberLazyListState()
            val prompt = reader.part == StylePart.PROMPT
            val parts = remember(pack, prompt, t) { readingBlocks(pack, prompt, t) }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = if (prompt) promptScroll else examplesScroll,
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                item {
                    OpenLessStyleSurface {
                        Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OpenLessStyleTile(detail = true)
                                BasicText(pack.name, Modifier.weight(1f), style = tokens.typography.headline.copy(
                                    fontSize = 18.sp, fontWeight = FontWeight.Bold))
                            }
                            val version = pack.version?.takeIf { it.isNotBlank() }
                            val versionLabel = if (version == null) t("未提供版本", "Version not provided")
                                else t("版本 $version", "Version $version")
                            BasicText(listOf(t.status(pack), versionLabel).filter { it.isNotBlank() }.joinToString(" · "),
                                style = tokens.typography.footnote)
                        }
                    }
                }
                items(parts) { block ->
                    OpenLessStyleSurface {
                        Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            block.label?.let { BasicText(it, style = tokens.typography.footnote) }
                            BasicText(block.text, style = tokens.typography.body)
                        }
                    }
                }
                item {
                    OpenLessSemanticButton(
                        if (pack.active) t("当前使用中", "Currently in use") else t("使用此风格", "Use this style"),
                        state = OpenLessComponentState(enabled = false, selected = pack.active,
                            stateDescription = t.rejection(STYLE_ROUTE_SELECTION_UNAVAILABLE)),
                        modifier = Modifier.fillMaxWidth(), onClick = {},
                    )
                    BasicText(t.rejection(STYLE_ROUTE_SELECTION_UNAVAILABLE), style = tokens.typography.footnote)
                }
            }
        }
    }
}

private class ReadingBlock(val label: String?, val text: String)

// Bound individual text layouts even for a long run of newlines. Never use
// the presentation chunks or any missing-field labels to construct a copy.
private fun readingBlocks(pack: StyleRouteItem, prompt: Boolean, t: StyleLabels): List<ReadingBlock> = buildList {
    fun addText(label: String?, text: String) {
        var start = 0
        while (start < text.length) {
            var end = minOf(start + 512, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            add(ReadingBlock(if (start == 0) label else null, text.substring(start, end)))
            start = end
        }
    }
    if (pack.description.isNotBlank()) addText(t("简介", "Description"), pack.description)
    if (prompt) {
        val body = when {
            pack.prompt == null -> t("未提供提示词。", "Prompt not provided.")
            pack.prompt.isBlank() -> t("提示词为空。", "Empty prompt.")
            else -> pack.prompt
        }
        addText(t("语音提示词", "Voice prompt"), body)
    } else {
        val examples = pack.examples?.entries
        if (examples == null) addText(null, t("未提供示例。", "Examples not provided."))
        else if (examples.isEmpty()) addText(null, t("暂无示例。", "No examples yet."))
        examples.orEmpty().forEachIndexed { index, example ->
            val number = index + 1
            val label = t("示例 $number", "Example $number")
            val title = example.title?.takeIf { it.isNotBlank() }
            if (title != null) addText(label, title)
            val prefix = if (title == null) "$label · " else ""
            if (example.input.isNotBlank()) addText(prefix + t("口述原文", "Dictation"), example.input)
            if (example.output.isNotBlank()) addText((if (example.input.isBlank()) prefix else "") +
                t("润色输出", "Polished output"), example.output)
        }
    }
}
