package com.openless.app.mainui.compose.host

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.openless.app.mainui.compose.bridge.ConnectionState
import com.openless.app.mainui.compose.bridge.Issue14UiError
import com.openless.app.mainui.compose.bridge.LifecycleState
import com.openless.app.mainui.compose.bridge.MutationState
import com.openless.app.mainui.compose.designsystem.OpenLessActivityStatus
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

internal enum class HostConnectionNotice { CONNECTING, UNAVAILABLE, INCOMPATIBLE, UNCERTAIN, CLOSED }

// Never render a throwable, command name or raw bridge payload as product copy.
internal val ComposeHostState.connectionNotice: HostConnectionNotice?
    get() = when {
        recoveryClosed -> HostConnectionNotice.CLOSED
        hostError != null -> HostConnectionNotice.UNAVAILABLE
        bridge.connection == ConnectionState.CONNECTING -> HostConnectionNotice.CONNECTING
        bridge.error is Issue14UiError.ContractViolation -> HostConnectionNotice.INCOMPATIBLE
        bridge.error == Issue14UiError.MutationUncertain -> HostConnectionNotice.UNCERTAIN
        bridge.connection == ConnectionState.FAILED || bridge.error != null -> HostConnectionNotice.UNAVAILABLE
        else -> null
    }

internal val ComposeHostState.canRetryConnection: Boolean
    get() = when (connectionNotice) {
        // A recoverable failure in onStart has already stopped the adapter. Retry starts it again.
        HostConnectionNotice.UNAVAILABLE, HostConnectionNotice.UNCERTAIN -> hostError != null ||
            (bridge.lifecycle == LifecycleState.STARTED && bridge.mutation == MutationState.IDLE)
        else -> false
    }

@Composable
internal fun HostRecovery(
    state: ComposeHostState,
    onIntent: (ComposeHostIntent) -> Unit,
    languageTag: String? = null,
    enabled: Boolean = true,
) {
    val tokens = OpenLessTheme.tokens
    // Recovery notice and its retry/acknowledge buttons follow the preview language,
    // not the system Locale: an English system with a Chinese preview must not render
    // an English restore prompt on the history secondary page or after termination.
    val chinese = openlessIsChinese(languageTag)
    fun copy(zh: String, en: String): String = if (chinese) zh else en
    val notice = state.connectionNotice
    if (notice == HostConnectionNotice.CONNECTING) {
        OpenLessActivityStatus(copy("正在连接数据服务…", "Connecting to data service…"))
    } else if (notice != null) {
        val message = when (notice) {
            HostConnectionNotice.CLOSED -> copy("无法继续，请返回原界面。", "Can't continue here. Return to the original interface.")
            HostConnectionNotice.INCOMPATIBLE -> copy("当前服务不支持此操作。", "This service doesn't support the requested action.")
            HostConnectionNotice.UNCERTAIN -> copy("更改结果尚未确认，请重新连接后核对。", "Change not confirmed. Reconnect to check the result.")
            else -> copy("数据服务暂时不可用。", "Data service unavailable.")
        }
        OpenLessGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                BasicText(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = tokens.typography.body)
                if (state.canRetryConnection) {
                    OpenLessSemanticButton(
                        label = copy("重试连接", "Retry connection"),
                        state = OpenLessComponentState(enabled = enabled),
                        onClick = { onIntent(ComposeHostIntent.Retry) },
                    )
                }
            }
        }
    }
    state.migrationNotice?.let {
        OpenLessGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                BasicText(
                    copy(
                        "语音编辑正在迁移。不会读取、替换或写入外部文本。",
                        "Voice edit is being migrated. No external text will be read, replaced, or written.",
                    ),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = tokens.typography.body,
                )
                if (!state.recoveryClosed) {
                    OpenLessSemanticButton(
                        label = copy("知道了", "OK"),
                        state = OpenLessComponentState(enabled = enabled),
                        onClick = { onIntent(ComposeHostIntent.DismissMigrationNotice) },
                    )
                }
            }
        }
    }
}
