package com.openless.app.mainui.compose.keyboard

import androidx.compose.runtime.Immutable

/**
 * #72 Typing settings and keyboard installation guidance.
 *
 * Enabled (the IME is registered and enabled for this user) and default (this IME
 * is the currently selected input method) are independent states. A missing or
 * unreadable capability query must render [AvailabilityState.Unknown]; it must
 * never be presented as enabled or as the default keyboard.
 */
enum class AvailabilityState {
    /** Queried successfully and the capability applies to OpenLess. */
    Available,

    /** Queried successfully and the capability does not apply. */
    Unavailable,

    /** The query seam is absent, failed, or returned an unreadable result. */
    Unknown,
}

/** One immutable, presentation-only capability row. No Android framework object crosses this contract. */
@Immutable
data class KeyboardCapabilityState(
    val enabled: AvailabilityState = AvailabilityState.Unknown,
    val default: AvailabilityState = AvailabilityState.Unknown,
    /** True while a system settings portal request is in flight; old state stays visible and untouched. */
    val openingSystemSettings: Boolean = false,
) {
    init {
        require(!(openingSystemSettings && enabled == AvailabilityState.Unknown && default == AvailabilityState.Unknown)) {
            "Opening system settings requires an already queried or explicitly unknown capability record"
        }
    }

    val enabledLabel: String
        get() = stateLabel(enabled)

    val defaultLabel: String
        get() = stateLabel(default)

    fun copyCapability(
        enabled: AvailabilityState = this.enabled,
        default: AvailabilityState = this.default,
        openingSystemSettings: Boolean = this.openingSystemSettings,
    ): KeyboardCapabilityState = copy(
        enabled = enabled,
        default = default,
        openingSystemSettings = openingSystemSettings,
    )

    private fun stateLabel(state: AvailabilityState): String = when (state) {
        AvailabilityState.Available -> "已开启"
        AvailabilityState.Unavailable -> "未开启"
        AvailabilityState.Unknown -> "未知"
    }

    companion object {
        internal val INITIAL = KeyboardCapabilityState()

        /** The stable Compose test tags for the two independent capability rows. */
        const val ROW_ENABLED = "keyboard.capability.enabled"
        const val ROW_DEFAULT = "keyboard.capability.default"
        const val ACTION_OPEN_SYSTEM_SETTINGS = "keyboard.action.openSystemSettings"
    }
}

/** User intents only. Every side effect (IME query, system settings intent, Activity launch) runs at the host/port. */
sealed interface KeyboardSettingsIntent {
    /** Refresh the two capability records from the native seam. */
    data object Refresh : KeyboardSettingsIntent

    /** Open the system input-method settings portal through the native owner. */
    data object OpenSystemSettings : KeyboardSettingsIntent

    /** A system settings request returned; the screen must re-query capability state on return. */
    data object SystemSettingsReturned : KeyboardSettingsIntent

    /** The portal request could not be launched; capability state is unchanged and the result is unknown pending a new query. */
    data object SystemSettingsUnavailable : KeyboardSettingsIntent
}

/** Typing preference rows owned by this destination. Values mirror the existing keyboard settings Activity until a dedicated native store lands. */
@Immutable
data class TypingPreferencesState(
    val defaultLayout: String = "",
    val autoLearn: Boolean = false,
    val syncDictionary: Boolean = false,
)

/** Typed reduction for the #72 destination. Pure and immutable; no platform call lives here. */
@Immutable
data class KeyboardSettingsState(
    val keyboard: KeyboardCapabilityState = KeyboardCapabilityState.INITIAL,
    val typing: TypingPreferencesState = TypingPreferencesState(),
)

sealed interface KeyboardSettingsEffect {
    /** Query IME enabled/default state through the native seam. */
    data object QueryState : KeyboardSettingsEffect

    /** Launch the system input-method settings portal through the native owner. */
    data object OpenSystemSettings : KeyboardSettingsEffect
}

data class KeyboardSettingsReduction(
    val state: KeyboardSettingsState,
    val effect: KeyboardSettingsEffect?,
)

/**
 * Reduce a typed intent against the immutable state. A cancelled or interrupted
 * portal path keeps the previous capability record; no success state is written
 * from a request alone.
 */
fun reduceKeyboardSettings(
    state: KeyboardSettingsState,
    intent: KeyboardSettingsIntent,
): KeyboardSettingsReduction = when (intent) {
    KeyboardSettingsIntent.Refresh -> KeyboardSettingsReduction(state, KeyboardSettingsEffect.QueryState)

    KeyboardSettingsIntent.OpenSystemSettings -> {
        // The busy record requires an already queried capability record; when both
        // records are Unknown the entry stays disabled and no busy state is written.
        val recordQueried = state.keyboard.enabled != AvailabilityState.Unknown ||
            state.keyboard.default != AvailabilityState.Unknown
        val nextKeyboard = if (recordQueried) {
            state.keyboard.copyCapability(openingSystemSettings = true)
        } else {
            state.keyboard
        }
        KeyboardSettingsReduction(state.copy(keyboard = nextKeyboard), KeyboardSettingsEffect.OpenSystemSettings)
    }

    KeyboardSettingsIntent.SystemSettingsReturned -> {
        // Return from the system portal: clear the busy flag and re-query. Old
        // capability state remains on screen until the seam supplies a fresh record.
        val settled = state.keyboard.copyCapability(openingSystemSettings = false)
        KeyboardSettingsReduction(state.copy(keyboard = settled), KeyboardSettingsEffect.QueryState)
    }

    KeyboardSettingsIntent.SystemSettingsUnavailable -> {
        val settled = state.keyboard.copyCapability(openingSystemSettings = false)
        KeyboardSettingsReduction(state.copy(keyboard = settled), null)
    }
}

/** Apply a fresh capability record returned by the native seam. Out-of-generation results are dropped by the owner. */
fun KeyboardSettingsState.applyCapability(
    enabled: AvailabilityState,
    default: AvailabilityState,
): KeyboardSettingsState = copy(
    keyboard = keyboard.copyCapability(enabled = enabled, default = default, openingSystemSettings = false),
)
