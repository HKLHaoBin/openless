package com.openless.app.mainui.compose.account

import androidx.compose.runtime.Immutable
import com.openless.app.mainui.compose.designsystem.openlessIsChinese

/**
 * #71 Account, sync and migration presentation state.
 *
 * This destination renders typed, immutable presentation state only. There is no
 * account backend, sync service or migration commit seam in the Compose candidate:
 * every action stays fail-closed. A missing seam must never be presented as a
 * signed-in account, a completed sync, or a finished migration.
 */

/** Authentication availability for the account entry. No backend session crosses this contract. */
enum class AccountAuthState {
    /** No session is available and no backend identity can be established from the Compose seam. */
    SignedOut,

    /** The seam query is absent, failed or unreadable; the row stays unknown instead of a default signed-in state. */
    Unknown,
}

/** Sync availability for the status row. */
enum class SyncAvailability {
    /** No sync service seam is connected; the row reports unavailable rather than an idle "synced" state. */
    Unavailable,

    /** The seam query is absent, failed or unreadable. */
    Unknown,
}

/**
 * Migration capability on this destination. The real bundle export/import flow
 * remains owned by the native [com.openless.app.OpenLessLocalMigrationActivity];
 * the Compose page only labels that the native surface exists and does not drive
 * its SAF, password, preview or conflict resolution steps.
 */
enum class MigrationAvailability {
    /** The native migration Activity surface exists; this Compose page does not perform export/import. */
    NativeSurface,

    /** The seam could not confirm the native surface; the row stays blocked instead of opening a fabricated flow. */
    Unknown,
}

/** One immutable row for the account destination. No Android framework object crosses this contract. */
@Immutable
data class AccountPageState(
    val auth: AccountAuthState = AccountAuthState.Unknown,
    val sync: SyncAvailability = SyncAvailability.Unknown,
    val migration: MigrationAvailability = MigrationAvailability.Unknown,
    /** A successful launch is not a migration result. Never restore or replay this flag. */
    val openingMigration: Boolean = false,
    /**
     * The typed blocked action whose failure the page retains; null when the last record was a
     * plain refresh. The failure copy itself is projected from [interfaceLanguageTag] at render
     * time, so no translated message string is frozen against an earlier language choice.
     */
    val failedAction: AccountSettingsIntent? = null,
    /** Current Compose interface preview tag; device Locale must not determine this page's copy. */
    val interfaceLanguageTag: String? = null,
    /**
     * Monotonic failure sequence counter for the retained [failedAction]. Each explicit failure
     * increments it, so a repeat failure after a retry yields a non-equal state that observers
     * (live region, retry feedback) can re-read. It stays a plain counter: it never dispatches or
     * auto-replays the blocked operation, and a successful open resets it together with the action.
     */
    val failureSequence: Long = 0,
) {
    val authLabel: String
        get() = when (auth) {
            AccountAuthState.SignedOut -> stateText("未登录", "Signed out")
            AccountAuthState.Unknown -> stateText("未知", "Unknown")
        }

    val syncLabel: String
        get() = when (sync) {
            SyncAvailability.Unavailable -> stateText("同步不可用", "Sync unavailable")
            SyncAvailability.Unknown -> stateText("未知", "Unknown")
        }

    val canOpenMigration: Boolean
        get() = migration == MigrationAvailability.NativeSurface && !openingMigration

    val migrationLabel: String
        get() = when {
            openingMigration -> stateText("正在打开…", "Opening…")
            canOpenMigration -> stateText("打开迁移选项", "Open migration options")
            else -> stateText("迁移页面暂不可用", "Migration unavailable")
        }

    /**
     * Accessible blocked-failure subtitle and screen-reader error for the retained [failedAction].
     * Resolved from the current [interfaceLanguageTag] on every render: switching the interface
     * language updates this copy instead of leaving the old-language subtitle/error in place. The
     * failed action identity stays typed, so Retry still replays the original entry; this getter
     * never re-dispatches or auto-replays the operation.
     */
    val blockedMessage: String?
        get() = when (failedAction) {
            AccountSettingsIntent.SignIn -> stateText("暂不支持 GitHub 登录", "GitHub sign-in is unavailable")
            AccountSettingsIntent.SyncNow -> stateText("云同步暂不可用", "Cloud sync is unavailable")
            AccountSettingsIntent.OpenMigration -> migrationRetryCopy(failureSequence)
            else -> null
        }

    private fun stateText(zh: String, en: String): String =
        if (openlessIsChinese(interfaceLanguageTag)) zh else en

    /**
     * Per-attempt migration failure copy. The plain message repeats on the first attempt; each
     * later explicit failure appends its attempt number so the live-region text and error
     * semantics differ between consecutive failures, giving screen readers a fresh announcement
     * instead of re-reading an unchanged string. The number is presentation only; it does not
     * change the retained action or trigger any replay.
     */
    private fun migrationRetryCopy(attempt: Long): String {
        val en = when {
            attempt <= 1L -> "Could not open migration. Try again."
            else -> "Could not open migration (attempt $attempt). Try again."
        }
        val zh = when {
            attempt <= 1L -> "无法打开迁移页面，请重试"
            else -> "第 $attempt 次打开迁移页面失败，请重试"
        }
        return stateText(zh, en)
    }

    companion object {
        internal val INITIAL = AccountPageState()

        /** Stable Compose test tags for the account, sync and migration rows. */
        const val ROW_ACCOUNT = "account.row.auth"
        const val ROW_SYNC = "account.row.sync"
        const val ROW_MIGRATION = "account.row.migration"
        const val ACTION_SIGN_IN = "account.action.signIn"
        const val ACTION_SYNC = "account.action.sync"
        const val ACTION_REFRESH = "account.action.refresh"
        const val ACTION_DISMISS = "account.action.dismiss"
        const val ACTION_RETRY = "account.action.retry"
        const val ERROR_BLOCKED = "account.error.blocked"
    }
}

/**
 * User intents for the #71 destination. Every side effect (account session,
 * sync push/pull, migration bundle write) runs outside this reducer; with no
 * real backend connected the host leaves every action closed and never writes a
 * success state from a request alone.
 */
sealed interface AccountSettingsIntent {
    /** Re-query the presentation records from whatever seam exists; the candidate has none, so state stays Unknown/fail-closed. */
    data object Refresh : AccountSettingsIntent

    /** Sign-in requested; no backend session can be established here. */
    data object SignIn : AccountSettingsIntent

    /** Sync requested; no connected sync service can fulfill it. */
    data object SyncNow : AccountSettingsIntent

    /** Open the native local migration surface. */
    data object OpenMigration : AccountSettingsIntent

    /** Re-query the closed seam after a blocked failure; the port still returns Unknown/unavailable, so retry never writes a success state. */
    data object Retry : AccountSettingsIntent

    /** Cancel retry, not a transfer: no data operation was started on this page. */
    data object DismissFailure : AccountSettingsIntent

    /** A requested action has no fulfillable seam; retain the typed failed action for retry. */
    data class Blocked(val failedAction: AccountSettingsIntent) : AccountSettingsIntent

    /** The migration surface opened successfully; the retained blocked message and retry entry are cleared on this explicit success. */
    data object MigrationOpened : AccountSettingsIntent

    /** No result is supplied by the Activity. Only release the launch guard. */
    data object MigrationReturned : AccountSettingsIntent
}

sealed interface AccountSettingsEffect {
    /** Query the account/sync/migration records through the native seam; the candidate ships no such port. */
    data object QueryState : AccountSettingsEffect

    /** The sign-in action has no backend seam; fail closed. */
    data object SignInUnavailable : AccountSettingsEffect

    /** The sync action has no connected service; fail closed. */
    data object SyncUnavailable : AccountSettingsEffect

    /** Open the existing native migration Activity through the native owner. */
    data object OpenNativeMigration : AccountSettingsEffect
}

@Immutable
data class AccountSettingsReduction(
    val state: AccountPageState,
    val effect: AccountSettingsEffect?,
)

/**
 * Reduce a typed intent against immutable state. No success state is produced
 * from a request alone: a blocked action keeps the previous record and exposes
 * the failure as an accessible retained message.
 */
fun reduceAccountSettings(
    state: AccountPageState,
    intent: AccountSettingsIntent,
): AccountSettingsReduction = when (intent) {
    AccountSettingsIntent.Refresh -> AccountSettingsReduction(state, AccountSettingsEffect.QueryState)

    AccountSettingsIntent.SignIn -> AccountSettingsReduction(
        state.copy(failedAction = null),
        AccountSettingsEffect.SignInUnavailable,
    )

    AccountSettingsIntent.SyncNow -> AccountSettingsReduction(
        state.copy(failedAction = null),
        AccountSettingsEffect.SyncUnavailable,
    )

    AccountSettingsIntent.OpenMigration -> AccountSettingsReduction(
        state,
        if (state.canOpenMigration) AccountSettingsEffect.OpenNativeMigration else null,
    )

    AccountSettingsIntent.Retry -> {
        val effect = when (state.failedAction) {
            AccountSettingsIntent.SignIn -> AccountSettingsEffect.SignInUnavailable
            AccountSettingsIntent.SyncNow -> AccountSettingsEffect.SyncUnavailable
            // The port resolves the Activity again on each explicit retry.
            AccountSettingsIntent.OpenMigration -> if (!state.openingMigration) AccountSettingsEffect.OpenNativeMigration else null
            else -> AccountSettingsEffect.QueryState
        }
        AccountSettingsReduction(state, effect)
    }

    AccountSettingsIntent.DismissFailure -> AccountSettingsReduction(
        state.copy(failedAction = null, failureSequence = 0),
        null,
    )

    is AccountSettingsIntent.Blocked -> AccountSettingsReduction(
        state.copy(
            failedAction = intent.failedAction,
            failureSequence = state.failureSequence + 1,
        ),
        null,
    )

    /**
     * The native migration surface opened successfully. The retained blocked action and its
     * retry entry for that action are cleared on this explicit success; a failed open keeps
     * them. No success state (signed-in, synced or migration-complete) is written here, and
     * the blocked action is not auto-replayed.
     */
    AccountSettingsIntent.MigrationOpened -> AccountSettingsReduction(
        state.copy(failedAction = null, failureSequence = 0, openingMigration = true),
        null,
    )

    AccountSettingsIntent.MigrationReturned -> AccountSettingsReduction(
        state.copy(openingMigration = false),
        null,
    )
}

/** Apply a fresh capability record returned by a native seam; an absent seam leaves the initial Unknown/unavailable values untouched. */
fun AccountPageState.applyRecords(
    auth: AccountAuthState,
    sync: SyncAvailability,
    migration: MigrationAvailability,
): AccountPageState = copy(
    auth = auth,
    sync = sync,
    migration = migration,
)
