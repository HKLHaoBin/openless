package com.openless.app.mainui.compose.keyboard

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    ) = KeyboardSettingsState(
        keyboard = KeyboardCapabilityState(enabled = enabled, default = default, openingSystemSettings = opening),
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
    fun unavailablePortalReturnsToPreviousRecordAndHasNoSideEffect() {
        val previous = keyboardState(AvailabilityState.Available, AvailabilityState.Unknown, opening = true)
        val settled = reduceKeyboardSettings(previous, KeyboardSettingsIntent.SystemSettingsUnavailable)
        assertFalse(settled.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, settled.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, settled.state.keyboard.default)
        assertNull(settled.effect)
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

        // Unknown is explicit; success is never inferred from a request.
        assertTrue(models.contains("AvailabilityState.Unknown"))
        assertFalse(models.contains("default -> AvailabilityState.Available"))

        // Shared destination: both entries map to the same keyboard screen.
        val assemblyRoot = root.parent.resolve("assembly")
        val links = assemblyRoot.resolve("SettingsLinks.kt").readText()
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()
        assertTrue(links.contains("SettingsEntry.Typing, SettingsEntry.Installation -> null"))
        assertTrue(secondary.contains("entry == SettingsEntry.Typing || entry == SettingsEntry.Installation"))
        assertTrue(secondary.contains("KeyboardSettingsScreen("))
    }

    private fun locateKeyboardRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/keyboard") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate keyboard compose source root from $cwd")
    }
}
