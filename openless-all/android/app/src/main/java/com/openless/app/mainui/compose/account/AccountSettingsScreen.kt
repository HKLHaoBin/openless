package com.openless.app.mainui.compose.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessFixedGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

@Composable
internal fun RowScope.AccountPageActions(title: String, chinese: Boolean, enabled: Boolean, refresh: () -> Unit) {
    val tokens = OpenLessTheme.tokens
    BasicText(
        title,
        Modifier.weight(1f).align(Alignment.CenterVertically).semantics { heading() },
        style = tokens.typography.navTitle.copy(textAlign = TextAlign.Center),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    OpenLessIconButton(
        label = if (chinese) "刷新账户状态" else "Refresh account status",
        modifier = Modifier.testTag(AccountPageState.ACTION_REFRESH),
        state = OpenLessComponentState(enabled = enabled),
        onClick = refresh,
    ) { ink -> OpenLessFixedGlyph("refresh-cw", tokens.spacing.icon, ink) }
}

/** Keep the same requesters and focus target alive across language changes and repeated failures. */
@Composable
internal fun AccountFailureFeedback(
    state: AccountPageState,
    active: Boolean,
    onIntent: (AccountSettingsIntent) -> Unit,
) {
    val message = state.blockedMessage ?: return
    val chinese = openlessIsChinese(state.interfaceLanguageTag)
    val feedbackRequester = remember { BringIntoViewRequester() }
    val blockedFocus = remember { FocusRequester() }
    val retryable = state.failedAction == AccountSettingsIntent.OpenMigration
    Column(
        modifier = Modifier.bringIntoViewRequester(feedbackRequester).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(OpenLessTheme.tokens.spacing.card),
    ) {
        OpenLessListActionRow(
            title = if (chinese) "操作暂不可用" else "Action unavailable",
            subtitle = message,
            rowId = AccountPageState.ERROR_BLOCKED,
            modifier = Modifier.testTag(AccountPageState.ERROR_BLOCKED),
            semanticsModifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                error(message)
            },
        )
        if (retryable) {
            OpenLessSemanticButton(
                label = if (chinese) "重试" else "Retry",
                state = OpenLessComponentState(enabled = active),
                modifier = Modifier.fillMaxWidth().focusRequester(blockedFocus).testTag(AccountPageState.ACTION_RETRY),
                onClick = { onIntent(AccountSettingsIntent.Retry) },
            )
        }
        OpenLessSemanticButton(
            label = if (chinese) "关闭" else "Dismiss",
            state = OpenLessComponentState(enabled = active, accent = true),
            modifier = Modifier.fillMaxWidth().testTag(AccountPageState.ACTION_DISMISS),
            onClick = { onIntent(AccountSettingsIntent.DismissFailure) },
        )
    }
    LaunchedEffect(active, state.failedAction, state.failureSequence) {
        if (!active) return@LaunchedEffect
        // Wait for the newly inserted block to have layout coordinates before scrolling.
        withFrameNanos { }
        feedbackRequester.bringIntoView()
        if (retryable) blockedFocus.requestFocus()
    }
}

/** Only opens the existing Activity. File selection, confirmation and writes stay there. */
@Composable
internal fun AccountSettingsScreen(
    state: AccountPageState,
    active: Boolean,
    onIntent: (AccountSettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(state.interfaceLanguageTag)
    fun text(zhText: String, enText: String): String = if (chinese) zhText else enText
    val scroll = rememberScrollState()
    LaunchedEffect(active) { if (active) onIntent(AccountSettingsIntent.Refresh) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = tokens.spacing.page, vertical = tokens.spacing.section),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        AccountFailureFeedback(state, active, onIntent)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.section, horizontal = tokens.spacing.card),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                OpenLessFixedGlyph("circle-user-round", 42.dp, tokens.colors.contentSecondary)
                BasicText(text("欢迎使用 OpenLess", "Welcome to OpenLess"),
                    style = tokens.typography.title.copy(textAlign = TextAlign.Center))
            }
        }

        OpenLessListSection(header = "GitHub", modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("登录状态", "Sign-in status"),
                subtitle = state.authLabel,
                modifier = Modifier.testTag(AccountPageState.ROW_ACCOUNT),
            )
            OpenLessSemanticButton(
                label = text("GitHub 登录暂不可用", "GitHub sign-in unavailable"),
                state = OpenLessComponentState(enabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AccountPageState.ACTION_SIGN_IN),
                onClick = { onIntent(AccountSettingsIntent.SignIn) },
            )
        }

        OpenLessListSection(header = text("云同步", "Cloud sync"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("同步状态", "Sync status"),
                subtitle = state.syncLabel,
                modifier = Modifier.testTag(AccountPageState.ROW_SYNC),
            )
            OpenLessSemanticButton(
                label = text("立即同步", "Sync now"),
                state = OpenLessComponentState(enabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AccountPageState.ACTION_SYNC),
                onClick = { onIntent(AccountSettingsIntent.SyncNow) },
            )
        }

        val canOpen = active && state.canOpenMigration
        OpenLessListSection(
            header = text("本地迁移", "Local migration"),
            footer = text("暂不支持导入或导出 .omb 迁移包。", "Importing and exporting .omb bundles is unavailable."),
        ) {
            OpenLessListActionRow(
                title = state.migrationLabel,
                subtitle = text("旧版 JSON 导入需另行确认", "Legacy JSON import requires confirmation"),
                rowId = AccountPageState.ROW_MIGRATION,
                modifier = Modifier.testTag(AccountPageState.ROW_MIGRATION),
                enabled = canOpen,
                chevron = canOpen,
                onClick = if (canOpen) ({ onIntent(AccountSettingsIntent.OpenMigration) }) else null,
            )
        }
    }
}
