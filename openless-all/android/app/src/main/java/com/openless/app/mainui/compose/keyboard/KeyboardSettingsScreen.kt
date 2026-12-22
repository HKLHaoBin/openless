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
import java.util.Locale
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
    val zh = Locale.getDefault().language.equals("zh", ignoreCase = true)
    fun text(zhText: String, enText: String): String = if (zh) zhText else enText
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(tokens.spacing.section),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        // Feedback and the primary retryable action sit at the top so a launch failure on a
        // long list stays reachable on small screens; the busy status is a polite live region
        // announcement instead of a second disabled action. The busy and failure copy name
        // the real entry (system portal, picker, or native settings page) from the stored
        // pending/failed action instead of a generic system-settings label.
        if (busy) {
            val (busyZh, busyEn) = actionLabel(state.keyboard.pendingAction)
            OpenLessActivityStatus(text("正在打开$busyZh…", "Opening $busyEn…"))
        }
        state.keyboard.launchError?.let { message ->
            val failedAction = state.keyboard.failedAction
            val failureEvent = state.keyboard.failureEvent
            val (errorZh, errorEn) = actionLabel(failedAction)
            // The accessible error text carries the failure event number so two consecutive
            // failures that settle to the same message and action still produce a distinct
            // semantics node: a screen reader announces the second failure instead of
            // skipping an unchanged live-region text. The plain subtitle keeps the original
            // message for sighted users.
            val failureAnnouncement = text("第 $failureEvent 次失败", "Failure $failureEvent")
            val accessibleError = if (failureEvent > 0L) {
                text("$message（$failureAnnouncement）", "$message ($failureAnnouncement)")
            } else {
                message
            }
            OpenLessListActionRow(
                title = text("${errorZh}打开失败", "Failed to open $errorEn"),
                subtitle = message,
                value = text("可重试", "Retryable"),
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
        // The global anti-repeat lock (`enabled = !busy`) stays on every row and this button
        // while any launch is in flight; the button's own busy indicator and busy copy are
        // scoped to its own action. When the pending action is the picker or the native
        // settings page, this system-settings button neither spins nor shows a generic
        // "opening system settings" busy label. The busy label names the real action through
        // the shared action-label helper, matching the busy announcement above.
        val mainButtonBusy = busy && state.keyboard.pendingAction == KeyboardSettingsIntent.OpenSystemSettings
        val (mainBusyZh, mainBusyEn) = actionLabel(KeyboardSettingsIntent.OpenSystemSettings)
        OpenLessSemanticButton(
            label = if (mainButtonBusy) text("正在打开$mainBusyZh…", "Opening $mainBusyEn…") else text("打开系统设置", "Open system settings"),
            state = OpenLessComponentState(enabled = !busy, busy = mainButtonBusy),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(KeyboardCapabilityState.ACTION_OPEN_SYSTEM_SETTINGS),
            onClick = { onIntent(KeyboardSettingsIntent.OpenSystemSettings) },
        )

        OpenLessListSection(header = text("添加 OpenLess 键盘", "Add OpenLess keyboard"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("启用键盘", "Enable keyboard"),
                subtitle = text("在系统输入法列表中允许 OpenLess", "Allow OpenLess in the system input method list"),
                value = state.keyboard.enabledLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_ENABLED),
                enabled = !busy,
            )
            OpenLessListActionRow(
                title = text("设为默认键盘", "Set as default keyboard"),
                subtitle = text("当前输入方法的独立状态，与是否启用分开", "Independent state of the current input method, separate from enabled"),
                value = state.keyboard.defaultLabel,
                modifier = Modifier.testTag(KeyboardCapabilityState.ROW_DEFAULT),
                enabled = !busy,
            )
        }

        OpenLessListSection(header = text("启用步骤", "Setup steps"), modifier = Modifier.fillMaxWidth()) {
            OpenLessListActionRow(
                title = text("第一步：启用键盘", "Step 1: Enable the keyboard"),
                subtitle = text("在系统输入法列表中允许 OpenLess", "Allow OpenLess in the system input method list"),
                enabled = !busy && !enabledAvailable,
                chevron = true,
                onClick = { onIntent(KeyboardSettingsIntent.OpenSystemSettings) },
            )
            OpenLessListActionRow(
                title = text("第二步：选择默认键盘", "Step 2: Select the default keyboard"),
                subtitle = text("在系统输入法选择器中将 OpenLess 选为当前输入方法", "Select OpenLess as the current input method in the system picker"),
                enabled = !busy && enabledAvailable && !defaultAvailable,
                chevron = true,
                modifier = Modifier.testTag(KeyboardCapabilityState.ACTION_CHOOSE_DEFAULT_KEYBOARD),
                onClick = { onIntent(KeyboardSettingsIntent.ChooseDefaultKeyboard) },
            )
            OpenLessListActionRow(
                title = text("第三步：返回应用", "Step 3: Return to the app"),
                subtitle = text("回到应用后自动重新查询启用与默认状态", "Enabled and default states are re-queried automatically after returning"),
                enabled = !busy,
            )
        }

        OpenLessListSection(header = text("打字设置", "Typing settings"), modifier = Modifier.fillMaxWidth()) {
            TypingPreferenceRow(
                title = text("按键震动", "Key vibration"),
                checked = state.typing.hapticEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_HAPTIC,
                readability = state.typing.hapticReadability,
                rowReadable = state.typing.hapticRowReadable,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = text("Google 云候选", "Google cloud candidates"),
                checked = state.typing.cloudPinyinEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_CLOUD_PINYIN,
                readability = state.typing.cloudPinyinReadability,
                rowReadable = state.typing.cloudPinyinRowReadable,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = text("公共词库更新", "Public dictionary updates"),
                checked = state.typing.publicDictionaryUpdates,
                state = state,
                tag = TypingPreferencesState.ROW_PUBLIC_DICTIONARY,
                readability = state.typing.publicDictionaryReadability,
                rowReadable = state.typing.publicDictionaryRowReadable,
                onIntent = onIntent,
            )
            TypingPreferenceRow(
                title = text("英文单词提示", "English word suggestions"),
                checked = state.typing.englishSuggestionsEnabled,
                state = state,
                tag = TypingPreferencesState.ROW_ENGLISH_SUGGESTIONS,
                readability = state.typing.englishSuggestionsReadability,
                rowReadable = state.typing.englishSuggestionsRowReadable,
                onIntent = onIntent,
            )
            OpenLessListActionRow(
                title = text("键盘详细设置", "Advanced keyboard settings"),
                subtitle = text("打开现有原生键盘设置页面，高度、震动、候选与词库偏好", "Open the native keyboard settings page for height, vibration, candidates and dictionary preferences"),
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
    readability: PreferenceFieldReadability,
    rowReadable: Boolean,
    onIntent: (KeyboardSettingsIntent) -> Unit,
) {
    val busy = state.keyboard.openingSystemSettings
    val zhHint = Locale.getDefault().language.equals("zh", ignoreCase = true)
    // Mirrored preferences are read-only on this destination: the row exposes the explicit
    // readable/unknown value and navigates to the native keyboard settings page for writes.
    // Each row judges its own readability: a partially readable store leaves a readable row
    // operable while missing/failed rows stay unknown instead of being disabled together.
    // There is no local switch callback; a tap on the row opens the native settings entry.
    OpenLessListActionRow(
        title = title,
        subtitle = if (rowReadable) null else if (zhHint) "偏好暂不可读，未使用默认值填充" else "Preferences unreadable; no defaults filled in",
        value = state.typing.switchLabel(checked, readability),
        enabled = rowReadable && !busy,
        modifier = Modifier.testTag(tag),
        onClick = if (rowReadable) {
            { onIntent(KeyboardSettingsIntent.OpenKeyboardSettings) }
        } else {
            null
        },
    )
}

/** Localized entry name for the busy/failure announcement; the stored action keeps the retry identity typed. */
private fun actionLabel(action: KeyboardSettingsIntent?): Pair<String, String> = when (action) {
    KeyboardSettingsIntent.OpenSystemSettings -> "系统设置" to "system settings"
    KeyboardSettingsIntent.ChooseDefaultKeyboard -> "输入法选择器" to "input method picker"
    KeyboardSettingsIntent.OpenKeyboardSettings -> "键盘设置页面" to "keyboard settings page"
    else -> "页面" to "page"
}
