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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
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
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.zIndex
import com.openless.app.mainui.compose.designsystem.OpenLessActivityIndicator
import com.openless.app.mainui.compose.designsystem.OpenLessActionSheet
import com.openless.app.mainui.compose.designsystem.OpenLessCaptureDropdown
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.DestructivePrompt
import com.openless.app.mainui.compose.designsystem.OpenLessFixedGlyph
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessIconButton
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSegmentedControl
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSlider
import com.openless.app.mainui.compose.designsystem.OpenLessStepSlider
import com.openless.app.mainui.compose.designsystem.OpenLessSwitch
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.compose.designsystem.OpenLessTopNotice
import com.openless.app.mainui.compose.designsystem.OpenLessVoiceCheck
import kotlin.math.roundToInt

@Composable
fun SettingsSecondaryScreen(
    state: SettingsSecondaryUiState,
    group: SettingsSecondarySectionGroup,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
    onOpenEnhancement: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val boundedQuery = settingsSecondaryBoundedQuery(query)
    val normalizedQuery = settingsSecondaryNormalizedQuery(query)
    // The stable group identity anchors the opened section only while the query is
    // empty; once a query is present every section converges on an actual keyword
    // match. Clearing the query drops back to the empty-query anchor.
    val queryIsBlank = normalizedQuery.isBlank()
    val captureOpen = state.overlay == SettingsSecondaryOverlay.CaptureMethodPortal
    val voiceMatches = queryIsBlank && group == SettingsSecondarySectionGroup.VOICE ||
        settingsSecondarySectionMatches(
        normalizedQuery,
        listOf(
            "voice",
            "enhancement",
            "voice enhancement",
            "open voice enhancement",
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
            "语音识别引擎", "语音引擎", "系统语音", "模型与资源", "检查模型", "重试模型检查",
            "语音增强", "打开语音增强",
            "模型就绪", "模型不可用", "麦克风权限", "语音采集方式", "按住说话", "点按切换", "自动",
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
            listOf(
                "developer", "pipeline", "traditional", "multimodal", "provider", "add", "auto polish",
                "开发者", "处理管线", "传统模式", "多模态模型", "自动润色", "语音识别", "文字处理", "添加提供商",
            ),
        )
    val listing = remember(state.providers, state.pipeline, group, normalizedQuery) {
        state.providerListing(group, normalizedQuery)
    }
    val protectedIds = remember(state.providers) { state.providers.protectedProviderIds() }
    // Query, route, pipeline and admitted snapshots invalidate a pending destructive prompt.
    var deletionTarget by remember(group, normalizedQuery, state.pipeline, state.providers, state.overlay) {
        mutableStateOf<ProviderUi?>(null)
    }
    val covered = state.isOverlayOpen || deletionTarget != null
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
                .onPreviewKeyEvent { state.isOverlayOpen && !captureOpen }
                .then(if (covered) Modifier.clearAndSetSemantics { invisibleToUser() } else Modifier),
        ) {
            BasicText(if (chinese) "设置" else "Settings", style = tokens.typography.largeTitle)
            OpenLessSearchField(
                query = boundedQuery,
                onQueryChange = {
                    if (!covered) onQueryChange(it.takeCodePoints(SETTINGS_SECONDARY_MAX_QUERY_CODE_POINTS))
                },
                placeholder = if (chinese) "搜索设置" else "Search settings",
                contentDescription = if (chinese) "搜索设置" else "Search settings",
                modifier = Modifier.padding(vertical = tokens.spacing.card),
                enabled = !covered,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState(), enabled = !covered),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
            ) {
                // A restored capture menu still needs its anchor even if the search was reset.
                if (voiceMatches || captureOpen) {
                    VoiceSettingsSection(
                        state = state,
                        onIntent = onIntent,
                        onOpenEnhancement = onOpenEnhancement,
                        chinese = chinese,
                        enabled = !covered,
                    )
                }
                if (keyboardMatches) {
                    KeyboardSettingsSection(state, onIntent, enabled = !covered)
                }
                if (developerMatches || listing.matchesName) {
                    DeveloperSettingsSection(
                        pipeline = state.pipeline,
                        listing = listing,
                        protectedIds = protectedIds,
                        enabled = !covered,
                        onIntent = onIntent,
                        chinese = chinese,
                        onRequestDelete = { provider ->
                            if (!covered && provider.id !in protectedIds && provider in listing.rows) {
                                deletionTarget = provider
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(tokens.spacing.dockClearance))
        }
        if (state.toast == SETTINGS_SECONDARY_PROVIDER_REMOVED_TOAST && state.lastDeletedProvider != null) {
            OpenLessTopNotice(
                event = remember(state.deleteGeneration) { Any() },
                message = settingsSecondaryToastMessage(SETTINGS_SECONDARY_PROVIDER_REMOVED_TOAST, chinese),
                modifier = Modifier.testTag(SettingsSecondarySemantics.TOAST)
                    .then(if (covered) Modifier.clearAndSetSemantics { invisibleToUser() } else Modifier),
                onUndo = { if (!covered) onIntent(SettingsSecondaryIntent.UndoDeleteProvider) },
                undoLabel = if (chinese) "撤销" else "Undo",
                undoModifier = Modifier.testTag(SettingsSecondarySemantics.UNDO_DELETE),
                onDismiss = { if (!covered) onIntent(SettingsSecondaryIntent.DismissToast) },
                dismissLabel = if (chinese) "关闭" else "Dismiss",
                dismissModifier = Modifier.testTag(SettingsSecondarySemantics.DISMISS_TOAST),
                onExpired = { onIntent(SettingsSecondaryIntent.DismissToast) },
            )
        } else state.toast?.let { message ->
            SettingsToast(
                message = settingsSecondaryToastMessage(message, chinese),
                chinese = chinese,
                onDismiss = { onIntent(SettingsSecondaryIntent.DismissToast) },
            )
        }
        when (val overlay = state.overlay) {
            SettingsSecondaryOverlay.None, SettingsSecondaryOverlay.CaptureMethodPortal -> Unit
            is SettingsSecondaryOverlay.ProviderPickerPortal -> ProviderPickerPortal(overlay.draft, onIntent, chinese)
            is SettingsSecondaryOverlay.ProviderConfiguration -> ProviderConfigurationSheet(
                draft = overlay.draft,
                validationPending = state.pendingCredentialValidation != null,
                onIntent = onIntent,
                chinese = chinese,
            )
        }
        Box(Modifier.fillMaxSize().zIndex(SETTINGS_SECONDARY_PORTAL_Z_INDEX + 3f)) {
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
                    val target = deletionTarget
                    deletionTarget = null
                    if (target != null && target in listing.rows && target.id !in protectedIds) {
                        onIntent(SettingsSecondaryIntent.DeleteProvider(target.id))
                    }
                },
                onCancel = { deletionTarget = null },
            )
        }
    }
}

@Composable
private fun VoiceSettingsSection(
    state: SettingsSecondaryUiState,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    onOpenEnhancement: () -> Unit,
    chinese: Boolean,
    enabled: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.VOICE_SECTION),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
    ) {
        OpenLessListSection(
            header = if (chinese) "语音识别引擎" else "Voice engine",
            modifier = Modifier.fillMaxWidth().selectableGroup().testTag(SettingsSecondarySemantics.ENGINE),
        ) {
            state.voice.engineRows.forEach { row ->
                OpenLessListRow(
                    title = row.engine.localizedLabel(chinese),
                    modifier = Modifier.fillMaxWidth().testTag("${SettingsSecondarySemantics.ENGINE}.${row.engine.stableId}"),
                    semanticsModifier = Modifier.semantics {
                        role = Role.RadioButton
                        selected = row.isSelected
                    },
                    enabled = enabled,
                    trailing = { OpenLessVoiceCheck(row.isSelected) },
                    onClick = {
                        if (enabled && !row.isSelected) onIntent(SettingsSecondaryIntent.SelectVoiceEngine(row.engine))
                    },
                )
            }
        }
        OpenLessListSection(header = if (chinese) "模型与资源" else "Model and resources") {
            val model = state.voice.model
            val modelCheckingLabel = if (chinese) "正在检查模型…" else "Checking model…"
            val modelSubtitle = when {
                model.checking -> null
                chinese && model.message == "Model check unavailable" -> "暂时无法检查模型"
                else -> model.message
            }
            OpenLessListRow(
                title = when {
                    model.checking -> modelCheckingLabel
                    model.retryableFailure -> if (chinese) "重试模型检查" else "Retry model check"
                    model.checked && model.available -> if (chinese) "模型就绪" else "Model ready"
                    model.checked -> if (chinese) "模型不可用" else "Model unavailable"
                    else -> if (chinese) "检查模型" else "Check model"
                },
                modifier = Modifier.testTag(SettingsSecondarySemantics.MODEL_CHECK).semantics {
                    if (model.checking) stateDescription = modelCheckingLabel
                },
                subtitle = modelSubtitle,
                enabled = enabled && !model.checking,
                trailing = if (model.checking) {
                    { OpenLessActivityIndicator(size = tokens.spacing.progress, color = tokens.colors.accent) }
                } else null,
                onClick = {
                    if (enabled && !model.checking) onIntent(SettingsSecondaryIntent.CheckVoiceModel)
                },
            )
        }
        OpenLessListSection(header = if (chinese) "采集与权限" else "Capture and permissions") {
            val expanded = state.overlay == SettingsSecondaryOverlay.CaptureMethodPortal
            val methods = CaptureMethod.entries
            OpenLessCaptureDropdown(
                title = if (chinese) "语音采集方式" else "Capture method",
                labels = methods.map { it.localizedLabel(chinese) },
                selectedIndex = methods.indexOf(state.voice.captureMethod),
                expanded = expanded,
                enabled = enabled || expanded,
                modifier = Modifier.testTag(
                    if (expanded) SettingsSecondarySemantics.CAPTURE_METHOD_PORTAL else SettingsSecondarySemantics.CAPTURE_METHOD,
                ),
                onExpandedChange = { open ->
                    onIntent(if (open) SettingsSecondaryIntent.OpenCaptureMethodPortal else SettingsSecondaryIntent.CloseOverlay)
                },
                onChoice = { index ->
                    methods.getOrNull(index)?.let { onIntent(SettingsSecondaryIntent.SelectCaptureMethod(it)) }
                },
            )
            OpenLessListRow(
                title = if (chinese) "麦克风权限" else "Microphone permission",
                modifier = Modifier.testTag(SettingsSecondarySemantics.MICROPHONE_PERMISSION),
                subtitle = if (chinese) "请求麦克风权限" else "Request microphone permission",
                enabled = enabled,
                onClick = { if (enabled) onIntent(SettingsSecondaryIntent.RequestMicrophonePermission) },
            )
        }
        OpenLessListSection(header = if (chinese) "语音增强" else "Voice enhancement") {
            OpenLessListRow(
                title = if (chinese) "打开语音增强" else "Open voice enhancement",
                subtitle = if (chinese) "读取原生快照并在下一次采集生效" else "Native snapshot; applies on the next capture",
                modifier = Modifier.fillMaxWidth().testTag("voice-enhancement"),
                enabled = enabled,
                chevron = true,
                onClick = { if (enabled) onOpenEnhancement() },
            )
        }
    }
}

@Composable
private fun KeyboardSettingsSection(
    state: SettingsSecondaryUiState,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    enabled: Boolean,
) {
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
    pipeline: PipelineMode,
    listing: ProviderListing,
    protectedIds: Set<String>,
    enabled: Boolean,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
    onRequestDelete: (ProviderUi) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.DEVELOPER_SECTION),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        BasicText(if (chinese) "开发者" else "Developer", style = tokens.typography.title)
        val modes = PipelineMode.entries
        val modeIndex = modes.indexOf(pipeline)
        val commitMode: (Int) -> Unit = pipelineSelect@{ index ->
            val target = modes.getOrNull(index) ?: return@pipelineSelect
            if (!enabled || target == pipeline) return@pipelineSelect
            onIntent(SettingsSecondaryIntent.SelectPipeline(target))
        }
        OpenLessListSection(
            header = if (chinese) "处理管线" else "Processing pipeline",
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.fillMaxWidth().padding(tokens.spacing.card).testTag(SettingsSecondarySemantics.PIPELINE)) {
                OpenLessSegmentedControl(
                    selectedIndex = modeIndex,
                    labels = modes.map { it.localizedLabel(chinese) },
                    modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }.clearAndSetSemantics { },
                    enabled = enabled,
                    chinese = chinese,
                    onSelect = commitMode,
                )
                Row(Modifier.matchParentSize().selectableGroup()) {
                    modes.forEachIndexed { index, mode ->
                        var focused by remember { mutableStateOf(false) }
                        var armed by remember(enabled, pipeline) { mutableStateOf<Key?>(null) }
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .border(2.dp, if (focused) tokens.colors.focusIndicator else Color.Transparent, tokens.shapes.pill)
                                .testTag(SettingsSecondarySemantics.pipelineMode(mode.stableId))
                                .semantics {
                                    role = Role.Tab
                                    selected = mode == pipeline
                                    contentDescription = mode.localizedLabel(chinese)
                                    if (!enabled) disabled() else onClick {
                                        commitMode(index)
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
            OpenLessListRow(
                title = if (chinese) "自动润色" else "Auto polish",
                subtitle = if (chinese) "语音转写后自动优化表达 · 暂不可用" else "Improve wording after transcription · Unavailable",
                modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.POLISH),
                enabled = false,
            )
        }
        Column(Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PROVIDERS)) {
            ProviderFold(visible = listing.directAudio) {
                OpenLessListSection(
                    header = if (chinese) "多模态音频直出" else "Direct audio",
                    modifier = Modifier.testTag(SettingsSecondarySemantics.DIRECT_AUDIO),
                ) {
                    OpenLessListRow(
                        title = if (chinese) "端到端音频理解与润色" else "Audio transcription and editing",
                        subtitle = if (chinese) "多模态模型直接处理音频，无需独立语音识别阶段。"
                            else "Multimodal providers process speech input directly.",
                    )
                }
            }
            val groups = remember(listing.rows) { listing.rows.groupBy { it.kind } }
            // Keep all capability slots mounted across pipeline changes; text processing follows audio.
            for (kind in listOf(ProviderKind.ASR, ProviderKind.OMNI, ProviderKind.LLM)) {
                key(kind) {
                    ProviderGroup(kind, groups[kind].orEmpty(), protectedIds, enabled, onIntent, onRequestDelete, chinese)
                }
            }
            ProviderHint.entries.forEach { hint ->
                ProviderFold(visible = listing.hint == hint) {
                    val message = when (hint) {
                        ProviderHint.NO_MATCH -> if (chinese) "未找到匹配的提供商" else "No providers match this search."
                        ProviderHint.NO_MULTIMODAL -> if (chinese) "暂无多模态提供商" else "No multimodal providers configured"
                        ProviderHint.NO_TRADITIONAL -> if (chinese) "暂无传统模式提供商" else "No traditional providers configured"
                    }
                    BasicText(
                        message,
                        modifier = Modifier.testTag(SettingsSecondarySemantics.PROVIDER_HINT),
                        style = tokens.typography.footnote,
                    )
                }
            }
        }
        OpenLessListRow(
            title = if (chinese) "+ 添加提供商" else "+ Add provider",
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PROVIDER_ADD),
            enabled = enabled,
            chevron = true,
            onClick = { onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(null)) },
        )
    }
}

@Composable
private fun ProviderFold(
    visible: Boolean,
    initiallyVisible: Boolean = visible,
    hold: Boolean = false,
    onExited: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val motion = OpenLessTheme.tokens.motion
    if (motion.reduced) {
        if (visible) content()
        return
    }
    val transition = remember { MutableTransitionState(initiallyVisible) }
    if (!hold) transition.targetState = visible
    if (onExited != null && !transition.targetState && !transition.currentState && transition.isIdle) {
        SideEffect { onExited() }
    }
    AnimatedVisibility(
        visibleState = transition,
        modifier = if (visible) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() },
        enter = expandVertically(tween(motion.panelMillis), expandFrom = Alignment.Top) + fadeIn(tween(motion.panelMillis)),
        exit = shrinkVertically(tween(motion.panelMillis), shrinkTowards = Alignment.Top) + fadeOut(tween(motion.panelMillis)),
    ) { content() }
}

@Composable
private fun ProviderGroup(
    kind: ProviderKind,
    rows: List<ProviderUi>,
    protectedIds: Set<String>,
    enabled: Boolean,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    onRequestDelete: (ProviderUi) -> Unit,
    chinese: Boolean,
) {
    val reduced = OpenLessTheme.tokens.motion.reduced
    ProviderFold(visible = rows.isNotEmpty()) {
        var previous by remember { mutableStateOf(rows) }
        val liveIds = remember(rows) { rows.mapTo(mutableSetOf()) { it.id } }
        val previousIds = remember(previous) { previous.mapTo(mutableSetOf()) { it.id } }
        val retainedRows = remember(previous, rows, reduced) { providerTransitionRows(previous, rows, reduced) }
        SideEffect { previous = retainedRows }
        OpenLessListSection(
            header = if (kind == ProviderKind.LLM) {
                if (chinese) "文字处理" else "Text processing"
            } else kind.localizedLabel(chinese),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.providerGroup(kind.stableId)),
        ) {
            retainedRows.forEach { provider ->
                key(provider.id) {
                    val present = provider.id in liveIds
                    ProviderFold(
                        visible = present,
                        initiallyVisible = provider.id in previousIds,
                        hold = rows.isEmpty(),
                        onExited = { previous = previous.filterNot { it.id == provider.id } },
                    ) {
                        ProviderRow(provider, enabled && present, provider.id in protectedIds, onIntent, onRequestDelete, chinese)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(
    provider: ProviderUi,
    enabled: Boolean,
    protectedProvider: Boolean,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    onRequestDelete: (ProviderUi) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val status = if (provider.configured) {
        if (chinese) "已配置" else "Configured"
    } else {
        if (chinese) "未配置" else "Not configured"
    }
    val canChange = enabled && !protectedProvider
    val reason = if (!protectedProvider) null else {
        if (chinese) "请先配置并启用其他同类提供商" else "Set up and enable another provider of this type first"
    }
    val edit: () -> Unit = { if (enabled) onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(provider.id)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OpenLessListRow(
            title = provider.name,
            subtitle = status,
            modifier = Modifier.weight(1f).testTag(SettingsSecondarySemantics.provider(provider.id)),
            enabled = enabled,
            onClick = edit,
        )
        OpenLessSwitch(
            checked = provider.enabled,
            enabled = canChange,
            modifier = Modifier.testTag(SettingsSecondarySemantics.providerToggle(provider.id)).semantics {
                contentDescription = if (chinese) "切换 ${provider.name}" else "Toggle ${provider.name}"
                if (reason != null) stateDescription = reason
            },
            onCheckedChange = { next ->
                if (canChange && next != provider.enabled) onIntent(SettingsSecondaryIntent.ToggleProvider(provider.id))
            },
        )
        OpenLessIconButton(
            label = if (chinese) "删除 ${provider.name}" else "Delete ${provider.name}",
            state = OpenLessComponentState(enabled = canChange, stateDescription = reason),
            modifier = Modifier.testTag(SettingsSecondarySemantics.providerDelete(provider.id)),
            onClick = { if (canChange) onRequestDelete(provider) },
        ) { tint -> OpenLessFixedGlyph("x", tokens.spacing.icon, tint) }
    }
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
    onDismiss: () -> Unit,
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
