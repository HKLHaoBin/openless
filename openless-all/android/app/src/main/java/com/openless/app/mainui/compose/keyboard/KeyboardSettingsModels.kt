package com.openless.app.mainui.compose.keyboard

import androidx.compose.runtime.Immutable
import java.util.Locale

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
    /**
     * Non-null when the most recent portal request could not be launched. The previous
     * capability record and preference rows stay untouched; the message is an accessible
     * retryable error, not a silent failure. Null means no launch error.
     */
    val launchError: String? = null,
    /** The original failed action, retained so the retry row replays the same entry. Null when no error. */
    val failedAction: KeyboardSettingsIntent? = null,
    /**
     * Stable retry identity for the retained failure: the failed action plus its failure
     * event number, so the retry row's key arm/focus state is isolated from any other row
     * that binds the same slot after the retained error is replaced by a newer failure. The
     * row id is derived from this pair; an empty value means no retained failure.
     */
    val failedRowId: String = "",
    /**
     * The action currently being launched while busy; retained so the busy announcement and
     * later failure copy name the real entry (system portal, picker, or native settings page)
     * instead of a generic system-settings label. Null when no launch request is in flight.
     */
    val pendingAction: KeyboardSettingsIntent? = null,
    /**
     * Monotonic sequence number of the most recent launch failure. Every failed dispatch
     * increments it, so two consecutive failures that settle to the same message and the
     * same action still produce a distinct value; the destination's scroll/announce effect
     * keys on this event instead of the message text, which would stay unchanged and skip
     * the second feedback pass. This number is the retained failure's stable identity: it is
     * never reset when the error message or row presentation is cleared, so a stale retry
     * callback left over after the retained row was replaced cannot match a newer failure of
     * the same entry. Zero means no failure has been recorded.
     */
    val failureEvent: Long = 0L,
) {
    val enabledLabel: String
        get() = enabledStateLabel(enabled)

    val defaultLabel: String
        get() = defaultStateLabel(default)

    fun copyCapability(
        enabled: AvailabilityState = this.enabled,
        default: AvailabilityState = this.default,
        openingSystemSettings: Boolean = this.openingSystemSettings,
        launchError: String? = this.launchError,
        failedAction: KeyboardSettingsIntent? = this.failedAction,
        failureEvent: Long = this.failureEvent,
        pendingAction: KeyboardSettingsIntent? = this.pendingAction,
        failedRowId: String = this.failedRowId,
    ): KeyboardCapabilityState = copy(
        enabled = enabled,
        default = default,
        openingSystemSettings = openingSystemSettings,
        launchError = launchError,
        failedAction = failedAction,
        failureEvent = failureEvent,
        pendingAction = pendingAction,
        failedRowId = failedRowId,
    )

    // Enabled and default are independent presentation states, so their copy must not reuse one
    // shared on/off wording: an enabled-but-not-default keyboard would otherwise show both
    // "enabled" and "disabled" on the two rows. The enabled row names registration state; the
    // default row names the selected-input-method state; Unknown stays neutral on both rows.
    private fun enabledStateLabel(state: AvailabilityState): String = when (state) {
        AvailabilityState.Available -> stateText("已启用", "Enabled")
        AvailabilityState.Unavailable -> stateText("未启用", "Disabled")
        AvailabilityState.Unknown -> stateText("未知", "Unknown")
    }

    private fun defaultStateLabel(state: AvailabilityState): String = when (state) {
        AvailabilityState.Available -> stateText("已设为默认", "Set as default")
        AvailabilityState.Unavailable -> stateText("未设为默认", "Not set as default")
        AvailabilityState.Unknown -> stateText("未知", "Unknown")
    }

    private fun stateText(zh: String, en: String): String =
        if (Locale.getDefault().language.equals("zh", ignoreCase = true)) zh else en

    companion object {
        internal val INITIAL = KeyboardCapabilityState()

        /** The stable Compose test tags for the two independent capability rows. */
        const val ROW_ENABLED = "keyboard.capability.enabled"
        const val ROW_DEFAULT = "keyboard.capability.default"
        const val ACTION_OPEN_SYSTEM_SETTINGS = "keyboard.action.openSystemSettings"
        const val ACTION_CHOOSE_DEFAULT_KEYBOARD = "keyboard.action.chooseDefaultKeyboard"
        const val ACTION_OPEN_KEYBOARD_SETTINGS = "keyboard.action.openKeyboardSettings"
        const val ERROR_LAUNCH_FAILED = "keyboard.error.launchFailed"
    }
}

/** User intents only. Every side effect (IME query, system settings intent, Activity launch) runs at the host/port. */
sealed interface KeyboardSettingsIntent {
    /** Refresh the two capability records and typing preferences from the native seam. */
    data object Refresh : KeyboardSettingsIntent

    /** Open the system input-method settings portal through the native owner. */
    data object OpenSystemSettings : KeyboardSettingsIntent

    /** Open the system input-method picker so the user can select OpenLess as the default keyboard. */
    data object ChooseDefaultKeyboard : KeyboardSettingsIntent

    /** Open the existing native keyboard settings Activity (`OpenLessKeyboardSettingsActivity`). */
    data object OpenKeyboardSettings : KeyboardSettingsIntent

    /** A system settings request returned; the screen must re-query capability state on return. */
    data object SystemSettingsReturned : KeyboardSettingsIntent

    /** The portal request could not be launched; capability state is unchanged and the result is unknown pending a new query. */
    data class SystemSettingsUnavailable(
        val message: String,
        /** The original failed action, so the retry row replays the same portal, picker or native settings entry. */
        val failedAction: KeyboardSettingsIntent,
    ) : KeyboardSettingsIntent

    /** Clear the retained launch error after the user retries the portal. */
    data object ClearLaunchError : KeyboardSettingsIntent

    /**
     * Replay the retained failed entry. The retry row carries the original failed action
     * together with the failure event it was bound to; the reducer only replays when that
     * pair still matches the retained failure, so a stale press left over after the failure
     * row was replaced by a newer failure neither changes state nor dispatches a command.
     */
    data class RetryFailedLaunch(
        val failedAction: KeyboardSettingsIntent,
        val failureEvent: Long,
    ) : KeyboardSettingsIntent
}

/**
 * Readability of one typing preference mirrored from the existing native keyboard
 * settings store. [PreferenceAvailability] separates a real read result from an
 * unreadable/unavailable field; a missing seam must never be presented as a default
 * boolean or an empty configured layout.
 */
enum class PreferenceAvailability {
    /** Preference read successfully from the native store. */
    Readable,

    /** The native store or field is unavailable; the row must be marked unknown rather than showing a default. */
    Unavailable,
}

/** Typing preference rows owned by this destination. Values mirror the existing keyboard settings Activity. */
@Immutable
data class TypingPreferencesState(
    val hapticEnabled: Boolean = false,
    val cloudPinyinEnabled: Boolean = false,
    val publicDictionaryUpdates: Boolean = false,
    val englishSuggestionsEnabled: Boolean = false,
    /** Per-field readability: a readable row keeps its own evidence even when another row is missing or failed. */
    val hapticReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val cloudPinyinReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val publicDictionaryReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val englishSuggestionsReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    /** Group readability retained for the whole mirrored record; a row judges itself from its own field readability. */
    val availability: PreferenceAvailability = PreferenceAvailability.Unavailable,
) {
    val readable: Boolean
        get() = availability == PreferenceAvailability.Readable

    private fun fieldReadable(readability: PreferenceFieldReadability): Boolean =
        readability == PreferenceFieldReadability.Readable

    val hapticRowReadable: Boolean get() = fieldReadable(hapticReadability)
    val cloudPinyinRowReadable: Boolean get() = fieldReadable(cloudPinyinReadability)
    val publicDictionaryRowReadable: Boolean get() = fieldReadable(publicDictionaryReadability)
    val englishSuggestionsRowReadable: Boolean get() = fieldReadable(englishSuggestionsReadability)

    /** Label for a mirrored boolean row; unknown rows expose the unread state instead of a default switch. */
    fun switchLabel(checked: Boolean): String = switchLabel(
        checked,
        if (readable) PreferenceFieldReadability.Readable else PreferenceFieldReadability.MissingKey,
    )

    /** Per-row label: only a [PreferenceFieldReadability.Readable] row shows its stored on/off state. */
    fun switchLabel(checked: Boolean, readability: PreferenceFieldReadability): String = when {
        fieldReadable(readability) -> if (checked) switchText("已开启", "Enabled") else switchText("未开启", "Disabled")
        else -> switchText("未知", "Unknown")
    }

    private fun switchText(zh: String, en: String): String =
        if (Locale.getDefault().language.equals("zh", ignoreCase = true)) zh else en

    companion object {
        /** The stable Compose test tags for the mirrored typing preference rows. */
        const val ROW_HAPTIC = "keyboard.typing.hapticEnabled"
        const val ROW_CLOUD_PINYIN = "keyboard.typing.cloudPinyinEnabled"
        const val ROW_PUBLIC_DICTIONARY = "keyboard.typing.publicDictionaryUpdates"
        const val ROW_ENGLISH_SUGGESTIONS = "keyboard.typing.englishSuggestionsEnabled"
    }
}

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

    /** Launch the system input-method picker through the native owner. */
    data object ChooseDefaultKeyboard : KeyboardSettingsEffect

    /** Launch the existing native keyboard settings Activity through the native owner. */
    data object OpenKeyboardSettings : KeyboardSettingsEffect
}

data class KeyboardSettingsReduction(
    val state: KeyboardSettingsState,
    val effect: KeyboardSettingsEffect?,
)

/**
 * Exhaustive intent-to-effect mapping for the three launch entries. A lookup table keeps
 * the reducer's outer [when] the only place that narrows the sealed intent type; no nested
 * [when] over a [KeyboardSettingsIntent] leaves a sealed member unlisted.
 */
private val LAUNCH_EFFECTS: Map<KeyboardSettingsIntent, KeyboardSettingsEffect> = mapOf(
    KeyboardSettingsIntent.OpenSystemSettings to KeyboardSettingsEffect.OpenSystemSettings,
    KeyboardSettingsIntent.ChooseDefaultKeyboard to KeyboardSettingsEffect.ChooseDefaultKeyboard,
    KeyboardSettingsIntent.OpenKeyboardSettings to KeyboardSettingsEffect.OpenKeyboardSettings,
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

    KeyboardSettingsIntent.OpenSystemSettings,
    KeyboardSettingsIntent.ChooseDefaultKeyboard,
    KeyboardSettingsIntent.OpenKeyboardSettings -> {
        // Launch capability is decoupled from the query result: even when both records
        // are Unknown, the system portal/picker/native settings entry remains openable;
        // busy is entered only after the reducer commits a launch effect, and repeated
        // taps stay idle in busy.
        if (state.keyboard.openingSystemSettings) {
            KeyboardSettingsReduction(state, null)
        } else {
            val nextKeyboard = state.keyboard.copyCapability(
                openingSystemSettings = true,
                launchError = null,
                failedAction = null,
                pendingAction = intent,
            )
            KeyboardSettingsReduction(state.copy(keyboard = nextKeyboard), LAUNCH_EFFECTS[intent])
        }
    }

    is KeyboardSettingsIntent.RetryFailedLaunch -> {
        // Review 6489390805 item 1: the retry row replays the retained failure only when its
        // action and failure event still match the latest retained failure. A stale press
        // after the failure row was replaced by a newer failure leaves state untouched and
        // emits no effect; a matching retry falls through to the retained action's normal
        // guarded launch branch, so an ordinary fresh launch keeps its existing behavior.
        val retained = state.keyboard
        val matches = retained.failedAction == intent.failedAction &&
            retained.failureEvent == intent.failureEvent
        if (!matches) {
            KeyboardSettingsReduction(state, null)
        } else {
            reduceKeyboardSettings(state, intent.failedAction)
        }
    }

    KeyboardSettingsIntent.SystemSettingsReturned -> {
        // Return from the system portal: clear the busy flag and re-query. Old
        // capability state remains on screen until the seam supplies a fresh record.
        val settled = state.keyboard.copyCapability(openingSystemSettings = false, pendingAction = null)
        KeyboardSettingsReduction(state.copy(keyboard = settled), KeyboardSettingsEffect.QueryState)
    }

    is KeyboardSettingsIntent.SystemSettingsUnavailable -> {
        // Keep the previous capability record and mirrored preferences; expose the
        // failure as a retained, accessible error with the original failed action so the
        // retry row replays the same portal, picker or native settings entry. The failure
        // event number advances on every dispatch even when the message and action are
        // identical to the previous failure, so repeated consecutive failures still
        // trigger a fresh visible feedback and announcement pass. The retry row id pairs
        // the failed action with that advancing event, isolating the in-flight key arm/
        // focus state from a replacement failure that binds the same row slot.
        val nextEvent = state.keyboard.failureEvent + 1L
        val settled = state.keyboard.copyCapability(
            openingSystemSettings = false,
            launchError = intent.message,
            failedAction = intent.failedAction,
            pendingAction = null,
            failureEvent = nextEvent,
            failedRowId = retryRowId(intent.failedAction, nextEvent),
        )
        KeyboardSettingsReduction(state.copy(keyboard = settled), null)
    }

    KeyboardSettingsIntent.ClearLaunchError -> {
        // The retained error message, retry row and pending action are presentation state and
        // are cleared; the monotonic failure identity ([failureEvent]) persists so a stale
        // retry callback bound to the older event can never match a later failure of the same
        // entry after the row was replaced.
        val cleared = state.keyboard.copyCapability(
            launchError = null,
            failedAction = null,
            pendingAction = null,
            failedRowId = "",
        )
        KeyboardSettingsReduction(state.copy(keyboard = cleared), null)
    }
}

/**
 * Stable retry row id for a retained failure: the failed action identity plus the advancing
 * failure event number. Two failures of the same entry still produce a distinct id, so the
 * key arm/focus state restarts on replacement instead of lingering on the older callback; a
 * null/blank id keeps the legacy fixed-row behavior for callers without a stable identity.
 */
internal fun retryRowId(failedAction: KeyboardSettingsIntent?, failureEvent: Long): String {
    if (failedAction == null) return ""
    return "keyboard.retry.${failedAction.javaClass.simpleName}.$failureEvent"
}

/**
 * Replay the action that produced a retained launch error. The reducer clears the busy
 * flag and the retained error, then re-enters busy for the same original portal, picker
 * or native settings entry; the capability record and mirrored preferences stay untouched.
 */
fun KeyboardSettingsState.retryFailedAction(
    failedAction: KeyboardSettingsIntent,
): KeyboardSettingsReduction = reduceKeyboardSettings(this, failedAction)

/**
 * Final accessible error text handed to the semantics `error(...)` modifier. The event number
 * stays interpolated into the announcement so two consecutive failures that settle to the
 * same message and action still produce a distinct accessible node; at event zero the plain
 * message is returned unchanged. Kept as a pure function so the contract test can assert the
 * composed final value in both locales without running Compose.
 */
internal fun keyboardAccessibleError(message: String, failureEvent: Long, zh: Boolean): String {
    val announcement = if (zh) "第 $failureEvent 次失败" else "Failure $failureEvent"
    return if (failureEvent > 0L) {
        if (zh) "$message（$announcement）" else "$message ($announcement)"
    } else {
        message
    }
}

/** Apply a fresh capability record returned by the native seam. Out-of-generation results are dropped by the owner. */
fun KeyboardSettingsState.applyCapability(
    enabled: AvailabilityState,
    default: AvailabilityState,
): KeyboardSettingsState = copy(
    keyboard = keyboard.copyCapability(
        enabled = enabled,
        default = default,
        openingSystemSettings = false,
        launchError = null,
        failedAction = null,
        pendingAction = null,
        failedRowId = "",
    ),
)

/** Apply the mirrored typing preferences read from the native keyboard settings store. */
fun KeyboardSettingsState.applyTypingPreferences(
    hapticEnabled: Boolean,
    cloudPinyinEnabled: Boolean,
    publicDictionaryUpdates: Boolean,
    englishSuggestionsEnabled: Boolean,
    available: Boolean,
    hapticReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    cloudPinyinReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    publicDictionaryReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    englishSuggestionsReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
): KeyboardSettingsState = copy(
    typing = TypingPreferencesState(
        hapticEnabled = hapticEnabled,
        cloudPinyinEnabled = cloudPinyinEnabled,
        publicDictionaryUpdates = publicDictionaryUpdates,
        englishSuggestionsEnabled = englishSuggestionsEnabled,
        hapticReadability = hapticReadability,
        cloudPinyinReadability = cloudPinyinReadability,
        publicDictionaryReadability = publicDictionaryReadability,
        englishSuggestionsReadability = englishSuggestionsReadability,
        availability = if (available) PreferenceAvailability.Readable else PreferenceAvailability.Unavailable,
    ),
)
