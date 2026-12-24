package com.openless.app.mainui.compose.routes.settings

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import com.openless.app.mainui.compose.designsystem.OpenLessAccentOption
import com.openless.app.mainui.compose.designsystem.OpenLessAppearancePreview
import com.openless.app.mainui.compose.designsystem.OpenLessLightCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRouteContractTest {
    @Test
    fun saveRequestIsTypedAndRejectsInvalidRetentionInput() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = SettingsRouteState.ready(snapshot)
        val invalid = reduceSettingsRoute(edited, SettingsRouteIntent.SetRetentionDaysText("-1"))
        assertEquals(null, invalid.state.saveRequest())
        assertTrue(invalid.state.feedback is SettingsRouteFeedback.Idle)

        // A single theme selection starts the existing Save effect. The request
        // carries only the theme: retention-day and debug-audio draft edits stay
        // unconfirmed and must not ride this write.
        val themed = reduceSettingsRoute(edited, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = themed.effect as SettingsRouteEffect.Save
        assertEquals(4L, effect.request.expectedRevision)
        assertEquals(SettingsRouteTheme.DARK, effect.request.edits.theme)
        assertEquals(null, effect.request.edits.retentionDays)
        assertEquals(null, effect.request.edits.debugAudio)
    }

    @Test
    fun eachThemeSingleSelectionEmitsThemeOnlySaveEffect() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 4L)
        SettingsRouteTheme.values().forEach { theme ->
            val saving = reduceSettingsRoute(
                SettingsRouteState.ready(snapshot),
                SettingsRouteIntent.SetTheme(theme),
            )
            if (theme == SettingsRouteTheme.DARK) {
                // An unchanged theme issues no write at all.
                assertEquals(null, saving.effect)
                return@forEach
            }
            val effect = saving.effect as SettingsRouteEffect.Save
            assertEquals(4L, effect.request.expectedRevision)
            assertEquals(theme, effect.request.edits.theme)
            assertEquals(null, effect.request.edits.retentionDays)
            assertEquals(null, effect.request.edits.debugAudio)
        }
    }

    @Test
    fun saveCompletionInstallsTheAuthoritativeDraftAndExposesTypedFeedback() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        assertEquals(effect.request, saving.state.pendingSave?.request)
        assertEquals(effect.generation, saving.state.pendingSave?.generation)

        // The requested theme is reflected; untouched fields stay authoritative.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, true, 5L)

        val completed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        ).state

        assertEquals(SettingsRouteLoad.Ready(authoritative), completed.load)
        assertEquals(SettingsRouteDraft.from(authoritative), completed.draft)
        assertEquals(SettingsRouteFeedback.Saved(5L, true), completed.feedback)
        assertEquals(null, completed.pendingSave)
        assertEquals(0L, completed.requestGeneration)
        assertEquals(null, completed.saveRequest())
    }

    @Test
    fun sameRevisionOrRegressingCompletionIsIgnoredWithoutConsumingThePendingSave() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save

        val sameRevision = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(
                effect.generation,
                SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 4L),
            ),
        )
        assertEquals(saving.state, sameRevision.state)
        assertEquals(null, sameRevision.effect)

        val regressed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(
                effect.generation,
                SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 3L),
            ),
        )
        assertEquals(saving.state, regressed.state)

        // Rejected completions keep the fence intact, so the real completion still lands.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val completed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), completed.load)
        assertEquals(SettingsRouteFeedback.Saved(5L, true), completed.feedback)
        assertEquals(null, completed.pendingSave)
    }

    @Test
    fun advancedRevisionWithMismatchedEditsIsIgnored() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        // The manual Save button batches the non-theme draft fields; the theme
        // selection write carries the theme alone through its own Save effect.
        val retentive = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("45"),
        ).state
        val edited = reduceSettingsRoute(retentive, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(edited, SettingsRouteIntent.Save)
        val effect = saving.effect as SettingsRouteEffect.Save
        assertEquals(SettingsRouteEdits(null, 45, true), effect.request.edits)

        // The request does not submit the theme. A read-back whose theme differs is
        // still a legitimate completion: an unsubmitted field is not part of the
        // reflected-request check, so this must not be treated as a mismatch.
        val themeDifference = SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 45, true, 5L)
        val themeAccepted = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, themeDifference),
        ).state
        assertEquals(SettingsRouteLoad.Ready(themeDifference), themeAccepted.load)
        assertEquals(SettingsRouteFeedback.Saved(5L, false), themeAccepted.feedback)
        assertEquals(null, themeAccepted.pendingSave)

        // Only a submitted field that differs in the read-back rejects the completion.
        val mismatched = listOf(
            SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 44, true, 5L),
            SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 45, false, 5L),
        )
        mismatched.forEach { candidate ->
            val reduction = reduceSettingsRoute(
                saving.state,
                SettingsRouteIntent.SaveSucceeded(effect.generation, candidate),
            )
            assertEquals(saving.state, reduction.state)
            assertEquals(null, reduction.effect)
        }

        // A theme-only request must reject a same-generation, higher-revision
        // read-back whose theme differs; the wrong-theme snapshot does not replace
        // the retained draft, and only the correct read-back completes the save.
        val themeOnlySnapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val themeOnlySaving = reduceSettingsRoute(
            SettingsRouteState.ready(themeOnlySnapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val themeOnlyEffect = themeOnlySaving.effect as SettingsRouteEffect.Save
        val wrongTheme = SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 30, false, 5L)
        val themeRejected = reduceSettingsRoute(
            themeOnlySaving.state,
            SettingsRouteIntent.SaveSucceeded(themeOnlyEffect.generation, wrongTheme),
        )
        assertEquals(themeOnlySaving.state, themeRejected.state)
        assertEquals(null, themeRejected.effect)
        assertEquals(SettingsRouteTheme.DARK, themeRejected.state.draft?.theme)

        val themeAuthoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val themeCompleted = reduceSettingsRoute(
            themeOnlySaving.state,
            SettingsRouteIntent.SaveSucceeded(themeOnlyEffect.generation, themeAuthoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(themeAuthoritative), themeCompleted.load)
        assertEquals(SettingsRouteDraft.from(themeAuthoritative), themeCompleted.draft)
        assertEquals(SettingsRouteFeedback.Saved(5L, true), themeCompleted.feedback)
        assertEquals(null, themeCompleted.pendingSave)

        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 45, true, 5L)
        val completed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), completed.load)
        assertEquals(SettingsRouteFeedback.Saved(5L), completed.feedback)
    }

    @Test
    fun duplicateCompletionAfterAcceptedSuccessIsIgnored() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val accepted = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        ).state

        val replay = reduceSettingsRoute(
            accepted,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        )
        assertEquals(accepted, replay.state)
        assertEquals(null, replay.effect)

        val lateAdvance = reduceSettingsRoute(
            accepted,
            SettingsRouteIntent.SaveSucceeded(
                effect.generation,
                SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 6L),
            ),
        )
        assertEquals(accepted, lateAdvance.state)
        assertEquals(SettingsRouteLoad.Ready(authoritative), lateAdvance.state.load)
    }

    @Test
    fun saveFailuresLeaveTypedEditableOrUncertainStatesAndIgnoreStaleCompletions() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        // Retained non-theme edits sit in the draft before the theme-only write, so
        // the definitive theme rollback leaves a real second-generation manual Save
        // instead of a NoChanges empty request.
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save

        val error = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertTrue(error.feedback is SettingsRouteFeedback.Error)
        assertTrue(error.canEdit)
        assertEquals(saving.state.load, error.load)
        assertEquals(null, error.pendingSave)
        assertEquals(SettingsRouteTheme.SYSTEM, error.draft?.theme)
        assertEquals(60, error.draft?.retentionDays)
        assertEquals(true, error.draft?.debugAudio)

        val conflict = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Conflict(expectedRevision = 4L, actualRevision = 5L),
            ),
        ).state
        assertEquals(SettingsRouteFeedback.Conflict(4L, 5L), conflict.feedback)
        assertTrue(conflict.canEdit)
        assertEquals(null, conflict.pendingSave)

        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Uncertain("unknown outcome")),
        ).state
        assertEquals(SettingsRouteFeedback.Uncertain("unknown outcome"), uncertain.feedback)
        assertFalse(uncertain.canEdit)
        // The unresolved request stays pending behind the fence; an Uncertain outcome
        // does not clear it, and no duplicate write can be submitted before the
        // authoritative read reconciles it.
        assertEquals(effect.generation, uncertain.pendingSave?.generation)
        assertEquals(effect.request, uncertain.pendingSave?.request)
        assertEquals(null, uncertain.saveRequest())

        val stale = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation - 1L, SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 1, false, 6L)),
        )
        assertEquals(saving.state, stale.state)

        val duplicate = reduceSettingsRoute(
            error,
            SettingsRouteIntent.SaveSucceeded(effect.generation, SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 1, false, 6L)),
        )
        assertEquals(error, duplicate.state)

        // Even a completion that would satisfy the original request cannot resurrect a failed save.
        val requestCorresponding = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        assertEquals(
            error,
            reduceSettingsRoute(
                error,
                SettingsRouteIntent.SaveSucceeded(effect.generation, requestCorresponding),
            ).state,
        )
        assertEquals(
            uncertain,
            reduceSettingsRoute(
                uncertain,
                SettingsRouteIntent.SaveSucceeded(effect.generation, requestCorresponding),
            ).state,
        )

        // A real second-generation manual Save batches the retained non-theme edits;
        // a stale failure from the older generation cannot clear or complete it.
        val secondSaving = reduceSettingsRoute(error, SettingsRouteIntent.Save)
        assertEquals(2L, secondSaving.state.saveGeneration)
        val secondEffect = secondSaving.effect as SettingsRouteEffect.Save
        assertEquals(null, secondEffect.request.edits.theme)
        assertEquals(60, secondEffect.request.edits.retentionDays)
        assertEquals(true, secondEffect.request.edits.debugAudio)
        val staleFailure = reduceSettingsRoute(
            secondSaving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("late")),
        )
        assertEquals(secondSaving.state, staleFailure.state)
        assertEquals(secondSaving.state.pendingSave, staleFailure.state.pendingSave)
    }

    @Test
    fun uncertainSaveFenceIssuesNextGenerationAfterFailedRetryAndRejectsLateSuccessUntilAuthoritativeRead() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Uncertain("unknown outcome"),
            ),
        ).state

        // RetryLoad issues a fresh generation; the fence and retained draft travel
        // with it instead of reviving the old generation's pending baseline.
        val reloading = reduceSettingsRoute(uncertain, SettingsRouteIntent.RetryLoad)
        val reloadEffect = reloading.effect as SettingsRouteEffect.Load
        assertEquals(uncertain.requestGeneration + 1L, reloadEffect.generation)
        assertEquals(uncertain.requestGeneration + 1L, reloading.state.requestGeneration)
        assertEquals(SettingsRouteLoad.Loading, reloading.state.load)
        assertEquals(uncertain.feedback, reloading.state.feedback)
        assertEquals(uncertain.pendingSave, reloading.state.pendingSave)
        assertTrue(reloading.state.hasUnresolvedSaveFence)
        assertFalse(reloading.state.canEdit)

        val failed = reduceSettingsRoute(
            reloading.state,
            SettingsRouteIntent.LoadFailed(reloading.state.requestGeneration, "offline"),
        ).state
        assertEquals(SettingsRouteLoad.Error("offline"), failed.load)
        assertEquals(uncertain.feedback, failed.feedback)
        assertTrue(failed.hasUnresolvedSaveFence)
        assertFalse(failed.canEdit)

        // A late success for the generation that just failed (the pre-retry generation)
        // must not unlock the fence, overwrite the retained draft, or clear the feedback.
        val staleGeneration = uncertain.requestGeneration
        val staleSnapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val staleIgnored = reduceSettingsRoute(
            failed,
            SettingsRouteIntent.LoadSucceeded(staleGeneration, staleSnapshot),
        ).state
        assertEquals(failed.load, staleIgnored.load)
        assertTrue(staleIgnored.hasUnresolvedSaveFence)
        assertFalse(staleIgnored.canEdit)
        assertEquals(uncertain.feedback, staleIgnored.feedback)
        assertEquals(uncertain.pendingSave, staleIgnored.pendingSave)
        // Before the authoritative read, the retained unconfirmed draft (DARK)
        // stays intact behind the fence instead of being compared against the old
        // snapshot draft; the post-reconciliation revision is checked after the
        // successful next-generation read below.
        assertEquals(uncertain.draft, staleIgnored.draft)

        // The fresh failed generation must be retried once more to produce a new
        // generation before the authoritative read can reconcile the pending save.
        val secondReloading = reduceSettingsRoute(failed, SettingsRouteIntent.RetryLoad)
        val secondReloadEffect = secondReloading.effect as SettingsRouteEffect.Load
        assertEquals(failed.requestGeneration + 1L, secondReloadEffect.generation)
        // While the second generation is still Loading, a late success arriving on
        // the first stale generation must be rejected: the fence stays locked, the
        // draft and pending save survive, and no authoritative revision is adopted.
        val loadingSecondGeneration = secondReloading.state
        assertEquals(SettingsRouteLoad.Loading, loadingSecondGeneration.load)
        val staleDuringLoading = reduceSettingsRoute(
            loadingSecondGeneration,
            SettingsRouteIntent.LoadSucceeded(failed.requestGeneration, staleSnapshot),
        ).state
        assertTrue(staleDuringLoading.hasUnresolvedSaveFence)
        assertFalse(staleDuringLoading.canEdit)
        assertEquals(loadingSecondGeneration.load, staleDuringLoading.load)
        assertEquals(uncertain.feedback, staleDuringLoading.feedback)
        assertEquals(uncertain.pendingSave, staleDuringLoading.pendingSave)
        assertEquals(uncertain.draft, staleDuringLoading.draft)
        val secondFailed = reduceSettingsRoute(
            secondReloading.state,
            SettingsRouteIntent.LoadFailed(secondReloading.state.requestGeneration, "offline again"),
        ).state
        assertTrue(secondFailed.hasUnresolvedSaveFence)
        assertFalse(secondFailed.canEdit)

        // A success still arriving on the earlier retry generation after its failure
        // is likewise dropped: the fence stays locked and the draft is not overwritten.
        val lateIgnored = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(failed.requestGeneration, staleSnapshot),
        ).state
        assertTrue(lateIgnored.hasUnresolvedSaveFence)
        assertFalse(lateIgnored.canEdit)
        assertEquals(uncertain.draft, lateIgnored.draft)

        // A valid success delivered while the second generation is still Loading
        // reconciles the pending save directly: the fence unlocks, the retained
        // draft merges at the new revision, and the pending save clears. The
        // post-failure retry branch is covered separately by the lateIgnored case
        // above, so this path does not depend on a prior second failure.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, true, 5L)
        val recoveredFromLoading = reduceSettingsRoute(
            staleDuringLoading,
            SettingsRouteIntent.LoadSucceeded(loadingSecondGeneration.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recoveredFromLoading.load)
        assertEquals(SettingsRouteDraft.from(authoritative), recoveredFromLoading.draft)
        assertEquals(SettingsRouteFeedback.Idle, recoveredFromLoading.feedback)
        assertEquals(null, recoveredFromLoading.pendingSave)
        assertFalse(recoveredFromLoading.hasUnresolvedSaveFence)
        assertTrue(recoveredFromLoading.canEdit)

        val recovered = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(secondFailed.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recovered.load)
        assertEquals(SettingsRouteDraft.from(authoritative), recovered.draft)
        assertEquals(SettingsRouteFeedback.Idle, recovered.feedback)
        assertEquals(null, recovered.pendingSave)
        assertFalse(recovered.hasUnresolvedSaveFence)
        assertTrue(recovered.canEdit)
    }

    @Test
    fun conflictFeedbackOffersReloadAndRefreshesExpectedRevisionBeforeSavingAgain() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        val conflict = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Conflict(expectedRevision = 4L, actualRevision = 5L),
            ),
        ).state

        assertTrue(settingsFeedbackOffersReload(conflict.feedback))
        assertTrue(settingsFeedbackOffersReload(SettingsRouteFeedback.Uncertain("unconfirmed")))
        val reloading = reduceSettingsRoute(conflict, SettingsRouteIntent.RetryLoad)
        val load = reloading.effect as SettingsRouteEffect.Load
        val refreshed = SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 31, false, 5L)
        val ready = reduceSettingsRoute(
            reloading.state,
            SettingsRouteIntent.LoadSucceeded(load.generation, refreshed),
        ).state
        assertEquals(SettingsRouteFeedback.Idle, ready.feedback)
        assertEquals(5L, ready.draft?.baseRevision)

        // The theme selection alone starts the Save effect again; no manual Save
        // button press is required, and the request carries the theme only.
        val editedAgain = reduceSettingsRoute(
            ready,
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saveAgain = editedAgain
        assertEquals(5L, (saveAgain.effect as SettingsRouteEffect.Save).request.expectedRevision)
        assertEquals(SettingsRouteTheme.DARK, saveAgain.effect.request.edits.theme)
    }

    @Test
    fun uneditedNonThemeFieldsFollowAuthoritativeReadAfterUncertainReload() {
        // Theme-only save on a snapshot with retention 30 and debug audio off. The
        // draft never edited those two fields; after an Uncertain outcome, a failed
        // reload and then the authoritative read, unedited fields must follow the
        // read-back instead of keeping the stale 30 / off draft values.
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Uncertain("unknown outcome"),
            ),
        ).state

        val reloading = reduceSettingsRoute(uncertain, SettingsRouteIntent.RetryLoad)
        val reloadEffect = reloading.effect as SettingsRouteEffect.Load
        assertEquals(uncertain.requestGeneration + 1L, reloadEffect.generation)
        val failed = reduceSettingsRoute(
            reloading.state,
            SettingsRouteIntent.LoadFailed(reloading.state.requestGeneration, "offline"),
        ).state
        assertTrue(failed.hasUnresolvedSaveFence)

        // A success delivered to the stale pre-retry generation must be ignored: it
        // must not unlock the fence, clear the pending save, or override the draft.
        val staleGeneration = uncertain.requestGeneration
        val staleSnapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val staleIgnored = reduceSettingsRoute(
            failed,
            SettingsRouteIntent.LoadSucceeded(staleGeneration, staleSnapshot),
        ).state
        assertTrue(staleIgnored.hasUnresolvedSaveFence)
        assertFalse(staleIgnored.canEdit)
        assertEquals(uncertain.feedback, staleIgnored.feedback)
        assertEquals(uncertain.pendingSave, staleIgnored.pendingSave)
        assertEquals(uncertain.draft, staleIgnored.draft)

        // Retry from the failed generation issues another fresh generation; a late
        // success on the first retry generation after failure stays dropped.
        val secondReloading = reduceSettingsRoute(failed, SettingsRouteIntent.RetryLoad)
        val secondReloadEffect = secondReloading.effect as SettingsRouteEffect.Load
        assertEquals(failed.requestGeneration + 1L, secondReloadEffect.generation)
        val loadingSecondGeneration = secondReloading.state
        assertEquals(SettingsRouteLoad.Loading, loadingSecondGeneration.load)
        val staleDuringLoading = reduceSettingsRoute(
            loadingSecondGeneration,
            SettingsRouteIntent.LoadSucceeded(failed.requestGeneration, staleSnapshot),
        ).state
        assertTrue(staleDuringLoading.hasUnresolvedSaveFence)
        assertFalse(staleDuringLoading.canEdit)
        assertEquals(loadingSecondGeneration.load, staleDuringLoading.load)
        assertEquals(uncertain.feedback, staleDuringLoading.feedback)
        assertEquals(uncertain.pendingSave, staleDuringLoading.pendingSave)
        assertEquals(uncertain.draft, staleDuringLoading.draft)
        val secondFailed = reduceSettingsRoute(
            secondReloading.state,
            SettingsRouteIntent.LoadFailed(secondReloading.state.requestGeneration, "offline again"),
        ).state
        val lateIgnored = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(failed.requestGeneration, staleSnapshot),
        ).state
        assertTrue(lateIgnored.hasUnresolvedSaveFence)
        assertFalse(lateIgnored.canEdit)
        assertEquals(uncertain.draft, lateIgnored.draft)

        // The second-generation success arriving while still Loading unlocks the
        // fence and merges the retained draft at the authoritative revision; this
        // exercises the valid-success path without requiring a second failure first.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, true, 5L)
        val recoveredFromLoading = reduceSettingsRoute(
            staleDuringLoading,
            SettingsRouteIntent.LoadSucceeded(loadingSecondGeneration.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recoveredFromLoading.load)
        assertEquals(5L, recoveredFromLoading.draft?.baseRevision)
        assertEquals(45, recoveredFromLoading.draft?.retentionDays)
        assertEquals(true, recoveredFromLoading.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, recoveredFromLoading.draft?.theme)
        assertEquals(null, recoveredFromLoading.pendingSave)
        assertFalse(recoveredFromLoading.hasUnresolvedSaveFence)
        assertTrue(recoveredFromLoading.canEdit)

        val recovered = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(secondFailed.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recovered.load)
        assertEquals(5L, recovered.draft?.baseRevision)
        assertEquals(45, recovered.draft?.retentionDays)
        assertEquals(true, recovered.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, recovered.draft?.theme)
        assertEquals(null, recovered.pendingSave)
        assertFalse(recovered.hasUnresolvedSaveFence)
        assertTrue(recovered.canEdit)
    }

    @Test
    fun conflictReloadRetainsRealUncommittedEditsForTheNextSave() {
        // Retention days and debug audio are genuinely edited before the theme-only
        // write returns Conflict. The definitive failure clears the pending request,
        // but the reload must keep the two real edits against the retained baseline;
        // the next save at the new revision carries them without resubmitting the theme.
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save

        val conflict = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Conflict(expectedRevision = 4L, actualRevision = 5L),
            ),
        ).state
        assertEquals(SettingsRouteFeedback.Conflict(4L, 5L), conflict.feedback)
        assertEquals(null, conflict.pendingSave)

        val reloading = reduceSettingsRoute(conflict, SettingsRouteIntent.RetryLoad)
        val load = reloading.effect as SettingsRouteEffect.Load
        val refreshed = SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 31, false, 5L)
        val ready = reduceSettingsRoute(
            reloading.state,
            SettingsRouteIntent.LoadSucceeded(load.generation, refreshed),
        ).state
        assertEquals(5L, ready.draft?.baseRevision)
        assertEquals(60, ready.draft?.retentionDays)
        assertEquals(true, ready.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.LIGHT, ready.draft?.theme)
        assertEquals(SettingsRouteFeedback.Idle, ready.feedback)

        val retry = reduceSettingsRoute(ready, SettingsRouteIntent.Save)
        val retryEffect = retry.effect as SettingsRouteEffect.Save
        assertEquals(5L, retryEffect.request.expectedRevision)
        assertEquals(null, retryEffect.request.edits.theme)
        assertEquals(60, retryEffect.request.edits.retentionDays)
        assertEquals(true, retryEffect.request.edits.debugAudio)
    }

    @Test
    fun savedFeedbackMessagesFollowEffectiveLanguageAndKeepThemeOnlyDistinction() {
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        // The feedback composable receives the resolved language flag; the theme-only
        // and full-page success messages stay separate branches instead of one fixed
        // English string, and the themeOnly distinction is preserved.
        assertTrue(route.contains("SettingsFeedback(state, onIntent, chinese)"))
        assertTrue(route.contains("copy.themeSaved.format(feedback.revision)"))
        assertTrue(route.contains("copy.settingsSaved.format(feedback.revision)"))
        assertTrue(route.contains("feedback.themeOnly"))
        assertTrue(route.contains("themeSaved = \"主题已保存"))
        assertTrue(route.contains("settingsSaved = \"设置已保存"))
        assertTrue(route.contains("themeSaved = \"Theme saved"))
        assertTrue(route.contains("settingsSaved = \"Settings saved"))
    }

    @Test
    fun staleLoadCannotJumpTheSettingsRouteAndVersionIsAStableRootContract() {
        val initial = SettingsRouteState.initial()
        val firstLoad = reduceSettingsRoute(initial, SettingsRouteIntent.RetryLoad)
        val firstReady = reduceSettingsRoute(
            firstLoad.state,
            SettingsRouteIntent.LoadSucceeded(firstLoad.state.requestGeneration, SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 1, false, 1L)),
        )
        assertEquals(firstLoad.state.requestGeneration, firstReady.state.requestGeneration)

        val secondLoad = reduceSettingsRoute(firstReady.state, SettingsRouteIntent.RetryLoad)
        val secondReady = reduceSettingsRoute(
            secondLoad.state,
            SettingsRouteIntent.LoadSucceeded(secondLoad.state.requestGeneration, SettingsRouteSnapshot(SettingsRouteTheme.DARK, 2, true, 2L)),
        )
        val stale = reduceSettingsRoute(
            secondReady.state,
            SettingsRouteIntent.LoadSucceeded(firstLoad.state.requestGeneration, SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 3, false, 3L)),
        )
        assertEquals(secondReady.state, stale.state)
        assertEquals("OpenLess 0.1.0", SETTINGS_ROUTE_VERSION)
    }

    @Test
    fun appearanceSectionUsesProductFacadeComponentsWithoutThirdPartyImport() {
        val routeRoot = locateRouteRoot()
        val route = routeRoot.resolve("settings/SettingsRoute.kt").readText()
        route.requireParts(
            "OpenLessSeedSwatch(",
            "OpenLessSegmentedControl(",
            "OpenLessListRow(",
            "OpenLessAccentOption.entries",
            "SettingsRouteSemantics.row(\"canvas\")",
            "SettingsRouteSemantics.row(\"language\")",
            "Modifier.weight(1f)",
            "Arrangement.SpaceBetween",
            "settingsRouteCopy(chinese)",
        )
        assertFalse(route.contains("ui.feice.mochi"))
        assertFalse(route.contains("MochiSeedSwatch"))
    }

    @Test
    fun frozenReducerAddsNoAccentCanvasLocaleIntentOrDraftField() {
        val models = locateRouteRoot().resolve("settings/SettingsRouteModels.kt").readText()
        listOf("SetAccent", "SetCanvas", "SetLocale", "SetLanguage", "SetAccentColor").forEach {
            assertFalse("Reducer must not gain a $it intent", models.contains(it))
        }
        val draft = models.substringAfter("data class SettingsRouteDraft(").substringBefore(") {")
        listOf("baseRevision", "theme", "retentionDaysText", "debugAudio").forEach {
            assertTrue(draft.contains(it))
        }
        assertFalse(draft.contains("accent"))
        assertFalse(draft.contains("canvas"))
        assertFalse(draft.contains("locale"))
    }

    @Test
    fun appearancePreviewIsSectionLocalAndNeverReportedPersisted() {
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        route.requireParts(
            "OpenLessAppearancePreview",
            "Unsaved choices are not persisted",
            "if (state.canEdit)",
        )
        // The local preview indices must never ride a save intent or the frozen draft.
        assertFalse(route.contains("SettingsRouteIntent.SetAccent"))
        assertFalse(route.contains("SettingsRouteIntent.SetCanvas"))
        assertFalse(route.contains("SettingsRouteIntent.SetLocale"))
    }

    @Test
    fun appearancePreviewFlowsThroughRouteIntoShellConsumersWithoutLocalScopeLeak() {
        val composeRoot = locateComposeRoot()
        val route = composeRoot.resolve("routes/settings/SettingsRoute.kt").readText()
        // Root route hands the holder and its update callback down the content chain.
        route.requireParts(
            "appearancePreview: OpenLessAppearancePreview",
            "onAppearancePreviewChange: (OpenLessAppearancePreview) -> Unit",
            "preview: OpenLessAppearancePreview",
            "onPreviewChange: (OpenLessAppearancePreview) -> Unit",
            "lightCanvas: OpenLessLightCanvas",
            "effectiveCanvas = preview.canvas ?: lightCanvas",
            "canvasSelectedIndex",
        )
        // The section activates preview changes only through the forwarded callback;
        // the reducer/draft still gain no accent/canvas/locale intent.
        assertFalse(route.contains("SettingsRouteIntent.SetAccent"))
        assertFalse(route.contains("SettingsRouteIntent.SetCanvas"))
        assertFalse(route.contains("SettingsRouteIntent.SetLocale"))

        val links = composeRoot.resolve("assembly/SettingsLinks.kt").readText()
        links.requireParts("languageTag: String? = null", "openlessIsChinese(languageTag)")
        val secondary = composeRoot.resolve("assembly/SecondarySettings.kt").readText()
        secondary.requireParts("languageTag: String? = null", "entryGroup")

        val shell = composeRoot.resolve("host/ComposeMochiShell.kt").readText()
        // The holder is passed explicitly to PrimaryContent and FloatingChrome instead
        // of being read from a local variable inside another composable's scope.
        shell.requireParts(
            "appearancePreview: MutableState<OpenLessAppearancePreview>",
            "appearancePreview.value, { appearancePreview.value = it }",
            "FloatingChrome(state, onIntent, appearancePreview.value)",
            "private fun FloatingChrome(",
            "appearancePreview: OpenLessAppearancePreview",
        )
        // The preview holder restores across a configuration change through the
        // saved-instance bundle; the restored choice still stays session-only
        // and never rides a settings save intent or the frozen draft.
        val holderLine = shell.lines().first { it.contains("appearancePreview = rememberSaveable") }
        assertTrue(holderLine.contains("rememberSaveable"))
        // An explicit preview language owns the chrome labels; an unset preview
        // (null) defers to the system locale instead of pinning English. The
        // system locale must not be OR-ed into an explicit English choice.
        val floatingChrome = shell.substringAfter("private fun FloatingChrome(")
        // The chrome resolves its zh/en boolean through the shared effective-language
        // helper; the explicit Japanese tag falls to the English copy branch there.
        assertTrue(floatingChrome.contains("openlessIsChinese(appearancePreview.languageTag)"))
        // The unset-preview branch still guards the platform locale list locally.
        // The platform locale list (android.os.LocaleList) exposes the public
        // size()/isEmpty() count APIs and get(int) lookup, not a Kotlin List
        // property or a getSize() getter; the empty-list guard must use the public
        // empty-list predicate. The contract pins the guard semantics, not spelling.
        assertTrue(floatingChrome.contains("val systemZh"))
        val localeGuard = floatingChrome.substringAfter("val locales").substringBefore("val chinese")
        assertTrue(localeGuard.contains("isEmpty()"))
        assertFalse(floatingChrome.contains("getSize()"))
        assertFalse(floatingChrome.contains("locales.size"))
        assertFalse(floatingChrome.contains("|| LocalConfiguration"))

        val assembly = composeRoot.resolve("assembly/PrimaryAssembly.kt").readText()
        // Display values are not reverted by the non-editable fence: accent seed and
        // language tag pass through independently of canEdit; an unset preview canvas
        // resolves to null and falls back to the incoming lightCanvas, while an
        // explicit preview canvas wins (including when the incoming was PLAIN).
        assembly.requireParts(
            "accentSeed: Color = Color.Unspecified",
            "languageTag: String? = preview.languageTag",
            "lightCanvas = previewCanvas ?: lightCanvas",
            "accentSeed = accentSeed",
            "languageTag = languageTag",
            "snapshotTheme = (settings.load as? SettingsRouteLoad.Ready)?.snapshot?.theme",
            "definitiveFailure = settings.feedback is SettingsRouteFeedback.Error",
            "resolvedTheme",
        )
        assertFalse(assembly.contains("accentSeed.takeIf"))
        assertFalse(assembly.contains("languageTag.takeIf"))
    }

    @Test
    fun disabledSeedSwatchDoesNotMountInnerInteractiveLibraryLayer() {
        val source = locateAdapterRoot().resolve("SeedControls.kt").readText()
        source.requireParts(
            "if (enabled) {",
            ".size(SwatchTouchTarget)",
            "CircleShape",
        )
        // Split the enabled and disabled branches instead of matching whole-file
        // keywords: the inner interactive library swatch must exist only in the
        // enabled branch, and the disabled branch must not carry any click handler
        // that could emit library selection feedback while saving or unresolved.
        val enabledBlock = source.substringAfter("if (enabled) {").substringBefore("} else {")
        val disabledBlock = source.substringAfter("} else {").substringBefore("}\n    }")
        enabledBlock.requireParts(
            "MochiSeedSwatch(",
            "onClick = onClick",
        )
        disabledBlock.requireParts(
            "background(container.copy(alpha = SwatchDisabledSeedAlpha), CircleShape)",
            "clearAndSetSemantics {}",
        )
        assertFalse(disabledBlock.contains("MochiSeedSwatch("))
        assertFalse(disabledBlock.contains("onClick"))
        // The facade feeds each option's own seed as the disabled preview container so
        // the five swatches stay distinguishable; it must not share the theme
        // accentContainer fill behind the fence.
        val facade = locateComposeRoot().resolve("designsystem/OpenLessDesignSystem.kt").readText()
        val swatchFacade = facade.substringAfter("fun OpenLessSeedSwatch(").substringBefore(")\n}")
        assertTrue(swatchFacade.contains("container = seed"))
        assertFalse(swatchFacade.contains("container = tokens.colors.accentContainer"))
    }

    @Test
    fun saveFailureKeepsDraftForRetryAndUncertainFenceHoldsTheEditedTheme() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save

        // A definitive Error/Conflict rolls the draft theme back to the
        // authoritative snapshot so the selected control and shell appearance
        // agree on the last read value; the other draft fields stay retained
        // for a later retry.
        val error = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertEquals(SettingsRouteTheme.SYSTEM, error.draft?.theme)
        assertTrue(error.feedback is SettingsRouteFeedback.Error)
        assertTrue(error.canEdit)
        assertEquals(null, error.pendingSave)

        val conflict = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Conflict(expectedRevision = 4L, actualRevision = 5L),
            ),
        ).state
        assertEquals(SettingsRouteTheme.SYSTEM, conflict.draft?.theme)
        assertEquals(SettingsRouteFeedback.Conflict(4L, 5L), conflict.feedback)
        assertTrue(conflict.canEdit)
        assertEquals(null, conflict.pendingSave)

        // Uncertain keeps the edited draft behind the unresolved fence; it waits
        // for an authoritative read and must not be retried blindly.
        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Uncertain("unknown outcome"),
            ),
        ).state
        assertEquals(SettingsRouteTheme.DARK, uncertain.draft?.theme)
        assertEquals(SettingsRouteFeedback.Uncertain("unknown outcome"), uncertain.feedback)
        assertFalse(uncertain.canEdit)
        assertEquals(effect.generation, uncertain.pendingSave?.generation)
        assertEquals(effect.request, uncertain.pendingSave?.request)
        assertEquals(null, uncertain.saveRequest())

        // Dismissing a definitive failure clears the feedback only. The retained
        // retention-day and debug-audio edits survive; the theme already rolled
        // back to the snapshot must not be resurrected.
        val currentError = error.feedback as SettingsRouteFeedback.Error
        val dismissed = reduceSettingsRoute(
            error,
            SettingsRouteIntent.Restore(
                query = error.query,
                draft = error.draft,
                feedbackOnly = true,
                clearError = true,
                errorGeneration = currentError.generation,
            ),
        ).state
        assertEquals(SettingsRouteTheme.SYSTEM, dismissed.draft?.theme)
        assertEquals(SettingsRouteFeedback.Idle, dismissed.feedback)

        // A late callback that clears an old Saved message must not erase the newer
        // current error: the stale callback omits the current-error clearError flag, so
        // the feedback-only dismissal distinguishes the two paths.
        val lateStaleSavedDismissal = reduceSettingsRoute(
            error,
            SettingsRouteIntent.Restore(
                query = error.query,
                draft = error.draft,
                feedbackOnly = true,
            ),
        ).state
        assertEquals(error.feedback, lateStaleSavedDismissal.feedback)
    }

    @Test
    fun dismissingFailureRetainsMixedDraftEditsInsteadOfRebuildingFromSnapshot() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save

        val error = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        // Theme rolled back to the snapshot; the other unconfirmed edits stay in the draft.
        assertEquals(SettingsRouteTheme.SYSTEM, error.draft?.theme)
        assertEquals(60, error.draft?.retentionDays)
        assertEquals(true, error.draft?.debugAudio)

        val currentError = error.feedback as SettingsRouteFeedback.Error
        val dismissed = reduceSettingsRoute(
            error,
            SettingsRouteIntent.Restore(
                query = error.query,
                draft = error.draft,
                feedbackOnly = true,
                clearError = true,
                errorGeneration = currentError.generation,
            ),
        ).state
        assertEquals(SettingsRouteTheme.SYSTEM, dismissed.draft?.theme)
        assertEquals(60, dismissed.draft?.retentionDays)
        assertEquals(true, dismissed.draft?.debugAudio)
        assertEquals(SettingsRouteFeedback.Idle, dismissed.feedback)
        assertEquals(null, dismissed.pendingSave)

        // Retry still carries the retained non-theme edits through the manual Save.
        val retry = reduceSettingsRoute(dismissed, SettingsRouteIntent.Save)
        val retryEffect = retry.effect as SettingsRouteEffect.Save
        assertEquals(null, retryEffect.request.edits.theme)
        assertEquals(60, retryEffect.request.edits.retentionDays)
        assertEquals(true, retryEffect.request.edits.debugAudio)
    }

    @Test
    fun feedbackOnlyDismissKeepsDraftBaselineAndPendingSaveFence() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val saving = reduceSettingsRoute(edited, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val pending = saving.state.pendingSave
        require(pending != null)

        // A late stale Saved callback fires after the new draft and pending save exist.
        val dismissed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.Restore(
                query = saving.state.query,
                draft = saving.state.draft,
                feedbackOnly = true,
            ),
        ).state

        // The pending save fence stays Saving; a feedback-only dismissal must
        // not force Idle while a write is outstanding.
        assertEquals(SettingsRouteFeedback.Saving, dismissed.feedback)
        assertEquals("60", dismissed.draft?.retentionDaysText)
        assertEquals(SettingsRouteTheme.DARK, dismissed.draft?.theme)
        assertEquals(snapshot, dismissed.baseline)
        assertEquals(pending, dismissed.pendingSave)
        assertEquals(saving.state.saveGeneration, dismissed.saveGeneration)
    }

    @Test
    fun nonFenceRecreationRestoreKeepsReadOnlyBaselineUntilAuthoritativeReadBack() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 9L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state

        // A conflict followed by a failed reload persists an old revision snapshot
        // with no pending write and no Uncertain outcome. The recreation restore keeps
        // that snapshot as a read-only merge basis so an unedited field is not mistaken
        // for a draft edit; it must not promote the unverified document to Ready/Idle,
        // and the old revision cannot be submitted again.
        val restored = reduceSettingsRoute(
            edited,
            SettingsRouteIntent.Restore(
                query = edited.query,
                draft = edited.draft,
                snapshot = snapshot,
                pendingSave = null,
                uncertain = false,
            ),
        ).state
        assertEquals(SettingsRouteLoad.Loading, restored.load)
        assertEquals(snapshot, restored.baseline)
        assertFalse(restored.canEdit)
        // Retained uncommitted draft fields survive the wait for the read-back.
        assertEquals("60", restored.draft?.retentionDaysText)
        assertEquals(SettingsRouteTheme.DARK, restored.draft?.theme)
        // No save effect can issue against the unverified old revision.
        assertEquals(null, reduceSettingsRoute(restored, SettingsRouteIntent.Save).effect)

        // Authoritative read-back: untouched theme and audio follow the snapshot; only
        // the genuine retention-days edit survives at the new revision.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 45, true, 10L)
        val recovered = reduceSettingsRoute(
            restored,
            SettingsRouteIntent.LoadSucceeded(restored.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recovered.load)
        assertEquals(authoritative, recovered.baseline)
        assertEquals("60", recovered.draft?.retentionDaysText)
        assertEquals(SettingsRouteTheme.LIGHT, recovered.draft?.theme)
        assertEquals(true, recovered.draft?.debugAudio)
    }

    @Test
    fun feedbackOnlyRestoreKeepsUncertainInsteadOfRevivingSaving() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        ).state
        val generation = saving.pendingSave?.generation
        require(generation != null)

        val uncertain = reduceSettingsRoute(
            saving,
            SettingsRouteIntent.SaveFailed(generation, SettingsRouteSaveFailure.Uncertain("unknown outcome")),
        ).state
        assertEquals(SettingsRouteFeedback.Uncertain("unknown outcome"), uncertain.feedback)

        // A late stale Saved/clear callback arrives after the Uncertain outcome. The
        // real Uncertain state must be preserved instead of being revived to an
        // in-flight Saving state; the unresolved fence stays behind the feedback.
        val dismissed = reduceSettingsRoute(
            uncertain,
            SettingsRouteIntent.Restore(
                query = uncertain.query,
                draft = uncertain.draft,
                feedbackOnly = true,
            ),
        ).state
        assertEquals(SettingsRouteFeedback.Uncertain("unknown outcome"), dismissed.feedback)
        assertEquals(uncertain.pendingSave, dismissed.pendingSave)
        assertFalse(dismissed.canEdit)
    }

    @Test
    fun feedbackOnlyRestoreKeepsNewerQueryAndConflictReloadEntry() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = saving.effect as SettingsRouteEffect.Save
        val conflict = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Conflict(expectedRevision = 4L, actualRevision = 5L),
            ),
        ).state
        val queried = reduceSettingsRoute(conflict, SettingsRouteIntent.SearchChanged("dark")).state

        // A late stale Saved callback carries the old query; the feedback-only dismissal
        // must not write it back over the newer query, and the Conflict must stay Conflict
        // so the reload entry does not disappear while the revision still conflicts.
        val dismissed = reduceSettingsRoute(
            queried,
            SettingsRouteIntent.Restore(
                query = "old-query",
                draft = queried.draft,
                feedbackOnly = true,
            ),
        ).state
        assertEquals("dark", dismissed.query)
        assertEquals(SettingsRouteFeedback.Conflict(4L, 5L), dismissed.feedback)
        assertTrue(settingsFeedbackOffersReload(dismissed.feedback))
    }

    @Test
    fun staleRestoreWhileSavingKeepsPendingSaveAndDraftInsteadOfClearingTheWrite() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val pending = saving.state.pendingSave
        require(pending != null)

        // A pre-recomposition recreation Restore arrives while the write is still in
        // flight; it must not clear pendingSave (which would leave the later write
        // result unmatched) or revive an older draft over the current edits.
        val restored = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.Restore(
                query = "old",
                draft = saving.state.draft,
                snapshot = null,
                pendingSave = null,
                uncertain = false,
            ),
        ).state
        assertEquals(pending, restored.pendingSave)
        assertEquals(SettingsRouteFeedback.Saving, restored.feedback)
        assertEquals(saving.state.draft, restored.draft)
        assertEquals(saving.state.saveGeneration, restored.saveGeneration)

        // The retained pending request and generation still match the later write
        // completion: the authoritative SaveSucceeded must be consumable instead of
        // being dropped as an unmatched stale result. The completion snapshot is the
        // same generation's newer revision that reflects the requested DARK theme;
        // the old SYSTEM/revision-4 snapshot must not be handed to SaveSucceeded.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val completed = reduceSettingsRoute(
            restored,
            SettingsRouteIntent.SaveSucceeded(pending.generation, authoritative),
        ).state
        assertTrue(completed.feedback is SettingsRouteFeedback.Saved)
        assertEquals(null, completed.pendingSave)
        assertEquals(authoritative, completed.baseline)
        assertEquals(SettingsRouteDraft.from(authoritative), completed.draft)
    }

    @Test
    fun staleReloadIsRejectedWhileSaveIsInFlightAndEarlyReadKeepsThePendingSave() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saveEffect = saving.effect as SettingsRouteEffect.Save
        val pending = saving.state.pendingSave!!

        // A stale reload during Saving must not issue a new read: the reducer keeps
        // the state untouched and emits no Load effect, so the in-flight write fence
        // survives until its own completion.
        val rejectedReload = reduceSettingsRoute(saving.state, SettingsRouteIntent.RetryLoad)
        assertEquals(null, rejectedReload.effect)
        assertEquals(saving.state, rejectedReload.state)

        // If a read-back arrives before the write, it reconciles the draft/baseline but
        // must not consume the pending save; clearing it here would drop the later
        // write completion.
        val earlyRead = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.LoadSucceeded(saving.state.requestGeneration, snapshot),
        ).state
        assertEquals(pending, earlyRead.pendingSave)
        assertEquals(SettingsRouteFeedback.Saving, earlyRead.feedback)

        // The later write completion still matches the retained pending request.
        // The read-back reflects the committed DARK theme on revision 5; the stale
        // SYSTEM/revision-4 snapshot is kept only for the rejected completion path.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val completed = reduceSettingsRoute(
            earlyRead,
            SettingsRouteIntent.SaveSucceeded(saveEffect.generation, authoritative),
        ).state
        assertTrue(completed.feedback is SettingsRouteFeedback.Saved)
        assertEquals(null, completed.pendingSave)
        assertEquals(authoritative, completed.baseline)
        assertEquals(SettingsRouteDraft.from(authoritative), completed.draft)
    }

    @Test
    fun feedbackOnlyDismissalDoesNotClearANewerDefinitiveSaveError() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val saving = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saveEffect = saving.effect as SettingsRouteEffect.Save
        val error = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(saveEffect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertTrue(error.feedback is SettingsRouteFeedback.Error)

        // A late old Saved-dismiss callback (feedback-only Restore) must not clear the
        // newer definitive failure; Error stays Error instead of being downgraded.
        val dismissed = reduceSettingsRoute(
            error,
            SettingsRouteIntent.Restore(
                query = error.query,
                draft = error.draft,
                feedbackOnly = true,
            ),
        ).state
        assertTrue(dismissed.feedback is SettingsRouteFeedback.Error)
        assertEquals(error.pendingSave, dismissed.pendingSave)
    }

    @Test
    fun errorCloseMatchesTheFailureGenerationInsteadOfTheSharedMessage() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val firstEdited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val firstSaving = reduceSettingsRoute(firstEdited, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val firstEffect = firstSaving.effect as SettingsRouteEffect.Save
        val firstError = reduceSettingsRoute(
            firstSaving.state,
            SettingsRouteIntent.SaveFailed(firstEffect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertEquals(SettingsRouteFeedback.Error("offline", firstEffect.generation), firstError.feedback)

        // A second write fails with the identical message; its feedback owns a newer
        // generation identity. The draft and pending fence from the first failure stay put.
        val secondSaving = reduceSettingsRoute(firstError, SettingsRouteIntent.Save)
        val secondEffect = secondSaving.effect as SettingsRouteEffect.Save
        val secondError = reduceSettingsRoute(
            secondSaving.state,
            SettingsRouteIntent.SaveFailed(secondEffect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertEquals(SettingsRouteFeedback.Error("offline", secondEffect.generation), secondError.feedback)
        assertEquals(firstError.draft, secondError.draft)
        assertEquals(firstError.pendingSave, secondError.pendingSave)

        // The old failure's close callback carries the stale generation and must not
        // erase the newer error even though the message text matches.
        val staleClose = reduceSettingsRoute(
            secondError,
            SettingsRouteIntent.Restore(
                query = secondError.query,
                draft = secondError.draft,
                feedbackOnly = true,
                clearError = true,
                errorGeneration = firstEffect.generation,
            ),
        ).state
        assertTrue(staleClose.feedback is SettingsRouteFeedback.Error)
        assertEquals(secondError.draft, staleClose.draft)
        assertEquals(secondError.pendingSave, staleClose.pendingSave)

        // The current failure's own close matches its generation and clears only the
        // feedback; the retained draft and pending fence are untouched.
        val currentError = secondError.feedback as SettingsRouteFeedback.Error
        val currentClose = reduceSettingsRoute(
            secondError,
            SettingsRouteIntent.Restore(
                query = secondError.query,
                draft = secondError.draft,
                feedbackOnly = true,
                clearError = true,
                errorGeneration = currentError.generation,
            ),
        ).state
        assertEquals(SettingsRouteFeedback.Idle, currentClose.feedback)
        assertEquals(secondError.draft, currentClose.draft)
        assertEquals(secondError.pendingSave, currentClose.pendingSave)
    }

    @Test
    fun successfulThemeCommitRetainsPendingNonThemeEditsAtNewRevision() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save
        // The theme-only request never submitted retention days or debug audio.
        assertEquals(null, effect.request.edits.retentionDays)
        assertEquals(null, effect.request.edits.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, effect.request.edits.theme)

        // Read-back reflects the persisted document only: theme advanced; days and
        // audio still hold the previous persisted values. The pending draft edits
        // survive the commit and move to the new revision instead of being overwritten.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val completed = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveSucceeded(effect.generation, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), completed.load)
        assertEquals(5L, completed.draft?.baseRevision)
        assertEquals(60, completed.draft?.retentionDays)
        assertEquals(true, completed.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, completed.draft?.theme)
        assertEquals(SettingsRouteFeedback.Saved(5L, true), completed.feedback)
        assertEquals(null, completed.pendingSave)

        // Re-entry: the retained non-theme edits ride the next manual Save; the
        // already-committed theme does not re-enter that request.
        val retry = reduceSettingsRoute(completed, SettingsRouteIntent.Save)
        val retryEffect = retry.effect as SettingsRouteEffect.Save
        assertEquals(null, retryEffect.request.edits.theme)
        assertEquals(60, retryEffect.request.edits.retentionDays)
        assertEquals(true, retryEffect.request.edits.debugAudio)
    }

    @Test
    fun uncertainSaveLeavesMixedDraftUntouchedBehindTheUnresolvedFence() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save

        // An Uncertain outcome owns no authoritative answer: the mixed draft must
        // stay intact behind the unresolved fence; nothing here rewrites the theme,
        // days or audio.
        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Uncertain("unknown outcome")),
        ).state
        assertEquals(SettingsRouteTheme.DARK, uncertain.draft?.theme)
        assertEquals(60, uncertain.draft?.retentionDays)
        assertEquals(true, uncertain.draft?.debugAudio)
        assertEquals(SettingsRouteFeedback.Uncertain("unknown outcome"), uncertain.feedback)
        assertFalse(uncertain.canEdit)
        // The unresolved request stays pending behind the fence instead of being
        // cleared; a later authoritative read reconciles it without a blind retry.
        assertEquals(effect.generation, uncertain.pendingSave?.generation)
        assertEquals(effect.request, uncertain.pendingSave?.request)
    }

    @Test
    fun uncertainReconciliationKeepsRetainedEditsAtNewRevisionAfterAuthoritativeRead() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val mixedDays = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetRetentionDaysText("60"),
        ).state
        val mixedAudio = reduceSettingsRoute(mixedDays, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(mixedAudio, SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK))
        val effect = saving.effect as SettingsRouteEffect.Save

        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Uncertain("unknown outcome")),
        ).state

        // A failed reconciliation keeps the unresolved fence; the draft cannot issue
        // a duplicate write while the outcome is unconfirmed. RetryLoad issues a fresh
        // generation that carries the fence and retained draft with it.
        val reloading = reduceSettingsRoute(uncertain, SettingsRouteIntent.RetryLoad)
        val reloadEffect = reloading.effect as SettingsRouteEffect.Load
        assertEquals(uncertain.requestGeneration + 1L, reloadEffect.generation)
        val failedLoad = reduceSettingsRoute(
            reloading.state,
            SettingsRouteIntent.LoadFailed(reloading.state.requestGeneration, "offline"),
        ).state
        assertTrue(failedLoad.hasUnresolvedSaveFence)
        assertFalse(failedLoad.canEdit)
        assertEquals(null, failedLoad.saveRequest())

        // A success for the stale pre-retry generation is dropped: it must not clear
        // the fence, release the pending save, or overwrite the retained uncommitted
        // draft before the authoritative next-generation read arrives.
        val staleGeneration = uncertain.requestGeneration
        val staleSnapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val staleIgnored = reduceSettingsRoute(
            failedLoad,
            SettingsRouteIntent.LoadSucceeded(staleGeneration, staleSnapshot),
        ).state
        assertTrue(staleIgnored.hasUnresolvedSaveFence)
        assertFalse(staleIgnored.canEdit)
        assertEquals(uncertain.feedback, staleIgnored.feedback)
        assertEquals(uncertain.pendingSave, staleIgnored.pendingSave)
        assertEquals(uncertain.draft, staleIgnored.draft)

        // Retry from the failed generation issues another fresh generation; a late
        // success on the first retry generation after failure stays dropped, and the
        // retained draft and fence survive until the new generation reconciles.
        val secondReloading = reduceSettingsRoute(failedLoad, SettingsRouteIntent.RetryLoad)
        val secondReloadEffect = secondReloading.effect as SettingsRouteEffect.Load
        assertEquals(failedLoad.requestGeneration + 1L, secondReloadEffect.generation)
        val loadingSecondGeneration = secondReloading.state
        assertEquals(SettingsRouteLoad.Loading, loadingSecondGeneration.load)
        val staleDuringLoading = reduceSettingsRoute(
            loadingSecondGeneration,
            SettingsRouteIntent.LoadSucceeded(failedLoad.requestGeneration, staleSnapshot),
        ).state
        assertTrue(staleDuringLoading.hasUnresolvedSaveFence)
        assertFalse(staleDuringLoading.canEdit)
        assertEquals(loadingSecondGeneration.load, staleDuringLoading.load)
        assertEquals(uncertain.feedback, staleDuringLoading.feedback)
        assertEquals(uncertain.pendingSave, staleDuringLoading.pendingSave)
        assertEquals(uncertain.draft, staleDuringLoading.draft)
        val secondFailed = reduceSettingsRoute(
            secondReloading.state,
            SettingsRouteIntent.LoadFailed(secondReloading.state.requestGeneration, "offline again"),
        ).state
        val lateIgnored = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(failedLoad.requestGeneration, staleSnapshot),
        ).state
        assertTrue(lateIgnored.hasUnresolvedSaveFence)
        assertFalse(lateIgnored.canEdit)
        assertEquals(uncertain.draft, lateIgnored.draft)

        // A valid second-generation success while still Loading reconciles the
        // pending save and keeps the retained non-theme edits at the new revision;
        // the post-failure retry branch remains covered by the lateIgnored case.
        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 30, false, 5L)
        val recoveredFromLoading = reduceSettingsRoute(
            staleDuringLoading,
            SettingsRouteIntent.LoadSucceeded(loadingSecondGeneration.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recoveredFromLoading.load)
        assertEquals(5L, recoveredFromLoading.draft?.baseRevision)
        assertEquals(60, recoveredFromLoading.draft?.retentionDays)
        assertEquals(true, recoveredFromLoading.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, recoveredFromLoading.draft?.theme)
        assertEquals(SettingsRouteFeedback.Idle, recoveredFromLoading.feedback)
        assertEquals(null, recoveredFromLoading.pendingSave)

        val recovered = reduceSettingsRoute(
            secondFailed,
            SettingsRouteIntent.LoadSucceeded(secondFailed.requestGeneration, authoritative),
        ).state
        assertEquals(SettingsRouteLoad.Ready(authoritative), recovered.load)
        assertEquals(5L, recovered.draft?.baseRevision)
        assertEquals(60, recovered.draft?.retentionDays)
        assertEquals(true, recovered.draft?.debugAudio)
        assertEquals(SettingsRouteTheme.DARK, recovered.draft?.theme)
        assertEquals(SettingsRouteFeedback.Idle, recovered.feedback)
        assertEquals(null, recovered.pendingSave)
    }

    @Test
    fun unsetPreviewDefersToShellFallbackInsteadOfPinningFirstEntry() {
        val unset = OpenLessAppearancePreview()
        assertEquals(OpenLessAppearancePreview.UNSET, unset.accentIndex)
        assertEquals(OpenLessAppearancePreview.UNSET, unset.canvasIndex)
        assertEquals(OpenLessAppearancePreview.UNSET, unset.languageIndex)
        assertEquals(null, unset.accent)
        assertEquals(null, unset.canvas)
        assertEquals(null, unset.languageTag)

        val chosen = unset.copy(accentIndex = 2, canvasIndex = 1, languageIndex = 0)
        assertEquals(OpenLessAccentOption.entries[2], chosen.accent)
        assertEquals(OpenLessLightCanvas.PLAIN, chosen.canvas)
        assertEquals("en", chosen.languageTag)

        // An out-of-range index also resolves to null rather than the first entry.
        assertEquals(null, unset.copy(accentIndex = 9).accent)
    }

    @Test
    fun previewExposesJapaneseTagAlongsideEnglishAndChinese() {
        assertEquals("en", OpenLessAppearancePreview(languageIndex = 0).languageTag)
        assertEquals("zh", OpenLessAppearancePreview(languageIndex = 1).languageTag)
        assertEquals("ja", OpenLessAppearancePreview(languageIndex = 2).languageTag)

        val route = locateSettingsRouteSource()
        assertTrue(route.contains("SettingsRouteUiLanguage(\"ja\", \"日本語\")"))
        // The revision-invalid and pre-commit rejection reasons have dedicated
        // localized bodies instead of falling through to raw English text.
        assertTrue(route.contains("normalized.contains(\"invalid settings revision\")"))
        assertTrue(route.contains("normalized.contains(\"operation not performed\")"))
        // Read and write stages keep separate fallback copy: a poisoned preferences
        // gate on a load must not render as a refused write.
        assertTrue(route.contains("settingsErrorBodyCopy(load.message, copy, readStage = true)"))
        assertTrue(route.contains("blankReadMessage"))
        assertTrue(route.contains("readGateBusyMessage"))
        // A Japanese selection keeps its own tag; missing Japanese copy is marked
        // unavailable in the row trailing label instead of being shown as active.
        assertTrue(route.contains("openlessLanguageAvailable(preview.languageTag)"))
        assertTrue(route.contains("languageUnavailableSuffix"))
        // Another unavailable entry (when the selected language itself is available)
        // surfaces its unavailable reason in the trailing label as well.
        assertTrue(route.contains("val unavailableLanguage = settingsRouteUiLanguages.firstOrNull"))
        assertTrue(route.contains("unavailable.label"))
        // The cycle walks forward entry by entry and breaks on the first available
        // tag; an unavailable entry (Japanese resources are not bundled) is skipped
        // instead of being published as the applied selection. The local candidate
        // starts from `current`; only an available next tag replaces it.
        assertTrue(route.contains("var next = current"))
        assertTrue(route.contains("if (nextTag != null && openlessLanguageAvailable(nextTag)) break"))
        assertFalse(route.contains("!openlessLanguageAvailable(nextTag)"))
    }

    private fun locateSettingsRouteSource(): String {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        val root = generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate Compose source root from $cwd")
        return root.resolve("routes/settings/SettingsRoute.kt").readText()
    }

    @Test
    fun searchSectionsUseDisplayedValuesForVisibilityAndEmptyState() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)

        // The display label depends on the explicit language flag; do not infer it
        // from the runtime default Locale, which may be Chinese on a CI machine.
        val appearanceEnglish = settingsRouteSearchSections(snapshot, "System", chinese = false)
        assertTrue(appearanceEnglish.appearance.isNotEmpty())
        assertTrue(appearanceEnglish.hasVisibleSections)

        val appearanceChinese = settingsRouteSearchSections(snapshot, "系统", chinese = true)
        assertTrue(appearanceChinese.appearance.isNotEmpty())
        assertTrue(appearanceChinese.hasVisibleSections)

        // A query that matches no displayed value leaves the appearance section empty.
        val emptyAppearance = settingsRouteSearchSections(snapshot, "系统", chinese = false)
        assertTrue(emptyAppearance.appearance.isEmpty())
        assertFalse(emptyAppearance.hasVisibleSections)

        val retention = settingsRouteSearchSections(snapshot, "retention", chinese = false)
        assertTrue(retention.retention.isNotEmpty())
        assertTrue(retention.hasVisibleSections)

        // Review 6491982321 item 4: the visible Chinese accent/canvas names resolve to the
        // appearance row, while the English accent keyword still matches the same entry.
        // Review 6494678643 item 5: the remaining visible row labels (theme, light canvas,
        // interface language, follow-system) and theme option labels resolve to the same row.
        listOf(
            "强调色", "底布", "主题", "浅色底布", "界面语言", "跟随系统", "系统", "浅色", "深色",
        ).forEach { zhQuery ->
            val zhAppearance = settingsRouteSearchSections(snapshot, zhQuery, chinese = true)
            assertEquals(1, zhAppearance.appearance.size)
            assertEquals(SettingsRowDestination.Appearance, zhAppearance.appearance.first().destination)
        }
        val enAccent = settingsRouteSearchSections(snapshot, "accent", chinese = false)
        assertEquals(1, enAccent.appearance.size)
        assertEquals(SettingsRowDestination.Appearance, enAccent.appearance.first().destination)
    }

    @Test
    fun routeSourceUsesLiquidSearchSectionsAndFullDockClearanceWithoutPlatformAccess() {
        val source = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        assertTrue(source.contains("OpenLessSearchField"))
        assertTrue(source.contains("Input & voice"))
        assertTrue(source.contains("Help & about"))
        assertTrue(source.contains("SETTINGS_ROUTE_VERSION"))
        assertTrue(source.contains("dockClearance"))
        assertTrue(source.contains("settingsFeedbackOffersReload(feedback)"))
        assertTrue(source.contains("SettingsRouteIntent.RetryLoad"))
        assertTrue(!source.contains("android.content.Context"))
        assertTrue(!source.contains("Activity"))
        assertTrue(!source.contains("JNI"))
    }

    @Test
    fun settingsBodyKeepsSingleScrollOwnerAndDismissesStaleSavedOnPreviewOnlyChange() {
        val source = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        // The large-title scaffold remains the only vertical scroll owner; the settings
        // body measures by content instead of a weight(1f) share of the viewport.
        assertTrue(source.contains("SettingsRouteContent(state, onIntent, Modifier, appearancePreview, onAppearancePreviewChange)"))
        assertFalse(source.contains("SettingsRouteContent(state, onIntent, Modifier.weight(1f)"))
        // A stale confirmed-saved message is dismissed through the frozen Restore intent;
        // the pending-save / unresolved fence path is preserved, not rewritten here.
        assertTrue(source.contains("val dismissStaleSaved: () -> Unit"))
        assertTrue(source.contains("state.feedback is SettingsRouteFeedback.Saved"))
        assertTrue(source.contains("SettingsRouteIntent.Restore("))
        assertTrue(source.contains("feedbackOnly = true"))
        // Row destination semantics resolve to a localized label instead of the internal enum name.
        assertTrue(source.contains("settingsDestinationLabel(row.destination, chinese)"))
        assertFalse(source.contains("row.destination.name"))
    }

    private fun String.requireParts(vararg parts: String) {
        parts.forEach { assertTrue("Missing: $it", contains(it)) }
    }

    private fun locateRouteRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate route source root from $cwd")
    }

    private fun locateComposeRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate compose source root from $cwd")
    }

    private fun locateAdapterRoot(): Path {
        val composeRoot = locateComposeRoot()
        val candidate = composeRoot.resolve("designsystem/mochi/SeedControls.kt")
        if (Files.exists(candidate)) return candidate.parent
        // The adapter module sits beside the app module in the Android project root.
        val androidRoot = generateSequence(composeRoot) { it.parent }
            .firstOrNull { Files.isDirectory(it.resolve("mochi-adapter")) }
            ?: error("Cannot locate mochi-adapter source root from $composeRoot")
        return androidRoot.resolve(
            "mochi-adapter/src/main/java/com/openless/app/mainui/compose/designsystem/mochi",
        )
    }
}
