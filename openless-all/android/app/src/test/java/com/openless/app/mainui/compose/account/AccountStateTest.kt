package com.openless.app.mainui.compose.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountStateTest {
    @Test
    fun retryReplaysBlockedMigrationActionInsteadOfOnlyQueryingState() {
        var state = AccountPageState()
        val blocked = reduceAccountSettings(
            state,
            AccountSettingsIntent.Blocked("Migration could not be opened", AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals("Migration could not be opened", blocked.state.blockedMessage)

        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals("Migration could not be opened", retry.state.blockedMessage)
    }

    @Test
    fun retryWithoutBlockedActionQueriesState() {
        val retry = reduceAccountSettings(AccountPageState(), AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.QueryState, retry.effect)
        assertNull(retry.state.failedAction)
    }

    @Test
    fun refreshedRecordsRetainBlockedFailureExplanation() {
        val blocked = reduceAccountSettings(
            AccountPageState(),
            AccountSettingsIntent.Blocked("Migration could not be opened", AccountSettingsIntent.OpenMigration),
        )
        val refreshed = blocked.state.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.failedAction)
        assertEquals("Migration could not be opened", refreshed.blockedMessage)
    }

    @Test
    fun rowLabelsFollowCurrentInterfaceLanguageTag() {
        val chinese = AccountPageState(interfaceLanguageTag = "zh-CN")
        assertEquals("账号", chinese.authLabel)
        val english = AccountPageState(interfaceLanguageTag = "en-US")
        assertEquals("Account", english.authLabel)
    }
}
