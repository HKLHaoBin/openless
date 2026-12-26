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
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals(
            "The native migration page could not be opened; please retry",
            blocked.state.blockedMessage,
        )

        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals(
            "The native migration page could not be opened; please retry",
            retry.state.blockedMessage,
        )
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
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        val refreshed = blocked.state.applyRecords(
            AccountAuthState.SignedOut,
            SyncAvailability.Unavailable,
            MigrationAvailability.NativeSurface,
        )
        assertEquals(AccountSettingsIntent.OpenMigration, refreshed.failedAction)
        assertEquals(
            "The native migration page could not be opened; please retry",
            refreshed.blockedMessage,
        )
    }

    @Test
    fun migrationOpenedClearsRetainedBlockedMessageAndRetryAction() {
        val blocked = reduceAccountSettings(
            AccountPageState(),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        assertEquals(AccountSettingsIntent.OpenMigration, blocked.state.failedAction)
        assertEquals(
            "The native migration page could not be opened; please retry",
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
            AccountPageState(),
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration),
        )
        val retry = reduceAccountSettings(blocked.state, AccountSettingsIntent.Retry)
        assertEquals(AccountSettingsEffect.OpenNativeMigration, retry.effect)
        assertEquals(AccountSettingsIntent.OpenMigration, retry.state.failedAction)
        assertEquals(
            "The native migration page could not be opened; please retry",
            retry.state.blockedMessage,
        )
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
            "The native migration page could not be opened; please retry",
            blockedEn.blockedMessage,
        )

        val blockedZh = blockedEn.copy(interfaceLanguageTag = "zh-CN")
        assertEquals(
            "原生迁移页面暂时无法打开，请重试",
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
