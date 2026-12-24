package com.openless.app.mainui.compose.keyboard

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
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
        val previousDefault = Locale.getDefault()
        try {
            Locale.setDefault(Locale("zh", "CN"))
            val initial = keyboardState()
            assertEquals(AvailabilityState.Unknown, initial.keyboard.enabled)
            assertEquals(AvailabilityState.Unknown, initial.keyboard.default)
            assertEquals("未知", initial.keyboard.enabledLabel)
            assertEquals("未知", initial.keyboard.defaultLabel)

            Locale.setDefault(Locale("en", "US"))
            assertEquals("Unknown", initial.keyboard.enabledLabel)
            assertEquals("Unknown", initial.keyboard.defaultLabel)

            val enabledOnly = initial.applyCapability(AvailabilityState.Available, AvailabilityState.Unknown)
            assertEquals(AvailabilityState.Available, enabledOnly.keyboard.enabled)
            assertEquals(AvailabilityState.Unknown, enabledOnly.keyboard.default)

            val defaultOnly = initial.applyCapability(AvailabilityState.Unavailable, AvailabilityState.Available)
            assertEquals(AvailabilityState.Unavailable, defaultOnly.keyboard.enabled)
            assertEquals(AvailabilityState.Available, defaultOnly.keyboard.default)

            val defaultOff = initial.applyCapability(AvailabilityState.Unknown, AvailabilityState.Unavailable)
            assertEquals(AvailabilityState.Unavailable, defaultOff.keyboard.default)

            // Review item 2: the enabled row and the default row keep separate wording. An
            // enabled-but-not-default keyboard must not show an "off" label on the enabled row,
            // and the two Available/Unavailable mappings are asserted under both languages;
            // Unknown stays neutral on both rows.
            Locale.setDefault(Locale("zh", "CN"))
            assertEquals("已启用", enabledOnly.keyboard.enabledLabel)
            assertEquals("未知", enabledOnly.keyboard.defaultLabel)
            assertEquals("未启用", defaultOnly.keyboard.enabledLabel)
            assertEquals("已设为默认", defaultOnly.keyboard.defaultLabel)
            assertEquals("未设为默认", defaultOff.keyboard.defaultLabel)

            Locale.setDefault(Locale("en", "US"))
            assertEquals("Enabled", enabledOnly.keyboard.enabledLabel)
            assertEquals("Unknown", enabledOnly.keyboard.defaultLabel)
            assertEquals("Disabled", defaultOnly.keyboard.enabledLabel)
            assertEquals("Set as default", defaultOnly.keyboard.defaultLabel)
            assertEquals("Not set as default", defaultOff.keyboard.defaultLabel)
        } finally {
            Locale.setDefault(previousDefault)
        }
    }

    @Test
    fun openSystemSettingsKeepsPreviousRecordAndReportsBusy() {
        val previous = keyboardState(AvailabilityState.Unavailable, AvailabilityState.Unknown)
        val opening = reduceKeyboardSettings(previous, KeyboardSettingsIntent.OpenSystemSettings)
        assertTrue(opening.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Unavailable, opening.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, opening.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, opening.effect)
        // The busy entry retains its typed action so the announcement names the real portal.
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, opening.state.keyboard.pendingAction)
    }

    @Test
    fun returningFromSystemPortalClearsBusyAndRequeriesWithoutRewritingCapability() {
        val busy = keyboardState(AvailabilityState.Available, AvailabilityState.Unavailable, opening = true)
        val returned = reduceKeyboardSettings(busy, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(returned.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, returned.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unavailable, returned.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.QueryState, returned.effect)
        assertNull(returned.state.keyboard.pendingAction)
    }

    @Test
    fun pickerLaunchCancelReturnClearsBusyAndRequeriesPickerRecord() {
        // Selector entry: launch arms the pending picker action; cancelling the picker and
        // returning to the app clears busy and pending action, then emits a requery without
        // rewriting the retained enabled/default record.
        val previous = keyboardState(AvailabilityState.Available, AvailabilityState.Unknown)
        val openingPicker = reduceKeyboardSettings(previous, KeyboardSettingsIntent.ChooseDefaultKeyboard)
        assertTrue(openingPicker.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, openingPicker.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, openingPicker.effect)

        val returned = reduceKeyboardSettings(openingPicker.state, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(returned.state.keyboard.openingSystemSettings)
        assertNull(returned.state.keyboard.pendingAction)
        assertEquals(AvailabilityState.Available, returned.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, returned.state.keyboard.default)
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
        assertEquals(1L, settled.state.keyboard.failureEvent)
        // Review 6482422247 item 1: the retained failure carries a stable retry row id derived
        // from the failed action and its advancing event, isolating the row's in-flight key arm
        // and focus state from a replacement failure that binds the same row slot.
        assertEquals("keyboard.retry.OpenSystemSettings.1", settled.state.keyboard.failedRowId)
        assertNull(settled.effect)
    }

    @Test
    fun retryReplaysMatchingFailureOnlyAndIgnoresStalePressAfterReplacement() {
        // Review 6489390805 item 1: the retry row carries the failed action and failure event.
        // A matching retry replays the retained entry; a stale press left after the failure row
        // was replaced by a newer failure changes no state and emits no effect.
        val idle = keyboardState()
        val failed = reduceKeyboardSettings(
            idle,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "launch failed",
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, failed.state.keyboard.failedAction)
        assertEquals(1L, failed.state.keyboard.failureEvent)

        // Matching retry: the retained entry launches through its normal guarded branch.
        val matchingRetry = reduceKeyboardSettings(
            failed.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.OpenSystemSettings, 1L),
        )
        assertTrue(matchingRetry.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, matchingRetry.state.keyboard.pendingAction)
        assertNull(matchingRetry.state.keyboard.launchError)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, matchingRetry.effect)

        // Replace the retained failure with a newer, different-action failure (event 2).
        val replaced = reduceKeyboardSettings(
            matchingRetry.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "picker failed",
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, replaced.state.keyboard.failedAction)
        assertEquals(2L, replaced.state.keyboard.failureEvent)

        // Stale retry bound to the older action/event: no state change, no command effect.
        val staleRetry = reduceKeyboardSettings(
            replaced.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.OpenSystemSettings, 1L),
        )
        assertEquals(replaced.state.keyboard, staleRetry.state.keyboard)
        assertNull(staleRetry.effect)

        // A mismatched event for the same action is likewise ignored.
        val wrongEvent = reduceKeyboardSettings(
            replaced.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.ChooseDefaultKeyboard, 1L),
        )
        assertEquals(replaced.state.keyboard, wrongEvent.state.keyboard)
        assertNull(wrongEvent.effect)
    }

    @Test
    fun clearBetweenTwoSameActionFailuresKeepsOldRetryDeadAndNewRetryLive() {
        // Review 6495646451 item 1: clearing the retained error row between two failures of the
        // same entry must not resurrect the older retry callback. The monotonic failure identity
        // survives the clear, so the second failure advances to a new event; the old
        // RetryFailedLaunch(action, oldEvent) leaves state untouched and emits no effect, while
        // the fresh retry bound to the new event replays the entry once.
        val message = "输入法选择器暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(1L, first.state.keyboard.failureEvent)

        val cleared = reduceKeyboardSettings(first.state, KeyboardSettingsIntent.ClearLaunchError)
        assertNull(cleared.state.keyboard.failedAction)
        assertEquals("", cleared.state.keyboard.failedRowId)
        assertEquals(1L, cleared.state.keyboard.failureEvent)

        val second = reduceKeyboardSettings(
            cleared.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(2L, second.state.keyboard.failureEvent)

        val staleRetry = reduceKeyboardSettings(
            second.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.ChooseDefaultKeyboard, 1L),
        )
        assertEquals(second.state.keyboard, staleRetry.state.keyboard)
        assertNull(staleRetry.effect)

        val freshRetry = reduceKeyboardSettings(
            second.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.ChooseDefaultKeyboard, 2L),
        )
        assertTrue(freshRetry.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, freshRetry.effect)
    }

    @Test
    fun capabilityRefreshBetweenTwoSameActionFailuresKeepsOldRetryDeadAndNewRetryLive() {
        // Review 6495646451 item 1: a successful capability query (applyCapability) settles the
        // retained row presentation but must not reset the failure identity. After the refresh
        // the same entry fails again and advances to a new event; the old retry callback cannot
        // match, the fresh retry fires once, and a different-action replacement still binds to
        // its own stored entry.
        val message = "系统设置页面暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(1L, first.state.keyboard.failureEvent)

        val refreshed = first.state.applyCapability(AvailabilityState.Available, AvailabilityState.Available)
        assertNull(refreshed.keyboard.failedAction)
        assertEquals("", refreshed.keyboard.failedRowId)
        assertEquals(1L, refreshed.keyboard.failureEvent)

        val second = reduceKeyboardSettings(
            refreshed,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(2L, second.state.keyboard.failureEvent)

        val staleRetry = reduceKeyboardSettings(
            second.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.OpenSystemSettings, 1L),
        )
        assertEquals(second.state.keyboard, staleRetry.state.keyboard)
        assertNull(staleRetry.effect)

        val freshRetry = reduceKeyboardSettings(
            second.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.OpenSystemSettings, 2L),
        )
        assertTrue(freshRetry.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, freshRetry.effect)

        // A different-action replacement keeps its own stored action and retry entry.
        val replaced = reduceKeyboardSettings(
            freshRetry.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "picker failed",
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(3L, replaced.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, replaced.state.keyboard.failedAction)
        val replacedRetry = reduceKeyboardSettings(
            replaced.state,
            KeyboardSettingsIntent.RetryFailedLaunch(KeyboardSettingsIntent.ChooseDefaultKeyboard, 3L),
        )
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, replacedRetry.effect)
    }

    @Test
    fun repeatedConsecutiveFailuresAdvanceFailureEventDespiteIdenticalMessageAndAction() {
        // Same entry failing twice settles to the same message and failed action; the event
        // number must still advance each time so the destination scroll/announce effect
        // (keyed on the event, not the message text) fires for the second failure as well.
        val portalMessage = "系统设置页面暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = portalMessage,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(1L, first.state.keyboard.failureEvent)
        assertEquals(portalMessage, first.state.keyboard.launchError)

        val second = reduceKeyboardSettings(
            first.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = portalMessage,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(2L, second.state.keyboard.failureEvent)
        assertEquals(portalMessage, second.state.keyboard.launchError)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, second.state.keyboard.failedAction)
        assertNotEquals(first.state.keyboard.failureEvent, second.state.keyboard.failureEvent)
        // Review 6482422247 item 1: consecutive failures of the same entry still produce a
        // distinct retry row id, so the replacement failure disposes the previous row subtree
        // and cancels its retained arm/focus instead of reusing the older callback's state.
        assertNotEquals(first.state.keyboard.failedRowId, second.state.keyboard.failedRowId)
        assertEquals("keyboard.retry.OpenSystemSettings.1", first.state.keyboard.failedRowId)
        assertEquals("keyboard.retry.OpenSystemSettings.2", second.state.keyboard.failedRowId)

        // The picker and native-settings entries also advance their own failure events on
        // consecutive failures; the retry row still replays the original failed action.
        val pickerMessage = "输入法选择器暂时无法打开，请重试"
        val pickerFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = pickerMessage,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        val pickerSecond = reduceKeyboardSettings(
            pickerFirst.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = pickerMessage,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(2L, pickerSecond.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerSecond.state.keyboard.failedAction)

        val nativeMessage = "键盘设置页面暂时无法打开，请重试"
        val nativeFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = nativeMessage,
                failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
            ),
        )
        val nativeSecond = reduceKeyboardSettings(
            nativeFirst.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = nativeMessage,
                failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
            ),
        )
        assertEquals(2L, nativeSecond.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.OpenKeyboardSettings, nativeSecond.state.keyboard.failedAction)
    }

    @Test
    fun portalReturnSettlesBusyOnceRepeatReturnStaysIdleAndRefreshLeavesPendingActionUntouched() {
        // Review 6466435407 item 4: exercise the ordered success → return / failure / focus /
        // foreground boundary at the reducer. A successful launch arms busy and records the
        // pending action; the return consumes that pending action once, clears busy and emits a
        // fresh query; a second return after settle finds nothing pending. A plain foreground
        // Refresh queries the seam but must not touch busy or the pending action.
        val idle = KeyboardSettingsState()

        val opened = reduceKeyboardSettings(idle, KeyboardSettingsIntent.OpenSystemSettings)
        assertTrue(opened.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, opened.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, opened.effect)

        val returned = reduceKeyboardSettings(opened.state, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(returned.state.keyboard.openingSystemSettings)
        assertNull(returned.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.QueryState, returned.effect)

        // A second return callback after settle: no pending action remains, busy stays clear.
        val secondReturn = reduceKeyboardSettings(returned.state, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(secondReturn.state.keyboard.openingSystemSettings)
        assertNull(secondReturn.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.QueryState, secondReturn.effect)

        // Failure path: unavailable settles busy, retains the failed action for retry, and emits
        // no query effect; the pending action itself is consumed.
        val reopened = reduceKeyboardSettings(idle, KeyboardSettingsIntent.OpenSystemSettings)
        val failed = reduceKeyboardSettings(
            reopened.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable("launch failed", KeyboardSettingsIntent.OpenSystemSettings),
        )
        assertFalse(failed.state.keyboard.openingSystemSettings)
        assertNull(failed.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, failed.state.keyboard.failedAction)
        assertNull(failed.effect)

        // Plain foreground refresh, distinct from a portal return: query effect only; busy and
        // pending action survive untouched.
        val refresh = reduceKeyboardSettings(reopened.state, KeyboardSettingsIntent.Refresh)
        assertTrue(refresh.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, refresh.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.QueryState, refresh.effect)
    }

    @Test
    fun pickerAndNativeSettingsLaunchFollowSameBusyReturnFailureAndRefreshBoundary() {
        // Review 6470236728 item 3: the default-IME picker (ChooseDefaultKeyboard) and the
        // native settings entry (OpenKeyboardSettings) share the same busy/pending/return
        // boundary as the system portal. A successful launch arms busy and records the pending
        // action; the return consumes it once, clears busy and emits the requery effect; a
        // failed launch settles busy, retains the failed action and emits no query; a plain
        // Refresh leaves busy and pending untouched. The host source contract keeps the
        // pending-return flag inside the successful-open arm only; this reducer seam covers the
        // success, failure, cancel/return, repeat-return and plain-refresh ordering for each arm.
        listOf(
            KeyboardSettingsIntent.ChooseDefaultKeyboard to KeyboardSettingsEffect.ChooseDefaultKeyboard,
            KeyboardSettingsIntent.OpenKeyboardSettings to KeyboardSettingsEffect.OpenKeyboardSettings,
        ).forEach { (intent, effect) ->
            val idle = KeyboardSettingsState()

            val opened = reduceKeyboardSettings(idle, intent)
            assertTrue(opened.state.keyboard.openingSystemSettings)
            assertEquals(intent, opened.state.keyboard.pendingAction)
            assertEquals(effect, opened.effect)

            val returned = reduceKeyboardSettings(opened.state, KeyboardSettingsIntent.SystemSettingsReturned)
            assertFalse(returned.state.keyboard.openingSystemSettings)
            assertNull(returned.state.keyboard.pendingAction)
            assertEquals(KeyboardSettingsEffect.QueryState, returned.effect)

            // A second return callback after settle finds nothing pending; busy stays clear.
            val secondReturn = reduceKeyboardSettings(returned.state, KeyboardSettingsIntent.SystemSettingsReturned)
            assertFalse(secondReturn.state.keyboard.openingSystemSettings)
            assertNull(secondReturn.state.keyboard.pendingAction)

            // Failure arm: busy settles, the pending action is consumed, the failed action is
            // retained for retry, and no query effect is emitted.
            val reopened = reduceKeyboardSettings(idle, intent)
            val failed = reduceKeyboardSettings(
                reopened.state,
                KeyboardSettingsIntent.SystemSettingsUnavailable("launch failed", intent),
            )
            assertFalse(failed.state.keyboard.openingSystemSettings)
            assertNull(failed.state.keyboard.pendingAction)
            assertEquals(intent, failed.state.keyboard.failedAction)
            assertNull(failed.effect)

            // Plain foreground refresh, distinct from a portal return: query effect only; busy
            // and pending action survive untouched.
            val refresh = reduceKeyboardSettings(reopened.state, KeyboardSettingsIntent.Refresh)
            assertTrue(refresh.state.keyboard.openingSystemSettings)
            assertEquals(intent, refresh.state.keyboard.pendingAction)
            assertEquals(KeyboardSettingsEffect.QueryState, refresh.effect)
        }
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

        // The system-settings portal failure is replayed by the same stored failed action,
        // covering the third launch entry alongside the picker and native settings entry.
        val failedPortal = keyboardState(
            AvailabilityState.Available,
            AvailabilityState.Available,
            opening = false,
            launchError = "系统设置页面暂时无法打开，请重试",
        ).let { state ->
            state.copy(
                keyboard = state.keyboard.copyCapability(
                    failedAction = KeyboardSettingsIntent.OpenSystemSettings,
                ),
            )
        }
        val portalRetry = failedPortal.retryFailedAction(KeyboardSettingsIntent.OpenSystemSettings)
        assertNull(portalRetry.state.keyboard.launchError)
        assertNull(portalRetry.state.keyboard.failedAction)
        assertEquals(AvailabilityState.Available, portalRetry.state.keyboard.enabled)
        assertEquals(AvailabilityState.Available, portalRetry.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, portalRetry.effect)
    }

    @Test
    fun retainedFailureEventAndActionComeFromTheUnavailableIntentNotFixedConstants() {
        // Counterexample guard for the event source: settling the retained error must copy the
        // failure event and failed action from the actual SystemSettingsUnavailable intent.
        // A reducer that fixed failureEvent at 1L or replaced `failedAction?.let`/the stored
        // action with a fixed OpenSystemSettings binding would fail these assertions:
        //  - a different stored action still settles under its own identity;
        //  - a second consecutive failure advances the event beyond the first fixed 1L value;
        //  - the retry replays the stored action rather than the fixed system-settings intent.
        val portalFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "portal",
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, portalFirst.state.keyboard.failedAction)
        assertEquals(1L, portalFirst.state.keyboard.failureEvent)

        val pickerFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "picker",
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerFirst.state.keyboard.failedAction)
        assertEquals(1L, pickerFirst.state.keyboard.failureEvent)

        val nativeFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "native",
                failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
            ),
        )
        assertEquals(KeyboardSettingsIntent.OpenKeyboardSettings, nativeFirst.state.keyboard.failedAction)
        assertEquals(1L, nativeFirst.state.keyboard.failureEvent)

        // Same entry failing twice: the event advances past the fixed first value, and the
        // retained action still belongs to that entry instead of cross-binding to another one.
        val pickerSecond = reduceKeyboardSettings(
            pickerFirst.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "picker",
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(2L, pickerSecond.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerSecond.state.keyboard.failedAction)

        // Retry replays the stored action captured from the unavailable intent; the reducer
        // must not look up a fixed OpenSystemSettings intent for every retained failure.
        val pickerRetry = pickerSecond.state.retryFailedAction(pickerSecond.state.keyboard.failedAction!!)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, pickerRetry.effect)
        val nativeRetry = nativeFirst.state.retryFailedAction(nativeFirst.state.keyboard.failedAction!!)
        assertEquals(KeyboardSettingsEffect.OpenKeyboardSettings, nativeRetry.effect)

        // Alternating-entry failures: the latest stored action belongs to the latest entry,
        // and the earlier portal action still replays its own entry when requested directly.
        val portalAgain = reduceKeyboardSettings(
            portalFirst.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "portal",
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        val pickerFailure = reduceKeyboardSettings(
            portalAgain.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "picker",
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerFailure.state.keyboard.failedAction)
        assertEquals(
            KeyboardSettingsEffect.ChooseDefaultKeyboard,
            pickerFailure.state.retryFailedAction(pickerFailure.state.keyboard.failedAction!!).effect,
        )
        assertEquals(
            KeyboardSettingsEffect.OpenSystemSettings,
            portalFirst.state.retryFailedAction(KeyboardSettingsIntent.OpenSystemSettings).effect,
        )
    }

    @Test
    fun mixedEntryFailuresKeepStoredActionsSeparateAndRetryReplaysOwnEntry() {
        // Consecutive failures of the same entry advance the event; after a second entry fails,
        // each stored action must retry its own entry instead of cross-binding to the latest one.
        val portalMessage = "系统设置页面暂时无法打开，请重试"
        val pickerMessage = "输入法选择器暂时无法打开，请重试"
        val firstPortal = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = portalMessage,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        val portalAgain = reduceKeyboardSettings(
            firstPortal.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = portalMessage,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(2L, portalAgain.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, portalAgain.state.keyboard.failedAction)

        val pickerFailure = reduceKeyboardSettings(
            portalAgain.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = pickerMessage,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(3L, pickerFailure.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerFailure.state.keyboard.failedAction)

        // Retrying the current stored action replays the picker entry...
        val pickerRetry = pickerFailure.state.retryFailedAction(pickerFailure.state.keyboard.failedAction!!)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, pickerRetry.effect)
        assertTrue(pickerRetry.state.keyboard.openingSystemSettings)

        // ...and retrying the earlier stored portal action still replays the portal entry; the
        // two entries must not cross-bind after a mixed failure sequence.
        val portalRetry = firstPortal.state.retryFailedAction(KeyboardSettingsIntent.OpenSystemSettings)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, portalRetry.effect)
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
        val failed = reduceKeyboardSettings(
            keyboardState(AvailabilityState.Available, AvailabilityState.Unknown),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = "输入法选择器暂时无法打开，请重试",
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        val retry = reduceKeyboardSettings(failed.state, KeyboardSettingsIntent.OpenSystemSettings)
        assertNull(retry.state.keyboard.launchError)
        assertTrue(retry.state.keyboard.openingSystemSettings)
        assertEquals(AvailabilityState.Available, retry.state.keyboard.enabled)
        assertEquals(AvailabilityState.Unknown, retry.state.keyboard.default)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, retry.effect)

        val cleared = reduceKeyboardSettings(failed.state, KeyboardSettingsIntent.ClearLaunchError)
        assertNull(cleared.state.keyboard.launchError)
        assertFalse(cleared.state.keyboard.openingSystemSettings)
        assertNull(cleared.effect)
        // Review 6495646451 item 1: clearing the error clears the retry row presentation
        // (message, failed action, row id) but keeps the monotonic failure identity, so a
        // stale retry callback bound to the older event cannot match a later replacement failure.
        assertNull(cleared.state.keyboard.failedAction)
        assertEquals("", cleared.state.keyboard.failedRowId)
        assertEquals(failed.state.keyboard.failureEvent, cleared.state.keyboard.failureEvent)
        assertTrue("failure identity persists after clearing the row", cleared.state.keyboard.failureEvent > 0L)
    }

    @Test
    fun typingPreferencesMirrorNativeStoreAndUnavailableIsNotFilledWithDefaults() {
        val previousDefault = Locale.getDefault()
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
        try {
            Locale.setDefault(Locale("zh", "CN"))
            assertEquals("已开启", readable.typing.switchLabel(readable.typing.hapticEnabled))
            Locale.setDefault(Locale("en", "US"))
            assertEquals("Enabled", readable.typing.switchLabel(readable.typing.hapticEnabled))
        } finally {
            Locale.setDefault(previousDefault)
        }

        val unavailable = KeyboardSettingsState().applyTypingPreferences(
            hapticEnabled = false,
            cloudPinyinEnabled = false,
            publicDictionaryUpdates = false,
            englishSuggestionsEnabled = false,
            available = false,
        )
        assertEquals(PreferenceAvailability.Unavailable, unavailable.typing.availability)
        assertFalse(unavailable.typing.readable)
        try {
            Locale.setDefault(Locale("zh", "CN"))
            assertEquals("未知", unavailable.typing.switchLabel(false))
            Locale.setDefault(Locale("en", "US"))
            assertEquals("Unknown", unavailable.typing.switchLabel(false))
        } finally {
            Locale.setDefault(previousDefault)
        }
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

        // Parse/structural validation and match are separate steps: a structurally invalid
        // record stays Invalid and maps to Unknown, while a cleanly parsed foreign component
        // reaches the match predicate and maps to Unavailable (explicit "no") instead of
        // Unknown.
        assertTrue(port.contains("componentMatchesRegisteredIme"))
        assertTrue(port.contains("AvailabilityState.Unavailable"))

        // Unknown is explicit; success is never inferred from a request.
        assertTrue(models.contains("AvailabilityState.Unknown"))
        assertFalse(models.contains("default -> AvailabilityState.Available"))

        // Preference readability requires real stored evidence for every mirrored row: the
        // port checks each key with contains() and classifies a missing key, a wrong-type or
        // failing read, and a present successful read separately; the record stays readable
        // only when every mirrored field is Readable. An empty store or a partially missing
        // store stays unreadable, and a failed read never fills a default boolean.
        assertTrue(port.contains("!prefs.contains(key)"))
        assertTrue(port.contains("PreferenceFieldReadability.Readable"))
        assertTrue(port.contains("PreferenceFieldReadability.MissingKey"))
        assertTrue(port.contains("PreferenceFieldReadability.ReadFailed"))
        assertTrue(port.contains("readable = fields.all { it.readability == PreferenceFieldReadability.Readable }"))

        val host = root.parent.resolve("host/ComposeMainHost.kt").readText()

        // The return/refresh requery runs on the production host boundary: the QueryState
        // branch queries the default seam and projects the fresh record through applyCapability
        // onto the retained state. Removing this requery projection would drop the calls below.
        assertTrue(Regex("KeyboardSettingsEffect.QueryState ->").containsMatchIn(host))
        assertTrue(host.contains("keyboardPort.queryDefault()"))
        assertTrue(host.contains("applyCapability("))

        // The main system-settings button's busy indicator is scoped to its own pending action;
        // the global anti-repeat lock (`enabled = !busy`) still gates every row and the button.
        assertTrue(screen.contains("val mainButtonBusy = busy && state.keyboard.pendingAction == KeyboardSettingsIntent.OpenSystemSettings"))
        assertTrue(screen.contains("state = OpenLessComponentState(enabled = !busy, busy = mainButtonBusy)"))

        // Real action binding: each production screen tag constant is paired with the exact
        // intent its onClick emits, that intent reduces to its own declared effect, and the
        // host effect branch calls the matching keyboard port method. The screen window and
        // host branch are inspected from production source, so swapping or deleting a screen
        // callback (or rewiring a host branch to another port method) breaks the matching
        // tag/intent/effect/port pair instead of passing a bare reducer-only lookup.
        for (binding in actionBindings) {
            val tagRegex = Regex("testTag\\(KeyboardCapabilityState\\.${binding.tagConst}\\)")
            // `find` returns a nullable MatchResult; JUnit assertNotNull does not narrow the
            // Kotlin type, so resolve an explicit non-null match here. A missing tag fails at
            // this lookup instead of blocking test compilation on `.range`.
            val tagMatch = tagRegex.find(screen)
                ?: error("Missing screen tag ${binding.tagConst}")

            // Bracket the callback to the Composable control that owns this tag. The tag
            // modifier appears inside the control's call argument list; the control start is
            // the nearest preceding Composable call opening, and the control end is its
            // matching closing brace/paren. A later row's `onIntent` (for example the typing
            // preference rows reusing the same OpenKeyboardSettings intent) must not fall
            // inside this window, and the window cannot bleed into the next action row just
            // because no further tag constant appears before file end.
            val (controlBlock, _) = controlWindow(screen, tagMatch.range.first)

            // The onClick tied to this tag emits the expected intent and no other entry's intent.
            assertTrue(
                Regex("onIntent\\(KeyboardSettingsIntent\\.${binding.intentName}\\)")
                    .containsMatchIn(controlBlock),
            )
            actionBindings.filter { it != binding }.forEach { other ->
                assertFalse(
                    Regex("onIntent\\(KeyboardSettingsIntent\\.${other.intentName}\\)")
                        .containsMatchIn(controlBlock),
                )
            }

            // Reducer mapping: the emitted intent reduces to its own declared effect.
            assertEquals(
                effectFor(binding.effectName),
                reduceKeyboardSettings(KeyboardSettingsState(), intentFor(binding.intentName)).effect,
            )

            // Host branch: the effect calls the matching port method and no other port method.
            // The branch body is bounded at the next effect header so the check cannot reach
            // into another entry's branch when a callback or port method is swapped.
            val branchBody = hostBranchBody(host, binding.effectName)
            assertTrue(
                Regex("keyboardPort\\.${binding.portMethod}\\(").containsMatchIn(branchBody),
            )
            actionBindings.filter { it != binding }.forEach { other ->
                assertFalse(
                    Regex("keyboardPort\\.${other.portMethod}\\(").containsMatchIn(branchBody),
                )
            }
        }
        // Foreground return distinguishes an initiated portal return from a plain
        // re-foreground: the pending return consumes the flag once and dispatches
        // SystemSettingsReturned; a plain re-foreground dispatches Refresh so enabled/default
        // and mirrored preferences refresh; the focus-only callback stays idle without a
        // pending portal to avoid a resume + focus duplicate dispatch.
        assertTrue(host.contains("dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.SystemSettingsReturned))"))
        assertTrue(host.contains("dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.Refresh))"))
        assertTrue(Regex("fun onWindowFocusReturned\\(\\) \\{\\s*if \\(closed \\|\\| !pendingPortalReturn\\) return").containsMatchIn(host))

        // Review 6475213595 item 4: the pending-return flag is consumed once before the return
        // dispatch, so a second focus-only or foreground callback after consumption finds the
        // flag cleared and stays idle instead of re-dispatching SystemSettingsReturned
        // (repeat-callback dedup). The focus method clears the flag before dispatching; the
        // foreground pending branch does the same, and a non-pending foreground callback
        // dispatches Refresh instead.
        // The assertions use strict index existence (>= 0) and ordered comparisons: an
        // `indexOf` returning -1 must not be treated as a valid "before" position, so a missing
        // clear statement or a missing dispatch fails the test instead of passing by accident.
        val focusBody = host.substringAfter("fun onWindowFocusReturned()").substringBefore("fun onStop()")
        val foregroundBody = host.substringAfter("fun onReturnToForeground()").substringBefore("fun onWindowFocusReturned()")
        val focusClearIndex = focusBody.indexOf("pendingPortalReturn = false")
        val focusDispatchIndex = focusBody.indexOf("dispatch(")
        assertTrue(focusClearIndex >= 0)
        assertTrue(focusDispatchIndex >= 0)
        assertTrue(focusClearIndex < focusDispatchIndex)
        val foregroundClearIndex = foregroundBody.indexOf("pendingPortalReturn = false")
        val foregroundReturnDispatchIndex = foregroundBody.indexOf(
            "dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.SystemSettingsReturned)",
        )
        assertTrue(foregroundClearIndex >= 0)
        assertTrue(foregroundReturnDispatchIndex >= 0)
        assertTrue(foregroundClearIndex < foregroundReturnDispatchIndex)
        assertTrue(foregroundBody.contains("dispatch(ComposeHostIntent.Keyboard(KeyboardSettingsIntent.Refresh))"))
        // Review item 3: the focus-only callback consumes a pending portal return and stays idle
        // otherwise; it must not repeat the plain re-foreground Refresh dispatch.
        assertFalse(focusBody.contains("KeyboardSettingsIntent.Refresh"))

        // Review item 5: the host production path covers opening, cancel/return, focus-only and
        // foreground return, single-shot dedup and requery. Every opened portal/picker/native
        // settings branch sets the pending-return flag before the return callback consumes it;
        // the reducer return intent clears busy and the pending action and emits the requery
        // effect, so a focus-only return after a successful picker open still clears busy instead
        // of leaving the row permanently busy.
        actionBindings.forEach { binding ->
            val branchBody = hostBranchBody(host, binding.effectName)
            val trueIndex = branchBody.indexOf("pendingPortalReturn = true")
            val elseIndex = branchBody.indexOf("} else {")
            assertTrue(
                "opened ${binding.effectName} branch must set pendingPortalReturn",
                trueIndex >= 0,
            )
            // The flag belongs to the successful-open arm only: a reset moved into the failure
            // branch (or a flag assignment after `else`) would leave busy stuck after a failed
            // launch, and these branch-ordering checks catch that instead of inspecting the whole
            // dispatch branch.
            assertTrue(elseIndex > trueIndex)
            val failureArm = branchBody.substring(elseIndex)
            assertFalse(failureArm.contains("pendingPortalReturn = true"))
            assertTrue(
                "unavailable ${binding.effectName} branch must retain its own failed action",
                branchBody.contains("failedAction = KeyboardSettingsIntent.${binding.intentName}"),
            )
        }
        assertTrue(models.contains("KeyboardSettingsIntent.SystemSettingsReturned -> {"))
        assertTrue(models.contains("copyCapability(openingSystemSettings = false, pendingAction = null)"))
        assertTrue(models.contains("KeyboardSettingsEffect.QueryState"))

        // Review item 4: a query that throws inside the seam still maps to Unknown rather than a
        // null record; both capability queries wrap the framework read in runCatching and fall
        // back to AvailabilityState.Unknown on failure instead of returning null.
        val enabledQuery = port.substringAfter("override fun queryEnabled()").substringBefore("override fun queryDefault()")
        val defaultQuery = port.substringAfter("override fun queryDefault()")
        assertTrue(enabledQuery.contains("runCatching"))
        assertTrue(enabledQuery.contains("getOrDefault(AvailabilityState.Unknown)"))
        assertTrue(defaultQuery.contains("runCatching"))
        assertTrue(defaultQuery.contains("getOrDefault(AvailabilityState.Unknown)"))
        // Disconnected-binding and swapped-callback counterexamples: a launch intent must not
        // resolve to another entry's effect. The picker intent is never mapped to the
        // system-settings portal, the portal intent is never mapped to the picker, the
        // native-settings intent is never mapped to the picker, and the picker intent is
        // never mapped to the native-settings entry.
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
                KeyboardSettingsIntent.OpenSystemSettings,
            ).effect,
        )
        assertNotEquals(
            KeyboardSettingsEffect.ChooseDefaultKeyboard,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.OpenKeyboardSettings,
            ).effect,
        )
        assertNotEquals(
            KeyboardSettingsEffect.OpenKeyboardSettings,
            reduceKeyboardSettings(
                KeyboardSettingsState(),
                KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ).effect,
        )
        // The retained error row tag binds to the stored failed action; the error semantics
        // text carries the failure event number so consecutive failures announce a distinct
        // accessible node even when message and action are unchanged. The production source
        // writes the constant identifier `KeyboardCapabilityState.ERROR_LAUNCH_FAILED` (its
        // runtime value `keyboard.error.launchFailed` never appears in the screen), so the
        // source match runs on the identifier name itself rather than interpolating the
        // runtime string value. The error-row window spans the enclosing
        // `launchError?.let { ... }` block and the control that owns the tag; the stored
        // failed action, the event-keyed accessible text and the retry callback are all
        // verified inside that bounded window.
        val errorTagConstName = "ERROR_LAUNCH_FAILED"
        val errorTagRegex = Regex("testTag\\(KeyboardCapabilityState\\.$errorTagConstName\\)")
        val errorTagMatch = errorTagRegex.find(screen)
            ?: error("Missing screen tag KeyboardCapabilityState.$errorTagConstName")
        val errorLetMatch = Regex("state\\.keyboard\\.launchError\\?\\.let").find(screen)
            ?: error("Missing launchError?.let error block")
        val errorControl = controlWindow(screen, errorTagMatch.range.first)
        val errorBlockEnd = errorControl.second
        val errorBlock = screen.substring(errorLetMatch.range.first, errorBlockEnd)
        // The failure event reaches the accessible error: accessibleError is composed by the
        // pure production helper from failureEvent and passed to the semantics error(...)
        // modifier. A fixed message string alone would not bind the event number.
        assertTrue(errorBlock.contains("keyboardAccessibleError(message = message, failureEvent = failureEvent, zh = zh)"))
        assertTrue(Regex("error\\(accessibleError\\)").containsMatchIn(errorBlock))
        // Retry binds the stored failed action together with its retained failure event: the
        // onClick replays `RetryFailedLaunch(action, failureEvent)` captured from failedAction
        // and failureEvent inside the error row; no fixed entry intent may be wired into it.
        assertTrue(errorBlock.contains("val failedAction = state.keyboard.failedAction"))
        assertTrue(
            Regex("onIntent\\(KeyboardSettingsIntent\\.RetryFailedLaunch\\(action, failureEvent\\)\\)")
                .containsMatchIn(errorBlock),
        )
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.OpenSystemSettings\\)").containsMatchIn(errorBlock))
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.ChooseDefaultKeyboard\\)").containsMatchIn(errorBlock))
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.OpenKeyboardSettings\\)").containsMatchIn(errorBlock))
        // The event source is the stored state failure event, not a fixed literal: swapping
        // the source to `1L` or the receiver to a `.let` chain must leave this binding absent.
        assertTrue(errorBlock.contains("val failureEvent = state.keyboard.failureEvent"))
        // Review 6482422247 item 1: the retry row receives the stable failed-row identity instead
        // of the default empty id, so the keyed wrapper and identity-keyed arm/focus state
        // restart when the retained failure is replaced by a newer one.
        assertTrue(errorBlock.contains("rowId = state.keyboard.failedRowId"))
        // The busy announcement names the pending action; the error title names the failed
        // action through the shared action-label helper instead of a fixed system-settings copy.
        assertTrue(screen.contains("state.keyboard.pendingAction"))
        assertTrue(screen.contains("actionLabel(state.keyboard.pendingAction)"))
        assertTrue(screen.contains("actionLabel(failedAction)"))
        // Each row carries its own field readability; the group readable flag no longer gates
        // every row's enabled state and label.
        assertTrue(screen.contains("readability = state.typing.hapticReadability"))
        assertTrue(screen.contains("rowReadable = state.typing.hapticRowReadable"))
        assertTrue(models.contains("hapticRowReadable"))
        assertTrue(models.contains("cloudPinyinRowReadable"))
        assertTrue(models.contains("publicDictionaryRowReadable"))
        assertTrue(models.contains("englishSuggestionsRowReadable"))
        // The destination emits a Refresh on entry composition; the host's portal-return
        // flag is untouched, so the foreground/focus return event stays single-shot.
        assertTrue(screen.contains("LaunchedEffect(Unit) { onIntent(KeyboardSettingsIntent.Refresh) }"))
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
    fun repeatedFailureAdvancesEventRetryReplaysOriginalAndClearKeepsFailureIdentity() {
        // Two consecutive failures of the same entry settle to the same message and action;
        // the failure event still advances so the accessible error node text differs. The
        // retry replays the original stored action; clearing the error row clears the row
        // presentation but keeps the monotonic failure identity (review 6495646451 item 1).
        val message = "系统设置页面暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        val second = reduceKeyboardSettings(
            first.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertNotEquals(first.state.keyboard.failureEvent, second.state.keyboard.failureEvent)
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, second.state.keyboard.failedAction)

        val retry = second.state.retryFailedAction(second.state.keyboard.failedAction!!)
        assertTrue(retry.state.keyboard.openingSystemSettings)
        assertNull(retry.state.keyboard.launchError)
        assertNull(retry.state.keyboard.failedAction)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, retry.effect)

        val cleared = reduceKeyboardSettings(second.state, KeyboardSettingsIntent.ClearLaunchError)
        assertEquals(second.state.keyboard.failureEvent, cleared.state.keyboard.failureEvent)
        assertTrue("failure identity persists after clearing the row", cleared.state.keyboard.failureEvent > 0L)
        assertNull(cleared.state.keyboard.launchError)
        assertNull(cleared.state.keyboard.failedAction)
        assertEquals("", cleared.state.keyboard.failedRowId)
    }

    @Test
    fun alternatingFailuresKeepOwnStoredActionAndRetryReplaysThatOriginal() {
        // The retry callback must replay the action stored for the failing row, not a fixed
        // entry. After two consecutive failures the reducer retains the same action; after an
        // alternating failure (system portal, then picker) each settled row keeps its own
        // stored action, and retrying replays that original entry's effect. Binding the retry
        // callback to a fixed intent (or swapping the source off `failedAction`) would fail the
        // per-action effect comparison below.
        val message = "页面暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(KeyboardSettingsIntent.OpenSystemSettings, first.state.keyboard.failedAction)

        val second = reduceKeyboardSettings(
            first.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, second.state.keyboard.failedAction)
        assertNotEquals(first.state.keyboard.failedAction, second.state.keyboard.failedAction)
        // Review 6482422247 item 1: alternating failures produce distinct retry row ids even
        // though they bind the same row slot; the replacement row's arm/focus state restarts on
        // identity change instead of lingering on the older action's callback.
        assertNotEquals(first.state.keyboard.failedRowId, second.state.keyboard.failedRowId)
        assertEquals("keyboard.retry.OpenSystemSettings.1", first.state.keyboard.failedRowId)
        assertEquals("keyboard.retry.ChooseDefaultKeyboard.2", second.state.keyboard.failedRowId)

        val retryPicker = second.state.retryFailedAction(second.state.keyboard.failedAction!!)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, retryPicker.effect)
        // Retrying the picker row must not replay the system portal effect.
        assertNotEquals(KeyboardSettingsEffect.OpenSystemSettings, retryPicker.effect)

        val retryPortal = first.state.retryFailedAction(first.state.keyboard.failedAction!!)
        assertEquals(KeyboardSettingsEffect.OpenSystemSettings, retryPortal.effect)
        assertNotEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, retryPortal.effect)
    }

    @Test
    fun consecutiveSameFailureAccessibleAnnouncementTextAdvancesWithEventNumberInBothLocales() {
        // Review item 7: two consecutive failures settling to the same message and action still
        // produce different final accessible error text. The composed final value comes from the
        // pure production `keyboardAccessibleError` helper in zh and en; the reducer owns the
        // advancing event number, and the helper binds that event into the announced suffix.
        val message = "页面暂时无法打开，请重试"
        val first = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        val second = reduceKeyboardSettings(
            first.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = message,
                failedAction = KeyboardSettingsIntent.OpenSystemSettings,
            ),
        )
        assertEquals(1L, first.state.keyboard.failureEvent)
        assertEquals(2L, second.state.keyboard.failureEvent)

        val firstZh = keyboardAccessibleError(message, first.state.keyboard.failureEvent, zh = true)
        val secondZh = keyboardAccessibleError(message, second.state.keyboard.failureEvent, zh = true)
        assertEquals("$message（第 1 次失败）", firstZh)
        assertEquals("$message（第 2 次失败）", secondZh)
        assertNotEquals(firstZh, secondZh)

        val firstEn = keyboardAccessibleError(message, first.state.keyboard.failureEvent, zh = false)
        val secondEn = keyboardAccessibleError(message, second.state.keyboard.failureEvent, zh = false)
        assertEquals("$message (Failure 1)", firstEn)
        assertEquals("$message (Failure 2)", secondEn)
        assertNotEquals(firstEn, secondEn)

        // Event zero returns the plain message without an announcement suffix.
        assertEquals(message, keyboardAccessibleError(message, 0L, zh = true))
        assertEquals(message, keyboardAccessibleError(message, 0L, zh = false))
    }

    @Test
    fun alternatingFailureErrorRowBindsEachStoredActionThroughScreenRetryCallback() {
        // Review item 6: after the picker and native settings page alternate failures, each
        // retained error row's retry callback replays the stored failed action captured from
        // its own `failedAction`; the screen source must not bind a fixed entry intent to the
        // retry onClick. The reducer-level alternating coverage above keeps the stored action
        // distinct, and this source-contract window pins the actual screen callback binding.
        // The screen source is read inside this method's own scope through the shared root
        // locator; the `screen` val in another test method must not be referenced here.
        val root = locateKeyboardRoot()
        val screen = root.resolve("KeyboardSettingsScreen.kt").readText()
        val errorTagMatch = Regex("testTag\\(KeyboardCapabilityState.ERROR_LAUNCH_FAILED\\)").find(screen)
            ?: error("Missing screen tag KeyboardCapabilityState.ERROR_LAUNCH_FAILED")
        // Review item 3: `val failedAction = state.keyboard.failedAction` lives outside the
        // OpenLessListActionRow call (the controlWindow only spans the row's parens/arguments),
        // so the outer stored-action read and the inner retry callback are verified in separate
        // source windows instead of asserting both against the row window alone.
        val errorLetMatch = Regex("state\\.keyboard\\.launchError\\?\\.let").find(screen)
            ?: error("Missing launchError?.let error block")
        val (_, errorBlockEnd) = controlWindow(screen, errorTagMatch.range.first)
        val errorBlock = screen.substring(errorLetMatch.range.first, errorBlockEnd)
        assertTrue(errorBlock.contains("val failedAction = state.keyboard.failedAction"))
        val (rowBlock, _) = controlWindow(screen, errorTagMatch.range.first)
        assertTrue(
            Regex(
                "onClick = failedAction\\?\\.let \\{\\s*action ->\\s*\\{" +
                    "\\s*onIntent\\(KeyboardSettingsIntent\\.RetryFailedLaunch\\(action, failureEvent\\)\\)\\s*\\}" +
                    "\\s*,?",
            ).containsMatchIn(rowBlock),
        )
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.OpenSystemSettings\\)").containsMatchIn(rowBlock))
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.ChooseDefaultKeyboard\\)").containsMatchIn(rowBlock))
        assertFalse(Regex("onIntent\\(KeyboardSettingsIntent\\.OpenKeyboardSettings\\)").containsMatchIn(rowBlock))
    }

    @Test
    fun pickerAndNativeSettingsAlternatingFailuresKeepOwnStoredActionAndRetryReplaysOwnEntry() {
        // Review item 5: the picker and the native settings page alternate failures; each
        // settled row retains its own stored action, and retrying replays that entry's own
        // effect instead of cross-binding to the latest failing entry.
        val pickerMessage = "输入法选择器暂时无法打开，请重试"
        val nativeMessage = "键盘设置页面暂时无法打开，请重试"
        val pickerFirst = reduceKeyboardSettings(
            keyboardState(),
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = pickerMessage,
                failedAction = KeyboardSettingsIntent.ChooseDefaultKeyboard,
            ),
        )
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, pickerFirst.state.keyboard.failedAction)

        val nativeAfterPicker = reduceKeyboardSettings(
            pickerFirst.state,
            KeyboardSettingsIntent.SystemSettingsUnavailable(
                message = nativeMessage,
                failedAction = KeyboardSettingsIntent.OpenKeyboardSettings,
            ),
        )
        assertEquals(KeyboardSettingsIntent.OpenKeyboardSettings, nativeAfterPicker.state.keyboard.failedAction)
        assertNotEquals(pickerFirst.state.keyboard.failedAction, nativeAfterPicker.state.keyboard.failedAction)

        val nativeRetry = nativeAfterPicker.state.retryFailedAction(
            nativeAfterPicker.state.keyboard.failedAction!!,
        )
        assertEquals(KeyboardSettingsEffect.OpenKeyboardSettings, nativeRetry.effect)
        assertNotEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, nativeRetry.effect)

        val pickerRetry = pickerFirst.state.retryFailedAction(
            pickerFirst.state.keyboard.failedAction!!,
        )
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, pickerRetry.effect)
        assertNotEquals(KeyboardSettingsEffect.OpenKeyboardSettings, pickerRetry.effect)
    }

    private data class ActionBinding(
        val tagConst: String,
        val intentName: String,
        val effectName: String,
        val portMethod: String,
    )

    private val actionBindings = listOf(
        ActionBinding(
            "ACTION_OPEN_SYSTEM_SETTINGS",
            "OpenSystemSettings",
            "OpenSystemSettings",
            "openSystemSettings",
        ),
        ActionBinding(
            "ACTION_CHOOSE_DEFAULT_KEYBOARD",
            "ChooseDefaultKeyboard",
            "ChooseDefaultKeyboard",
            "openDefaultKeyboardPicker",
        ),
        ActionBinding(
            "ACTION_OPEN_KEYBOARD_SETTINGS",
            "OpenKeyboardSettings",
            "OpenKeyboardSettings",
            "openKeyboardSettingsActivity",
        ),
    )

    private fun hostBranchBody(host: String, effectName: String): String {
        val header = Regex("KeyboardSettingsEffect\\.$effectName -> \\{")
        val start = header.find(host) ?: error("Missing host branch $effectName")
        val next = Regex("KeyboardSettingsEffect\\.").find(host, start.range.last + 1)
        return host.substring(start.range.first, next?.range?.first ?: host.length)
    }

    /**
     * Return the source window of the Composable control that owns the tag match at
     * [tagOffset]. The control begins at the nearest preceding source line that opens an
     * `OpenLess…`/`Mochi…` composable call and ends at its matching closing parenthesis.
     * Brace/paren balance is tracked over the whole window so an adjacent row's callback
     * (e.g. a typing preference row that reuses the OpenKeyboardSettings intent) cannot leak
     * into another action's binding check, and a trailing control without a following tag
     * constant no longer reaches file end. The returned pair is the window text and the
     * exclusive end offset inside [source].
     */
    private fun controlWindow(source: String, tagOffset: Int): Pair<String, Int> {
        val lines = source.split("\n")
        var tagLine = 0
        var position = 0
        lines.forEachIndexed { index, line ->
            if (position <= tagOffset && tagOffset < position + line.length) tagLine = index
            position += line.length + 1
        }
        var startLine = tagLine
        for (index in tagLine downTo 0) {
            val trimmed = lines[index].trim()
            if ((trimmed.startsWith("OpenLess") || trimmed.startsWith("Mochi")) && trimmed.contains("(")) {
                startLine = index
                break
            }
        }
        val startChar = lines.take(startLine).sumOf { it.length + 1 }
        val openParen = source.indexOf("(", startChar)
        var depth = 0
        var i = openParen
        while (i < source.length) {
            when (source[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return source.substring(openParen, i + 1) to i + 1
                }
            }
            i++
        }
        return source.substring(openParen) to source.length
    }

    private fun intentFor(name: String): KeyboardSettingsIntent = when (name) {
        "OpenSystemSettings" -> KeyboardSettingsIntent.OpenSystemSettings
        "ChooseDefaultKeyboard" -> KeyboardSettingsIntent.ChooseDefaultKeyboard
        "OpenKeyboardSettings" -> KeyboardSettingsIntent.OpenKeyboardSettings
        else -> error("Unknown keyboard intent $name")
    }

    private fun effectFor(name: String): KeyboardSettingsEffect = when (name) {
        "OpenSystemSettings" -> KeyboardSettingsEffect.OpenSystemSettings
        "ChooseDefaultKeyboard" -> KeyboardSettingsEffect.ChooseDefaultKeyboard
        "OpenKeyboardSettings" -> KeyboardSettingsEffect.OpenKeyboardSettings
        else -> error("Unknown keyboard effect $name")
    }

    private fun locateKeyboardRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/keyboard") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate keyboard compose source root from $cwd")
    }
}
