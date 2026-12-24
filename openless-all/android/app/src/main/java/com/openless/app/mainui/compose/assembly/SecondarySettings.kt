package com.openless.app.mainui.compose.assembly

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.secondary.settings.*

internal enum class PreviewStatus(val message: String) {
    Preview("Voice, keyboard and pipeline previews only. Changes are not applied."),
    ModelUnavailable("Model verification unavailable. Preview not applied."),
    ProviderUnavailable("Provider changes unavailable. Nothing was saved."),
    PermissionGranted("Microphone permission granted. Preview not applied."),
    PermissionDenied("Microphone permission denied. Retry or check system settings."),
    PermissionUnavailable("Cannot request microphone permission. Check system settings."),
}

internal enum class SettingsSurface { Sections, Capture, Editor, Picker }

internal class SettingsSession(modelId: Long, credentialId: Long, surface: SettingsSurface) {
    // Only request fences survive recreation. Never promote a preview to a committed snapshot.
    var state by mutableStateOf(restoreSettingsSecondary(SettingsSecondaryUiState().persisted().copy(
        nextModelCheckRequestId = modelId,
        nextCredentialValidationRequestId = credentialId,
    )))
        private set
    var status by mutableStateOf(PreviewStatus.Preview)

    init {
        // Restore only where the user was, never the contents of the editor.
        if (surface == SettingsSurface.Capture) {
            state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenCaptureMethodPortal).state
        }
        if (surface == SettingsSurface.Editor || surface == SettingsSurface.Picker) {
            state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenProviderConfiguration(null)).state
            if (surface == SettingsSurface.Picker) {
                state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenProviderPicker).state
            }
        }
    }

    fun dispatch(intent: SettingsSecondaryIntent, microphone: () -> Unit) {
        val before = state
        val step = reduceSettingsSecondary(before, intent)
        val next = step.state
        // SettingsToast announces a save; only show inline results from these partial capabilities.
        state = when (val effect = step.effect) {
            null -> next
            is SettingsSecondaryEffect.AutoSave -> {
                if (intent is SettingsSecondaryIntent.ToggleProvider) {
                    status = PreviewStatus.ProviderUnavailable
                    before
                } else {
                    status = PreviewStatus.Preview
                    next
                }
            }
            is SettingsSecondaryEffect.DeleteProvider, is SettingsSecondaryEffect.RestoreProvider -> {
                status = PreviewStatus.ProviderUnavailable
                before
            }
            is SettingsSecondaryEffect.CheckVoiceModel -> {
                status = PreviewStatus.ModelUnavailable
                reduceSettingsSecondary(next, SettingsSecondaryIntent.ModelCheckCompleted(
                    effect.request.requestId, effect.request.engine,
                    SettingsSecondaryModelCheckOutcome.Failed("Model check unavailable"),
                )).state
            }
            is SettingsSecondaryEffect.Platform -> when (val request = effect.intent) {
                SettingsSecondaryPlatformIntent.RequestMicrophonePermission -> {
                    microphone()
                    next
                }
                is SettingsSecondaryPlatformIntent.ValidateProviderCredential -> {
                    // Its attached auto-save is conditional on validation, never a storage request here.
                    status = PreviewStatus.ProviderUnavailable
                    reduceSettingsSecondary(next, SettingsSecondaryIntent.CredentialValidationCompleted(
                        request.requestId, request.draft,
                        SettingsSecondaryCredentialOutcome.Rejected("Validation unavailable. Nothing was saved."),
                    )).state
                }
            }
        }.copy(toast = null)
    }
}

internal fun previewStatusMessage(status: PreviewStatus, chinese: Boolean): String = when (status) {
    PreviewStatus.Preview -> if (chinese) "语音、键盘与流水线仅为预览，改动不会生效。" else "Voice, keyboard and pipeline previews only. Changes are not applied."
    PreviewStatus.ModelUnavailable -> if (chinese) "模型校验暂不可用，预览未生效。" else "Model verification unavailable. Preview not applied."
    PreviewStatus.ProviderUnavailable -> if (chinese) "提供方改动暂不可用，未保存任何内容。" else "Provider changes unavailable. Nothing was saved."
    PreviewStatus.PermissionGranted -> if (chinese) "麦克风权限已授予，预览未生效。" else "Microphone permission granted. Preview not applied."
    PreviewStatus.PermissionDenied -> if (chinese) "麦克风权限被拒绝，重试或检查系统设置。" else "Microphone permission denied. Retry or check system settings."
    PreviewStatus.PermissionUnavailable -> if (chinese) "无法申请麦克风权限，请检查系统设置。" else "Cannot request microphone permission. Check system settings."
}

private fun unavailableDestinationTitle(entry: SettingsEntry, chinese: Boolean): String = when (entry) {
    SettingsEntry.Typing -> if (chinese) "打字设置" else "Typing"
    SettingsEntry.Installation -> if (chinese) "添加键盘" else "Installation"
    else -> if (chinese) entry.chinese else entry.english
}

/**
 * Settings pages owned by later settings issues have no implementation at the pinned
 * base. The typed destination still pushes, owns its own back action and reports the
 * gap truthfully instead of showing an empty search result or a fake success state.
 */
@Composable
private fun UnavailableSettingsDestination(
    entry: SettingsEntry,
    title: String,
    message: String,
    close: () -> Unit,
) {
    ChildPage(onBack = close, popsPage = true) {
        OpenLessEmptyState(
            title = title,
            message = message,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SecondarySettings(
    entry: SettingsEntry,
    returnToViews: () -> Unit,
    close: () -> Unit,
    languageTag: String? = null,
) {
    // Resolve the preview language before the unavailable-page early return so the
    // placeholder destination title and description follow the same locale as the
    // editable secondary settings instead of bypassing the language choice.
    val chinese = openlessIsChinese(languageTag)
    val unavailableMessage = settingsDestinationUnavailableMessage(entry, chinese)
    if (unavailableMessage != null) {
        UnavailableSettingsDestination(
            entry,
            unavailableDestinationTitle(entry, chinese),
            unavailableMessage,
            close,
        )
        return
    }
    // The query starts empty: the localized entry label must not seed the search field,
    // otherwise a Chinese entry label fails the English keyword matching and hides the
    // opened section. The stable group identity below carries section admission instead.
    val entryGroup = when (entry) {
        SettingsEntry.Voice -> SettingsSecondarySectionGroup.VOICE
        SettingsEntry.Keyboard -> SettingsSecondarySectionGroup.KEYBOARD
        SettingsEntry.Developer -> SettingsSecondarySectionGroup.DEVELOPER
        SettingsEntry.Typing, SettingsEntry.Installation -> SettingsSecondarySectionGroup.OTHER
    }
    var modelId by rememberSaveable { mutableLongStateOf(0L) }
    var credentialId by rememberSaveable { mutableLongStateOf(0L) }
    var query by remember(entry, languageTag) { mutableStateOf("") }
    var surface by rememberSaveable { mutableStateOf(SettingsSurface.Sections) }
    val session = remember { SettingsSession(modelId, credentialId, surface) }
    val microphone = rememberMicrophoneRequest { session.status = it }
    fun send(intent: SettingsSecondaryIntent) {
        session.dispatch(intent, microphone)
        surface = when (session.state.overlay) {
            SettingsSecondaryOverlay.None -> SettingsSurface.Sections
            SettingsSecondaryOverlay.CaptureMethodPortal -> SettingsSurface.Capture
            is SettingsSecondaryOverlay.ProviderConfiguration -> SettingsSurface.Editor
            is SettingsSecondaryOverlay.ProviderPickerPortal -> SettingsSurface.Picker
        }
        modelId = session.state.nextModelCheckRequestId
        credentialId = session.state.nextCredentialValidationRequestId
    }
    // The explicit candidate is debug-only. Keep rollback one level below Developer,
    // separate from both the product chrome and the host's failure recovery.
    var renderer by rememberSaveable(entry) { mutableStateOf(false) }
    val developer = entry == SettingsEntry.Developer
    val overlay = session.state.isOverlayOpen
    val clearQuery = query.isNotEmpty()
    ShellLevel(open = developer && renderer && !overlay, push = true, source = {
        ChildPage(
            onBack = {
                when {
                    session.state.overlay is SettingsSecondaryOverlay.ProviderPickerPortal ->
                        send(SettingsSecondaryIntent.CancelProviderPicker)
                    session.state.isOverlayOpen -> send(SettingsSecondaryIntent.CloseOverlay)
                    clearQuery -> query = ""
                    else -> close()
                }
            },
            popsPage = !overlay && !clearQuery,
            actions = {
                if (developer && !overlay) {
                    OpenLessSemanticButton(
                        label = if (chinese) "调试渲染器" else "Debug renderer",
                        onClick = { renderer = true },
                    )
                }
            },
        ) {
            Feedback(previewStatusMessage(session.status, chinese))
            SettingsSecondaryScreen(
                state = session.state,
                group = entryGroup,
                query = query,
                onQueryChange = { query = settingsSecondaryBoundedQuery(it) },
                onIntent = ::send,
                chinese = chinese,
                modifier = Modifier.weight(1f),
            )
        }
    }) {
        ChildPage(onBack = { renderer = false }, popsPage = true) {
            OpenLessSemanticButton(
                label = if (chinese) "返回视图" else "Return to Views",
                onClick = returnToViews,
            )
        }
    }
}
