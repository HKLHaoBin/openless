package com.openless.app.mainui.compose.keyboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.openless.app.mainui.compose.designsystem.OpenLessActivityStatus
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessListActionRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

/**
 * #72 Compose destination shared by the Typing (`typingPrefs`) and Installation
 * (`installation`) entries. The Composable renders immutable typed state and emits
 * typed intents; capability queries, preference reads, system settings intents
 * and Activity launches are owned by the native host/port. No IME service, system
 * dialog, or platform selector lives here.
 */
@Composable
internal fun KeyboardSettingsScreen(
    state: KeyboardSettingsState,
    onIntent: (KeyboardSettingsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val busy = state.keyboard.openingSystemSettings
    val enabledAvailable = state.keyboard.enabled == AvailabilityState.Available
    val defaultAvailable = state.keyboard.default == AvailabilityState.Available
    val scroll = rememberScrollState()
    // Query the real enabled/default record and mirrored preferences whenever this destination
    // enters composition: both the shortcut entry and the settings row land here, and a fresh
    // composition after leaving and returning re-queries as well. The dispatch only emits a
    // typed Refresh intent; it never arms or consumes the host's pending portal-return flag,
    // so the foreground/focus return event is still consumed exactly once.
    LaunchedEffect(Unit) { onIntent(KeyboardSettingsIntent.Refresh) }
    // When a launch failure settles, bring the retained error and its retry row back to the
    // top of the viewport; the row also publishes a polite live region so the failure is
    // announced even when the user opened the failing entry from the bottom of the list.
    // The effect keys on the failure event number rather than the message: two consecutive
    // failures of the same entry settle to the same message, and an effect keyed on the
    // unchanged text would skip the second scroll and announcement pass.
    LaunchedEffect(state.keyboard.failureEvent) {
        if (state.keyboard.launchError != null) scroll.scrollTo(0)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(tokens.spacing.section),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        // Feedback and the primary retryable action sit at the top so a launch failure on a
        // long list stays reachable on small screens; the busy status is a polite live region
        // announcement instead of a second disabled action.
        if (busy) {
            OpenLessActivityStatus("正在打开系统设置…")
        }
        state.keyboard.launchError?.let { message ->
            val failedAction = state.keyboard.failedAction
            val failureEvent = state.keyboard.failureEvent
            // The accessible error text carries the failure event number so two consecutive
            // failures that settle to the same message and action still produce a distinct
            // semantics node: a screen reader announces the second failure instead of
            // skipping an unchanged live-region text. The plain subtitle keeps the original
            // message for sighted users.
            val accessibleError = if (failureEvent > 0L) {
                "$message（第 $failureEvent 次失败）"
            } else {
                message
            }
            OpenLessListActionRow(
                title = "系统设置打开失败",
                subtitle = message,
                value = "可重试",
                enabled = !busy,
                chevron = true,
                modifier = Modifier.testTag(KeyboardCapabilityState.ERROR_LAUNCH_FAILED),
                semanticsModifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    error(accessibleError)
                },
                onClick = failedAction?.let { action -> { onIntent(action) } },
            )
        }
        OpenLessSemanticButton(
            label = if (busy) "正在打开系统设置…" else "打开系统设置",
            state = OpenLessComponentState(enabled = !busy, busy = busy),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KeyboardCapabilityState.ACTION_OPEN_SYSTEM_SETTINGS),
            onClick = { onIntent(KeyboardSettingsIntent.OpenSystemSettings) },
        )

        OpenLessListSection(header = "添加 OpenLess 键盘", modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = "启用键盘",
                subtitle = "在系统输入法列表中允许 OpenLess",
                value = state.keyboard.enabledLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_ENABLED),
                enabled = !busy,
            )
            OpenLessListActionRow(
                title = "设为默认键盘",
                subtitle = "当前输入方法的独立状态，与是否启用分开",
                value = state.keyboard.defaultLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_DEFAULT),
                enabled = !busy,
            )
        }

        OpenLessListSection(header = "启用步骤", modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = "第一步：启用键盘",
                subtitle = "在系统输入法列表中允许 OpenLess",
                enabled = !busy && !enabledAvailable,
                chevron = true,
                onClick = { onIntent(KeyboardSettingsIntent.OpenSystemSettings) },
            )
            OpenLessListActionRow(
                title = "第二步：选择默认键盘",
                subtitle = "在系统输入法选择器中将 OpenLess 选为当前输入方法",
                enabled = !busy && enabledAvailable && !defaultAvailable,
                chevron = true,
                modifier = Modifier.testTag(KeyboardCapabilityState.ACTION_CHOOSE_DEFAULT_KEYBOARD),
                onClick = { onIntent(KeyboardSettingsIntent.ChooseDefaultKeyboard) },
            )
            OpenLessListActionRow(
                title = "第三步：返回应用",
                subtitle = "回到应用后自动重新查询启用与默认状态",
                enabled = !busy,
            )
        }

        OpenLessListSection(header = "打字设置", modifier = Modifier.fillMaxWidth()) {
            TypingPreferenceRow(
                title = "按键震动",
                checked = state.typing.hapticEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_HAPTIC,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = "Google 云候选",
                checked = state.typing.cloudPinyinEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_CLOUD_PINYIN,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = "公共词库更新",
                checked = state.typing.publicDictionaryUpdates,
                state = state,
                tag = TypingPreferencesState.ROW_PUBLIC_DICTIONARY,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = "英文单词提示",
                checked = state.typing.englishSuggestionsEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_ENGLISH_SUGGESTIONS,
                onIntent = onIntent,
            )
            OpenLessListActionRow(
                title = "键盘详细设置",
                subtitle = "打开现有原生键盘设置页面，高度、震动、候选与词库偏好",
                enabled = !busy,
                chevron = true,
                modifier = Modifier.testTag(KeyboardCapabilityState.ACTION_OPEN_KEYBOARD_SETTINGS),
                onClick = { onIntent(KeyboardSettingsIntent.OpenKeyboardSettings) },
            )
        }
    }
}

@Composable
private fun TypingPreferenceRow(
    title: String,
    checked: Boolean,
    state: KeyboardSettingsState,
    tag: String,
    onIntent: (KeyboardSettingsIntent) -> Unit,
) {
    val busy = state.keyboard.openingSystemSettings
    // Mirrored preferences are read-only on this destination: the row exposes the explicit
    // readable/unknown value and navigates to the native keyboard settings page for writes.
    // There is no local switch callback; a tap on the row opens the native settings entry.
    OpenLessListActionRow(
        title = title,
        subtitle = if (state.typing.readable) null else "偏好暂不可读，未使用默认值填充",
        value = state.typing.switchLabel(checked),
        enabled = state.typing.readable && !busy,
        modifier = Modifier.testTag(tag),
        onClick = if (state.typing.readable) {
            { onIntent(KeyboardSettingsIntent.OpenKeyboardSettings) }
        } else {
            null
        },
    )
}
