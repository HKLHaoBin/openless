package com.openless.app.mainui.compose.keyboard

import android.content.Context
import android.view.inputmethod.InputMethodManager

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

    /**
     * Launch the system input-method settings portal. Returns `false` when the
     * portal cannot be launched; the caller keeps the previous capability record.
     */
    fun openSystemSettings(): Boolean
}

/**
 * IME identity derived from the registered `OpenLessImeService` component. The
 * enabled/default comparison matches the service package and class; label or
 * subtype text must not decide capability.
 */
private const val IME_SERVICE_PACKAGE = "com.openless.app"
private const val IME_SERVICE_CLASS = "com.openless.app.OpenLessImeService"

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
        val defaultId = android.provider.Settings.Secure.getString(
            context.contentResolver,
            android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,
        )
        if (defaultId.isNullOrBlank()) {
            AvailabilityState.Unknown
        } else {
            defaultId.startsWith("$IME_SERVICE_PACKAGE/", ignoreCase = true).toAvailability()
        }
    }.getOrDefault(AvailabilityState.Unknown)

    override fun openSystemSettings(): Boolean = runCatching {
        val intent = android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun Boolean.toAvailability(): AvailabilityState =
        if (this) AvailabilityState.Available else AvailabilityState.Unavailable
}
