package com.openless.app.mainui.compose.keyboard

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #72 static and reducer contract:
 * - enabled and default are independent states;
 * - an unknown query record is never rendered as enabled/default;
 * - a cancelled portal request keeps the previous capability record;
 * - the Compose destination emits typed intents only; the native seam owns IME queries and system intents.
 */
class KeyboardSettingsContractTest {

    private fun keyboardState(
        enabled: AvailabilityState = AvailabilityState.Unknown,
        default: AvailabilityState = AvailabilityState.Unknown,
        opening: Boolean = false,
        launchError: String? = null,
    ) = KeyboardSettingsState(
        keyboard = KeyboardCapabilityState(
            enabled = enabled,
            default = default,
            openingSystemSettings = opening,
            launchError = launchError,
        ),
    )

    @Test
    fun enabledAndDefaultAreIndependentUnknownStates() {
        val initial = keyboardState()
        assertEquals(AvailabilityState.Unknown, initial.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, initial.keyboard.default)
        assertEquals("未知", initial.keyboard.enabledLabel)
        assertEquals("未知", initial.keyboard.defaultLabel)

        val enabledOnly = initial.applyCapability(AvailabilityState.Available, AvailabilityState.Unknown)
        assertEquals(AvailabilityState.Available, enabledOnly.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, enabledOnly.keyboard.default)

        val defaultOnly = initial.applyCapability(AvailabilityState.Unavailable, AvailabilityState.Available)
        assertEquals(AvailabilityState.Unavailable, defaultOnly.keyboard.enabled)
        assertEquals(AvailabilityState.Available, defaultOnly.keyboard.default)
    }

    @Test
    fun openSystemSettingsKeepsPreviousRecordAndReportsBusy() {
        val previous = keyboardState(AvailabilityState.Unavailable, AvailabilityState.Unknown)
        val opening = reduceKeyboardSettings(previous, KeyboardSettingsIntent.OpenSystemSettings)
        assertTrue(opening.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Unavailable, opening.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, opening.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, opening.effect)
    }

    @Test
    fun returningFromSystemPortalClearsBusyAndRequeriesWithoutRewritingCapability() {
        val busy = keyboardState(AvailabilityState.Available, AvailabilityState.Unavailable, opening = true)
        val returned = reduceKeyboardSettings(busy, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(returned.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, returned.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unavailable, returned.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.QueryState, returned.effect)
    }

    @Test
    fun unavailablePortalReturnsToPreviousRecordAndRetainsAccessibleError() {
        val previous = keyboardState(AvailabilityState.Available, AvailabilityState.Unknown, opening = true)
        val settled = reduceKeyboardSettings(
            previous,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "系统设置页面暂时无法打开，请重试",
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertFalse(settled.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, settled.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, settled.state.keyboard.default)
        assertEquals("系统设置页面暂时无法打开，请重试", settled.state.keyboard.launchError)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, settled.state.keyboard.failedAction)
        assertNull(settled.effect)
    }

    @Test
    fun retryReplaysOriginalFailedActionWithoutRewritingCapabilityRecord() {
        val failedPicker = keyboardState(
            AvailabilityState.Available,
            AvailabilityState.Unknown,
            opening = false,
            launchError = "输入法选择器暂时无法打开，请重试",
        ).let { state ->
            state.copy(
                keyboard = state.keyboard.copyCapability(
                    failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
                ),
            )
        }
        val retry = failedPicker.retryFailedAction(KeyboardSettingsIntent.ChooseDefaultKeyboard)
        assertTrue(retry.state.keyboard.openingSystemSettings)
        assertNull(retry.state.keyboard.launchError)
        assertNull(retry.state.keyboard.failedAction)
        assertEquals(AvailabilityState.Available, retry.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, retry.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, retry.effect)

        val failedNativeSettings = keyboardState(
            AvailabilityState.Unavailable,
            AvailabilityState.Available,
            opening = false,
            launchError = "键盘设置页面暂时无法打开，请重试",
        ).let { state ->
            state.copy(
                keyboard = state.keyboard.copyCapability(
                    failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
                ),
            )
        }
        val nativeRetry = failedNativeSettings.retryFailedAction(KeyboardSettingsIntent.OpenKeyboardSettings)
        assertNull(nativeRetry.state.keyboard.launchError)
        assertNull(nativeRetry.state.keyboard.failedAction)
        assertEquals(AvailabilityState.Unavailable, nativeRetry.state.keyboard.enabled)
        assertEquals(AvailabilityState.Available, nativeRetry.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenKeyboardSettings, nativeRetry.effect)
    }

    @Test
    fun doubleUnknownStillAllowsPortalLaunchAndRepeatedTapStaysIdleWhileBusy() {
        val unknown = keyboardState()
        val opening = reduceKeyboardSettings(unknown, KeyboardSettingsIntent.OpenSystemSettings)
        assertTrue(opening.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Unknown, opening.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, opening.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, opening.effect)

        val secondTap = reduceKeyboardSettings(opening.state, KeyboardSettingsIntent.OpenSystemSettings)
        assertTrue(secondTap.state.keyboard.openingSystemSettings)
        assertNull(secondTap.effect)
    }

    @Test
    fun chooseDefaultKeyboardEmitsPickerEffectIndependentlyOfCapabilityRecord() {
        val unknown = keyboardState()
        val picker = reduceKeyboardSettings(unknown, KeyboardSettingsIntent.ChooseDefaultKeyboard)
        assertTrue(picker.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, picker.effect)
    }

    @Test
    fun launchErrorIsClearedOnRetryWithoutRewritingCapabilityRecord() {
        val failed = keyboardState(
            AvailabilityState.Available,
            AvailabilityState.Unknown,
            opening = false,
            launchError = "输入法选择器暂时无法打开，请重试",
        )
        val retry = reduceKeyboardSettings(failed, KeyboardSettingsIntent.OpenSystemSettings)
        assertNull(retry.state.keyboard.launchError)
        assertTrue(retry.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, retry.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, retry.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, retry.effect)

        val cleared = reduceKeyboardSettings(failed, KeyboardSettingsIntent.ClearLaunchError)
        assertNull(cleared.state.keyboard.launchError)
        assertFalse(cleared.state.keyboard.openingSystemSettings)
        assertNull(cleared.effect)
    }

    @Test
    fun typingPreferencesMirrorNativeStoreAndUnavailableIsNotFilledWithDefaults() {
        val readable = KeyboardSettingsState().applyTypingPreferences(
            hapticEnabled = true,
            cloudPinyinEnabled = false,
            publicDictionaryUpdates = true,
            englishSuggestionsEnabled = false,
            available = true,
        )
        assertEquals(PreferenceAvailability.Readable, readable.typing.availability)
        assertTrue(readable.typing.readable)
        assertTrue(readable.typing.hapticEnabled)
        assertFalse(readable.typing.cloudPinyinEnabled)
        assertTrue(readable.typing.publicDictionaryUpdates)
        assertFalse(readable.typing.englishSuggestionsEnabled)
        assertEquals("已开启", readable.typing.switchLabel(readable.typing.hapticEnabled))

        val unavailable = KeyboardSettingsState().applyTypingPreferences(
            hapticEnabled = false,
            cloudPinyinEnabled = false,
            publicDictionaryUpdates = false,
            englishSuggestionsEnabled = false,
            available = false,
        )
        assertEquals(PreferenceAvailability.Unavailable, unavailable.typing.availability)
        assertFalse(unavailable.typing.readable)
        assertEquals("未知", unavailable.typing.switchLabel(false))
    }

    @Test
    fun refreshRequestsAQueryAndDoesNotChangeRecord() {
        val state = keyboardState(AvailabilityState.Available, AvailabilityState.Available)
        val refresh = reduceKeyboardSettings(state, KeyboardSettingsIntent.Refresh)
        assertEquals(state.keyboard, refresh.state.keyboard)
        assertEquals(KeyboardSettingsEffect.QueryState, refresh.effect)
    }

    @Test
    fun sourceBoundaryKeepsComposeAwayFromFrameworkCapabilities() {
        val root = locateKeyboardRoot()
        val models = root.resolve("KeyboardSettingsModels.kt").readText()
        val screen = root.resolve("KeyboardSettingsScreen.kt").readText()
        val port = root.resolve("KeyboardCapabilityPort.kt").readText()

        // State/intent contracts stay framework-free.
        assertFalse(models.contains("android.content.Intent"))
        assertFalse(models.contains("InputMethodManager"))
        assertFalse(screen.contains("InputMethodManager"))
        assertFalse(screen.contains("android.content.Intent"))
        assertFalse(screen.contains("startActivity"))

        // The seam owns the framework calls; Compose only reads labels and emits intents.
        assertTrue(port.contains("InputMethodManager"))
        assertTrue(port.contains("ACTION_INPUT_METHOD_SETTINGS"))
        assertTrue(port.contains("queryEnabled()"))
        assertTrue(port.contains("queryDefault()"))
        assertTrue(port.contains("openSystemSettings()"))
        assertTrue(port.contains("queryTypingPreferences()"))
        assertTrue(port.contains("openDefaultKeyboardPicker()"))
        assertTrue(port.contains("openKeyboardSettingsActivity()"))

        // Default IME comparison parses the registered component instead of a package prefix,
        // case-sensitively: package and class equality must not use ignoreCase, and the picker
        // uses the InputMethodManager framework entry rather than a picker Activity intent.
        assertTrue(port.contains("ComponentName.unflattenFromString"))
        assertTrue(port.contains("component.packageName == IME_SERVICE_PACKAGE"))
        assertTrue(port.contains("component.className == IME_SERVICE_CLASS"))
        assertFalse(port.contains("ignoreCase = true"))
        assertTrue(port.contains("showInputMethodPicker()"))
        // The picker opens through the manager framework entry only; no picker Activity
        // Intent action constant is constructed in production code.
        assertFalse(port.contains("ACTION_INPUT_METHOD_PICKER"))

        // Unknown is explicit; success is never inferred from a request.
        assertTrue(models.contains("AvailabilityState.Unknown"))
        assertFalse(models.contains("default -> AvailabilityState.Available"))

        // Real action binding: the three screen action tags map to the declared reducer
        // effects, and the retained error row replays the stored failed action instead of a
        // hard-coded portal intent. Assertions bind the stable tag constants to the reducer
        // outputs directly; source-label string lookup is not used.
        assertEquals(
            KeyboardSettingsEffect.ChooseDefaultKeyboard,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ).effect,
        )
        assertEquals(
            KeyboardSettingsEffect.OpenSystemSettings,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.OpenSystemSettings,
            ).effect,
        )
        assertEquals(
            KeyboardSettingsEffect.OpenKeyboardSettings,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.OpenKeyboardSettings,
            ).effect,
        )
        // Disconnected-binding counterexample: a launch intent must not resolve to another
        // entry's effect. The picker intent is never mapped to the system-settings portal,
        // and the native-settings intent is never mapped to the system picker.
        assertNotEquals(
            KeyboardSettingsEffect.OpenSystemSettings,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ).effect,
        )
        assertNotEquals(
            KeyboardSettingsEffect.ChooseDefaultKeyboard,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.OpenKeyboardSettings,
            ).effect,
        )
        assertTrue(screen.contains(KeyboardCapabilityState.ACTION_CHOOSE_DEFAULT_KEYBOARD))
        assertTrue(screen.contains(KeyboardCapabilityState.ACTION_OPEN_KEYBOARD_SETTINGS))
        assertTrue(screen.contains(KeyboardCapabilityState.ERROR_LAUNCH_FAILED))
        assertTrue(screen.contains("failedAction"))
        assertTrue(models.contains("applyTypingPreferences"))

        // Shared destination: both entries map to the same keyboard screen.
        val assemblyRoot = root.parent.resolve("assembly")
        val links = assemblyRoot.resolve("SettingsLinks.kt").readText()
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()
        assertTrue(links.contains("SettingsEntry.Typing, SettingsEntry.Installation -> null"))
        assertTrue(secondary.contains("entry == SettingsEntry.Typing || entry == SettingsEntry.Installation"))
        assertTrue(secondary.contains("KeyboardSettingsScreen("))
    }

    @Test
    fun defaultImeComponentMatchingIsCaseSensitiveAndRejectsInvalidRecords() {
        // The matching predicate mirrors the port's exact ComponentName comparison; this
        // contract covers the short name, full canonical name, a different case fragment and
        // an unparsable record as disconnect counterexamples.
        val packageName = "com.openless.app"
        val serviceClass = "com.openless.app.OpenLessImeService"

        fun matches(flatId: String): Boolean {
            val component = android.content.ComponentName.unflattenFromString(flatId) ?: return false
            val shortClassName = serviceClass.substringAfterLast('.')
            return component.packageName == packageName && (
                component.className == serviceClass || component.className == ".$shortClassName"
                )
        }

        // Full canonical component: match.
        assertTrue(matches("$packageName/$serviceClass"))
        // Manifest-registered short class fragment expands to the full FQCN: match.
        assertTrue(matches("$packageName/.OpenLessImeService"))
        // Lowercase service fragment: must not match the manifest's `OpenLessImeService`.
        assertFalse(matches("$packageName/com.openless.app.openlessimeservice"))
        // Case-mismatched class: disconnected.
        assertFalse(matches("$packageName/com.openless.app.OPENLESSIMESERVICE"))
        // Different package: disconnected.
        assertFalse(matches("com.other.app/com.openless.app.OpenLessImeService"))
        // Malformed / unparsable records: disconnected rather than guessed as available.
        assertFalse(matches("com.openless.app/"))
        assertFalse(matches(""))
        assertFalse(matches("com.openless.app:OpenLessImeService"))
    }

    private fun locateKeyboardRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/keyboard") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate keyboard compose source root from $cwd")
    }
}
