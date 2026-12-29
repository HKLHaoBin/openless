package com.openless.app.mainui.compose.secondary.settings

import androidx.compose.runtime.Immutable

/** Stable semantics identifiers for the M11 settings-secondary seam. */
object SettingsSecondarySemantics {
    const val ROOT = "openless.settings.secondary"
    const val VOICE_SECTION = "$ROOT.voice"
    const val KEYBOARD_SECTION = "$ROOT.keyboard"
    const val DEVELOPER_SECTION = "$ROOT.developer"
    const val ENGINE = "$VOICE_SECTION.engine"
    const val MODEL_CHECK = "$VOICE_SECTION.model_check"
    const val MICROPHONE_PERMISSION = "$VOICE_SECTION.microphone_permission"
    const val CAPTURE_METHOD = "$VOICE_SECTION.capture_method"
    const val CAPTURE_METHOD_PORTAL = "$CAPTURE_METHOD.portal"
    const val DICTUS_PREVIEW = "$KEYBOARD_SECTION.dictus_preview"
    const val KEYBOARD_HEIGHT = "$KEYBOARD_SECTION.height"
    const val VOICE_BUTTON_POSITION = "$KEYBOARD_SECTION.voice_button_position"
    const val VIBRATION = "$KEYBOARD_SECTION.vibration"
    const val VOLUME = "$KEYBOARD_SECTION.volume"
    const val VOLUME_TIER = "$VOLUME.tier"
    const val KEYBOARD_RESET = "$KEYBOARD_SECTION.reset"
    const val PIPELINE = "$DEVELOPER_SECTION.pipeline"
    const val PROVIDERS = "$DEVELOPER_SECTION.providers"
    const val PROVIDER_PICKER = "$DEVELOPER_SECTION.provider_picker"
    const val CANCEL_PROVIDER_PICKER = "$PROVIDER_PICKER.cancel"
    const val PROVIDER_CONFIG = "$DEVELOPER_SECTION.provider_config"
    const val PROVIDER_NAME = "$PROVIDER_CONFIG.name"
    const val PROVIDER_API_KEY = "$PROVIDER_CONFIG.api_key"
    const val PROVIDER_VALIDATION = "$PROVIDER_CONFIG.validation"
    const val PROVIDER_VALIDATE = "$PROVIDER_CONFIG.validate"
    const val CLOSE_OVERLAY = "$ROOT.close_overlay"
    const val TOAST = "$ROOT.toast"
    const val UNDO_DELETE = "$ROOT.undo_delete"
    const val DISMISS_TOAST = "$ROOT.dismiss_toast"

    fun provider(id: String): String = "$PROVIDERS.$id"
    fun providerToggle(id: String): String = "${provider(id)}.toggle"
    fun providerDelete(id: String): String = "${provider(id)}.delete"
    fun providerGroup(kind: String): String = "$PROVIDERS.group.$kind"
    /** Stable per-pipeline-mode locator (DEV-01 segmented control semantic identity). */
    fun pipelineMode(mode: String): String = "$PIPELINE.mode.$mode"
    /** Capability-boundary locator for the unavailable auto-polish entry (no typed state/intent yet). */
    const val POLISH = "$DEVELOPER_SECTION.polish"
}

@Immutable
data class SettingsSecondaryStaticContract(
    val portalZIndex: Float = SETTINGS_SECONDARY_PORTAL_Z_INDEX,
    val pickerZIndex: Float = SETTINGS_SECONDARY_PICKER_Z_INDEX,
    /** #67 P14: discrete haptic and volume tiers each have four steps. */
    val keyboardFeedbackStepCount: Int = DictusHapticLevel.entries.size,
    /** #67 P14: height slider step count between 90% and 120% at 5% steps (7 positions). */
    val keyboardHeightStepCount: Int =
        (KeyboardHeight.MAX_PERCENT - KeyboardHeight.MIN_PERCENT) / KeyboardHeight.STEP_PERCENT + 1,
    val sheetCornerRadiusDp: Int = 32,
    val sheetMasksUnderlyingPage: Boolean = true,
    val toastBlocksPointerInput: Boolean = false,
) {
    init {
        require(portalZIndex > pickerZIndex)
        require(keyboardFeedbackStepCount == 4)
        require(keyboardHeightStepCount == 7)
        require(sheetCornerRadiusDp == 32)
    }
}
