package com.openless.app.mainui.compose.keyboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.mochi.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.mochi.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.mochi.OpenLessSwitch

/**
 * #72 Compose destination shared by the Typing (`typingPrefs`) and Installation
 * (`installation`) entries. The Composable renders immutable typed state and emits
 * typed intents; capability queries and system settings intents are owned by the
 * native host/port. No IME service, system dialog, or platform selector lives here.
 */
@Composable
internal fun KeyboardSettingsScreen(
    state: KeyboardSettingsState,
    onIntent: (KeyboardSettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(tokens.spacing.section),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        OpenLessListSection(header = "添加 OpenLess 键盘", modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = "启用键盘",
                subtitle = "在系统输入法列表中允许 OpenLess",
                value = state.keyboard.enabledLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_ENABLED),
                enabled = !state.keyboard.openingSystemSettings,
            )
            OpenLessListActionRow(
                title = "设为默认键盘",
                subtitle = "当前输入方法的独立状态，与是否启用分开",
                value = state.keyboard.defaultLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_DEFAULT),
                enabled = !state.keyboard.openingSystemSettings,
            )
        }

        OpenLessListSection(header = "打字设置", modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = "默认布局",
                value = state.typing.defaultLayout.ifBlank { "尚未配置" },
                enabled = false,
            )
            OpenLessListActionRow(
                title = "自动学习",
                subtitle = "词库偏好存储随专用原生设置项落地",
                trailing = {
                    OpenLessSwitch(
                        checked = state.typing.autoLearn,
                        enabled = false,
                        onCheckedChange = { /* Typing preference store lands with the dedicated native settings issue. */ },
                    )
                },
            )
            OpenLessListActionRow(
                title = "词库同步",
                subtitle = "同步存储随专用原生设置项落地",
                trailing = {
                    OpenLessSwitch(
                        checked = state.typing.syncDictionary,
                        enabled = false,
                        onCheckedChange = { /* Dictionary sync store lands with the dedicated native settings issue. */ },
                    )
                },
            )
        }

        OpenLessSemanticButton(
            label = if (state.keyboard.openingSystemSettings) "正在打开系统设置…" else "打开系统设置",
            state = OpenLessComponentState(enabled = !state.keyboard.openingSystemSettings, busy = state.keyboard.openingSystemSettings),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KeyboardCapabilityState.ACTION_OPEN_SYSTEM_SETTINGS),
            onClick = { onIntent(KeyboardSettingsIntent.OpenSystemSettings) },
        )
    }
}
