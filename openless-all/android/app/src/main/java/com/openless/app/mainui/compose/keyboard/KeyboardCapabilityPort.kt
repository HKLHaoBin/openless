package com.openless.app.mainui.compose.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.openless.app.OpenLessKeyboardSettingsActivity

/**
 * Native platform seam for #72. The Compose layer receives immutable
 * [AvailabilityState] records; this adapter owns the Android framework calls,
 * the `Context`, and any activity-result lifecycle. A query that throws or
 * returns an unreadable record reports [AvailabilityState.Unknown] instead of
 * guessing enabled/default.
 */
interface KeyboardCapabilityPort {
    /** Query whether the OpenLess IME is enabled for this user. */
    fun queryEnabled(): AvailabilityState

    /** Query whether the OpenLess IME is the current default input method. */
    fun queryDefault(): AvailabilityState

    /** Read the typing preferences mirrored from the existing native keyboard settings store. */
    fun queryTypingPreferences(): TypingPreferenceRecord

    /**
     * Launch the system input-method settings portal. Returns `false` when the
     * portal cannot be launched; the caller keeps the previous capability record.
     */
    fun openSystemSettings(): Boolean

    /** Launch the system input-method picker so OpenLess can be selected as the default keyboard. */
    fun openDefaultKeyboardPicker(): Boolean

    /** Launch the existing native keyboard settings Activity. */
    fun openKeyboardSettingsActivity(): Boolean
}

/** Immutable mirror of the native keyboard settings store; [readable] separates a real read from an unavailable field. */
data class TypingPreferenceRecord(
    val hapticEnabled: Boolean,
    val cloudPinyinEnabled: Boolean,
    val publicDictionaryUpdates: Boolean,
    val englishSuggestionsEnabled: Boolean,
    val readable: Boolean,
)

/**
 * IME identity derived from the registered `OpenLessImeService` component. The
 * enabled/default comparison matches the service package and exact class; label or
 * subtype text must not decide capability.
 */
private const val IME_SERVICE_PACKAGE = "com.openless.app"
private const val IME_SERVICE_CLASS = "com.openless.app.OpenLessImeService"
private const val KEYBOARD_PREFS_STORE = "openless_ime_ui"

/**
 * Result of parsing a flattened IME component record from the secure settings store.
 * [Component] means the framework parsed a `package/class` pair and the caller may compare
 * package and class; [ParseFailure] means the record was non-empty but could not be parsed,
 * so the comparison must not run and the capability stays [AvailabilityState.Unknown]
 * instead of being reported as unavailable.
 */
internal sealed interface ImeComponentParseResult {
    data object ParseFailure : ImeComponentParseResult
    data class Component(val packageName: String, val className: String) : ImeComponentParseResult
}

/**
 * Production parsing path for a flattened IME component record. Package and class are
 * compared exactly, case-sensitively only after the framework successfully parses the
 * record; the manifest short class fragment `.OpenLessImeService` expands to the FQCN and
 * matches, while a lowercase fragment, a case-mismatched class, another package, or an
 * unparsable record does not. Kept as a single shared function so platform-semantic tests
 * exercise this exact path without duplicating the comparison logic.
 */
internal fun parseRegisteredImeComponent(flatId: String): ImeComponentParseResult {
    val component = ComponentName.unflattenFromString(flatId)
        ?: return ImeComponentParseResult.ParseFailure
    val shortClassName = IME_SERVICE_CLASS.substringAfterLast('.')
    val matchesPackage = component.packageName == IME_SERVICE_PACKAGE
    val matchesClass = component.className == IME_SERVICE_CLASS ||
        component.className == ".$shortClassName"
    return ImeComponentParseResult.Component(
        packageName = component.packageName,
        className = component.className,
    ).takeIf { matchesPackage && matchesClass }
        ?: ImeComponentParseResult.ParseFailure
}

/**
 * Production matching predicate retained for existing callers/platform tests; delegates to
 * [parseRegisteredImeComponent] so the comparison is not duplicated.
 */
internal fun matchesRegisteredImeComponent(flatId: String): Boolean =
    parseRegisteredImeComponent(flatId) is ImeComponentParseResult.Component

/**
 * Default constructor used by the host when no seam substitution is needed. The
 * retained [Context] is used only for framework service lookups; it is never
 * passed into Compose state.
 */
internal class AndroidKeyboardCapabilityPort(
    private val context: Context,
) : KeyboardCapabilityPort {

    private val inputMethodManager: InputMethodManager?
        get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    override fun queryEnabled(): AvailabilityState = runCatching {
        val manager = inputMethodManager ?: return AvailabilityState.Unknown
        val enabledIds = manager.enabledInputMethodList.orEmpty()
        enabledIds.any { info ->
            info.packageName == IME_SERVICE_PACKAGE && info.serviceName == IME_SERVICE_CLASS
        }.toAvailability()
    }.getOrDefault(AvailabilityState.Unknown)

    override fun queryDefault(): AvailabilityState = runCatching {
        val defaultId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
        )
        when {
            // No stored default record: there is no evidence either way, so keep Unknown
            // rather than reporting Unavailable.
            defaultId.isNullOrBlank() -> AvailabilityState.Unknown
            else -> {
                // Parse the record through the framework first. Package and class are
                // compared exactly, case-sensitively, only after a successful parse; a
                // malformed record such as `com.openless.app/` or any other unparsable
                // string reports Unknown, not Unavailable, so it is not mixed up with a
                // different keyboard that resolved cleanly. The manifest registers the
                // service by its short class name, so a flattened id carrying
                // `.OpenLessImeService` expands to the full class name and matches; a
                // lowercase service fragment such as `.openlessimeservice` must not be
                // accepted.
                when (parseRegisteredImeComponent(defaultId)) {
                    is ImeComponentParseResult.Component -> AvailabilityState.Available
                    is ImeComponentParseResult.ParseFailure -> AvailabilityState.Unknown
                }
            }
        }
    }.getOrDefault(AvailabilityState.Unknown)

    override fun queryTypingPreferences(): TypingPreferenceRecord = runCatching {
        val prefs = context.getSharedPreferences(KEYBOARD_PREFS_STORE, Context.MODE_PRIVATE)
        // A missing preference key still reads back through the supplied fallback boolean,
        // and `readable` stays true as long as the store itself opened; the four mirrored
        // rows expose that read result through the destination's unknown/readable judgment.
        // The record carries no separate real-default evidence: an empty store or a store
        // missing some keys does not imply OpenLess is enabled or the default keyboard.
        TypingPreferenceRecord(
            hapticEnabled = prefs.getBoolean("key_haptic_enabled", true),
            cloudPinyinEnabled = prefs.getBoolean("cloud_pinyin_enabled", false),
            publicDictionaryUpdates = prefs.getBoolean("public_dictionary_updates", true),
            englishSuggestionsEnabled = prefs.getBoolean("english_suggestions_enabled", true),
            readable = true,
        )
    }.getOrDefault(
        TypingPreferenceRecord(
            hapticEnabled = false,
            cloudPinyinEnabled = false,
            publicDictionaryUpdates = false,
            englishSuggestionsEnabled = false,
            readable = false,
        ),
    )

    override fun openSystemSettings(): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun openDefaultKeyboardPicker(): Boolean = runCatching {
        // The system IME picker is opened through the InputMethodManager framework entry
        // (`showInputMethodPicker()`), never through a picker Activity intent. Showing the
        // picker reports only that the dialog opened; it does not mark OpenLess as the
        // default keyboard. The manager service lookup can itself return null; a missing
        // manager or a thrown framework call reports false so the host retains the previous
        // capability record and surfaces the retryable error.
        val manager = inputMethodManager ?: return false
        manager.showInputMethodPicker()
        true
    }.getOrDefault(false)

    override fun openKeyboardSettingsActivity(): Boolean = runCatching {
        val intent = Intent(context, OpenLessKeyboardSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun Boolean.toAvailability(): AvailabilityState =
        if (this) AvailabilityState.Available else AvailabilityState.Unavailable
}
