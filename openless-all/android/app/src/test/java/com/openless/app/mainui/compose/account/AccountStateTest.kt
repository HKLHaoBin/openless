package com.openless.app.mainui.compose.account

import android.os.Looper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

private class MigrationPort : AccountCapabilityPort {
    var available = true
    var launches = 0
    var opens = false
    override fun queryAuth() = AccountAuthState.Unknown
    override fun querySync() = SyncAvailability.Unavailable
    override fun queryMigration() = if (available) MigrationAvailability.NativeSurface else MigrationAvailability.Unknown
    override fun openMigrationActivity(): Boolean {
        launches++
        return available && opens
    }
}

class AccountStateTest {
    @Test
    fun resolutionDismissalAndForegroundReturnNeverDispatchOrCompleteAMigration() {
        val port = MigrationPort()
        var state = AccountPageState()
        fun send(intent: AccountSettingsIntent) { state = port.handleAccountIntent(state, intent) }
        port.available = false
        send(AccountSettingsIntent.Refresh)
        assertFalse(state.canOpenMigration)
        send(AccountSettingsIntent.OpenMigration)
        assertEquals(0, port.launches)
        port.available = true
        send(AccountSettingsIntent.Refresh)
        assertTrue(state.canOpenMigration)
        send(AccountSettingsIntent.OpenMigration)
        assertEquals(1L, state.failureSequence)
        send(AccountSettingsIntent.DismissFailure)
        assertNull(state.blockedMessage)
        assertEquals(0L, state.failureSequence)
        send(AccountSettingsIntent.Retry)
        assertEquals(1, port.launches)
        port.opens = true
        send(AccountSettingsIntent.OpenMigration)
        assertTrue(state.openingMigration)
        send(AccountSettingsIntent.OpenMigration)
        send(AccountSettingsIntent.Refresh)
        assertFalse(state.canOpenMigration)
        send(AccountSettingsIntent.MigrationReturned)
        assertTrue(state.canOpenMigration)
        assertEquals(2, port.launches)
        assertEquals(AccountAuthState.Unknown, state.auth)
        assertEquals(SyncAvailability.Unavailable, state.sync)
        assertNull(state.failedAction)
    }

    @Test
    fun retryReplaysBlockedMigrationActionInsteadOfOnlyQueryingState() {
        // The English fixture carries an explicit "en" tag: an empty tag defers to the system
        // locale, so under a Chinese JVM the default AccountPageState() would project Chinese
        // copy and these English assertions would fail.
        var state = AccountPageState(interfaceLanguageTag = "en")
        val blocked = reduceAccountSettings(
            state,
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals(
            "Could not open migration. Try again.",
            blocked.state.blockedMessage,
        )

        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals(
            "Could not open migration. Try again.",
            retry.state.blockedMessage,
        )
    }

    @Test
    fun retryWithoutBlockedActionQueriesState() {
        val retry = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Retry,
        )
        assertEquals(AccountSettingsEffect.QueryState, retry.effect)
        assertNull(retry.state.failedAction)
    }

    @Test
    fun refreshedRecordsRetainBlockedFailureExplanation() {
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        val refreshed = blocked.state.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.failedAction)
        assertEquals(
            "Could not open migration. Try again.",
            refreshed.blockedMessage,
        )
    }

    @Test
    fun refreshedRecordsRetainBlockedFailureExplanationInChinese() {
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "zh"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        val refreshed = blocked.state.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.failedAction)
        assertEquals(
            "无法打开迁移页面，请重试",
            refreshed.blockedMessage,
        )
    }

    @Test
    fun migrationOpenedClearsRetainedBlockedMessageAndRetryAction() {
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals(
            "Could not open migration. Try again.",
            blocked.state.blockedMessage,
        )

        val opened = reduceAccountSettings(blocked.state, AccountSettingsIntent.MigrationOpened)
        assertNull(opened.state.blockedMessage)
        assertNull(opened.state.failedAction)
        assertNull(opened.effect)
    }

    @Test
    fun failedMigrationOpenRetainsBlockedMessageAndRetryAction() {
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals(
            "Could not open migration. Try again.",
            retry.state.blockedMessage,
        )
    }

    @Test
    fun retainedBlockedActionIsNotReplayedByProjectionOrRefresh() {
        // The retained blocked migration action must not be auto-replayed: a plain refresh and
        // a record merge produce no OpenNativeMigration effect, and the projection itself never
        // dispatches a replay intent.
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        ).state
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.failedAction)

        val refreshed = reduceAccountSettings(blocked, AccountSettingsIntent.Refresh)
        assertEquals(AccountSettingsEffect.QueryState, refreshed.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.state.failedAction)

        val records = blocked.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, records.failedAction)
    }

    @Test
    fun eachExplicitRetryFailureAdvancesSequenceForObservableFeedback() {
        // A repeat failure after Retry writes the same Blocked(OpenMigration) action identity, so
        // without an advancing marker the resulting state would be equal to the prior failure and
        // the live-region feedback would not re-fire. The failure sequence increments on every
        // explicit Blocked, stays advanced through Retry, and resets only on explicit success.
        var state = AccountPageState(interfaceLanguageTag = "en")

        val first = reduceAccountSettings(state, AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration))
        assertEquals(AccountSettingsIntent.OpenMigration, first.state.failedAction)
        assertEquals(1L, first.state.failureSequence)
        assertEquals(
            "Could not open migration. Try again.",
            first.state.blockedMessage,
        )

        val retryOnce = reduceAccountSettings(first.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retryOnce.effect)
        assertEquals(1L, retryOnce.state.failureSequence)
        assertEquals(AccountSettingsIntent.OpenMigration, retryOnce.state.failedAction)

        // Second explicit launch failure: non-equal state with distinct readable copy that
        // re-triggers the live-region announcement instead of re-reading an unchanged string.
        val second = reduceAccountSettings(retryOnce.state, AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration))
        assertEquals(2L, second.state.failureSequence)
        assertEquals(AccountSettingsIntent.OpenMigration, second.state.failedAction)
        assertEquals(
            "Could not open migration (attempt 2). Try again.",
            second.state.blockedMessage,
        )
        // The two consecutive failures must project different message text and error semantics.
        assertNotEquals(first.state.blockedMessage, second.state.blockedMessage)

        // Record merge / recompose path retains the action and the advanced sequence; neither
        // dispatches a replay effect on its own.
        val records = second.state.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(2L, records.failureSequence)
        assertEquals(AccountSettingsIntent.OpenMigration, records.failedAction)

        // Explicit successful open clears the feedback and resets the sequence to zero.
        val opened = reduceAccountSettings(records, AccountSettingsIntent.MigrationOpened)
        assertNull(opened.state.failedAction)
        assertNull(opened.state.blockedMessage)
        assertEquals(0L, opened.state.failureSequence)
    }

    @Test
    fun recomposeAndLanguageSwitchDoNotReplayMigration() {
        // A language tag switch or a plain recompose must not emit a migration open effect; the
        // retained blocked action stays put, and no retry/refresh produces OpenNativeMigration
        // except the explicit Retry intent.
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        ).state
        val afterSwitch = blocked.copy(interfaceLanguageTag = "zh-CN")
        assertEquals(AccountSettingsIntent.OpenMigration, afterSwitch.failedAction)
        // Chinese projection keeps the first-attempt plain copy after a tag switch; the attempt
        // number only differentiates consecutive failures within the same language.
        assertEquals("无法打开迁移页面，请重试", afterSwitch.blockedMessage)

        val refresh = reduceAccountSettings(afterSwitch, AccountSettingsIntent.Refresh)
        assertEquals(AccountSettingsEffect.QueryState, refresh.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, refresh.state.failedAction)
    }

    @Test
    fun rowLabelsFollowCurrentInterfaceLanguageTag() {
        // The default auth state is Unknown; its label must be the Unknown copy in each
        // interface language, not a signed-in/account label. Only a state explicitly set to
        // SignedOut may carry the signed-out copy.
        val chinese = AccountPageState(interfaceLanguageTag = "zh-CN")
        assertEquals(AccountAuthState.Unknown, chinese.auth)
        assertEquals("未知", chinese.authLabel)
        val english = AccountPageState(interfaceLanguageTag = "en-US")
        assertEquals(AccountAuthState.Unknown, english.auth)
        assertEquals("Unknown", english.authLabel)

        val signedOutZh = AccountPageState(
            auth = AccountAuthState.SignedOut,
            interfaceLanguageTag = "zh-CN",
        )
        assertEquals("未登录", signedOutZh.authLabel)
        val signedOutEn = AccountPageState(
            auth = AccountAuthState.SignedOut,
            interfaceLanguageTag = "en-US",
        )
        assertEquals("Signed out", signedOutEn.authLabel)
    }

    @Test
    fun blockedFailureCopyProjectsFromCurrentLanguageTagOnRender() {
        // A migration failure retains the typed action; the subtitle/error copy must be
        // resolved from the current interface tag at render time. Switching the tag after the
        // failure changes the projected copy instead of keeping the old-language message.
        val blockedEn = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en-US"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        ).state
        assertEquals(
            "Could not open migration. Try again.",
            blockedEn.blockedMessage,
        )

        val blockedZh = blockedEn.copy(interfaceLanguageTag = "zh-CN")
        assertEquals(
            "无法打开迁移页面，请重试",
            blockedZh.blockedMessage,
        )
        // The retained failed action identity is unchanged by the language switch; no replay
        // intent is produced by the projection itself.
        assertEquals(AccountSettingsIntent.OpenMigration, blockedZh.failedAction)
    }

    @Test
    fun successfulMigrationOpenClearsRetainedBlockedActionAfterLanguageSwitch() {
        // Contract: failure -> switch language -> re-enter/refresh -> explicit success clears
        // the retained blocked action and its projected error copy.
        val blocked = reduceAccountSettings(
            AccountPageState(interfaceLanguageTag = "en-US"),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        ).state
        val afterSwitch = blocked.copy(interfaceLanguageTag = "zh-CN")
        assertEquals(AccountSettingsIntent.OpenMigration, afterSwitch.failedAction)

        val refreshed = afterSwitch.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.failedAction)

        val opened = reduceAccountSettings(refreshed, AccountSettingsIntent.MigrationOpened)
        assertNull(opened.state.failedAction)
        assertNull(opened.state.blockedMessage)
    }
}

/** Use the real feedback block and design-system key handler, not a call to the Retry lambda. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = android.app.Application::class, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class AccountRetryFocusTest {
    @Test
    fun enterRetriesAfterScrollRecompositionAndRefocusesAfterAnotherFailure() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible().windowFocusChanged(true)
        val view = ComposeView(controller.get())
        val main = shadowOf(Looper.getMainLooper())
        val port = MigrationPort()
        val initial = port.handleAccountIntent(AccountPageState(interfaceLanguageTag = "en"), AccountSettingsIntent.Refresh)
        val page = mutableStateOf(initial)
        val origin = FocusRequester()
        val scroll = ScrollState(10_000)
        val events = mutableListOf<AccountSettingsIntent>()
        var recomposedDuringScroll = false
        fun enter(cancelled: Boolean = false) {
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
            view.dispatchKeyEvent(if (cancelled) KeyEvent.changeFlags(up, KeyEvent.FLAG_CANCELED) else up)
        }
        try {
            controller.get().setContentView(view)
            view.setContent {
                OpenLessTheme {
                    Column {
                        OpenLessSemanticButton("Other", modifier = Modifier.focusRequester(origin), onClick = { error("Wrong focus") })
                        Column(Modifier.height(320.dp).verticalScroll(scroll)) {
                            val current = page.value
                            SideEffect {
                                if (current.interfaceLanguageTag == "zh" && scroll.isScrollInProgress) recomposedDuringScroll = true
                            }
                            AccountFailureFeedback(current, active = true) { intent ->
                                events += intent
                                page.value = port.handleAccountIntent(page.value, intent)
                            }
                            Spacer(Modifier.height(1600.dp))
                        }
                    }
                }
            }
            main.idleFor(250, TimeUnit.MILLISECONDS)
            origin.requestFocus()
            val bottom = scroll.value
            assertTrue(bottom > 0)
            page.value = port.handleAccountIntent(page.value, AccountSettingsIntent.OpenMigration)
            for (frame in 1..60) {
                main.idleFor(16, TimeUnit.MILLISECONDS)
                if (scroll.value in 1 until bottom) break
            }
            assertTrue(scroll.isScrollInProgress)
            page.value = page.value.copy(interfaceLanguageTag = "zh")
            main.idleFor(2, TimeUnit.SECONDS)
            assertTrue(recomposedDuringScroll)
            assertTrue(scroll.value <= 1)
            assertEquals(1, port.launches)
            enter(cancelled = true)
            assertTrue(events.isEmpty())
            enter()
            assertEquals(2L, page.value.failureSequence)
            // Take focus away before the second failure is composed. A one-shot effect fails here.
            origin.requestFocus()
            main.idleFor(2, TimeUnit.SECONDS)
            enter()
            assertEquals(listOf(AccountSettingsIntent.Retry, AccountSettingsIntent.Retry), events)
            assertEquals(3, port.launches)
            assertEquals(3L, page.value.failureSequence)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
