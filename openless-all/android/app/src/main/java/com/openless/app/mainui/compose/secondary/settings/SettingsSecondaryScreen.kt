package com.openless.app.mainui.compose.secondary.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import com.openless.app.mainui.compose.designsystem.OpenLessActionSheet
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.DestructivePrompt
import com.openless.app.mainui.compose.designsystem.OpenLessFixedGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSegmentedControl
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSlider
import com.openless.app.mainui.compose.designsystem.OpenLessStepSlider
import com.openless.app.mainui.compose.designsystem.OpenLessSwitch
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import kotlin.math.roundToInt

@Composable
fun SettingsSecondaryScreen(
    state: SettingsSecondaryUiState,
    group: SettingsSecondarySectionGroup,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val boundedQuery = settingsSecondaryBoundedQuery(query)
    val normalizedQuery = settingsSecondaryNormalizedQuery(query)
    // The stable group identity anchors the opened section only while the query is
    // empty; once a query is present every section converges on an actual keyword
    // match. Clearing the query drops back to the empty-query anchor.
    val queryIsBlank = normalizedQuery.isBlank()
    val voiceMatches = queryIsBlank && group == SettingsSecondarySectionGroup.VOICE ||
        settingsSecondarySectionMatches(
        normalizedQuery,
        listOf(
            "voice",
            "engine",
            "model",
            "check model",
            "checking model",
            "retry model check",
            "model ready",
            "model unavailable",
            "microphone",
            "microphone permission",
            "capture",
            "capture method",
            "hold to speak",
            "tap to toggle",
            "automatic",
            "system",
            "system voice",
            "dictus",
            "dictusengine",
            "whisper",
        ),
    )
    val keyboardMatches = queryIsBlank && group == SettingsSecondarySectionGroup.KEYBOARD ||
        settingsSecondarySectionMatches(
        normalizedQuery,
        listOf(
            "keyboard", "height", "position", "vibration", "haptic", "volume", "sound",
            "key sound", "dictus", "reset", "top bar", "bottom right",
            // Stable entry locators for Typing and Installation join the existing English
            // keywords: the seed query is locale-independent, so the shared section stays visible
            // under both zh and en without changing the provider search contract.
            "typing", "installation",
            // Visible Chinese control names for this section, matching the localized row titles;
            // the English control names above cover the English search side.
            "键盘", "键盘高度", "震动", "按键音", "音量", "重置", "语音按键位置",
        ) +
            settingsSecondaryNormalizedQuery(VOICE_BUTTON_POSITION_LABEL) +
            settingsSecondaryNormalizedQuery(VOICE_BUTTON_POSITION_LABEL_ZH) +
            DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
            DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) } +
            DictusHapticLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
            DictusHapticLevel.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) } +
            DictusVolumeLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
            DictusVolumeLevel.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) },
    )
    val developerMatches = queryIsBlank && group == SettingsSecondarySectionGroup.DEVELOPER ||
        settingsSecondarySectionMatches(
        normalizedQuery,
        listOf("developer", "pipeline", "traditional", "multimodal", "provider", "add"),
    )
    // Search only narrows which rows are listed; it must not change a provider's configured
    // record. An active search with no match is a separate empty state from an unconfigured list,
    // so the section keeps the original provider records for configured status while the visible
    // subset drives row rendering.
    val searchActive = !normalizedQuery.isBlank()
    val visibleProviders = if (searchActive) {
        state.providers.filter { settingsSecondaryProviderMatches(it.name, normalizedQuery) }
    } else {
        state.providers
    }
    // #69 destructive delete confirmation stages a provider id locally; the typed reducer still owns
    // the removal and the #52 OpenLessActionSheet surface renders the confirm/cancel actions.
    var deletionConfirmId by remember { mutableStateOf<String?>(null) }
    val deletionTarget = deletionConfirmId?.let { id -> state.providers.firstOrNull { it.id == id } }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.canvas)
            .testTag(SettingsSecondarySemantics.ROOT),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(tokens.spacing.page)
                .onPreviewKeyEvent { state.isOverlayOpen }
                .semantics(mergeDescendants = true) {
                    if (state.isOverlayOpen) invisibleToUser()
                },
        ) {
            BasicText(if (chinese) "设置" else "Settings", style = tokens.typography.largeTitle)
            OpenLessSearchField(
                query = boundedQuery,
                onQueryChange = {
                    if (!state.isOverlayOpen) onQueryChange(it.takeCodePoints(SETTINGS_SECONDARY_MAX_QUERY_CODE_POINTS))
                },
                placeholder = if (chinese) "搜索设置" else "Search settings",
                contentDescription = if (chinese) "搜索设置" else "Search settings",
                modifier = Modifier.padding(vertical = tokens.spacing.card),
                enabled = !state.isOverlayOpen,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState(), enabled = !state.isOverlayOpen),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
            ) {
                if (voiceMatches) VoiceSettingsSection(state, onIntent, chinese)
                if (keyboardMatches) KeyboardSettingsSection(state, onIntent)
                if (developerMatches || visibleProviders.isNotEmpty()) {
                    DeveloperSettingsSection(
                        state,
                        visibleProviders,
                        onIntent,
                        chinese,
                        searchActive,
                        onRequestDelete = { deletionConfirmId = it },
                    )
                }
            }
            Spacer(Modifier.height(tokens.spacing.dockClearance))
        }
        state.toast?.let { message ->
            SettingsToast(
                message = settingsSecondaryToastMessage(message, chinese),
                chinese = chinese,
                canUndo = state.lastDeletedProvider != null,
                onDismiss = { onIntent(SettingsSecondaryIntent.DismissToast) },
                onUndo = { onIntent(SettingsSecondaryIntent.UndoDeleteProvider) },
            )
        }
        when (val overlay = state.overlay) {
            SettingsSecondaryOverlay.None -> Unit
            SettingsSecondaryOverlay.CaptureMethodPortal -> CaptureMethodPortal(state.voice.captureMethod, onIntent, chinese)
            is SettingsSecondaryOverlay.ProviderPickerPortal -> ProviderPickerPortal(overlay.draft, onIntent, chinese)
            is SettingsSecondaryOverlay.ProviderConfiguration -> ProviderConfigurationSheet(
                draft = overlay.draft,
                validationPending = state.pendingCredentialValidation != null,
                onIntent = onIntent,
                chinese = chinese,
            )
        }
        OpenLessActionSheet(
            prompt = deletionTarget?.let { provider ->
                DestructivePrompt(
                    title = if (chinese) "删除提供商 ${provider.name}？" else "Delete provider ${provider.name}?",
                    confirm = if (chinese) "删除" else "Delete",
                    cancel = if (chinese) "取消" else "Cancel",
                    busy = false,
                )
            },
            onConfirm = {
                deletionConfirmId?.let { onIntent(SettingsSecondaryIntent.DeleteProvider(it)) }
                deletionConfirmId = null
            },
            onCancel = { deletionConfirmId = null },
        )
    }
}

@Composable
private fun VoiceSettingsSection(
    state: SettingsSecondaryUiState,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    SettingsSecondarySection(if (chinese) "语音" else "Voice", SettingsSecondarySemantics.VOICE_SECTION) {
        BasicText(if (chinese) "语音引擎" else "Voice engine", style = tokens.typography.subhead)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
            VoiceEngine.entries.forEach { engine ->
                OpenLessSemanticButton(
                    label = engine.localizedLabel(chinese),
                    state = OpenLessComponentState(
                        enabled = !state.isOverlayOpen,
                        selected = state.voice.engine == engine,
                        contentDescription = if (chinese) {
                            "语音引擎：${engine.localizedLabel(chinese)}"
                        } else {
                            "Voice engine: ${engine.label}"
                        },
                    ),
                    modifier = Modifier.weight(1f).testTag("${SettingsSecondarySemantics.ENGINE}.${engine.stableId}"),
                    onClick = { onIntent(SettingsSecondaryIntent.SelectVoiceEngine(engine)) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            OpenLessSemanticButton(
                label = when {
                    state.voice.model.checking -> if (chinese) "正在检查模型…" else "Checking model…"
                    state.voice.model.retryableFailure -> if (chinese) "重试模型检查" else "Retry model check"
                    state.voice.model.available -> if (chinese) "模型就绪" else "Model ready"
                    state.voice.model.checked -> if (chinese) "模型不可用" else "Model unavailable"
                    else -> if (chinese) "检查模型" else "Check model"
                },
                state = OpenLessComponentState(
                    enabled = !state.isOverlayOpen,
                    busy = state.voice.model.checking,
                    contentDescription = if (state.voice.model.retryableFailure) {
                        if (chinese) "重试模型检查" else "Retry model check"
                    } else {
                        if (chinese) "检查语音模型" else "Check voice model"
                    },
                    stateDescription = state.voice.model.message,
                ),
                modifier = Modifier.testTag(SettingsSecondarySemantics.MODEL_CHECK),
                onClick = { onIntent(SettingsSecondaryIntent.CheckVoiceModel) },
            )
            OpenLessSemanticButton(
                label = if (chinese) "麦克风权限" else "Microphone permission",
                state = OpenLessComponentState(
                    enabled = !state.isOverlayOpen,
                    contentDescription = if (chinese) "请求麦克风权限" else "Request microphone permission",
                ),
                modifier = Modifier.testTag(SettingsSecondarySemantics.MICROPHONE_PERMISSION),
                onClick = { onIntent(SettingsSecondaryIntent.RequestMicrophonePermission) },
            )
        }
        OpenLessSemanticButton(
            label = if (chinese) {
                "采集：${state.voice.captureMethod.localizedLabel(chinese)}"
            } else {
                "Capture: ${state.voice.captureMethod.label}"
            },
            state = OpenLessComponentState(
                enabled = !state.isOverlayOpen,
                contentDescription = if (chinese) "采集方式" else "Capture method",
            ),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.CAPTURE_METHOD),
            onClick = { onIntent(SettingsSecondaryIntent.OpenCaptureMethodPortal) },
        )
    }
}

@Composable
private fun KeyboardSettingsSection(
    state: SettingsSecondaryUiState,
    onIntent: (SettingsSecondaryIntent) -> Unit,
) {
    val enabled = !state.isOverlayOpen
    val copy = SettingsSecondaryCopy(settingsSecondaryChinese())
    SettingsSecondarySection(copy.keyboardTitle, SettingsSecondarySemantics.KEYBOARD_SECTION) {
        DictusKeyboardPreview(state.keyboard, Modifier.testTag(SettingsSecondarySemantics.DICTUS_PREVIEW))
        VoicePositionRow(state.keyboard.voiceButtonPosition, copy, enabled) {
            onIntent(SettingsSecondaryIntent.SetVoiceButtonPosition(it))
        }
        KeyboardHeightRow(state.keyboard.heightPercent, copy, enabled) { percent ->
            onIntent(SettingsSecondaryIntent.SetKeyboardHeight(percent))
        }
        FeedbackTierRow(
            label = copy.vibrationTitle,
            tag = SettingsSecondarySemantics.VIBRATION,
            description = copy.vibrationDescription,
            count = DictusHapticLevel.entries.size,
            selectedStep = state.keyboard.vibration.step,
            selectedLabel = state.keyboard.vibration.displayLabel(copy.chinese),
            tierLabels = DictusHapticLevel.entries.map { it.displayLabel(copy.chinese) },
            accessibilityPrefix = copy.vibrationTitle,
            enabled = enabled,
        ) { step -> onIntent(SettingsSecondaryIntent.SetVibration(DictusHapticLevel.entries[step])) }
        KeySoundRow(
            soundOn = state.keyboard.soundOn,
            volume = state.keyboard.volume,
            copy = copy,
            enabled = enabled,
            onSoundOn = { onIntent(SettingsSecondaryIntent.SetSoundOn(it)) },
            onVolume = { step -> onIntent(SettingsSecondaryIntent.SetVolume(DictusVolumeLevel.entries[step])) },
        )
        OpenLessSemanticButton(
            label = copy.resetKeyboard,
            state = OpenLessComponentState(
                enabled = enabled,
                contentDescription = copy.resetKeyboardDescription,
            ),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.KEYBOARD_RESET),
            onClick = { onIntent(SettingsSecondaryIntent.ResetKeyboard) },
        )
    }
}

/** Pinned fork accent used by the wireframe's DictusEngine microphone key (#3D7EFF). */
private val DictusMicrophoneBlue = Color(0xFF3D7EFF)

/**
 * Non-interactive settings preview for DictusEngine. It renders the real QWERTY key layout, the
 * mode capsule and the microphone placement, but holds no input connection and is not applied to
 * the installed IME. Key row height follows the height percentage; the microphone switches
 * between the top bar and the keyboard's bottom-right key area.
 */
@Composable
private fun DictusKeyboardPreview(state: KeyboardSettingsState, modifier: Modifier = Modifier) {
    val tokens = OpenLessTheme.tokens
    val rowHeight = KeyboardHeight.previewRowHeightDp(state.heightPercent).dp
    val micInTopBar = state.voiceButtonPosition == DictusVoiceButtonPosition.TOP_BAR
    val previewCopy = SettingsSecondaryCopy(settingsSecondaryChinese())
    OpenLessGlassSurface(
        modifier = modifier.fillMaxWidth().semantics {
            contentDescription = previewCopy.previewDescription
        },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(tokens.spacing.card),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModeCapsule(KEYBOARD_PREVIEW_MODE_LABEL, previewCopy.chinese)
                if (micInTopBar) RoundMicrophoneHalo() else HideCollapsePill()
            }
            PreviewKeyRow(rowHeight) { "qwertyuiop".forEach { KeyCap(it.toString(), rowHeight) } }
            PreviewKeyRow(rowHeight, indented = true) { "asdfghjkl".forEach { KeyCap(it.toString(), rowHeight) } }
            PreviewKeyRow(rowHeight) {
                AuxiliaryCap("⇧", weight = 1.1f, rowHeight = rowHeight)
                "zxcvbnm".forEach { KeyCap(it.toString(), rowHeight) }
                AuxiliaryCap("⌫", weight = 1.1f, rowHeight = rowHeight)
            }
            PreviewKeyRow(rowHeight) {
                AuxiliaryCap("123", weight = 1.18f, rowHeight = rowHeight)
                GlobeKeyCap(weight = 1.05f, rowHeight = rowHeight)
                AuxiliaryCap("中", weight = 1.1f, rowHeight = rowHeight)
                // Space and return weights follow the microphone placement per the wireframe:
                // top-bar mic keeps 4.45 / 2.2; bottom-right mic switches to 3.5 / 1.95.
                AuxiliaryCap("空格", weight = if (micInTopBar) 4.45f else 3.5f, rowHeight = rowHeight)
                if (!micInTopBar) MicrophoneKeyCap(weight = 1.35f, rowHeight = rowHeight)
                AuxiliaryCap("换行", weight = if (micInTopBar) 2.2f else 1.95f, rowHeight = rowHeight)
            }
        }
    }
}

/**
 * Default input-mode label for the non-interactive preview. The preview has no active style-pack
 * connection, so it falls back to the wireframe default 口语精简; this label describes the preview
 * only and is not applied to the installed IME.
 */
private const val KEYBOARD_PREVIEW_MODE_LABEL = "口语精简"

/**
 * Interface-language detection for the settings seam; stable semantic IDs (testTags) never
 * translate. The locale is read inside a @Composable scope and passed in as a plain Boolean so
 * this helper never touches `LocalConfiguration` from an ordinary function.
 */
@Composable
private fun settingsSecondaryChinese(): Boolean =
    LocalConfiguration.current.locales[0]?.language == "zh"

/**
 * Product-facing keyboard-section copy. Visible labels, search keywords and read-screen names
 * follow the active interface language; enum `stableId` values and testTags stay unchanged.
 */
private data class SettingsSecondaryCopy(val chinese: Boolean) {
    val keyboardTitle: String = text("键盘", "Keyboard")
    val heightTitle: String = text("键盘高度", "Keyboard height")
    val heightReset: String = text("重置", "Reset")
    val heightResetDescription: String = text("将键盘高度重置为 100%", "Reset keyboard height to 100 percent")
    val heightSliderDescription: String = text("键盘高度滑块", "Keyboard height slider")
    val vibrationTitle: String = text("震动", "Vibration")
    val vibrationDescription: String = text("震动强度滑块", "Vibration strength slider")
    val keySoundTitle: String = text("按键音", "Key sound")
    val keySoundSwitchDescription: String = text("按键音开关", "Key sound switch")
    val volumeTitle: String = text("音量", "Volume")
    val volumeDescription: String = text("按键音音量滑块", "Key sound volume slider")
    val resetKeyboard: String = text("重置键盘", "Reset keyboard")
    val resetKeyboardDescription: String = text(
        "重置全部键盘设置：高度、麦克风位置、震动和音量",
        "Reset all keyboard settings: height, microphone position, vibration and sound volume",
    )
    val previewDescription: String = text(
        "DictusEngine 键盘预览；非交互，未应用到输入法",
        "DictusEngine keyboard preview; non-interactive, not applied to the input method",
    )

    private fun text(zh: String, en: String): String = if (chinese) zh else en
}

@Composable
private fun ModeCapsule(modeLabel: String = KEYBOARD_PREVIEW_MODE_LABEL, chinese: Boolean = false) {
    val tokens = OpenLessTheme.tokens
    val modePrefix = if (chinese) "键盘模式" else "Keyboard mode"
    Row(
        Modifier
            .height(31.dp)
            .background(tokens.colors.surfaceMuted, tokens.shapes.pill)
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = "$modePrefix: $modeLabel" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OpenLessFixedGlyph("sparkles", 12.dp, tokens.colors.contentPrimary)
        BasicText(modeLabel, style = tokens.typography.footnote)
        OpenLessFixedGlyph("chevron-down", 10.dp, tokens.colors.contentSecondary)
    }
}

/** Top-bar microphone double ring: blue bordered halo around the filled blue mic ring. */
@Composable
private fun RoundMicrophoneHalo() {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier
            .size(56.dp, 39.dp)
            .background(tokens.colors.surfaceElevated, CircleShape)
            .border(1.5.dp, DictusMicrophoneBlue.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(47.dp, 31.dp)
                .background(DictusMicrophoneBlue, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            OpenLessFixedGlyph("mic", 15.dp, tokens.colors.onAccent)
        }
    }
}

/** Top-bar collapse key shown when the microphone sits in the bottom-right key area. */
@Composable
private fun HideCollapsePill() {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier
            .size(31.dp)
            .background(tokens.colors.surfaceElevated, CircleShape)
            .border(0.5.dp, tokens.colors.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        OpenLessFixedGlyph("panel-bottom-close", 14.dp, tokens.colors.contentSecondary)
    }
}

@Composable
private fun PreviewKeyRow(rowHeight: androidx.compose.ui.unit.Dp, indented: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (indented) Spacer(Modifier.weight(0.5f))
        content()
        if (indented) Spacer(Modifier.weight(0.5f))
    }
}

@Composable
private fun RowScope.KeyCap(letter: String, rowHeight: androidx.compose.ui.unit.Dp) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier
            .weight(1f)
            .height(rowHeight)
            .background(tokens.colors.surfaceMuted, tokens.shapes.control),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(letter, style = tokens.typography.body)
    }
}

@Composable
private fun RowScope.AuxiliaryCap(label: String, weight: Float, rowHeight: androidx.compose.ui.unit.Dp) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.weight(weight).height(rowHeight).background(tokens.colors.surfaceMuted, tokens.shapes.control),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = tokens.typography.footnote)
    }
}

/** Language/globe keycap for the preview auxiliary row; mirrors the wireframe full-size globe glyph. */
@Composable
private fun RowScope.GlobeKeyCap(weight: Float, rowHeight: androidx.compose.ui.unit.Dp) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.weight(weight).height(rowHeight).background(tokens.colors.surfaceMuted, tokens.shapes.control),
        contentAlignment = Alignment.Center,
    ) {
        OpenLessFixedGlyph("globe", 15.dp, tokens.colors.contentPrimary)
    }
}

@Composable
private fun RowScope.MicrophoneKeyCap(weight: Float, rowHeight: androidx.compose.ui.unit.Dp) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.weight(weight).height(rowHeight).background(DictusMicrophoneBlue, tokens.shapes.control),
        contentAlignment = Alignment.Center,
    ) {
        OpenLessFixedGlyph("mic", 15.dp, tokens.colors.onAccent)
    }
}

@Composable
private fun VoicePositionRow(
    value: DictusVoiceButtonPosition,
    copy: SettingsSecondaryCopy,
    enabled: Boolean,
    onSelected: (DictusVoiceButtonPosition) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    // Page-level dedup guard for the pinned segmented control. The guard rejects a callback for
    // the already-selected position and locks the accepted index across the press/release cycle,
    // so a repeated same-position callback does not change the preview or save again. It does not
    // establish a reliable cancel contract: cross-segment press, drag past the split, and
    // cancelled synthetic-release signals remain deferred until the pinned control exposes one.
    // This row adds no second gesture layer and does not modify the pinned component library.
    val acceptedIndex = remember(value) { mutableIntStateOf(DictusVoiceButtonPosition.entries.indexOf(value)) }
    val labels = DictusVoiceButtonPosition.entries.map { it.displayLabel(copy.chinese) }
    val commitPosition: (Int) -> Unit = keyboardSelect@{ index ->
        val target = DictusVoiceButtonPosition.entries.getOrNull(index) ?: return@keyboardSelect
        if (target == value || index == acceptedIndex.value) return@keyboardSelect
        acceptedIndex.value = index
        onSelected(target)
    }
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.VOICE_BUTTON_POSITION),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(
            if (copy.chinese) VOICE_BUTTON_POSITION_LABEL_ZH else VOICE_BUTTON_POSITION_LABEL,
            style = tokens.typography.body,
        )
        Box(Modifier.fillMaxWidth()) {
            OpenLessSegmentedControl(
                selectedIndex = acceptedIndex.value,
                labels = labels,
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                onSelect = onSelect@{ index ->
                    val target = DictusVoiceButtonPosition.entries.getOrNull(index) ?: return@onSelect
                    // Dedup only: commit a segment that differs from both the current selection and the
                    // last accepted index, and lock the accepted index across the cycle so a repeated
                    // callback for the committed segment does not re-emit. Reliable cancellation of
                    // cross-segment presses, split-crossing drags, or cancelled synthetic releases is
                    // deferred to the component cancel contract; this guard does not claim to reject
                    // those signals. No second pointer/gesture layer is added and the pinned component
                    // library is untouched.
                    if (target == value || index == acceptedIndex.value) return@onSelect
                    acceptedIndex.value = index
                    onSelected(target)
                },
            )
            Row(Modifier.matchParentSize().selectableGroup()) {
                DictusVoiceButtonPosition.entries.forEachIndexed { index, entry ->
                    var focused by remember { mutableStateOf(false) }
                    var armed by remember(enabled) { mutableStateOf<Key?>(null) }
                    val outline = if (focused) tokens.colors.focusIndicator else Color.Transparent
                    Spacer(
                        Modifier.weight(1f).fillMaxHeight()
                            .border(2.dp, outline, tokens.shapes.control)
                            .semantics {
                                role = Role.Tab
                                contentDescription = entry.displayLabel(copy.chinese)
                                selected = index == acceptedIndex.value
                                if (!enabled) disabled()
                                onClick {
                                    if (enabled) commitPosition(index)
                                    true
                                }
                            }
                            .onFocusChanged {
                                focused = it.isFocused
                                if (!focused) armed = null
                            }
                            .onKeyEvent { event ->
                                if (!enabled || !focused) return@onKeyEvent false
                                when (event.key) {
                                    Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                            armed = event.key
                                        }
                                        if (event.type == KeyEventType.KeyUp && armed == event.key) {
                                            armed = null
                                            if (!event.nativeKeyEvent.isCanceled) commitPosition(index)
                                        }
                                        true
                                    }
                                    Key.DirectionLeft, Key.DirectionRight -> {
                                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                            armed = event.key
                                        } else if (event.type == KeyEventType.KeyUp && armed == event.key) {
                                            armed = null
                                            if (!event.nativeKeyEvent.isCanceled) {
                                                val neighbor = if (event.key == Key.DirectionRight) {
                                                    (index + 1).coerceIn(0, DictusVoiceButtonPosition.entries.lastIndex)
                                                } else {
                                                    (index - 1).coerceIn(0, DictusVoiceButtonPosition.entries.lastIndex)
                                                }
                                                commitPosition(neighbor)
                                            }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable(enabled = enabled),
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyboardHeightRow(
    percent: Int,
    copy: SettingsSecondaryCopy,
    enabled: Boolean,
    onPercent: (Int) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val atDefault = percent == KeyboardHeight.DEFAULT_PERCENT
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.KEYBOARD_HEIGHT),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BasicText(copy.heightTitle, style = tokens.typography.body)
            Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card), verticalAlignment = Alignment.CenterVertically) {
                BasicText("$percent%", style = tokens.typography.footnote)
                if (!atDefault) {
                    OpenLessSemanticButton(
                        label = copy.heightReset,
                        state = OpenLessComponentState(enabled = enabled, contentDescription = copy.heightResetDescription),
                        onClick = { onPercent(KeyboardHeight.DEFAULT_PERCENT) },
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth()) {
            OpenLessSlider(
                value = percent.toFloat(),
                onValueChange = { raw -> onPercent(KeyboardHeight.fromPercent(raw.roundToInt())) },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = copy.heightSliderDescription },
                enabled = enabled,
                valueRange = KeyboardHeight.MIN_PERCENT.toFloat()..KeyboardHeight.MAX_PERCENT.toFloat(),
                steps = (KeyboardHeight.MAX_PERCENT - KeyboardHeight.MIN_PERCENT) / KeyboardHeight.STEP_PERCENT - 1,
            )
            var focused by remember { mutableStateOf(false) }
            var armed by remember(enabled) { mutableStateOf<Key?>(null) }
            val outline = if (focused) tokens.colors.focusIndicator else Color.Transparent
            Box(
                Modifier.matchParentSize()
                    .border(2.dp, outline, tokens.shapes.control)
                    .semantics {
                        contentDescription = copy.heightSliderDescription
                        if (!enabled) disabled()
                    }
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!focused) armed = null
                    }
                    .onKeyEvent { event ->
                        if (!enabled || !focused) return@onKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft, Key.DirectionDown -> {
                                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                    armed = event.key
                                } else if (event.type == KeyEventType.KeyUp && armed == event.key) {
                                    armed = null
                                    if (!event.nativeKeyEvent.isCanceled) {
                                        onPercent(KeyboardHeight.clamp(percent - KeyboardHeight.STEP_PERCENT))
                                    }
                                }
                                true
                            }
                            Key.DirectionRight, Key.DirectionUp -> {
                                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                    armed = event.key
                                } else if (event.type == KeyEventType.KeyUp && armed == event.key) {
                                    armed = null
                                    if (!event.nativeKeyEvent.isCanceled) {
                                        onPercent(KeyboardHeight.clamp(percent + KeyboardHeight.STEP_PERCENT))
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(enabled = enabled),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText("${KeyboardHeight.MIN_PERCENT}%", style = tokens.typography.footnote)
            BasicText("${KeyboardHeight.DEFAULT_PERCENT}%", style = tokens.typography.footnote)
            BasicText("${KeyboardHeight.MAX_PERCENT}%", style = tokens.typography.footnote)
        }
    }
}

@Composable
private fun FeedbackTierRow(
    label: String,
    tag: String,
    description: String,
    count: Int,
    selectedStep: Int,
    selectedLabel: String,
    tierLabels: List<String>,
    accessibilityPrefix: String,
    enabled: Boolean,
    onStep: (Int) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(label, style = tokens.typography.body)
            BasicText(selectedLabel, style = tokens.typography.footnote)
        }
        // Each tier is a clickable labelled control with its own read-screen name; the slider
        // remains available for drag adjustment.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            tierLabels.forEachIndexed { index, tierLabel ->
                OpenLessSemanticButton(
                    label = tierLabel,
                    state = OpenLessComponentState(
                        enabled = enabled,
                        selected = index == selectedStep,
                        contentDescription = "$accessibilityPrefix: $tierLabel",
                    ),
                    modifier = Modifier.weight(1f).testTag("$tag.tier.$index"),
                    onClick = { onStep(index) },
                )
            }
        }
        OpenLessStepSlider(
            value = selectedStep,
            count = count,
            onValueChange = onStep,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
            enabled = enabled,
        )
    }
}

@Composable
private fun KeySoundRow(
    soundOn: Boolean,
    volume: DictusVolumeLevel,
    copy: SettingsSecondaryCopy,
    enabled: Boolean,
    onSoundOn: (Boolean) -> Unit,
    onVolume: (Int) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.VOLUME),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(copy.keySoundTitle, style = tokens.typography.body)
            var switchFocused by remember { mutableStateOf(false) }
            var switchArmed by remember(enabled) { mutableStateOf<Key?>(null) }
            val switchOutline = if (switchFocused) tokens.colors.focusIndicator else Color.Transparent
            Box(
                Modifier
                    .border(2.dp, switchOutline, tokens.shapes.control)
                    .semantics {
                        role = Role.Switch
                        contentDescription = copy.keySoundSwitchDescription
                        if (!enabled) disabled()
                        onClick {
                            if (enabled) onSoundOn(!soundOn)
                            true
                        }
                    }
                    .onFocusChanged {
                        switchFocused = it.isFocused
                        if (!switchFocused) switchArmed = null
                    }
                    .onKeyEvent { event ->
                        if (!enabled || !switchFocused) return@onKeyEvent false
                        when (event.key) {
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                    switchArmed = event.key
                                } else if (event.type == KeyEventType.KeyUp && switchArmed == event.key) {
                                    switchArmed = null
                                    if (!event.nativeKeyEvent.isCanceled) onSoundOn(!soundOn)
                                }
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable(enabled = enabled),
            ) {
                OpenLessSwitch(
                    checked = soundOn,
                    enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = copy.keySoundSwitchDescription },
                    onCheckedChange = onSoundOn,
                )
            }
        }
        // The volume tier folds away with the sound switch; the retained value reappears unchanged.
        if (soundOn) {
            FeedbackTierRow(
                label = copy.volumeTitle,
                tag = SettingsSecondarySemantics.VOLUME_TIER,
                description = copy.volumeDescription,
                count = DictusVolumeLevel.entries.size,
                selectedStep = volume.step,
                selectedLabel = volume.displayLabel(copy.chinese),
                tierLabels = DictusVolumeLevel.entries.map { it.displayLabel(copy.chinese) },
                accessibilityPrefix = copy.volumeTitle,
                enabled = enabled,
                onStep = onVolume,
            )
        }
    }
}

@Composable
private fun DeveloperSettingsSection(
    state: SettingsSecondaryUiState,
    visibleProviders: List<ProviderUi>,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
    searchActive: Boolean,
    onRequestDelete: (String) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val enabled = !state.isOverlayOpen
    // DEV-01 collapse transition: the PROVIDERS container owns the size animation so that inserting
    // or removing a middle/last row keeps the following rows in place instead of jumping. Under
    // reduced motion the spec degrades to an immediate swap; animateContentSize then has a zero
    // duration spec (same fallback the rest of this seam uses for motion). animateContentSize
    // accepts a FiniteAnimationSpec<IntSize> (the layout size it animates), so the declaration
    // keeps that concrete finite type rather than the broader AnimationSpec supertype; both the
    // reduced-motion and normal tween branches produce a FiniteAnimationSpec<IntSize>.
    val providersAnimationSpec: FiniteAnimationSpec<IntSize> = if (tokens.motion.reduced) {
        tween<IntSize>(durationMillis = 0)
    } else {
        tween<IntSize>(durationMillis = tokens.motion.panelMillis)
    }
    // Per-row enter/exit lifecycle: an exiting row stays composed through its exit transition
    // instead of disappearing together with its Box. The retained union keeps the previous rows
    // around; AnimatedVisibility marks them not visible, and the container size animation settles
    // after the exit finishes. Reduced motion collapses the duration to zero on both sides.
    val providerMotionMillis = if (tokens.motion.reduced) 0 else tokens.motion.panelMillis
    val providerEnter = fadeIn(tween(durationMillis = providerMotionMillis))
    val providerExit = fadeOut(tween(durationMillis = providerMotionMillis))
    var retainedProviders by remember { mutableStateOf<List<ProviderUi>>(emptyList()) }
    // Retained rows keep the previous list through the exit transition so a middle/last row
    // removal or pipeline switch does not make later rows jump. Exited rows are dropped once
    // they are no longer referenced by any visible section: retained order follows the visible
    // list, and records filtered out by the active pipeline (displaySection == null) are not
    // kept around after their exit. The AnimatedVisibility exit, stable keys, reduced-motion
    // zero duration and the onRequestDelete/onIntent contract are unchanged.
    LaunchedEffect(visibleProviders) {
        val currentIds = visibleProviders.map { it.id }.toSet()
        val retainedOrder = retainedProviders.filter { it.id in currentIds }
        val exited = retainedProviders.filter { it.id !in currentIds }
        retainedProviders = retainedOrder + exited.filter { it.displaySection(state.pipeline) != null }
    }
    SettingsSecondarySection(
        if (chinese) "开发者" else "Developer",
        SettingsSecondarySemantics.DEVELOPER_SECTION,
    ) {
        // P15 pipeline switch: the pinned fork segmented control selects among the typed
        // PipelineMode choices. The accepted index locks across the press/release cycle; the
        // committed mode travels through the existing SelectPipeline intent. No bridge command or
        // pipeline identifier is invented in the Compose layer.
        val modes = PipelineMode.entries
        val modeIndex = modes.indexOf(state.pipeline).coerceAtLeast(0)
        val acceptedModeIndex = remember(modes.size, state.pipeline) { mutableIntStateOf(modeIndex) }
        // Dedup guard shared by the pinned segmented control's pointer selection and the per-entry
        // semantics node: the accepted index locks across the press/release cycle, and a repeated
        // callback for the already-selected mode does not re-emit. The guard adds no second pointer
        // gesture layer; Assistive Technology activation goes through the semantics onClick only.
        val commitMode: (Int) -> Unit = pipelineSelect@{ index ->
            val target = modes.getOrNull(index) ?: return@pipelineSelect
            if (target == state.pipeline || index == acceptedModeIndex.value) return@pipelineSelect
            acceptedModeIndex.value = index
            onIntent(SettingsSecondaryIntent.SelectPipeline(target))
        }
        OpenLessListSection(
            header = if (chinese) "管线" else "Pipeline",
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.fillMaxWidth()) {
                OpenLessSegmentedControl(
                    selectedIndex = acceptedModeIndex.value,
                    labels = modes.map { it.localizedLabel(chinese) },
                    modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PIPELINE),
                    enabled = enabled,
                    chinese = chinese,
                    onSelect = commitMode,
                )
                // DEV-01: each pipeline segment owns an independent semantics node underneath the
                // shared PIPELINE control tag, so Assistive Technology and Compose test traversal
                // can address TRADITIONAL / MULTIMODAL separately. The node is bound to the same
                // operable segment the control selects: it reports the selected tab role, marks the
                // node disabled when the overlay blocks input, and exposes an onClick that commits
                // the mode; focusable keeps keyboard/AT focus on the entry. No separate gesture
                // handler is attached to this overlay Row.
                Row(Modifier.matchParentSize().selectableGroup()) {
                    modes.forEachIndexed { index, mode ->
                        var focused by remember { mutableStateOf(false) }
                        var armed by remember(enabled) { mutableStateOf<Key?>(null) }
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .testTag(SettingsSecondarySemantics.pipelineMode(mode.stableId))
                                .semantics {
                                    role = Role.Tab
                                    selected = index == acceptedModeIndex.value
                                    contentDescription = mode.localizedLabel(chinese)
                                    if (!enabled) disabled()
                                    onClick {
                                        if (enabled) commitMode(index)
                                        true
                                    }
                                }
                                .onFocusChanged {
                                    focused = it.isFocused
                                    if (!focused) armed = null
                                }
                                .onKeyEvent { event ->
                                    if (!enabled || !focused) return@onKeyEvent false
                                    when (event.key) {
                                        Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                            if (event.type == KeyEventType.KeyDown &&
                                                event.nativeKeyEvent.repeatCount == 0
                                            ) {
                                                armed = event.key
                                            }
                                            if (event.type == KeyEventType.KeyUp && armed == event.key) {
                                                armed = null
                                                if (!event.nativeKeyEvent.isCanceled) commitMode(index)
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .focusable(enabled = enabled),
                        )
                    }
                }
            }
        }
        // Provider sections are driven by the active pipeline, not by iterating every kind against
        // the full list. DEV-01: the provider's real frozen identity (`kind`, exposed through
        // `providerGroup`) and `displaySection` preserve the real capability in every pipeline;
        // an ASR record stays ASR instead of being folded into OMNI, so the multimodal empty-state
        // caption still appears on an ASR-only list. The frozen ProviderUi contract exposes enabled
        // and configured only: a single-select active badge and a built-in marker are not modeled
        // yet, so this seam renders the typed on/off switch and does not invent those fields.
        Column(
            Modifier.fillMaxWidth()
                .testTag(SettingsSecondarySemantics.PROVIDERS)
                .animateContentSize(animationSpec = providersAnimationSpec),
        ) {
            ProviderKind.entries.forEach { kind ->
                val rows = visibleProviders.filter { it.displaySection(state.pipeline) == kind }
                val retainedRows = retainedProviders.filter { it.displaySection(state.pipeline) == kind }
                if (retainedRows.isNotEmpty()) {
                    OpenLessListSection(
                        header = kind.localizedLabel(chinese),
                        modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.providerGroup(kind.stableId)),
                    ) {
                        retainedRows.forEach { provider ->
                            // Stable per-row keys keep item identities in place when a middle or last
                            // row is removed. AnimatedVisibility keeps the exiting row composed until
                            // its exit transition finishes, so the following rows settle after the
                            // collapse instead of jumping; no second pointer or gesture source is
                            // attached to a row.
                            key(provider.id) {
                                AnimatedVisibility(
                                    visible = rows.any { it.id == provider.id },
                                    enter = providerEnter,
                                    exit = providerExit,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    ProviderRow(provider, !state.isOverlayOpen, onIntent, onRequestDelete, chinese)
                                }
                            }
                        }
                    }
                }
            }
            // Captions keep configured state, visible list and pipeline explanation separate. The
            // pipeline-applicable records decide emptiness: a search that only matches a kind the
            // active pipeline excludes (ASR under MULTIMODAL, OMNI under TRADITIONAL) still leaves
            // an empty applicable list, while the pipeline-specific direct-processing note renders
            // independently of the no-match/empty-config state. Existing strings and localization
            // are preserved.
            val applicableProviders = state.providers.filter {
                it.displaySection(state.pipeline) != null
            }
            val multimodalRows = state.providers.filter {
                it.displaySection(state.pipeline) == ProviderKind.OMNI
            }
            if (searchActive && visibleProviders.isEmpty()) {
                BasicText(
                    if (chinese) "未找到匹配的提供商" else "No providers match this search.",
                    style = tokens.typography.footnote,
                    modifier = Modifier.semantics {
                        contentDescription = if (chinese) "搜索无匹配说明" else "Provider search no-match caption"
                    },
                )
            } else if (state.pipeline == PipelineMode.MULTIMODAL) {
                if (multimodalRows.isEmpty()) {
                    BasicText(
                        if (chinese) "多模态提供商列表为空" else "No multimodal providers configured",
                        style = tokens.typography.footnote,
                        modifier = Modifier.semantics {
                            contentDescription = if (chinese) "多模态提供商说明" else "Multimodal provider caption"
                        },
                    )
                } else {
                    BasicText(
                        if (chinese) "多模态提供商可直接处理语音输入" else "Multimodal providers process speech input directly.",
                        style = tokens.typography.footnote,
                        modifier = Modifier.semantics {
                            contentDescription = if (chinese) "多模态语音处理说明" else "Multimodal direct-audio caption"
                        },
                    )
                }
            } else if (applicableProviders.isEmpty()) {
                BasicText(
                    if (chinese) "传统流程提供商列表为空" else "No traditional providers configured",
                    style = tokens.typography.footnote,
                    modifier = Modifier.semantics {
                        contentDescription = if (chinese) "传统流程提供商说明" else "Traditional provider caption"
                    },
                )
            }
        }
        // DEV boundary: auto-polish has no typed state field or switch intent in the frozen
        // SettingsSecondaryUiState contract yet. The entry is rendered as a disabled marker so the
        // capability gap stays explicit in the UI; it emits no intent, no save and no persisted
        // state. No on/off badge or "saved" copy is invented here.
        OpenLessListRow(
            title = if (chinese) "自动润色" else "Auto polish",
            subtitle = if (chinese) "暂不可用：尚未接入状态与开关" else "Unavailable: state and switch not wired yet",
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.POLISH),
            enabled = false,
            chevron = false,
            onClick = {},
        )
        // Add-provider entry row only opens the existing configuration sheet; the high provider
        // configuration panel itself belongs to #70 and is not implemented here.
        OpenLessListRow(
            title = if (chinese) "添加提供商" else "Add provider",
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PROVIDER_CONFIG),
            enabled = enabled,
            chevron = true,
            onClick = { onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(null)) },
        )
    }
}

@Composable
private fun ProviderRow(
    provider: ProviderUi,
    enabled: Boolean,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    onRequestDelete: (String) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val status = if (provider.configured) {
        if (chinese) "已配置" else "Configured"
    } else {
        if (chinese) "未配置" else "Not configured"
    }
    OpenLessListRow(
        title = provider.name,
        subtitle = status,
        modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.provider(provider.id)),
        enabled = enabled,
        semanticsModifier = Modifier.semantics {
            contentDescription = if (chinese) "提供商 ${provider.name}" else "Provider ${provider.name}"
        },
        trailing = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OpenLessSwitch(
                    checked = provider.enabled,
                    enabled = enabled,
                    modifier = Modifier.testTag(SettingsSecondarySemantics.providerToggle(provider.id)).semantics {
                        contentDescription = if (chinese) "切换 ${provider.name}" else "Toggle ${provider.name}"
                    },
                    onCheckedChange = { next ->
                        if (next != provider.enabled) onIntent(SettingsSecondaryIntent.ToggleProvider(provider.id))
                    },
                )
                OpenLessSemanticButton(
                    label = if (chinese) "编辑" else "Edit",
                    state = OpenLessComponentState(
                        enabled = enabled,
                        contentDescription = if (chinese) "编辑 ${provider.name}" else "Edit ${provider.name}",
                    ),
                    modifier = Modifier.testTag("${SettingsSecondarySemantics.provider(provider.id)}.configure"),
                    onClick = { onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(provider.id)) },
                )
                OpenLessSemanticButton(
                    label = if (chinese) "删除" else "Delete",
                    state = OpenLessComponentState(
                        enabled = enabled,
                        contentDescription = if (chinese) "删除 ${provider.name}" else "Delete ${provider.name}",
                    ),
                    modifier = Modifier.testTag(SettingsSecondarySemantics.providerDelete(provider.id)),
                    onClick = { onRequestDelete(provider.id) },
                )
            }
        },
        onClick = { onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(provider.id)) },
    )
}

@Composable
private fun SettingsSecondarySection(title: String, tag: String, content: @Composable () -> Unit) {
    val tokens = OpenLessTheme.tokens
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
        BasicText(title, style = tokens.typography.title)
        OpenLessGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                content()
            }
        }
    }
}

@Composable
private fun BoxScope.CaptureMethodPortal(
    current: CaptureMethod,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    SettingsPortalSurface(SettingsSecondarySemantics.CAPTURE_METHOD_PORTAL, chinese = chinese) {
        BasicText(if (chinese) "采集方式" else "Capture method", style = OpenLessTheme.tokens.typography.title)
        CaptureMethod.entries.forEach { method ->
            OpenLessSemanticButton(
                label = method.localizedLabel(chinese),
                state = OpenLessComponentState(
                    selected = method == current,
                    contentDescription = method.localizedLabel(chinese),
                ),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onIntent(SettingsSecondaryIntent.SelectCaptureMethod(method)) },
            )
        }
        CloseOverlayButton(onIntent, chinese)
    }
}

@Composable
private fun BoxScope.ProviderPickerPortal(
    draft: ProviderDraft,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    SettingsPortalSurface(SettingsSecondarySemantics.PROVIDER_PICKER, chinese = chinese) {
        BasicText(if (chinese) "选择提供商" else "Choose provider", style = OpenLessTheme.tokens.typography.title)
        ProviderKind.entries.forEach { kind ->
            OpenLessSemanticButton(
                label = kind.localizedLabel(chinese),
                state = OpenLessComponentState(selected = draft.kind == kind, contentDescription = kind.localizedLabel(chinese)),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onIntent(SettingsSecondaryIntent.SelectProviderKind(kind)) },
            )
        }
        OpenLessSemanticButton(
            if (chinese) "取消" else "Cancel",
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.CANCEL_PROVIDER_PICKER),
            onClick = { onIntent(SettingsSecondaryIntent.CancelProviderPicker) },
        )
    }
}

// Keep text and its opaque edit identity together, only for this composition.
private class ProviderInput(input: String) {
    val text = input.takeCodePoints(ProviderApiKey.MAX_LENGTH)
    val edit = ProviderApiKey.fromInput(text)

    override fun toString(): String = edit.toString()
}

@Composable
private fun BoxScope.ProviderConfigurationSheet(
    draft: ProviderDraft,
    validationPending: Boolean,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    var field by remember(draft.existingProviderId, draft.kind) { mutableStateOf<ProviderInput?>(null) }
    SettingsPortalSurface(SettingsSecondarySemantics.PROVIDER_CONFIG, high = true, chinese = chinese) {
        BasicText(if (chinese) "配置提供商" else "Configure provider", style = OpenLessTheme.tokens.typography.title)
        BasicText(if (chinese) "提供商名称" else "Provider name", style = tokens.typography.footnote)
        BasicTextField(
            value = draft.name,
            onValueChange = { onIntent(SettingsSecondaryIntent.SetProviderName(it)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = if (chinese) "提供商名称" else "Provider name" }.testTag(SettingsSecondarySemantics.PROVIDER_NAME).border(1.dp, OpenLessTheme.tokens.colors.outline, OpenLessTheme.tokens.shapes.control).padding(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
        BasicText(if (chinese) "API 密钥" else "API key", style = tokens.typography.footnote)
        BasicTextField(
            value = field?.text.orEmpty(),
            onValueChange = { input ->
                val current = ProviderInput(input)
                field = current
                onIntent(SettingsSecondaryIntent.SetProviderApiKey(current.edit))
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = if (chinese) "API 密钥" else "Provider API key"
                password()
            }.testTag(SettingsSecondarySemantics.PROVIDER_API_KEY).border(1.dp, OpenLessTheme.tokens.colors.outline, OpenLessTheme.tokens.shapes.control).padding(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
        OpenLessSemanticButton(
            label = if (chinese) "提供商类型：${draft.kind.localizedLabel(chinese)}" else "Provider type: ${draft.kind.label}",
            state = OpenLessComponentState(contentDescription = if (chinese) "选择提供商类型" else "Choose provider type"),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PROVIDER_PICKER),
            onClick = { onIntent(SettingsSecondaryIntent.OpenProviderPicker) },
        )
        draft.validationMessage?.let { message ->
            BasicText(
                message,
                modifier = Modifier.testTag(SettingsSecondarySemantics.PROVIDER_VALIDATION),
                style = tokens.typography.footnote.copy(color = tokens.colors.error),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OpenLessSemanticButton(
                if (chinese) "取消" else "Cancel",
                modifier = Modifier.weight(1f),
                onClick = { onIntent(SettingsSecondaryIntent.CloseOverlay) },
            )
            OpenLessSemanticButton(
                label = if (validationPending) if (chinese) "正在验证…" else "Validating…"
                else if (chinese) "验证" else "Validate",
                state = OpenLessComponentState(
                    enabled = !validationPending && draft.hasCurrentEdit(field?.edit),
                    busy = validationPending,
                    contentDescription = if (chinese) "验证提供商凭据" else "Validate provider credentials",
                ),
                modifier = Modifier.weight(1f).testTag(SettingsSecondarySemantics.PROVIDER_VALIDATE),
                onClick = {
                    if (!validationPending && draft.hasCurrentEdit(field?.edit)) {
                        onIntent(SettingsSecondaryIntent.ValidateProvider)
                    }
                },
            )
        }
    }
}

@Composable
private fun BoxScope.SettingsPortalSurface(
    tag: String,
    high: Boolean = false,
    chinese: Boolean,
    content: @Composable () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.fillMaxSize().zIndex(if (high) SETTINGS_SECONDARY_PORTAL_Z_INDEX else SETTINGS_SECONDARY_PICKER_Z_INDEX),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(tokens.colors.canvas.copy(alpha = 0.72f))
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                .testTag("$tag.mask")
                .semantics(mergeDescendants = true) {
                    contentDescription = if (chinese) "底层设置已隐藏" else "Underlying settings hidden"
                },
        )
        OpenLessGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(tokens.spacing.page)
                .testTag(tag)
                .clip(tokens.shapes.sheet)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    if (high) {
                        scaleX = 0.925f
                        scaleY = 0.925f
                    }
                }
                .animateContentSize(animationSpec = tween(tokens.motion.panelMillis)),
            contentDescription = if (chinese) {
                if (high) "提供商配置面板" else "设置门户菜单"
            } else {
                if (high) "Provider configuration sheet" else "Settings portal menu"
            },
        ) {
            // The picker may replace the editor before the IME finishes closing.
            val viewport = Modifier.verticalScroll(rememberScrollState())
            Column(
                Modifier.fillMaxWidth().then(viewport).padding(tokens.spacing.card),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun BoxScope.SettingsToast(
    message: String,
    chinese: Boolean,
    canUndo: Boolean,
    onDismiss: () -> Unit,
    onUndo: () -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.fillMaxWidth().padding(horizontal = tokens.spacing.page).zIndex(70f),
        contentAlignment = Alignment.TopCenter,
    ) {
        OpenLessGlassSurface(
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = if (chinese) "已保存通知" else "Saved notification"
            }.testTag(SettingsSecondarySemantics.TOAST),
        ) {
            Column(Modifier.fillMaxWidth().padding(tokens.spacing.card)) {
                BasicText(
                    message,
                    modifier = Modifier.weight(1f, fill = false),
                    style = tokens.typography.footnote,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                    if (canUndo) {
                        OpenLessSemanticButton(
                            if (chinese) "撤销" else "Undo",
                            modifier = Modifier.weight(1f).testTag(SettingsSecondarySemantics.UNDO_DELETE),
                            onClick = onUndo,
                        )
                    }
                    OpenLessSemanticButton(
                        if (chinese) "关闭" else "Dismiss",
                        modifier = Modifier.weight(1f).testTag(SettingsSecondarySemantics.DISMISS_TOAST),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

private fun settingsSecondaryToastMessage(message: String, chinese: Boolean): String = when (message) {
    SETTINGS_SECONDARY_PROVIDER_REMOVED_TOAST -> if (chinese) "提供商已删除" else message
    "Provider restored" -> if (chinese) "提供商已恢复" else message
    "Provider saved" -> if (chinese) "提供商已保存" else message
    else -> message
}

@Composable
private fun CloseOverlayButton(onIntent: (SettingsSecondaryIntent) -> Unit, chinese: Boolean) {
    OpenLessSemanticButton(
        if (chinese) "取消" else "Cancel",
        modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.CLOSE_OVERLAY),
        onClick = { onIntent(SettingsSecondaryIntent.CloseOverlay) },
    )
}
