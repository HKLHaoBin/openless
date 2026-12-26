package com.openless.app.mainui.compose.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

/**
 * #71 Compose destination for the account, sync and migration entries. The
 * Composable renders immutable typed state and emits typed intents; capability
 * queries, session establishment, sync service calls and migration bundle
 * handling are owned by the native host/port. No IME service, system dialog,
 * backend session or migration commit lives here.
 *
 * Sign-in and sync are fail-closed: their actions expose a retained blocked
 * message and never transition to a signed-in or synced success state. The
 * migration row points to the existing native Activity; this screen does not
 * perform SAF export/import, password handling, preview or conflict resolution.
 */
@Composable
internal fun AccountSettingsScreen(
    state: AccountPageState,
    onIntent: (AccountSettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
    languageTag: String? = null,
) {
    val tokens = OpenLessTheme.tokens
    val chinese = openlessIsChinese(languageTag)
    fun text(zhText: String, enText: String): String = if (chinese) zhText else enText
    val scroll = rememberScrollState()
    // The blocked feedback row and its Retry button sit at the top of the shared scroll column; on
    // small screens or large font sizes the migration entry at the bottom is tapped first, so after
    // a failure the feedback would remain off-screen. A BringIntoViewRequester attached to the
    // feedback block explicitly scrolls both the message row and the Retry control into the visible
    // viewport whenever the feedback appears or the failure attempt advances; focus is requested
    // as an additional a11y affordance, but the requester (not focus alone) performs the scroll.
    // Both requesters are remembered across recompositions: recreating them mid-scroll would leave
    // the in-flight focus request bound to a detached node, so the Retry control stays focusable
    // after a recomposition while the scroll is suspended. The focus requester binds to the Retry
    // button itself (not the sibling error/description row), so after the migration-failure scroll
    // the keyboard can hand focus directly to the retry action on first and repeated failures,
    // including a recomposition while the scroll is in flight.
    val feedbackRequester = remember { BringIntoViewRequester() }
    val blockedFocus = remember { FocusRequester() }
    LaunchedEffect(state.failedAction, state.failureSequence) {
        if (state.blockedMessage != null) {
            feedbackRequester.bringIntoView()
            blockedFocus.requestFocus()
        }
    }
    // Query the capability records whenever this destination enters composition.
    // The port ships no auth/sync seam, so the returned records stay Unknown/
    // unavailable; the dispatch only emits a typed Refresh intent.
    LaunchedEffect(Unit) { onIntent(AccountSettingsIntent.Refresh) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(tokens.spacing.section),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        state.blockedMessage?.let { message ->
            Column(
                modifier = Modifier
                    .bringIntoViewRequester(feedbackRequester)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                OpenLessListActionRow(
                    title = text("操作暂不可用", "Action unavailable"),
                    subtitle = message,
                    rowId = AccountPageState.ERROR_BLOCKED,
                    enabled = true,
                    modifier = Modifier
                        .testTag(AccountPageState.ERROR_BLOCKED),
                    semanticsModifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        error(message)
                    },
                )
                OpenLessSemanticButton(
                    label = text("重试", "Retry"),
                    state = OpenLessComponentState(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(blockedFocus)
                        .testTag(AccountPageState.ACTION_RETRY),
                    onClick = { onIntent(AccountSettingsIntent.Retry) },
                )
            }
        }

        OpenLessListSection(header = text("账户", "Account"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("登录状态", "Sign-in status"),
                subtitle = text("当前 Compose 候选没有后端会话，无法建立账户身份", "The Compose candidate has no backend session; an account identity cannot be established"),
                value = state.authLabel,
                modifier = Modifier.testTag(AccountPageState.ROW_ACCOUNT),
                enabled = false,
            )
            OpenLessSemanticButton(
                label = if (chinese) "登录（暂不可用）" else "Sign in (unavailable)",
                state = OpenLessComponentState(enabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AccountPageState.ACTION_SIGN_IN),
                onClick = { onIntent(AccountSettingsIntent.SignIn) },
            )
        }

        OpenLessListSection(header = text("同步", "Sync"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("同步状态", "Sync status"),
                subtitle = text("未连接同步服务，行状态保持不可用，不展示已同步", "No sync service is connected; the row stays unavailable instead of showing a synced state"),
                value = state.syncLabel,
                modifier = Modifier.testTag(AccountPageState.ROW_SYNC),
                enabled = false,
            )
            OpenLessSemanticButton(
                label = if (chinese) "立即同步（暂不可用）" else "Sync now (unavailable)",
                state = OpenLessComponentState(enabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AccountPageState.ACTION_SYNC),
                onClick = { onIntent(AccountSettingsIntent.SyncNow) },
            )
        }

        OpenLessListSection(header = text("本地配置迁移", "Local configuration migration"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("迁移入口", "Migration entry"),
                subtitle = text("导出/导入由原生迁移页面完成；密码、预览与冲突解决不在此页面处理", "Export and import run on the native migration page; passwords, preview and conflict resolution are not handled here"),
                value = state.migrationLabel,
                modifier = Modifier.testTag(AccountPageState.ROW_MIGRATION),
                enabled = true,
                chevron = true,
                onClick = { onIntent(AccountSettingsIntent.OpenMigration) },
            )
        }
    }
}
