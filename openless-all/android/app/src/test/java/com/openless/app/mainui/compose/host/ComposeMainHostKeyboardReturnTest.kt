package com.openless.app.mainui.compose.host

import android.app.Application
import android.content.Context
import com.openless.app.mainui.compose.bridge.Issue14Restoration
import com.openless.app.mainui.core.NativeCommandQueue
import com.openless.app.mainui.core.NativeUiGateway
import com.openless.app.mainui.compose.keyboard.AvailabilityState
import com.openless.app.mainui.compose.keyboard.KeyboardCapabilityPort
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsIntent
import com.openless.app.mainui.compose.keyboard.TypingPreferenceRecord
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

/**
 * #72 host-level boundary coverage for the system portal / picker launch return.
 *
 * Review 6471506168 flagged that the earlier contract tests only checked source order
 * (`pendingPortalReturn = true` before `else`): swapping the `if (opened)` condition would
 * still pass those order assertions while routing a successful open into the failure arm (and a
 * failed open into the success arm). These exercises construct the real [ComposeMainHost] and
 * drive the actual host state boundary through an injected keyboard seam, so success, failure,
 * focus-only return, foreground return, plain refresh, and a repeated busy launch are observed
 * through the reducer state rather than source text.
 *
 * The bridge and history ports keep their production gateway-backed wiring; the test never starts
 * the host lifecycle, so no native queue, JNI call, or started-lifecycle request is issued.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class ComposeMainHostKeyboardReturnTest {

    private data class LaunchEntry(
        val intent: KeyboardSettingsIntent,
    )

    private val entries = listOf(
        LaunchEntry(KeyboardSettingsIntent.OpenSystemSettings),
        LaunchEntry(KeyboardSettingsIntent.ChooseDefaultKeyboard),
        LaunchEntry(KeyboardSettingsIntent.OpenKeyboardSettings),
    )

    private class FakeKeyboardPort : KeyboardCapabilityPort {
        var openedByIntent: Map<KeyboardSettingsIntent, Boolean> = emptyMap()
        var enabledState: AvailabilityState = AvailabilityState.Available
        var defaultState: AvailabilityState = AvailabilityState.Available
        var openSystemSettingsCount = 0
            private set
        var openPickerCount = 0
            private set
        var openActivityCount = 0
            private set
        var enabledQueryCount = 0
            private set
        var defaultQueryCount = 0
            private set
        var preferenceQueryCount = 0
            private set

        override fun queryEnabled(): AvailabilityState {
            enabledQueryCount++
            return enabledState
        }

        override fun queryDefault(): AvailabilityState {
            defaultQueryCount++
            return defaultState
        }

        override fun queryTypingPreferences(): TypingPreferenceRecord {
            preferenceQueryCount++
            return TypingPreferenceRecord(
                hapticEnabled = false,
                cloudPinyinEnabled = false,
                publicDictionaryUpdates = false,
                englishSuggestionsEnabled = false,
                readable = false,
            )
        }

        override fun openSystemSettings(): Boolean {
            openSystemSettingsCount++
            return openedByIntent[KeyboardSettingsIntent.OpenSystemSettings] ?: false
        }

        override fun openDefaultKeyboardPicker(): Boolean {
            openPickerCount++
            return openedByIntent[KeyboardSettingsIntent.ChooseDefaultKeyboard] ?: false
        }

        override fun openKeyboardSettingsActivity(): Boolean {
            openActivityCount++
            return openedByIntent[KeyboardSettingsIntent.OpenKeyboardSettings] ?: false
        }
    }

    private class FixtureGateway : NativeUiGateway {
        private val queue = NativeCommandQueue(
            worker = Executor { it.run() },
            delivery = Executor { it.run() },
        ) { _, _ -> JSONObject().put("value", JSONObject()).toString() }

        override fun openScope(): NativeCommandQueue.Scope = queue.openScope()

        override fun initialize(
            context: Context,
            scope: NativeCommandQueue.Scope,
            onResult: (Result<JSONObject>) -> Unit,
        ): NativeCommandQueue.Call = queue.submitDecoded(
            scope,
            "initialize",
            "{}",
            { JSONObject(it).get("value") as JSONObject },
            onResult,
        )

        override fun <T> invoke(
            scope: NativeCommandQueue.Scope,
            command: String,
            args: JSONObject,
            decode: (Any) -> T,
            onResult: (Result<T>) -> Unit,
        ): NativeCommandQueue.Call = queue.submitDecoded(
            scope,
            command,
            args.toString(),
            { decode(JSONObject(it).get("value")) },
            onResult,
        )
    }

    private fun newHost(port: FakeKeyboardPort): ComposeMainHost = ComposeMainHost(
        context = RuntimeEnvironment.application,
        gateway = FixtureGateway(),
        initialRestoration = Issue14Restoration(
            "overview",
            "my-styles",
            emptyMap(),
            emptyList(),
            false,
        ),
        onReturnToViews = {},
        keyboardPortOverride = port,
    )

    private fun launch(host: ComposeMainHost, intent: KeyboardSettingsIntent) {
        host.dispatch(ComposeHostIntent.Keyboard(intent))
    }

    @Test
    fun successfulPickerFocusReturnClearsBusyConsumesFlagOnceAndRequeries() {
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.ChooseDefaultKeyboard to true)
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.ChooseDefaultKeyboard)
            val launched = host.state.keyboard.keyboard
            assertTrue("launch arms the busy flag", launched.openingSystemSettings)
            assertEquals(
                KeyboardSettingsIntent.ChooseDefaultKeyboard,
                launched.pendingAction,
            )
            assertNull("no failure before a successful open", launched.launchError)
            assertNull("no retained failed action before a successful open", launched.failedAction)

            // Review 6475213595 item 4: after a successful launch the focus-only return restores
            // focus and clears busy/pending; the requery runs exactly once for the enabled,
            // default and preference slots. Counts are checked by exact delta rather than "grew",
            // so a second requery or a missed slot cannot slip through.
            val enabledBeforeReturn = port.enabledQueryCount
            val defaultBeforeReturn = port.defaultQueryCount
            val preferenceBeforeReturn = port.preferenceQueryCount
            host.onWindowFocusReturned()

            val returned = host.state.keyboard.keyboard
            assertFalse("focus return clears the busy flag", returned.openingSystemSettings)
            assertNull("focus return clears the pending action", returned.pendingAction)
            assertEquals(AvailabilityState.Available, returned.enabled)
            assertEquals(AvailabilityState.Available, returned.default)
            assertEquals("one enabled query per focus return", 1, port.enabledQueryCount - enabledBeforeReturn)
            assertEquals("one default query per focus return", 1, port.defaultQueryCount - defaultBeforeReturn)
            assertEquals("one preference query per focus return", 1, port.preferenceQueryCount - preferenceBeforeReturn)

            // The portal-return flag is consumed once: a second focus-only callback stays idle and
            // must not dispatch another SystemSettingsReturned requery (repeated focus does not
            // query again).
            val enabledAfterSecondFocus = port.enabledQueryCount
            val defaultAfterSecondFocus = port.defaultQueryCount
            val preferenceAfterSecondFocus = port.preferenceQueryCount
            host.onWindowFocusReturned()
            assertEquals(enabledAfterSecondFocus, port.enabledQueryCount)
            assertEquals(defaultAfterSecondFocus, port.defaultQueryCount)
            assertEquals(preferenceAfterSecondFocus, port.preferenceQueryCount)
        } finally {
            host.close()
        }
    }

    @Test
    fun cancelledPickerReturnKeepsEnabledAvailableAndDefaultUnavailableWithSingleRequery() {
        // Review 6472659243 item 3: the cancel case leaves another keyboard as the default, so the
        // enabled record stays Available while the default record is Unavailable. The previous
        // seam returned both records as Available and the test only asserted the count grew; a
        // swapped `applyCapability(enabled, enabled)` would still have passed. This injected
        // scenario pins the two slots apart after the focus return, and counts each requery so a
        // return triggers one enabled query, one default query and one preference query only.
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.ChooseDefaultKeyboard to true)
            enabledState = AvailabilityState.Available
            defaultState = AvailabilityState.Unavailable
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.ChooseDefaultKeyboard)
            assertTrue("launch arms the busy flag", host.state.keyboard.keyboard.openingSystemSettings)

            val enabledBeforeReturn = port.enabledQueryCount
            val defaultBeforeReturn = port.defaultQueryCount
            val preferenceBeforeReturn = port.preferenceQueryCount
            host.onWindowFocusReturned()

            val returned = host.state.keyboard.keyboard
            assertFalse("focus return clears the busy flag", returned.openingSystemSettings)
            assertNull("focus return clears the pending action", returned.pendingAction)
            assertEquals(AvailabilityState.Available, returned.enabled)
            assertEquals(AvailabilityState.Unavailable, returned.default)
            assertEquals(
                "one enabled query per returned launch",
                1,
                port.enabledQueryCount - enabledBeforeReturn,
            )
            assertEquals(
                "one default query per returned launch",
                1,
                port.defaultQueryCount - defaultBeforeReturn,
            )
            assertEquals(
                "one preference query per returned launch",
                1,
                port.preferenceQueryCount - preferenceBeforeReturn,
            )

            // The portal-return flag is consumed once: a second focus-only callback stays idle and
            // must not dispatch another SystemSettingsReturned requery.
            val enabledAfterSecondFocus = port.enabledQueryCount
            val defaultAfterSecondFocus = port.defaultQueryCount
            val preferenceAfterSecondFocus = port.preferenceQueryCount
            host.onWindowFocusReturned()
            assertEquals(enabledAfterSecondFocus, port.enabledQueryCount)
            assertEquals(defaultAfterSecondFocus, port.defaultQueryCount)
            assertEquals(preferenceAfterSecondFocus, port.preferenceQueryCount)
        } finally {
            host.close()
        }
    }

    @Test
    fun successfulLaunchForegroundReturnIsConsumedOnceThenPlainRefreshRuns() {
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.OpenSystemSettings to true)
            enabledState = AvailabilityState.Available
            defaultState = AvailabilityState.Unavailable
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.OpenSystemSettings)
            assertTrue(host.state.keyboard.keyboard.openingSystemSettings)

            // Review 6475213595 item 4: the foreground portal return also restores focus and
            // requeries each slot exactly once; exact deltas replace the earlier "count grew"
            // check, which a repeated or missing query could satisfy.
            val enabledBeforeReturn = port.enabledQueryCount
            val defaultBeforeReturn = port.defaultQueryCount
            val preferenceBeforeReturn = port.preferenceQueryCount
            host.onReturnToForeground()
            val returned = host.state.keyboard.keyboard
            assertFalse(returned.openingSystemSettings)
            assertNull(returned.pendingAction)
            // The foreground portal return keeps the enabled/default slots separate: the enabled
            // record is Available while the cancelled foreign default stays Unavailable.
            assertEquals(AvailabilityState.Available, returned.enabled)
            assertEquals(AvailabilityState.Unavailable, returned.default)
            assertEquals("one enabled query per foreground return", 1, port.enabledQueryCount - enabledBeforeReturn)
            assertEquals("one default query per foreground return", 1, port.defaultQueryCount - defaultBeforeReturn)
            assertEquals("one preference query per foreground return", 1, port.preferenceQueryCount - preferenceBeforeReturn)

            // Review 6482422247 regression gap: the first foreground return consumes the portal
            // return. Before treating the next callback as a plain refresh, send the first and a
            // repeated focus-only recovery: neither may add an enabled, default or preference
            // query. The plain foreground refresh is then exercised separately below.
            val enabledAfterConsumedReturn = port.enabledQueryCount
            val defaultAfterConsumedReturn = port.defaultQueryCount
            val preferenceAfterConsumedReturn = port.preferenceQueryCount
            host.onWindowFocusReturned()
            assertEquals("first focus recovery adds no enabled query", enabledAfterConsumedReturn, port.enabledQueryCount)
            assertEquals("first focus recovery adds no default query", defaultAfterConsumedReturn, port.defaultQueryCount)
            assertEquals("first focus recovery adds no preference query", preferenceAfterConsumedReturn, port.preferenceQueryCount)

            host.onWindowFocusReturned()
            assertEquals("repeated focus recovery adds no enabled query", enabledAfterConsumedReturn, port.enabledQueryCount)
            assertEquals("repeated focus recovery adds no default query", defaultAfterConsumedReturn, port.defaultQueryCount)
            assertEquals("repeated focus recovery adds no preference query", preferenceAfterConsumedReturn, port.preferenceQueryCount)

            // No pending portal remains: the next foreground callback is a plain refresh requery
            // rather than another portal return; the plain refresh also queries each slot once.
            host.onReturnToForeground()
            assertEquals("plain refresh queries enabled once", 1, port.enabledQueryCount - enabledAfterConsumedReturn)
            assertEquals("plain refresh queries default once", 1, port.defaultQueryCount - defaultAfterConsumedReturn)
            assertEquals("plain refresh queries preferences once", 1, port.preferenceQueryCount - preferenceAfterConsumedReturn)
        } finally {
            host.close()
        }
    }

    @Test
    fun successfulLaunchFocusReturnFirstThenResumeDoesNotRepeatQueryAndNextPlainForegroundRefreshes() {
        // Review 6495646451 item 3: reverse order of the resume-first case. When the focus
        // callback settles the portal return first, the same cycle's later onResume must stay
        // idle instead of running a second plain refresh; a repeated focus stays idle too, and
        // the next independent foreground wake refreshes each slot exactly once.
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.OpenSystemSettings to true)
            enabledState = AvailabilityState.Available
            defaultState = AvailabilityState.Unavailable
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.OpenSystemSettings)
            assertTrue(host.state.keyboard.keyboard.openingSystemSettings)

            val enabledBeforeFocus = port.enabledQueryCount
            val defaultBeforeFocus = port.defaultQueryCount
            val preferenceBeforeFocus = port.preferenceQueryCount
            host.onWindowFocusReturned()

            val focused = host.state.keyboard.keyboard
            assertFalse(focused.openingSystemSettings)
            assertNull(focused.pendingAction)
            assertEquals(AvailabilityState.Available, focused.enabled)
            assertEquals(AvailabilityState.Unavailable, focused.default)
            assertEquals("one enabled query on focus return", 1, port.enabledQueryCount - enabledBeforeFocus)
            assertEquals("one default query on focus return", 1, port.defaultQueryCount - defaultBeforeFocus)
            assertEquals("one preference query on focus return", 1, port.preferenceQueryCount - preferenceBeforeFocus)

            // The resume callback of the same return cycle must not add another query.
            val enabledAfterFocus = port.enabledQueryCount
            val defaultAfterFocus = port.defaultQueryCount
            val preferenceAfterFocus = port.preferenceQueryCount
            host.onReturnToForeground()
            assertEquals("resume after focus return adds no enabled query", enabledAfterFocus, port.enabledQueryCount)
            assertEquals("resume after focus return adds no default query", defaultAfterFocus, port.defaultQueryCount)
            assertEquals("resume after focus return adds no preference query", preferenceAfterFocus, port.preferenceQueryCount)

            // A repeated focus callback also stays idle for this cycle.
            host.onWindowFocusReturned()
            assertEquals(enabledAfterFocus, port.enabledQueryCount)
            assertEquals(defaultAfterFocus, port.defaultQueryCount)
            assertEquals(preferenceAfterFocus, port.preferenceQueryCount)

            // The next independent foreground wake is a plain refresh and queries each slot once.
            host.onReturnToForeground()
            assertEquals("plain refresh queries enabled once", 1, port.enabledQueryCount - enabledAfterFocus)
            assertEquals("plain refresh queries default once", 1, port.defaultQueryCount - defaultAfterFocus)
            assertEquals("plain refresh queries preferences once", 1, port.preferenceQueryCount - preferenceAfterFocus)
        } finally {
            host.close()
        }
    }

    @Test
    fun focusOnlyReturnMarkerIsClearedOnStopSoNextIndependentResumeRefreshesOnce() {
        // Review 6498022835: after a focus-only return arms [ComposeMainHost.portalReturnFocusHandled],
        // the marker must not survive a real Activity stop. Simulate focus settling the portal
        // return, then onStop/onStart, then the next onResume: that independent wake must dispatch a
        // plain Refresh and query enabled/default/preference exactly once each, instead of reusing
        // the stale marker and skipping the refresh.
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.OpenSystemSettings to true)
            enabledState = AvailabilityState.Available
            defaultState = AvailabilityState.Unavailable
        }
        val host = newHost(port)
        try {
            host.onStart()
            launch(host, KeyboardSettingsIntent.OpenSystemSettings)
            assertTrue(host.state.keyboard.keyboard.openingSystemSettings)

            host.onWindowFocusReturned()
            assertFalse(host.state.keyboard.keyboard.openingSystemSettings)

            // The Activity backgrounds and comes back independently: stop clears the per-cycle marker,
            // and start opens a fresh lifecycle cycle.
            host.onStop()
            host.onStart()

            val enabledBeforeWake = port.enabledQueryCount
            val defaultBeforeWake = port.defaultQueryCount
            val preferenceBeforeWake = port.preferenceQueryCount
            host.onReturnToForeground()

            val woken = host.state.keyboard.keyboard
            assertFalse(woken.openingSystemSettings)
            assertNull(woken.pendingAction)
            assertEquals("stop/start clears stale focus marker; resume refreshes enabled once", 1, port.enabledQueryCount - enabledBeforeWake)
            assertEquals("stop/start clears stale focus marker; resume refreshes default once", 1, port.defaultQueryCount - defaultBeforeWake)
            assertEquals("stop/start clears stale focus marker; resume refreshes preferences once", 1, port.preferenceQueryCount - preferenceBeforeWake)
        } finally {
            host.close()
        }
    }

    @Test
    fun failedLaunchClearsBusyImmediatelyAndKeepsTheFailureRecord() {
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.ChooseDefaultKeyboard to false)
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.ChooseDefaultKeyboard)
            val failed = host.state.keyboard.keyboard
            assertFalse("failed open leaves the busy flag cleared", failed.openingSystemSettings)
            assertNull("failed open clears the pending action", failed.pendingAction)
            assertTrue("failed open retains an accessible error", !failed.launchError.isNullOrEmpty())
            assertEquals(
                KeyboardSettingsIntent.ChooseDefaultKeyboard,
                failed.failedAction,
            )
            assertTrue("failure event advanced", failed.failureEvent >= 1L)

            // A failed launch owns no pending return: a later focus-only callback stays idle and a
            // later foreground callback refreshes the record instead of replaying the failed portal.
            val enabledAfterFailure = port.enabledQueryCount
            host.onWindowFocusReturned()
            assertEquals(enabledAfterFailure, port.enabledQueryCount)
            val enabledBeforeRefresh = port.enabledQueryCount
            host.onReturnToForeground()
            assertTrue("plain foreground refreshes after a failed launch", port.enabledQueryCount > enabledBeforeRefresh)
        } finally {
            host.close()
        }
    }

    @Test
    fun plainForegroundWithoutAnyLaunchRefreshesAndFocusOnlyStaysIdle() {
        val port = FakeKeyboardPort()
        val host = newHost(port)
        try {
            val enabledBeforeForeground = port.enabledQueryCount
            host.onReturnToForeground()
            assertTrue("plain re-foreground refreshes without a portal", port.enabledQueryCount > enabledBeforeForeground)

            val enabledBeforeFocus = port.enabledQueryCount
            val defaultBeforeFocus = port.defaultQueryCount
            val preferenceBeforeFocus = port.preferenceQueryCount
            host.onWindowFocusReturned()
            assertEquals(enabledBeforeFocus, port.enabledQueryCount)
            assertEquals(defaultBeforeFocus, port.defaultQueryCount)
            assertEquals(preferenceBeforeFocus, port.preferenceQueryCount)
        } finally {
            host.close()
        }
    }

    @Test
    fun repeatedLaunchWhileBusyDoesNotReopenThePort() {
        val port = FakeKeyboardPort().apply {
            openedByIntent = mapOf(KeyboardSettingsIntent.OpenKeyboardSettings to true)
        }
        val host = newHost(port)
        try {
            launch(host, KeyboardSettingsIntent.OpenKeyboardSettings)
            val openAfterFirst = port.openActivityCount
            launch(host, KeyboardSettingsIntent.OpenKeyboardSettings)
            assertEquals(openAfterFirst, port.openActivityCount)
            assertTrue(host.state.keyboard.keyboard.openingSystemSettings)
        } finally {
            host.close()
        }
    }

    @Test
    fun everyLaunchEntryKeepsBusyUntilReturnOnSuccessAndClearsOnFailure() {
        entries.forEach { entry ->
            val successPort = FakeKeyboardPort().apply {
                openedByIntent = mapOf(entry.intent to true)
            }
            val successHost = newHost(successPort)
            try {
                launch(successHost, entry.intent)
                val busy = successHost.state.keyboard.keyboard
                assertTrue("${entry.intent} success arms busy", busy.openingSystemSettings)
                assertEquals(entry.intent, busy.pendingAction)
                assertNull("${entry.intent} success has no error before return", busy.launchError)

                successHost.onWindowFocusReturned()
                val settled = successHost.state.keyboard.keyboard
                assertFalse("${entry.intent} success focus return clears busy", settled.openingSystemSettings)
                assertNull("${entry.intent} success focus return clears pending action", settled.pendingAction)
            } finally {
                successHost.close()
            }

            val failurePort = FakeKeyboardPort().apply {
                openedByIntent = mapOf(entry.intent to false)
            }
            val failureHost = newHost(failurePort)
            try {
                launch(failureHost, entry.intent)
                val failed = failureHost.state.keyboard.keyboard
                assertFalse("${entry.intent} failure clears busy", failed.openingSystemSettings)
                assertNull("${entry.intent} failure clears pending action", failed.pendingAction)
                assertEquals(entry.intent, failed.failedAction)
            } finally {
                failureHost.close()
            }
        }
    }
}
