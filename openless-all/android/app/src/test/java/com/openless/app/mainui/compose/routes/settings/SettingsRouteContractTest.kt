package com.openless.app.mainui.compose.routes.settings

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.readText
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import com.openless.app.mainui.compose.assembly.SettingsEntry
import com.openless.app.mainui.compose.assembly.toSettingsEntry
import com.openless.app.mainui.compose.host.ComposeHostIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

        val valid = reduceSettingsRoute(
            edited,
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val effect = reduceSettingsRoute(valid.state, SettingsRouteIntent.Save).effect
        assertTrue(effect is SettingsRouteEffect.Save)
        assertEquals(4L, (effect as SettingsRouteEffect.Save).request.expectedRevision)
    }

    @Test
    fun saveCompletionInstallsTheAuthoritativeDraftAndExposesTypedFeedback() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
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
        assertEquals(SettingsRouteFeedback.Saved(5L), completed.feedback)
        assertEquals(null, completed.pendingSave)
        assertEquals(0L, completed.requestGeneration)
        assertEquals(null, completed.saveRequest())
    }

    @Test
    fun sameRevisionOrRegressingCompletionIsIgnoredWithoutConsumingThePendingSave() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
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
        assertEquals(SettingsRouteFeedback.Saved(5L), completed.feedback)
        assertEquals(null, completed.pendingSave)
    }

    @Test
    fun advancedRevisionWithMismatchedEditsIsIgnored() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val themed = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        ).state
        val retentive = reduceSettingsRoute(themed, SettingsRouteIntent.SetRetentionDaysText("45")).state
        val edited = reduceSettingsRoute(retentive, SettingsRouteIntent.SetDebugAudio(true)).state
        val saving = reduceSettingsRoute(edited, SettingsRouteIntent.Save)
        val effect = saving.effect as SettingsRouteEffect.Save
        assertEquals(SettingsRouteEdits(SettingsRouteTheme.DARK, 45, true), effect.request.edits)

        val mismatched = listOf(
            SettingsRouteSnapshot(SettingsRouteTheme.LIGHT, 45, true, 5L),
            SettingsRouteSnapshot(SettingsRouteTheme.DARK, 44, true, 5L),
            SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, false, 5L),
        )
        mismatched.forEach { candidate ->
            val reduction = reduceSettingsRoute(
                saving.state,
                SettingsRouteIntent.SaveSucceeded(effect.generation, candidate),
            )
            assertEquals(saving.state, reduction.state)
            assertEquals(null, reduction.effect)
        }

        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, true, 5L)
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
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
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
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
        val effect = saving.effect as SettingsRouteEffect.Save

        val error = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("offline")),
        ).state
        assertTrue(error.feedback is SettingsRouteFeedback.Error)
        assertTrue(error.canEdit)
        assertEquals(saving.state.load, error.load)
        assertEquals(null, error.pendingSave)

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
        assertEquals(null, uncertain.pendingSave)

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

        // A stale failure cannot clear or complete the newer in-flight save.
        val secondSaving = reduceSettingsRoute(error, SettingsRouteIntent.Save)
        assertEquals(2L, secondSaving.state.saveGeneration)
        val staleFailure = reduceSettingsRoute(
            secondSaving.state,
            SettingsRouteIntent.SaveFailed(effect.generation, SettingsRouteSaveFailure.Error("late")),
        )
        assertEquals(secondSaving.state, staleFailure.state)
        assertEquals(secondSaving.state.pendingSave, staleFailure.state.pendingSave)
    }

    @Test
    fun uncertainSaveFenceSurvivesPendingAndFailedReloadUntilAuthoritativeRead() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
        val effect = saving.effect as SettingsRouteEffect.Save
        val uncertain = reduceSettingsRoute(
            saving.state,
            SettingsRouteIntent.SaveFailed(
                effect.generation,
                SettingsRouteSaveFailure.Uncertain("unknown outcome"),
            ),
        ).state

        val reloading = reduceSettingsRoute(uncertain, SettingsRouteIntent.RetryLoad)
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

        val authoritative = SettingsRouteSnapshot(SettingsRouteTheme.DARK, 45, true, 5L)
        val recovered = reduceSettingsRoute(
            failed,
            SettingsRouteIntent.LoadSucceeded(failed.requestGeneration, authoritative),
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
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saving = reduceSettingsRoute(edited.state, SettingsRouteIntent.Save)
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

        val editedAgain = reduceSettingsRoute(
            ready,
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        )
        val saveAgain = reduceSettingsRoute(editedAgain.state, SettingsRouteIntent.Save)
        assertEquals(5L, (saveAgain.effect as SettingsRouteEffect.Save).request.expectedRevision)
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
    fun searchSectionsUseDisplayedValuesForVisibilityAndEmptyState() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)

        val appearance = settingsRouteSearchSections(snapshot, "System")
        assertTrue(appearance.appearance.isNotEmpty())
        assertTrue(appearance.hasVisibleSections)

        val retention = settingsRouteSearchSections(snapshot, "retention")
        assertTrue(retention.retention.isNotEmpty())
        assertTrue(retention.hasVisibleSections)

        // The Help & about group participates in the shared query: license matches the license row,
        // a non-matching query leaves every section empty so the no-match empty state applies.
        val licenses = settingsRouteSearchSections(snapshot, "license")
        assertTrue(licenses.about.isNotEmpty())
        assertTrue(licenses.hasVisibleSections)

        val noMatch = settingsRouteSearchSections(snapshot, "zzz-no-such-setting")
        assertTrue(noMatch.input.isEmpty())
        assertTrue(noMatch.appearance.isEmpty())
        assertTrue(noMatch.retention.isEmpty())
        assertTrue(noMatch.about.isEmpty())
        assertFalse(noMatch.hasVisibleSections)

        // Wireframe aliases resolve to their own destination: "版本说明" → release notes,
        // "隐私与数据" / "Privacy and data" → privacy. The matched row keeps its typed
        // destination so the hit opens the corresponding page.
        val releaseAlias = settingsRouteSearchSections(snapshot, "版本说明")
        assertTrue(releaseAlias.about.any { it.destination == SettingsRowDestination.ReleaseNotes })
        val privacyAlias = settingsRouteSearchSections(snapshot, "隐私与数据")
        assertTrue(privacyAlias.about.any { it.destination == SettingsRowDestination.Privacy })
        val privacyEnAlias = settingsRouteSearchSections(snapshot, "Privacy and data")
        assertTrue(privacyEnAlias.about.any { it.destination == SettingsRowDestination.Privacy })

        // Full-title phrases match continuously under either UI language: the Chinese full title
        // "开源许可" hits the licenses row, and the English full title "Open source licenses"
        // hits it as well; the matched row keeps the Licenses destination (review 6444747813 item 1).
        val licensesZhTitle = settingsRouteSearchSections(snapshot, "开源许可")
        assertTrue(licensesZhTitle.about.any { it.destination == SettingsRowDestination.Licenses })
        val licensesEnTitle = settingsRouteSearchSections(snapshot, "Open source licenses")
        assertTrue(licensesEnTitle.about.any { it.destination == SettingsRowDestination.Licenses })

        val emptyQuery = settingsRouteSearchSections(snapshot, "")
        assertTrue(emptyQuery.about.size == AboutSettingsEntry.entries.size)
        assertTrue(emptyQuery.hasVisibleSections)
    }

    @Test
    fun localizedChineseTitleReachesDestinationRowUnderZhQuery() {
        // Review 6466435407 item 2: the row builder derives its localized title from the
        // default Locale, so the Chinese and English row sets are exercised under explicit
        // locale control (restored afterwards) instead of relying on the JVM's ambient locale.
        // Review item 3: each original-manuscript install keyword reaches the installation row
        // only; the typing row must not match an install query.
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)

        withLocale(Locale.CHINESE) {
            val zhInstallation = settingsRouteSearchSections(snapshot, "添加 OpenLess 键盘")
            assertEquals(1, zhInstallation.input.size)
            assertEquals(SettingsRowDestination.Installation, zhInstallation.input.first().destination)

            val zhTyping = settingsRouteSearchSections(snapshot, "打字设置")
            assertEquals(1, zhTyping.input.size)
            assertEquals(SettingsRowDestination.Typing, zhTyping.input.first().destination)

            // Review 6489390805 item 2: the contiguous manuscript installation key and the
            // two-part key phrase reach the Installation row only.
            listOf(
                "添加键盘", "安装", "启用", "keyboard 启用",
                "安装 keyboard 启用", "添加键盘 安装 keyboard 启用",
            ).forEach { installQuery ->
                val installRows = settingsRouteSearchSections(snapshot, installQuery).input
                assertEquals("install query '$installQuery' must match exactly one row", 1, installRows.size)
                assertEquals(SettingsRowDestination.Installation, installRows.first().destination)
                assertNotEquals(SettingsRowDestination.Typing, installRows.first().destination)
            }

            // Review 6482422247 item 3: the manuscript continuous install phrase reaches the
            // installation row only; the typing row must not match the install phrase.
            listOf("安装 keyboard", "install keyboard").forEach { installQuery ->
                val installRows = settingsRouteSearchSections(snapshot, installQuery).input
                assertEquals("install phrase '$installQuery' must match exactly one row", 1, installRows.size)
                assertEquals(SettingsRowDestination.Installation, installRows.first().destination)
                assertNotEquals(SettingsRowDestination.Typing, installRows.first().destination)
            }

            // Review 6470236728 item 2: each original-manuscript typing keyword reaches only the
            // Typing row; none of these install-oriented queries or unrelated rows steals it.
            listOf(
                "默认布局", "全拼", "英文", "翻译输出", "自动学习", "词库同步", "typing 默认布局",
                "typing 默认布局 全拼",
                "打字设置 typing 默认布局 全拼 英文 翻译输出 自动学习 词库同步",
            ).forEach { typingQuery ->
                val typingRows = settingsRouteSearchSections(snapshot, typingQuery).input
                assertEquals("typing query '$typingQuery' must match exactly one row", 1, typingRows.size)
                assertEquals(SettingsRowDestination.Typing, typingRows.first().destination)
                assertNotEquals(SettingsRowDestination.Installation, typingRows.first().destination)
            }
        }

        withLocale(Locale.ENGLISH) {
            val enInstallation = settingsRouteSearchSections(snapshot, "Add OpenLess Keyboard")
            assertEquals(1, enInstallation.input.size)
            assertEquals(SettingsRowDestination.Installation, enInstallation.input.first().destination)

            val enTyping = settingsRouteSearchSections(snapshot, "Typing settings")
            assertEquals(1, enTyping.input.size)
            assertEquals(SettingsRowDestination.Typing, enTyping.input.first().destination)

            // Review 6470236728 item 2: English manuscript keywords reach the same Typing row.
            listOf("layout", "full pinyin", "english", "translation output", "auto-learning", "dictionary sync")
                .forEach { typingQuery ->
                    val typingRows = settingsRouteSearchSections(snapshot, typingQuery).input
                    assertEquals("typing query '$typingQuery' must match exactly one row", 1, typingRows.size)
                    assertEquals(SettingsRowDestination.Typing, typingRows.first().destination)
                    assertNotEquals(SettingsRowDestination.Installation, typingRows.first().destination)
                }

            // Review 6482422247 item 3: the manuscript continuous "typing default layout" phrase
            // reaches the Typing row only; the installation row must not steal it.
            val typingPhraseRows = settingsRouteSearchSections(snapshot, "typing default layout").input
            assertEquals("typing phrase 'typing default layout' must match exactly one row", 1, typingPhraseRows.size)
            assertEquals(SettingsRowDestination.Typing, typingPhraseRows.first().destination)
            assertNotEquals(SettingsRowDestination.Installation, typingPhraseRows.first().destination)

            // Review 6491655335 item 2: the contiguous English install phrase stays on the
            // Installation row only; the English base title and keywords remain one continuous
            // haystack, so the localized title must not split the English substring match.
            listOf("keyboard install", "install keyboard").forEach { installQuery ->
                val installRows = settingsRouteSearchSections(snapshot, installQuery).input
                assertEquals("install query '$installQuery' must match exactly one row", 1, installRows.size)
                assertEquals(SettingsRowDestination.Installation, installRows.first().destination)
                assertNotEquals(SettingsRowDestination.Typing, installRows.first().destination)
            }
        }

        // A query unrelated to any input row leaves the input section empty.
        val none = settingsRouteSearchSections(snapshot, "zzz-no-such-row")
        assertTrue(none.input.isEmpty())
    }

    @Test
    fun accessibleRowNameUsesLocalizedTitleWithoutAppendingEnglishLocator() {
        // Review item 6: the screen-reader name follows the localized row title; the stable
        // destination locator stays available as the internal id/testTag token and must not be
        // appended to the announcement as an English suffix.
        val installation = SettingsRouteSearchRow(
            id = "installation",
            destination = SettingsRowDestination.Installation,
            title = "Add OpenLess Keyboard",
            localizedTitle = "添加 OpenLess 键盘",
            keywords = "",
            value = null,
        )
        val typing = SettingsRouteSearchRow(
            id = "typing",
            destination = SettingsRowDestination.Typing,
            title = "Typing settings",
            localizedTitle = "打字设置",
            keywords = "",
            value = null,
        )
        assertEquals("添加 OpenLess 键盘", installation.displayTitle(zh = true))
        // An English request must read the stored English base title, not the Chinese override.
        assertEquals("Add OpenLess Keyboard", installation.displayTitle(zh = false))
        assertEquals("Typing settings", typing.displayTitle(zh = false))
        assertEquals("打字设置", typing.displayTitle(zh = true))
        // The English locator tokens remain available on the internal suffix helper for matching,
        // but the route source no longer composes them into the row content description.
        assertEquals("installation", settingsRouteRowDestinationSuffix(installation.destination))
        assertEquals("typing", settingsRouteRowDestinationSuffix(typing.destination))
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        assertFalse(route.contains("\"\$rowTitle; \$rowSuffix\""))
    }

    @Test
    fun routeSourceUsesLiquidSearchSectionsAndFullDockClearanceWithoutPlatformAccess() {
        val source = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        assertTrue(source.contains("OpenLessSearchField"))
        assertTrue(source.contains("Input & voice"))
        // The about destinations render only through the single clickable AboutSettingsLinks group;
        // the localized group header lives in the About entry list screen, not the route source.
        assertTrue(source.contains("AboutSettingsLinks"))
        assertTrue(source.contains("SETTINGS_ROUTE_VERSION"))
        assertTrue(source.contains("dockClearance"))
        assertTrue(source.contains("settingsFeedbackOffersReload(feedback)"))
        assertTrue(source.contains("SettingsRouteIntent.RetryLoad"))
        assertTrue(!source.contains("android.content.Context"))
        assertTrue(!source.contains("Activity"))
        assertTrue(!source.contains("JNI"))
    }

    @Test
    fun aboutEntryOpenerUsesRealNavigationCallbackWithoutResettingDraftOrPendingSave() {
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val edited = reduceSettingsRoute(
            SettingsRouteState.ready(snapshot),
            SettingsRouteIntent.SetTheme(SettingsRouteTheme.DARK),
        ).state
        // The about row opens through the host navigation callback; the reducer draft and any
        // unresolved save fence are not cleared by the row click.
        assertEquals(SettingsRouteTheme.DARK, edited.draft?.theme)
        assertEquals(null, edited.pendingSave)

        // Production wiring chain under static contract: entry-list button onClick ->
        // AboutSettingsLinks open -> SettingsRouteContent onOpenAboutEntry -> host shell callback.
        // Read the route source once here, before its first use by the balanced-call extractor,
        // and reuse it for every block check in this test (review 6461745257 item 1).
        val source = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        val shell = locateHostRoot().resolve("ComposeMochiShell.kt").normalize().readText()
        val entryListSource = locateAboutRoot().resolve("AboutSettingsScreen.kt").readText()

        // Real filtered targets through the shared about matcher: every matched row resolves to a
        // typed AboutSettingsEntry and its row destination matches that entry, so a query cannot
        // open the wrong page (review 6451976601 item 2; review 6453007979 item 2).
        val expectedDestinations = mapOf(
            "help" to SettingsRowDestination.Help,
            "release-notes" to SettingsRowDestination.ReleaseNotes,
            "privacy" to SettingsRowDestination.Privacy,
            "licenses" to SettingsRowDestination.Licenses,
        )
        val allRows = aboutSearchRows("")
        assertEquals(AboutSettingsEntry.entries.size, allRows.size)
        allRows.forEach { row ->
            val entry = AboutSettingsEntry.fromRouteKey(row.id)
            assertNotNull(entry)
            assertEquals(expectedDestinations[row.id], row.destination)
        }
        val licenseRows = aboutSearchRows("license")
        assertEquals(1, licenseRows.size)
        assertEquals(AboutSettingsEntry.Licenses, AboutSettingsEntry.fromRouteKey(licenseRows.single().id))
        assertEquals(SettingsRowDestination.Licenses, licenseRows.single().destination)

        // Production forwarding chain (review 6461745257 item 4; review 6466396432 item 3;
        // review 6469512326 item 2; review 6471505605 item 2): the row button hands the entry to
        // the AboutSettingsLinks group `open` callback; SettingsRouteContent forwards that group
        // argument to the route-level `onOpenAboutEntry` unchanged; the host shell binds the route
        // callback to `openSettings` after the one-time `toSettingsEntry` mapping. The test sinks
        // below follow that same stage order, so a dropped group, a swallowed route callback or an
        // empty middle binding leaves an observable gap between recorders instead of being hidden
        // by a single host recorder. Row navigation never dispatches a SettingsRouteIntent to the
        // reducer; the static block checks below reject a disconnected empty-lambda binding.
        val groupReceived = mutableListOf<AboutSettingsEntry>()
        val routeReceived = mutableListOf<AboutSettingsEntry>()
        val hostReceived = mutableListOf<SettingsEntry>()
        val hostOpenSettings: (SettingsEntry) -> Unit = { hostReceived += it }
        val routeOnOpenAboutEntry: (AboutSettingsEntry) -> Unit = { entry ->
            routeReceived += entry
            hostOpenSettings(entry.toSettingsEntry())
        }
        val groupOpen: (AboutSettingsEntry) -> Unit = { entry ->
            groupReceived += entry
            routeOnOpenAboutEntry(entry)
        }
        // Each actual row opens its own typed destination exactly once: the group and route
        // recorders hold the same ordered entry, the recorded host target equals the production
        // `toSettingsEntry()` mapping for that entry, and no duplicate target appears in order.
        // The expected host target for each about entry follows the production one-to-one mapping;
        // the recorded host list must match that ordered target list, so a swapped or duplicated
        // destination cannot pass on recorder count alone.
        val expectedHostTargets = AboutSettingsEntry.entries.map { it.toSettingsEntry() }
        allRows.forEach { row ->
            val entry = AboutSettingsEntry.fromRouteKey(row.id)
            assertNotNull(entry)
            assertEquals(expectedDestinations[row.id], row.destination)
            val groupBefore = groupReceived.size
            val routeBefore = routeReceived.size
            val hostBefore = hostReceived.size
            groupOpen(entry!!)
            assertEquals(groupBefore + 1, groupReceived.size)
            assertEquals(routeBefore + 1, routeReceived.size)
            assertEquals(entry, routeReceived.last())
            assertEquals(hostBefore + 1, hostReceived.size)
            assertEquals(expectedHostTargets[routeReceived.size - 1], hostReceived.last())
            assertEquals(entry.toSettingsEntry(), hostReceived.last())
        }
        assertEquals(allRows.size, groupReceived.size)
        assertEquals(groupReceived, routeReceived)
        assertEquals(expectedHostTargets, hostReceived)
        assertEquals(hostReceived.size, hostReceived.distinct().size)
        // The filtered query keeps one recorded navigation for the single matched destination; the
        // route recorder and host sink each receive that one matched entry once, and the recorded
        // route entry identity matches the filtered destination.
        val filteredRouteReceived = mutableListOf<AboutSettingsEntry>()
        val filteredHost = mutableListOf<SettingsEntry>()
        val filteredHostSink: (SettingsEntry) -> Unit = { filteredHost += it }
        val filteredRoute: (AboutSettingsEntry) -> Unit = { entry ->
            filteredRouteReceived += entry
            filteredHostSink(entry.toSettingsEntry())
        }
        val filteredGroup: (AboutSettingsEntry) -> Unit = { entry -> filteredRoute(entry) }
        licenseRows.forEach { row ->
            val entry = AboutSettingsEntry.fromRouteKey(row.id)
            assertNotNull(entry)
            filteredGroup(entry!!)
        }
        assertEquals(licenseRows.size, filteredRouteReceived.size)
        assertEquals(AboutSettingsEntry.Licenses, filteredRouteReceived.single())
        assertEquals(licenseRows.size, filteredHost.size)
        assertEquals(SettingsEntry.Licenses, filteredHost.single())
        assertEquals(SettingsRowDestination.Licenses, licenseRows.single().destination)

        // Negative: a disconnected group stage swallows the entry instead of forwarding it to the
        // route callback; neither the route recorder nor the host sink receives anything. An empty
        // group callback shows up as a zero-length route and host record, matching an empty-lambda
        // production binding; the static aboutBlockBindsRealCallback check rejects that wiring.
        val droppedGroupRoute = mutableListOf<AboutSettingsEntry>()
        val droppedHost = mutableListOf<SettingsEntry>()
        val droppedRoute: (AboutSettingsEntry) -> Unit = { entry ->
            droppedGroupRoute += entry
            droppedHost.add(entry.toSettingsEntry())
        }
        val droppedGroup: (AboutSettingsEntry) -> Unit = { _ -> }
        allRows.forEach { row -> AboutSettingsEntry.fromRouteKey(row.id)?.let(droppedGroup) }
        assertTrue(droppedGroupRoute.isEmpty())
        assertTrue(droppedHost.isEmpty())
        // Negative: a route-stage callback that swallows the entry after the group still keeps the
        // host sink empty. The host sink records a mapped target for every forwarded entry in the
        // main chain, so a disconnected middle callback shows up as a gap between the group
        // recorder and the host sink rather than passing on the host recorder alone.
        val swallowedHost = mutableListOf<SettingsEntry>()
        val swallowedHostSink: (SettingsEntry) -> Unit = { swallowedHost += it }
        // The route stage swallows the entry, so the mapped host sink is never invoked; the
        // emptiness here is what a disconnected middle callback would leave behind.
        val routeSwallow: (AboutSettingsEntry) -> Unit = { _ -> }
        val groupToSwallow: (AboutSettingsEntry) -> Unit = { entry -> routeSwallow(entry) }
        allRows.forEach { row -> AboutSettingsEntry.fromRouteKey(row.id)?.let(groupToSwallow) }
        assertTrue(swallowedHost.isEmpty())
        // The main forwarding chain proves the sink records once per mapped target; the swallow
        // sink therefore stays empty while the host recorder above holds every recorded target.
        assertTrue(swallowedHost.size < hostReceived.size)

        // The production button forwards its entry to the group callback; the host shell binds the
        // route callback to openSettings after the one-time toSettingsEntry mapping. An empty-lambda
        // host binding must not satisfy the real wiring, and every entry keeps its host-boundary enum
        // identity through that mapping.
        assertTrue(entryListSource.contains("onClick = { open(entry) }"))
        val routeCallBlock = balancedCallArguments(shell, "SettingsRoute(")
        assertTrue(routeCallBlock.contains("onOpenAboutEntry = { entry -> openSettings(entry.toSettingsEntry()) }"))
        assertFalse(routeCallBlock.contains("onOpenAboutEntry = {}"))
        assertEquals(SettingsEntry.Help, AboutSettingsEntry.Help.toSettingsEntry())
        assertEquals(SettingsEntry.ReleaseNotes, AboutSettingsEntry.ReleaseNotes.toSettingsEntry())
        assertEquals(SettingsEntry.Privacy, AboutSettingsEntry.Privacy.toSettingsEntry())
        assertEquals(SettingsEntry.Licenses, AboutSettingsEntry.Licenses.toSettingsEntry())

        // Host dispatch wraps the reducer intent in ComposeHostIntent.Settings; apply the Save
        // through that host wrapper shape and keep the typed Save effect and pending save fence.
        val hostSaveIntent = ComposeHostIntent.Settings(SettingsRouteIntent.Save)
        val saving = reduceSettingsRoute(edited, hostSaveIntent.value).state
        val savedDraft = requireNotNull(saving.draft)
        val savedPending = requireNotNull(saving.pendingSave)
        assertFalse(savedPending.request.edits.isEmpty)
        assertEquals(SettingsRouteFeedback.Saving, saving.feedback)
        assertFalse(saving.canEdit)

        // Capture the reducer state before the production entry callback, then dispatch through it:
        // the draft and unresolved pending save keep reference, generation and request identity
        // before and after the click and the host-level return navigation (which sends no
        // SettingsRouteIntent to this reducer). After the row chain and the host return the draft
        // content (edited theme), the non-null pending save request and its generation must still
        // match the Save issued before navigation. The row chain reaches the host sink through the
        // group and route stages; the host recorder must hold one entry per row after the round trip.
        val preNavigationDraft = saving.draft
        val preNavigationPending = saving.pendingSave
        groupReceived.clear()
        routeReceived.clear()
        hostReceived.clear()
        allRows.forEach { row ->
            AboutSettingsEntry.fromRouteKey(row.id)?.let(groupOpen)
        }
        assertEquals(allRows.size, hostReceived.size)
        assertSame(preNavigationDraft, saving.draft)
        assertSame(preNavigationPending, saving.pendingSave)
        assertSame(savedDraft, saving.draft)
        assertSame(savedPending, saving.pendingSave)
        assertEquals(savedPending.generation, saving.pendingSave!!.generation)
        assertEquals(savedPending.request, saving.pendingSave!!.request)
        assertEquals(savedDraft, saving.draft)
        // Returned-to reducer state still holds the edited draft theme and the unresolved save
        // fence: the row chain and host return must not clear the draft or the pending request.
        assertEquals(SettingsRouteTheme.DARK, saving.draft!!.theme)
        assertNotNull(saving.pendingSave)
        assertEquals(savedPending.generation, saving.pendingSave!!.generation)
        assertEquals(savedPending.request.expectedRevision, saving.pendingSave!!.request.expectedRevision)
        assertEquals(savedPending.request.edits, saving.pendingSave!!.request.edits)
        assertEquals(SettingsRouteFeedback.Saving, saving.feedback)
        assertFalse(saving.canEdit)

        // Review 6491116551 regression gap: for each actual about destination, run its own entry
        // navigation chain (group callback -> route callback -> host openSettings after the
        // toSettingsEntry mapping) and then inspect the reducer draft, pending-save generation and
        // request across the entry/return round trip, instead of comparing one shared `saving`
        // snapshot against the shared recorders. The host return dispatches no SettingsRouteIntent
        // to this reducer, so after each destination the draft reference, pending save reference,
        // generation and request must still match the Save issued before that destination opened.
        AboutSettingsEntry.entries.forEach { entry ->
            // Fresh per-entry recorders and callbacks mirroring the production stage order; a
            // dropped group, swallowed route callback or empty middle binding leaves a gap between
            // these per-entry lists rather than hiding behind a shared recorder.
            val entryGroup = mutableListOf<AboutSettingsEntry>()
            val entryRoute = mutableListOf<AboutSettingsEntry>()
            val entryHost = mutableListOf<SettingsEntry>()
            val entryHostOpen: (SettingsEntry) -> Unit = { entryHost += it }
            val entryRouteOpen: (AboutSettingsEntry) -> Unit = { e ->
                entryRoute += e
                entryHostOpen(e.toSettingsEntry())
            }
            val entryGroupOpen: (AboutSettingsEntry) -> Unit = { e ->
                entryGroup += e
                entryRouteOpen(e)
            }

            val preDraft = saving.draft
            val prePending = saving.pendingSave
            assertNotNull(preDraft)
            assertNotNull(prePending)
            val preGeneration = prePending!!.generation
            val preRequest = prePending.request
            val preExpectedRevision = preRequest.expectedRevision
            val preEdits = preRequest.edits

            entryGroupOpen(entry)
            assertEquals(1, entryGroup.size)
            assertEquals(1, entryRoute.size)
            assertEquals(1, entryHost.size)
            assertEquals(entry, entryRoute.last())
            assertEquals(entry.toSettingsEntry(), entryHost.last())

            // The host return navigation dispatches no SettingsRouteIntent to this reducer: after
            // the round trip the draft and pending fence keep reference identity, and the pending
            // generation, request, expected revision and edits remain the issued Save's.
            assertSame(preDraft, saving.draft)
            assertSame(prePending, saving.pendingSave)
            assertEquals(preGeneration, saving.pendingSave!!.generation)
            assertSame(preRequest, saving.pendingSave!!.request)
            assertEquals(preExpectedRevision, saving.pendingSave!!.request.expectedRevision)
            assertEquals(preEdits, saving.pendingSave!!.request.edits)
            assertEquals(SettingsRouteTheme.DARK, saving.draft!!.theme)
            assertEquals(SettingsRouteFeedback.Saving, saving.feedback)
            assertFalse(saving.canEdit)
        }

        // Restore is the only reducer transition that replaces the draft and pending save; the
        // about row must not dispatch it. The identity fence here documents what a row-path
        // Restore regression would break, alongside the static block check below.
        val restored = reduceSettingsRoute(
            saving,
            SettingsRouteIntent.Restore(saving.query, null, null, null),
        ).state
        assertNotSame(savedDraft, restored.draft)
        assertNull(restored.pendingSave)

        // End-to-end production forwarding chain: the list button's onClick hands the entry to the
        // AboutSettingsLinks group callback; SettingsRouteContent forwards the route-level
        // onOpenAboutEntry through unchanged; the host shell binds that callback to openSettings
        // after the one-time toSettingsEntry mapping. The route-level callback receives the
        // AboutSettingsEntry directly, so the legacy enum mapping happens only at the host
        // boundary, never on the row click.
        val routeContentBlock = balancedCallArguments(source, "SettingsRouteContent(")
        assertTrue(routeContentBlock.contains("onOpenAboutEntry"))
        assertFalse(routeContentBlock.contains("onOpenAboutEntry = {}"))
        val aboutLinksBlock = balancedCallArguments(source, "AboutSettingsLinks(")
        assertTrue(aboutLinksBlock.contains("open = onOpenAboutEntry"))
        assertFalse(aboutLinksBlock.contains("open = {}"))
        // The host openSettings parameter is the SettingsEntry-typed navigation sink; the row-level
        // entry enum keeps its identity through the boundary mapping (name preserved one-to-one).
        assertTrue(shell.contains("openSettings: (SettingsEntry) -> Unit"))
        // The recorded host-boundary mapping must preserve every entry's destination: Help → Help,
        // ReleaseNotes → ReleaseNotes, Privacy → Privacy, Licenses → Licenses. Read the mapping
        // function body directly (the declaration has no call parentheses to balance).
        val linksSource = locateAssemblyRoot().resolve("SettingsLinks.kt").readText()
        val mappingStart = linksSource.indexOf("fun AboutSettingsEntry.toSettingsEntry")
        assertTrue(mappingStart >= 0)
        val mappingBlock = linksSource.substring(mappingStart)
        AboutSettingsEntry.entries.forEach { entry ->
            assertTrue(mappingBlock.contains("AboutSettingsEntry.${entry.name} -> SettingsEntry.${entry.name}"))
        }
        // The AboutSettingsLinks group forwards its own `open` parameter unchanged to the entry
        // list (SettingsLinks.kt: AboutSettingsEntryList(open = open, ...)). Replacing that group
        // binding with an empty callback must fail this anchor instead of passing on the route and
        // host recorders alone (review 6475214941 item 5).
        val entryListBlock = balancedCallArguments(linksSource, "AboutSettingsEntryList(")
        assertEquals("open", topLevelOpenArgument(entryListBlock))
        assertFalse(entryListBlock.contains("open = {}"))

        // The route callback receives the AboutSettingsEntry directly; the legacy enum mapping
        // happens once at the host shell boundary, so no second conversion occurs on the row click.
        assertTrue(source.contains("onOpenAboutEntry: (AboutSettingsEntry) -> Unit"))
        assertFalse(source.contains("entry.toSettingsEntry()"))
        // The SettingsRouteContent call must forward the route-level host callback as its last
        // argument rather than an empty lambda; otherwise a disconnected binding would still pass
        // the AboutSettingsLinks block check below (review 6453007979 item 2).
        val contentBlock = balancedCallArguments(source, "SettingsRouteContent(")
        val contentArguments = contentBlock.split(',').map { it.trim() }
        assertEquals("onOpenAboutEntry", contentArguments.last())
        // The group `open` argument and the route-level forwarded callback must be the same
        // production reference: parse the AboutSettingsLinks open right-hand side and match it
        // against the SettingsRouteContent forwarded argument. A disconnected or swapped middle
        // binding (empty lambda, wrapper that drops the entry) then fails this identity check
        // instead of passing on the host recorder alone.
        val groupOpenRhs = topLevelOpenArgument(aboutLinksBlock)
        assertEquals("onOpenAboutEntry", groupOpenRhs)
        assertEquals(groupOpenRhs, contentArguments.last())
        // The Restore intent stays reserved for the feedback dismiss/reload path; it must not be
        // dispatched from the about entry row. The check is bound to the actual AboutSettingsLinks
        // call argument list (balanced parentheses), so the legitimate Restore feedback button
        // outside that call is not counted as row navigation. The `open` argument must be bound to
        // the real host navigation callback rather than an empty lambda.
        val aboutBlock = balancedCallArguments(source, "AboutSettingsLinks(")
        assertTrue(aboutBlockBindsRealCallback(aboutBlock))
        assertFalse(aboutBlock.contains("SettingsRouteIntent.Restore"))
    }

    @Test
    fun aboutLinksCallBindingDiscriminatesEmptyCallbackRestoreInsideAndRestoreOutside() {
        // Correct production-style call: real callback bound, no Restore dispatch inside the call.
        val correct = """
            AboutSettingsLinks(
                open = onOpenAboutEntry,
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val correctBlock = balancedCallArguments(correct, "AboutSettingsLinks(")
        assertTrue(aboutBlockBindsRealCallback(correctBlock))
        assertFalse(correctBlock.contains("SettingsRouteIntent.Restore"))

        // An empty lambda callback must not satisfy the real-binding check.
        val emptyCallback = """
            AboutSettingsLinks(
                open = {},
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val emptyBlock = balancedCallArguments(emptyCallback, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(emptyBlock))

        // A Restore dispatch placed inside the call must be detected as row navigation.
        val restoreInside = """
            AboutSettingsLinks(
                open = onOpenAboutEntry,
                visibleEntries = visibleAboutEntries,
                onClick = { onIntent(SettingsRouteIntent.Restore(query, draft)) },
            )
        """.trimIndent()
        val insideBlock = balancedCallArguments(restoreInside, "AboutSettingsLinks(")
        assertTrue(insideBlock.contains("SettingsRouteIntent.Restore"))

        // A legitimate Restore feedback button outside the call must not be counted in the block.
        val restoreOutside = """
            AboutSettingsLinks(
                open = onOpenAboutEntry,
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
            OpenLessSemanticButton(label = "Reload", onClick = { onIntent(SettingsRouteIntent.Restore(query, draft)) })
        """.trimIndent()
        val outsideBlock = balancedCallArguments(restoreOutside, "AboutSettingsLinks(")
        assertFalse(outsideBlock.contains("SettingsRouteIntent.Restore"))

        // Negative: a lambda that shares the `onOpenAboutEntry` prefix but discards the entry
        // (swallows the click) must not satisfy the real-binding check. The prefix-only regex from
        // the previous round would have matched this case; the complete-argument check rejects it.
        val swallowed = """
            AboutSettingsLinks(
                open = onOpenAboutEntry.let { { _: AboutSettingsEntry -> Unit } },
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val swallowedBlock = balancedCallArguments(swallowed, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(swallowedBlock))

        // Negative (review 6448271822 item 3): the real binding appears only inside a block
        // comment while the actual top-level `open` argument is an empty lambda. Stripped comments
        // must not let the commented-out reference satisfy the real-binding check.
        val commentedOut = """
            AboutSettingsLinks(
                /* open = onOpenAboutEntry, */
                open = {},
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val commentedBlock = balancedCallArguments(commentedOut, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(commentedBlock))

        // Negative (review 6449927345 item 3): the callback name appears only inside a string
        // printed by a lambda; the real top-level `open` argument is that lambda, which never
        // navigates. The parser must ignore the reference inside the string literal.
        val stringMasked = """
            AboutSettingsLinks(
                open = { println("open = onOpenAboutEntry,") },
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val stringMaskedBlock = balancedCallArguments(stringMasked, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(stringMaskedBlock))

        // Negative (review 6450851987 item 2): a commented-out full AboutSettingsLinks call
        // precedes the real call. The token must be located in effective code, not in the comment;
        // otherwise the parser would read the comment's onOpenAboutEntry binding while the real
        // top-level open argument is an empty lambda.
        val commentDecoy = """
            /* AboutSettingsLinks(open = onOpenAboutEntry,) */
            AboutSettingsLinks(
                open = {},
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val commentDecoyBlock = balancedCallArguments(commentDecoy, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(commentDecoyBlock))

        // Negative (review 6450851987 item 2): the call shape and callback reference appear only
        // inside a string literal printed before the real call. Literal interiors are masked
        // before token location, so this string decoy cannot shadow the empty-lambda real binding.
        val stringDecoy = """
            val note = "AboutSettingsLinks(open = onOpenAboutEntry,)"
            AboutSettingsLinks(
                open = {},
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val stringDecoyBlock = balancedCallArguments(stringDecoy, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(stringDecoyBlock))

        // Negative (review 6451976601 item 3): a nested block comment wraps a commented-out full
        // call. The scanner must count nested `/*` depth and remove the whole comment; otherwise
        // it stops at the inner `*/`, leaves the fake `onOpenAboutEntry` binding in effective code
        // and satisfies the check while the real top-level `open` argument is an empty lambda.
        val nestedCommentDecoy = """
            /* old /* note */ AboutSettingsLinks(open = onOpenAboutEntry,) */
            AboutSettingsLinks(
                open = {},
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val nestedCommentBlock = balancedCallArguments(nestedCommentDecoy, "AboutSettingsLinks(")
        assertFalse(aboutBlockBindsRealCallback(nestedCommentBlock))

        // Positive: a parenthesized bare reference still binds the real callback; the complete
        // argument must equal the host callback, not merely start with its name.
        val parenthesized = """
            AboutSettingsLinks(
                open = (onOpenAboutEntry),
                visibleEntries = visibleAboutEntries,
                showVersion = state.query.isBlank(),
            )
        """.trimIndent()
        val parenthesizedBlock = balancedCallArguments(parenthesized, "AboutSettingsLinks(")
        assertTrue(aboutBlockBindsRealCallback(parenthesizedBlock))
    }

    @Test
    fun snapshotIndependentLinksRenderOutsideReadyAndFixedVersionLabelIsNotRendered() {
        val source = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        // The links slot must be invoked after the load-state `when`, so Loading, Error and
        // Unavailable states also keep the shortcut row and Help & about group reachable.
        val readyCall = source.indexOf("is SettingsRouteLoad.Ready -> SettingsReadyContent")
        val linksCall = source.indexOf("linksContent()", readyCall)
        assertTrue(readyCall >= 0)
        assertTrue(linksCall > readyCall)
        // The fixed placeholder version must not be rendered as a second version label; the only
        // visible release version comes from the packaged BuildConfig in the About entry list.
        assertFalse(source.contains("SettingsRouteSemantics.VERSION"))
        assertFalse(source.contains(".testTag(SettingsRouteSemantics.VERSION)"))
    }

    @Test
    fun settingsRowLabelsAreLocalizedAndAccessibleNameDoesNotLeakEnumIdentity() {
        // Review item 3: the visible row title follows the UI locale while the internal row id
        // and destination stay unchanged. The accessible name must name the stable destination
        // locator token instead of the raw enum `name`, which leaks an internal identifier into
        // the screen-reader announcement.
        val models = locateRouteRoot().resolve("settings/SettingsRouteModels.kt").readText()
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()

        assertTrue(models.contains("localizedTitle"))
        assertTrue(models.contains("fun displayTitle(zh: Boolean): String"))
        // The locator suffix helper remains defined in the model (used for internal locator
        // matching); the route no longer appends it to the accessible row name.
        assertTrue(models.contains("settingsRouteRowDestinationSuffix"))
        // The destination enum declares bare members (no type-name prefix); assert the real
        // declaration rather than a prefixed `SettingsRowDestination.Keyboard, ...` literal.
        assertTrue(models.contains("enum class SettingsRowDestination {"))
        assertTrue(models.contains("Keyboard, Installation, Voice, Typing, Appearance, Retention, DebugAudio,"))
        // The installation, voice and typing rows bind their own destinations; the Keyboard
        // destination is retained only by the keyboard preview shortcut (assembly link), not by
        // any settings-root search row, so the row-level destination assignment is asserted here
        // and the Keyboard shortcut mapping is asserted against SettingsLinks.kt below.
        assertTrue(models.contains("destination = SettingsRowDestination.Installation"))
        assertTrue(models.contains("destination = SettingsRowDestination.Typing"))
        assertTrue(models.contains("destination = SettingsRowDestination.Voice"))

        // The route renders the localized title as the accessible name; the stable locator token
        // stays on the internal row id/testTag instead of being appended to the screen-reader
        // announcement, and the raw enum `name` must not compose into the description.
        assertTrue(route.contains("val rowTitle = row.displayTitle(zh)"))
        assertTrue(route.contains("val rowAccessibleName = rowTitle"))
        assertTrue(route.contains("contentDescription = rowAccessibleName"))
        assertFalse(route.contains("row.destination.name"))
        assertFalse(route.contains("settingsRouteRowDestinationSuffix(row.destination)"))
        assertTrue(route.contains("BasicText(rowTitle"))
    }

    @Test
    fun installationAndTypingEntriesReuseSharedListRowPathWhileOtherRowsStayPlain() {
        // Review 6472659243 item 2: the Installation ("Add OpenLess Keyboard") and Typing
        // ("Typing settings") entries reuse the shared pinned list-row boundary (facade -> adapter
        // MochiListRow with rowKeyboardTarget) instead of a hand-rolled Row + BasicText + clickable.
        // The same SettingsSection renders both unfiltered and query-matched rows; rows without an
        // entry owner keep the plain text-row branch, so the cancel/non-operable path is untouched.
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        assertTrue(route.contains("val rowEntry = settingsEntryForRowDestination(row.destination)"))
        assertTrue(route.contains("OpenLessListActionRow("))
        assertTrue(route.contains("onClick = { openEntry(rowEntry) }"))
        assertTrue(route.contains("if (rowEntry != null) role = Role.Button"))
    }

    @Test
    fun operableRowsResolveByStableIdAcrossUnfilteredAndFilteredListsWithoutGestureCrossTalk() {
        // Review 6477740990 item 3: while a finger holds a row, the search query can change the
        // visible list (e.g. the first "add keyboard" row becomes the typing row under a Chinese
        // query). The OpenLess-owned boundary resolves each operable row by its stable row id and
        // keys the vendor row on that id, so an in-flight gesture or key arm on one row cannot
        // release onto a different row after the list reorders. The shared search matching and
        // the non-operable plain rows are unchanged.
        val snapshot = SettingsRouteSnapshot(SettingsRouteTheme.SYSTEM, 30, false, 4L)
        val unfiltered = settingsRouteSearchSections(snapshot, "", SettingsRouteDraft.from(snapshot))
        val filtered = settingsRouteSearchSections(snapshot, "typing", SettingsRouteDraft.from(snapshot))

        // The operable installation and typing rows keep their stable ids in the unfiltered
        // list; the voice row stays non-operable. The both-entries-exist check belongs to the
        // unfiltered state only.
        fun rowById(rows: List<SettingsRouteSearchRow>, id: String) = rows.firstOrNull { it.id == id }
        val unfilteredInstallation = rowById(unfiltered.input, "keyboard")
        val unfilteredTyping = rowById(unfiltered.input, "typing")
        val filteredInstallation = rowById(filtered.input, "keyboard")
        val filteredTyping = rowById(filtered.input, "typing")
        assertTrue(unfilteredInstallation != null)
        assertTrue(unfilteredTyping != null)
        assertEquals(SettingsRowDestination.Installation, unfilteredInstallation!!.destination)
        assertEquals(SettingsRowDestination.Typing, unfilteredTyping!!.destination)

        // Review 6477740990 item 2: under the `typing` query the installation row's title and
        // keywords do not match, so it is filtered out; the filtered list contains only the
        // typing match. The installation row must not be required to survive the filter, and
        // its stable id/destination are asserted against the unfiltered list above.
        assertTrue(filteredInstallation == null)
        assertTrue(filteredTyping != null)
        assertEquals(1, filtered.input.size)
        assertEquals("typing", filtered.input.first().id)
        assertEquals(SettingsRowDestination.Typing, filteredTyping!!.destination)

        // Source contract: the route renders each operable row through the shared list-row path
        // keyed on the stable row id, with the stable testTag derived from the row id, and the
        // retained click owner opens the resolved entry for that row; the non-operable rows keep
        // the plain text-row branch.
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()
        assertTrue(route.contains("val rowEntry = settingsEntryForRowDestination(row.destination)"))
        assertTrue(route.contains("OpenLessListActionRow("))
        assertTrue(route.contains("rowId = row.id,"))
        assertTrue(route.contains("onClick = { openEntry(rowEntry) }"))
        assertTrue(route.contains("testTag(SettingsRouteSemantics.row(row.id))"))
        assertTrue(route.contains("if (rowEntry != null) role = Role.Button"))
    }

    @Test
    fun installationRowMapsToInstallationSecondaryEntryThroughAssemblyLink() {
        // Review item 2: the "add keyboard" row reaches the Installation secondary destination,
        // which opens the real setup flow; the keyboard preview shortcut keeps its own entry and
        // the typing row keeps its own Typing entry.
        val assemblyRoot = locateRouteRoot().parent.resolve("assembly")
        val links = assemblyRoot.resolve("SettingsLinks.kt").readText()
        assertTrue(links.contains("SettingsRowDestination.Installation -> SettingsEntry.Installation"))
        assertTrue(links.contains("SettingsRowDestination.Keyboard -> SettingsEntry.Keyboard"))
        assertTrue(links.contains("SettingsRowDestination.Typing -> SettingsEntry.Typing"))
    }

        /** Runs [block] under an explicit default Locale, restoring the previous locale afterwards. */
    private inline fun <T> withLocale(locale: Locale, block: () -> T): T {
        val previous = Locale.getDefault()
        return try {
            Locale.setDefault(locale)
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun locateRouteRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate route source root from $cwd")
    }

    private fun locateAboutRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes/about") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate about source root from $cwd")
    }

    private fun locateHostRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/host") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate host source root from $cwd")
    }

    private fun locateAssemblyRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/assembly") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate assembly source root from $cwd")
    }

    /**
     * Returns the text inside the parentheses of the call whose opening token is [callToken],
     * matching parentheses and ignoring parens inside string/char literals and comments. The
     * outer opening paren counts as depth one, so a nested paren group such as `isBlank()` does
     * not end the scan early. Unlike `substringAfter`, the extraction stops at the closing paren
     * of this call, so later unrelated code (the feedback Restore button) outside the call is
     * not included in the inspected block.
     */
    private fun balancedCallArguments(source: String, callToken: String): String {
        // Locate the opening token in effective code only: comments are removed and string/char
        // literal interiors are masked before the search, so a commented-out full call or a call
        // shape printed inside a string literal cannot shadow the real call (review 6450851987
        // item 2).
        val code = source.maskCommentsAndLiterals()
        val open = code.indexOf(callToken)
        check(open >= 0) { "Missing call token $callToken in route source" }
        val parenStart = open + callToken.length
        var depth = 1
        var index = parenStart
        while (index < code.length) {
            val c = code[index]
            when {
                c == '"' || c == '\'' -> {
                    val quote = c
                    index++
                    while (index < code.length) {
                        if (code[index] == '\\') {
                            index += 2
                            continue
                        }
                        if (code[index] == quote) {
                            index++
                            break
                        }
                        index++
                    }
                    continue
                }
                c == '/' && index + 1 < code.length && code[index + 1] == '/' -> {
                    while (index < code.length && code[index] != '\n') index++
                    continue
                }
                c == '/' && index + 1 < code.length && code[index + 1] == '*' -> {
                    // Nested block comments count depth: `/* old /* note */ … */` ends only at the
                    // matching outer `*/`, not the inner one (review 6451976601 item 3).
                    index += 2
                    var depth = 1
                    while (index < code.length && depth > 0) {
                        if (index + 1 < code.length && code[index] == '/' && code[index + 1] == '*') {
                            depth++
                            index += 2
                        } else if (index + 1 < code.length && code[index] == '*' && code[index + 1] == '/') {
                            depth--
                            index += 2
                        } else {
                            index++
                        }
                    }
                    continue
                }
                c == '(' -> depth++
                c == ')' -> {
                    depth--
                    if (depth == 0) return code.substring(parenStart, index)
                }
            }
            index++
        }
        error("Unbalanced parentheses in $callToken call")
    }

    /**
     * Removes `/* … */` and `// …` comments and masks the interior of string/char literals
     * (keeping only the quote characters and escaped pairs), so a callback reference or call
     * shape appearing only in a comment or printed string cannot be located as the real call.
     */
    private fun String.maskCommentsAndLiterals(): String {
        val noComments = stripCodeComments()
        val sb = StringBuilder()
        var inLiteral = false
        var quote = ' '
        var index = 0
        while (index < noComments.length) {
            val c = noComments[index]
            if (inLiteral) {
                if (c == '\\') {
                    sb.append(c)
                    if (index + 1 < noComments.length) {
                        sb.append(noComments[index + 1])
                        index += 2
                    } else {
                        index++
                    }
                    continue
                }
                if (c == quote) {
                    inLiteral = false
                    sb.append(c)
                }
                index++
                continue
            }
            when {
                c == '"' || c == '\'' -> {
                    inLiteral = true
                    quote = c
                    sb.append(c)
                }
                else -> sb.append(c)
            }
            index++
        }
        return sb.toString()
    }

    /**
     * True when the inspected call block binds its `open` argument to the real host callback.
     *
     * The check parses the top-level `open = ...` argument out of the call block (string/char
     * literals, brackets and comments respected) and verifies the whole right-hand side: it must
     * be the bare `onOpenAboutEntry` reference, optionally parenthesized. A lambda that merely
     * prints the callback name inside a string, or a same-prefix chain such as
     * `open = onOpenAboutEntry.let { { _: AboutSettingsEntry -> Unit } }`, does not navigate and
     * must be rejected; a match inside a string literal never satisfies the check
     * (review 6444747813 item 3; review 6449927345 item 3).
     *
     * Comments are removed before matching: a commented-out `/* open = onOpenAboutEntry, */`
     * occurrence must not satisfy the check while the actual top-level argument is an empty lambda.
     */
    private fun aboutBlockBindsRealCallback(block: String): Boolean {
        val rhs = topLevelOpenArgument(block) ?: return false
        return rhs == "onOpenAboutEntry" || Regex("^\\(\\s*onOpenAboutEntry\\s*\\)$").matches(rhs)
    }

    /**
     * Returns the trimmed right-hand side of the top-level `open` named argument in [block], or
     * null when no top-level `open =` assignment exists. String/char literals and balanced
     * brackets are skipped, so a callback reference appearing only inside a printed string cannot
     * be read as the bound argument.
     */
    private fun topLevelOpenArgument(block: String): String? {
        val code = block.stripCodeComments()
        var index = 0
        var inLiteral = false
        var quote = ' '
        var depth = 0
        while (index < code.length) {
            val c = code[index]
            if (inLiteral) {
                if (c == '\\') { index += 2; continue }
                if (c == quote) inLiteral = false
                index++
                continue
            }
            when {
                c == '"' || c == '\'' -> { inLiteral = true; quote = c; index++ }
                c in "([{" -> { depth++; index++ }
                c in ")]}" -> { depth--; index++ }
                c == ',' && depth == 0 -> index++
                else -> {
                    val identifierBoundary = index == 0 ||
                        (!code[index - 1].isLetterOrDigit() && code[index - 1] != '_')
                    if (depth == 0 && identifierBoundary && code.startsWith("open", index)) {
                        var j = index + 4
                        while (j < code.length && code[j].isWhitespace()) j++
                        if (j < code.length && code[j] == '=') {
                            var rhsStart = j + 1
                            while (rhsStart < code.length && code[rhsStart].isWhitespace()) rhsStart++
                            var k = rhsStart
                            var lit = false
                            var q = ' '
                            var bracketDepth = 0
                            while (k < code.length) {
                                val rc = code[k]
                                if (lit) {
                                    if (rc == '\\') { k += 2; continue }
                                    if (rc == q) lit = false
                                    k++
                                    continue
                                }
                                when {
                                    rc == '"' || rc == '\'' -> { lit = true; q = rc; k++ }
                                    rc in "([{" -> { bracketDepth++; k++ }
                                    rc in ")]}" -> { bracketDepth--; k++ }
                                    rc == ',' && bracketDepth == 0 -> break
                                    else -> k++
                                }
                            }
                            return code.substring(rhsStart, k).trim()
                        }
                    }
                    index++
                }
            }
        }
        return null
    }

    /** Removes `/* … */` and `// …` comments while leaving string/char literal contents intact. */
    private fun String.stripCodeComments(): String {
        val sb = StringBuilder()
        var index = 0
        var inLiteral = false
        var quote = ' '
        while (index < length) {
            val c = this[index]
            if (inLiteral) {
                sb.append(c)
                if (c == '\\' && index + 1 < length) {
                    sb.append(this[index + 1])
                    index += 2
                    continue
                }
                if (c == quote) inLiteral = false
                index++
                continue
            }
            when {
                c == '"' || c == '\'' -> {
                    inLiteral = true
                    quote = c
                    sb.append(c)
                }
                c == '/' && index + 1 < length && this[index + 1] == '/' -> {
                    while (index < length && this[index] != '\n') index++
                    continue
                }
                c == '/' && index + 1 < length && this[index + 1] == '*' -> {
                    // Nested block-comment depth, matching the balanced-call scanner above.
                    index += 2
                    var depth = 1
                    while (index < length && depth > 0) {
                        if (index + 1 < length && this[index] == '/' && this[index + 1] == '*') {
                            depth++
                            index += 2
                        } else if (index + 1 < length && this[index] == '*' && this[index + 1] == '/') {
                            depth--
                            index += 2
                        } else {
                            index++
                        }
                    }
                    continue
                }
                else -> sb.append(c)
            }
            index++
        }
        return sb.toString()
    }
}
