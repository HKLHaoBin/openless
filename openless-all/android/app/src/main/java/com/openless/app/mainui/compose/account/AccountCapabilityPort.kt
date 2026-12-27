package com.openless.app.mainui.compose.account

import android.content.Context
import android.content.Intent

/**
 * Native platform seam for #71. The Compose layer receives immutable
 * [AccountPageState] records; this adapter owns the Android framework calls and
 * any activity lifecycle. There is deliberately no account session or sync
 * service port: sign-in and sync stay fail-closed, and a missing seam reports
 * Unknown/unavailable instead of a fabricated signed-in or synced state.
 */
interface AccountCapabilityPort {
    /** Query the authentication record. No backend session exists in the candidate; the record stays Unknown. */
    fun queryAuth(): AccountAuthState

    /** Query the sync availability record. No connected service exists; the record stays Unavailable/Unknown. */
    fun querySync(): SyncAvailability

    /** Confirm the Compose-owned local migration Activity surface is resolvable. */
    fun queryMigration(): MigrationAvailability

    /**
     * Launch the Compose-owned migration Activity. The legacy Views Activity
     * remains registered as rollback and is not changed by this adapter. Returns `false` when the
     * surface cannot be resolved; the caller retains the previous record and
     * never marks a migration complete.
     */
    fun openMigrationActivity(): Boolean
}

/** Resolve the synchronous effect once, publishing only its final presentation state. */
internal fun AccountCapabilityPort.handleAccountIntent(
    state: AccountPageState,
    intent: AccountSettingsIntent,
): AccountPageState {
    val reduction = reduceAccountSettings(state, intent)
    val result = when (reduction.effect) {
        null -> return reduction.state
        AccountSettingsEffect.QueryState -> return reduction.state.applyRecords(queryAuth(), querySync(), queryMigration())
        AccountSettingsEffect.SignInUnavailable -> AccountSettingsIntent.Blocked(AccountSettingsIntent.SignIn)
        AccountSettingsEffect.SyncUnavailable -> AccountSettingsIntent.Blocked(AccountSettingsIntent.SyncNow)
        AccountSettingsEffect.OpenNativeMigration -> if (openMigrationActivity()) {
            AccountSettingsIntent.MigrationOpened
        } else {
            AccountSettingsIntent.Blocked(AccountSettingsIntent.OpenMigration)
        }
    }
    return reduceAccountSettings(reduction.state, result).state
}

/**
 * Production adapter. Auth and sync queries return the closed Unknown/unavailable
 * records because no backend or service seam ships with the Compose candidate;
 * only the Compose-owned migration Activity resolution touches the Android framework.
 */
internal class AndroidAccountCapabilityPort(
    private val context: Context,
) : AccountCapabilityPort {
    override fun queryAuth(): AccountAuthState = AccountAuthState.Unknown

    override fun querySync(): SyncAvailability = SyncAvailability.Unavailable

    override fun queryMigration(): MigrationAvailability = runCatching {
        val intent = Intent(context, OpenLessLocalMigrationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.packageManager.resolveActivity(intent, 0) != null) {
            MigrationAvailability.NativeSurface
        } else {
            MigrationAvailability.Unknown
        }
    }.getOrDefault(MigrationAvailability.Unknown)

    override fun openMigrationActivity(): Boolean = runCatching {
        val intent = Intent(context, OpenLessLocalMigrationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
