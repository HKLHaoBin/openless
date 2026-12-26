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
    fun migrationOpenedClearsRetainedBlockedMessageAndRetryAction() {
        val blocked = reduceAccountSettings(
            AccountPageState(),
            AccountSettingsIntent.Blocked("Migration could not be opened", AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals("Migration could not be opened", blocked.state.blockedMessage)

        val opened = reduceAccountSettings(blocked.state, AccountSettingsIntent.MigrationOpened)
        assertNull(opened.state.blockedMessage)
        assertNull(opened.state.failedAction)
        assertNull(opened.effect)
    }

    @Test
    fun failedMigrationOpenRetainsBlockedMessageAndRetryAction() {
        val blocked = reduceAccountSettings(
            AccountPageState(),
            AccountSettingsIntent.Blocked("Migration could not be opened", AccountSettingsIntent.OpenMigration),
        )
        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals("Migration could not be opened", retry.state.blockedMessage)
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
}
