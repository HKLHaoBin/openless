package com.openless.app.mainui.compose.secondary.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.tween
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessSearchField
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme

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
    // empty (initial entry, after clearing the query, or after back restores the
    // anchor). Once a query is present every section converges on an actual keyword
    // match: the opened group is no longer force-admitted by its identity, so an
    // unrelated query cannot keep a non-matching section on screen. Clearing the
    // query drops back to the empty-query anchor; the host's back handler already
    // restores the anchor when the query is cleared.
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
            listOf("keyboard", "height", "position", "vibration", "volume", "dictus", "reset") +
                settingsSecondaryNormalizedQuery(VOICE_BUTTON_POSITION_LABEL) +
                DictusSnapLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
                DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.label) },
        )
    val developerMatches = queryIsBlank && group == SettingsSecondarySectionGroup.DEVELOPER ||
        settingsSecondarySectionMatches(
            normalizedQuery,
            listOf("developer", "pipeline", "traditional", "multimodal", "provider", "add"),
        )
    val visibleProviders = if (normalizedQuery.isBlank()) state.providers else state.providers.filter {
        settingsSecondaryProviderMatches(it.name, normalizedQuery)
    }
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
                if (keyboardMatches) KeyboardSettingsSection(state, onIntent, chinese)
                if (developerMatches || visibleProviders.isNotEmpty()) {
                    DeveloperSettingsSection(state.copy(providers = visibleProviders), onIntent, chinese)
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
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    SettingsSecondarySection(if (chinese) "键盘" else "Keyboard", SettingsSecondarySemantics.KEYBOARD_SECTION) {
        DictusKeyboardPreview(state.keyboard, Modifier.testTag(SettingsSecondarySemantics.DICTUS_PREVIEW), chinese)
        SnapControl(
            if (chinese) "键盘高度" else "Keyboard height",
            state.keyboard.height,
            SettingsSecondarySemantics.KEYBOARD_HEIGHT,
            enabled = !state.isOverlayOpen,
            chinese = chinese,
        ) {
            onIntent(SettingsSecondaryIntent.SetKeyboardHeight(it))
        }
        VoiceButtonPositionControl(
            state.keyboard.voiceButtonPosition,
            enabled = !state.isOverlayOpen,
            chinese = chinese,
        ) {
            onIntent(SettingsSecondaryIntent.SetVoiceButtonPosition(it))
        }
        SnapControl(
            if (chinese) "震动" else "Vibration",
            state.keyboard.vibration,
            SettingsSecondarySemantics.VIBRATION,
            enabled = !state.isOverlayOpen,
            chinese = chinese,
        ) {
            onIntent(SettingsSecondaryIntent.SetVibration(it))
        }
        SnapControl(
            if (chinese) "音量" else "Volume",
            state.keyboard.volume,
            SettingsSecondarySemantics.VOLUME,
            enabled = !state.isOverlayOpen,
            chinese = chinese,
        ) {
            onIntent(SettingsSecondaryIntent.SetVolume(it))
        }
        OpenLessSemanticButton(
            label = if (chinese) "重置键盘" else "Reset keyboard",
            state = OpenLessComponentState(
                enabled = !state.isOverlayOpen,
                contentDescription = if (chinese) "重置键盘设置" else "Reset keyboard settings",
            ),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.KEYBOARD_RESET),
            onClick = { onIntent(SettingsSecondaryIntent.ResetKeyboard) },
        )
    }
}

@Composable
private fun DictusKeyboardPreview(
    state: KeyboardSettingsState,
    modifier: Modifier = Modifier,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    val height = state.height.previewHeightDp.dp
    OpenLessGlassSurface(
        modifier = modifier.fillMaxWidth().height(height),
        contentDescription = if (chinese) "DictusEngine 键盘预览" else "DictusEngine keyboard preview",
    ) {
        Column(Modifier.fillMaxSize().padding(tokens.spacing.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (state.voiceButtonPosition == DictusVoiceButtonPosition.LEFT) {
                    DictusMicrophoneIcon()
                    BasicText("DictusEngine", style = tokens.typography.subhead)
                } else {
                    BasicText("DictusEngine", style = tokens.typography.subhead)
                    DictusMicrophoneIcon()
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(8) { Box(Modifier.weight(1f).height(24.dp).background(tokens.colors.surfaceMuted, tokens.shapes.control)) }
            }
        }
    }
}

private val ColorBlue = androidx.compose.ui.graphics.Color(0xFF3D7EFF)

@Composable
private fun DictusMicrophoneIcon() {
    val tokens = OpenLessTheme.tokens
    Box(
        Modifier.size(30.dp).background(ColorBlue, CircleShape),
        contentAlignment = Alignment.Center,
    ) { BasicText("麦", style = tokens.typography.caption.copy(color = tokens.colors.onAccent)) }
}

@Composable
private fun VoiceButtonPositionControl(
    value: DictusVoiceButtonPosition,
    enabled: Boolean,
    chinese: Boolean,
    onSelected: (DictusVoiceButtonPosition) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val title = if (chinese) "语音按钮位置" else VOICE_BUTTON_POSITION_LABEL
    Column(
        Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.VOICE_BUTTON_POSITION),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(title, style = tokens.typography.body)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DictusVoiceButtonPosition.entries.forEach { position ->
                OpenLessSemanticButton(
                    label = position.localizedLabel(chinese),
                    state = OpenLessComponentState(
                        enabled = enabled,
                        selected = value == position,
                        contentDescription = if (chinese) {
                            "$title: ${position.localizedLabel(chinese)}"
                        } else {
                            "$VOICE_BUTTON_POSITION_LABEL: ${position.label}"
                        },
                    ),
                    modifier = Modifier.weight(1f),
                    onClick = { onSelected(position) },
                )
            }
        }
    }
}

@Composable
private fun <T> SnapControl(
    label: String,
    value: T,
    tag: String,
    enabled: Boolean,
    chinese: Boolean,
    onSelected: (DictusSnapLevel) -> Unit,
) {
    val tokens = OpenLessTheme.tokens
    val selected = when (value) {
        is DictusSnapLevel -> value
        is DictusVoiceButtonPosition -> if (value == DictusVoiceButtonPosition.LEFT) DictusSnapLevel.MEDIUM_LOW else DictusSnapLevel.HIGH
        else -> DictusSnapLevel.MEDIUM_LOW
    }
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(label, style = tokens.typography.body)
            BasicText(selected.localizedLabel(chinese), style = tokens.typography.footnote)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DictusSnapLevel.entries.forEach { level ->
                OpenLessSemanticButton(
                    label = level.localizedLabel(chinese),
                    state = OpenLessComponentState(
                        enabled = enabled,
                        selected = selected == level,
                        contentDescription = if (chinese) "$label: ${level.localizedLabel(chinese)}" else "$label: ${level.label}",
                    ),
                    modifier = Modifier.weight(1f),
                    onClick = { onSelected(level) },
                )
            }
        }
    }
}

@Composable
private fun DeveloperSettingsSection(
    state: SettingsSecondaryUiState,
    onIntent: (SettingsSecondaryIntent) -> Unit,
    chinese: Boolean,
) {
    val tokens = OpenLessTheme.tokens
    SettingsSecondarySection(if (chinese) "开发者" else "Developer", SettingsSecondarySemantics.DEVELOPER_SECTION) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
            PipelineMode.entries.forEach { mode ->
                OpenLessSemanticButton(
                    label = mode.localizedLabel(chinese),
                    state = OpenLessComponentState(
                        enabled = !state.isOverlayOpen,
                        selected = state.pipeline == mode,
                        contentDescription = if (chinese) "流程：${mode.localizedLabel(chinese)}" else "Pipeline: ${mode.label}",
                    ),
                    modifier = Modifier.weight(1f).testTag("${SettingsSecondarySemantics.PIPELINE}.${mode.stableId}"),
                    onClick = { onIntent(SettingsSecondaryIntent.SelectPipeline(mode)) },
                )
            }
        }
        if (state.pipeline == PipelineMode.MULTIMODAL) {
            BasicText(if (chinese) "多模态提供商" else "Multimodal providers", style = tokens.typography.subhead)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = tween(OpenLessTheme.tokens.motion.controlMillis))
                .testTag(SettingsSecondarySemantics.PROVIDERS),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            state.providers.forEach { provider ->
                ProviderRow(provider, !state.isOverlayOpen, onIntent, chinese)
            }
        }
        OpenLessSemanticButton(
            label = if (chinese) "+ 添加提供商" else "+ Add provider",
            state = OpenLessComponentState(
                enabled = !state.isOverlayOpen,
                contentDescription = if (chinese) "添加提供商" else "Add provider",
            ),
            modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.PROVIDER_CONFIG),
            onClick = { onIntent(SettingsSecondaryIntent.OpenProviderConfiguration(null)) },
        )
    }
}

@Composable
private fun ProviderRow(provider: ProviderUi, enabled: Boolean, onIntent: (SettingsSecondaryIntent) -> Unit, chinese: Boolean) {
    val tokens = OpenLessTheme.tokens
    OpenLessGlassSurface(modifier = Modifier.fillMaxWidth().testTag(SettingsSecondarySemantics.provider(provider.id))) {
        Row(
            Modifier.fillMaxWidth().padding(tokens.spacing.card),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(provider.name, style = tokens.typography.body)
                BasicText(
                    if (provider.configured) if (chinese) "已配置" else "Configured"
                    else if (chinese) "未配置" else "Not configured",
                    style = tokens.typography.footnote,
                )
            }
            OpenLessSemanticButton(
                label = if (provider.enabled) if (chinese) "开启" else "On" else if (chinese) "关闭" else "Off",
                state = OpenLessComponentState(
                    enabled = enabled,
                    selected = provider.enabled,
                    contentDescription = if (chinese) "切换 ${provider.name}" else "Toggle ${provider.name}",
                ),
                modifier = Modifier.testTag(SettingsSecondarySemantics.providerToggle(provider.id)),
                onClick = { onIntent(SettingsSecondaryIntent.ToggleProvider(provider.id)) },
            )
            OpenLessSemanticButton(
                label = if (chinese) "配置" else "Configure",
                state = OpenLessComponentState(
                    enabled = enabled,
                    contentDescription = if (chinese) "配置 ${provider.name}" else "Configure ${provider.name}",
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
                onClick = { onIntent(SettingsSecondaryIntent.DeleteProvider(provider.id)) },
            )
        }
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
private fun BoxScope.SettingsPortalSurface(tag: String, high: Boolean = false, chinese: Boolean, content: @Composable () -> Unit) {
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
