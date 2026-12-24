package com.openless.app.mainui.compose.routes.settings

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
}
