package com.openless.app.mainui.compose.routes.about

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.openless.app.mainui.screens.MainUiCopy
import com.openless.app.mainui.compose.assembly.SettingsEntry
import com.openless.app.mainui.compose.assembly.LicenseSource
import com.openless.app.mainui.compose.assembly.hasPackagedLicenseSource
import com.openless.app.mainui.compose.assembly.licenseSource
import kotlinx.coroutines.CancellationException

/**
 * Static contract for the Issue #74 Help & about destinations: typed entry keys,
 * non-empty version/privacy/license content, and the Compose boundary rules.
 */
class AboutSettingsContractTest {

    @Test
    fun entriesExposeStableRouteKeysAndResolveBackToThemselves() {
        assertEquals(4, AboutSettingsEntry.entries.size)
        val keys = AboutSettingsEntry.entries.map { it.routeKey }
        assertEquals(setOf("help", "release-notes", "privacy", "licenses"), keys.toSet())
        AboutSettingsEntry.entries.forEach { entry ->
            assertEquals(entry, AboutSettingsEntry.fromRouteKey(entry.routeKey))
            assertEquals(entry, AboutSettingsEntry.fromRouteKey(entry.routeKey.uppercase()))
        }
        assertEquals(null, AboutSettingsEntry.fromRouteKey("feedback"))
        assertEquals(null, AboutSettingsEntry.fromRouteKey(""))
    }

    @Test
    fun helpTopicsCarryNonEmptyTitlesAndBodiesInWireframeOrder() {
        val topics = HelpTopic.topics
        assertEquals(3, topics.size)
        assertEquals(listOf("keyboard", "style-and-translation", "history-and-dictionary"), topics.map { it.id })
        topics.forEach { topic ->
            // Both localized variants are stored non-blank per card so the visible title/body and the
            // semantics description resolve to non-empty copy under either UI language (review 6442881541 item 1).
            assertTrue(topic.titleZh.isNotBlank())
            assertTrue(topic.titleEn.isNotBlank())
            assertTrue(topic.bodyZh.isNotBlank())
            assertTrue(topic.bodyEn.isNotBlank())
            assertTrue(topic.title.isNotBlank())
            assertTrue(topic.body.isNotBlank())
        }
    }

    @Test
    fun licenseAndPrivacyGeneratedHeadingsAndFailureCopyAreLocalizedWithoutInternalTerms() {
        val models = locateAboutRoot().resolve("AboutSettingsModels.kt").readText()
        val screen = locateAboutRoot().resolve("AboutSettingsScreen.kt").readText()

        // Every resolver message and the Ready generated heading go through MainUiCopy zh/en; the
        // internal build seam name must not appear as a visible English-only copy (review item 2).
        assertTrue(models.contains("MainUiCopy().text("))
        assertTrue(models.contains("val licenseLabel = MainUiCopy().text(\"许可\", \"License\")"))
        assertTrue(models.contains("val policyLabel = MainUiCopy().text(\"隐私政策\", \"Privacy policy\")"))
        // The privacy loading notice on the screen uses the localized AboutCopy holder.
        assertTrue(screen.contains("val loadingPrivacy: String"))
        assertTrue(screen.contains("AboutCopy.loadingPrivacy"))
        // License clauses and third-party names are original, not translated: only labels localize.
        assertTrue(models.contains("\$body"))
    }

    @Test
    fun licenseAttributionsPublishNonEmptyAcknowledgmentsAndLibraries() {
        val attributions = LicenseAttributions.current
        assertTrue(attributions.allNonEmpty)
        attributions.acknowledgments.forEach { item ->
            assertTrue(item.name.isNotBlank())
            assertTrue(item.license.isNotBlank())
        }
        attributions.libraries.forEach { name -> assertTrue(name.isNotBlank()) }
    }

    @Test
    fun declaredLibraryRowsKeepVerifiedIdentifierAndOthersStayAttributionOnly() {
        val attributions = LicenseAttributions.current
        // Library attribution rows keep the undeclared marker unless the packaged NOTICE/LICENSE
        // notice verifies an identifier; acknowledgments keep the packaged-declared license
        // identifier (review 6444747813 item 2; review 6448271822 item 2).
        attributions.acknowledgments.forEach { item ->
            assertNotEquals(UNDECLARED_LICENSE_TYPE, item.license)
        }
        val libraryDetails = attributions.details.filter { detail ->
            attributions.libraries.any { it == detail.name }
        }
        assertEquals(attributions.libraries.size, libraryDetails.size)
        // Independent expectations rather than values read back from the implementation map:
        // MaterialKolor material-color-utilities declares MIT (NOTICE.txt:17 cites
        // LICENSE-MaterialKolor.txt, whose first line is the MIT License header); every other
        // library row stays attribution-only with the undeclared marker (review 6449927345 item 1).
        val kolor = libraryDetails.firstOrNull { it.name == "MaterialKolor" }
        assertNotNull(kolor)
        assertEquals("MIT", kolor!!.license)
        libraryDetails.filter { it.name != "MaterialKolor" }.forEach { detail ->
            assertEquals(UNDECLARED_LICENSE_TYPE, detail.license)
            assertFalse(detail.license.equals("Open source notice", ignoreCase = true))
        }
    }

    @Test
    fun readyDetailRendersLicenseFieldOnlyForDeclaredIdentifierAndLocalizedNoticeOtherwise() {
        val attributions = LicenseAttributions.current
        val packagedSource: (LicenseDetail) -> Boolean = { true }

        // A recorded acknowledgment with a declared identifier renders the "License:" label.
        val declared = attributions.acknowledgments.first()
        val declaredDetail = attributions.details.first { it.name == declared.name }
        val declaredReady = LicenseDetailLoad.resolve(
            declaredDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "Declared body for ${declared.name}." },
            packagedSource,
        )
        assertTrue(declaredReady is LicenseDetailLoad.Ready)
        val declaredText = (declaredReady as LicenseDetailLoad.Ready).text
        assertTrue(declaredText.contains(declared.license))
        assertTrue(declaredText.contains(MainUiCopy().text("许可", "License")))

        // A library row whose packaged notice declares MIT renders the same localized license
        // label with its verified identifier; the MIT identifier comes from NOTICE.txt:17 and
        // LICENSE-MaterialKolor.txt:1, not from the attribution-only marker branch. The Ready
        // label resolves through the same MainUiCopy zh/en copy as the acknowledgment case.
        val kolorDetail = attributions.details.first { it.name == "MaterialKolor" }
        assertEquals("MIT", kolorDetail.license)
        val kolorReady = LicenseDetailLoad.resolve(
            kolorDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "MaterialKolor packaged notice body." },
            packagedSource,
        )
        assertTrue(kolorReady is LicenseDetailLoad.Ready)
        val kolorText = (kolorReady as LicenseDetailLoad.Ready).text
        assertTrue(kolorText.contains("MIT"))
        assertTrue(kolorText.contains(MainUiCopy().text("许可", "License")))

        // An undeclared-type library row must not insert the marker as a license field; the Ready
        // body shows the localized attribution notice instead.
        val libraryName = attributions.libraries.first()
        val libraryDetail = attributions.details.first { it.name == libraryName }
        assertEquals(UNDECLARED_LICENSE_TYPE, libraryDetail.license)
        val libraryReady = LicenseDetailLoad.resolve(
            libraryDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "Library notice body for $libraryName." },
            packagedSource,
        )
        assertTrue(libraryReady is LicenseDetailLoad.Ready)
        val libraryText = (libraryReady as LicenseDetailLoad.Ready).text
        assertFalse(libraryText.contains(UNDECLARED_LICENSE_TYPE))
        assertFalse(libraryText.contains("Open source notice"))
        assertTrue(libraryText.contains(MainUiCopy().text("归属说明", "Acknowledgments")))

        // Read failures: a blank/unreadable packaged body reaches a retryable Failed state for a
        // declared row as well; a recorded row without a shipped packaged source stays non-retryable.
        val kolorBlank = LicenseDetailLoad.resolve(
            kolorDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "   " },
            packagedSource,
        )
        assertTrue(kolorBlank is LicenseDetailLoad.Failed)
        assertTrue((kolorBlank as LicenseDetailLoad.Failed).retryable)
        val blank = LicenseDetailLoad.resolve(
            declaredDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { null },
            packagedSource,
        )
        assertTrue(blank is LicenseDetailLoad.Failed)
        val noSource = LicenseDetailLoad.resolve(
            libraryDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "ignored" },
        ) { false }
        assertTrue(noSource is LicenseDetailLoad.Failed)
        assertFalse((noSource as LicenseDetailLoad.Failed).retryable)
    }

    @Test
    fun licenseDetailResolverReachesReadyOnlyWhenPackagedBodyIsReadAndRetryableFailureOtherwise() {
        val attributions = LicenseAttributions.current
        val recorded = attributions.details.first()
        val body = "Recorded license body for ${recorded.name}."
        val packagedSource: (LicenseDetail) -> Boolean = { true }
        val ready = LicenseDetailLoad.resolve(
            recorded,
            attributions,
            LicenseDetailLoad.LicenseTextReader { body },
            packagedSource,
        )
        assertTrue(ready is LicenseDetailLoad.Ready)
        assertTrue((ready as LicenseDetailLoad.Ready).text.isNotBlank())
        assertTrue(ready.text.contains(body))

        // A missing or blank packaged resource must not reach Ready; the resolver reports Failed.
        val blank = LicenseDetailLoad.resolve(
            recorded,
            attributions,
            LicenseDetailLoad.LicenseTextReader { null },
            packagedSource,
        )
        assertTrue(blank is LicenseDetailLoad.Failed)
        assertTrue((blank as LicenseDetailLoad.Failed).message.isNotBlank())

        // A recorded attribution without a shipped packaged source seam reports a non-retryable
        // unavailable failure; retry cannot recover an absent notice source.
        val noSource = LicenseDetailLoad.resolve(
            recorded,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "ignored" },
        ) { false }
        assertTrue(noSource is LicenseDetailLoad.Failed)
        assertFalse((noSource as LicenseDetailLoad.Failed).retryable)

        val unknown = LicenseDetail("not-recorded-component", "Unknown notice")
        val failed = LicenseDetailLoad.resolve(
            unknown,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "ignored" },
            packagedSource,
        )
        assertTrue(failed is LicenseDetailLoad.Failed)
        assertTrue((failed as LicenseDetailLoad.Failed).message.isNotBlank())
    }

    @Test
    fun privacyPolicyResolverReachesReadyOnlyOnPackagedBodyAndFailsOnMissingOrBlankWithoutAttributionGate() {
        val policyBody = "Packaged privacy policy body."
        val ready = LicenseDetailLoad.resolvePrivacy(LicenseDetailLoad.LicenseTextReader { policyBody })
        assertTrue(ready is LicenseDetailLoad.Ready)
        assertTrue((ready as LicenseDetailLoad.Ready).text.contains(policyBody))

        val missing = LicenseDetailLoad.resolvePrivacy(LicenseDetailLoad.LicenseTextReader { null })
        assertTrue(missing is LicenseDetailLoad.Failed)
        assertTrue((missing as LicenseDetailLoad.Failed).message.isNotBlank())

        val blank = LicenseDetailLoad.resolvePrivacy(LicenseDetailLoad.LicenseTextReader { "   " })
        assertTrue(blank is LicenseDetailLoad.Failed)
        assertTrue((blank as LicenseDetailLoad.Failed).message.isNotBlank())
    }

    @Test
    fun unresolvedVersionDistinguishesMissingVersionFromARealReleaseString() {
        val version = AboutVersionInfo.unresolved()
        val expectedLabel = MainUiCopy().text("版本不可用", "Version unavailable")
        assertEquals(expectedLabel, version.versionLabel)
        assertTrue(version.source.isNotBlank())
        assertNotNull(version.source)
        assertFalse(version.versionLabel.isBlank())
    }

    @Test
    fun blankVersionFallsBackToLocalizedLabelWhileRealReleaseKeptRawOnRootAndReleaseNotes() {
        // The blank-version fallback resolves through MainUiCopy for the active locale instead of a
        // fixed English string; the root entry list and the release notes page share the same
        // versionLabel field, so the localized notice appears on both destinations. A real release
        // string keeps its raw value verbatim, including internal spaces.
        val models = locateAboutRoot().resolve("AboutSettingsModels.kt").readText()
        val screen = locateAboutRoot().resolve("AboutSettingsScreen.kt").readText()
        assertTrue(models.contains("fun unavailableLabel(): String"))
        assertTrue(models.contains("MainUiCopy().text(\"版本不可用\", \"Version unavailable\")"))
        assertTrue(models.contains("internal fun fromRawVersionName(raw: String?): AboutVersionInfo"))
        // The seam is an expression-body function: the blank/real-release branch follows `= if (…)`
        // rather than a block-body `return if (…)`; the test verifies the delegation and parsing
        // behavior instead of matching a source shape the production code does not use.
        assertTrue(models.contains("if (raw.isNullOrBlank()) unresolved() else AboutVersionInfo("))
        assertTrue(screen.contains("version.versionLabel"))

        val expectedLabel = MainUiCopy().text("版本不可用", "Version unavailable")
        val unresolved = AboutVersionInfo.unresolved()
        assertEquals(expectedLabel, unresolved.versionLabel)
        assertEquals(AboutVersionInfo.VERSION_SOURCE_GRADLE_VERSION_NAME, unresolved.source)

        // Null, empty and whitespace-only packaged versionName normalize to the localized fallback;
        // a normal release label is retained unchanged rather than trimmed or replaced.
        listOf(null, "", "   ").forEach { raw ->
            val info = AboutVersionInfo.fromRawVersionName(raw)
            assertEquals(expectedLabel, info.versionLabel)
            assertEquals(AboutVersionInfo.VERSION_SOURCE_GRADLE_VERSION_NAME, info.source)
        }
        val realRelease = AboutVersionInfo.fromRawVersionName("2.0.3-Beta.4")
        assertEquals("2.0.3-Beta.4", realRelease.versionLabel)
        assertNotEquals(expectedLabel, realRelease.versionLabel)
        val spacedRelease = AboutVersionInfo.fromRawVersionName("2.0.3 Beta.4")
        assertEquals("2.0.3 Beta.4", spacedRelease.versionLabel)
    }

    @Test
    fun fromBuildConfigNormalizesEmptyWhitespaceVersionNameToUnresolvedAndKeepsRealRelease() {
        // The factory owns the blank-version normalization: an empty or whitespace-only packaged
        // versionName must resolve to the localized unresolved fallback rather than throwing the
        // non-blank `require` at assembly time, while a real release string keeps its label. The
        // BuildConfig value itself is generated at build time, so this contract checks the factory's
        // normalization branch against the unresolved fallback and the non-blank factory rule.
        val models = locateAboutRoot().resolve("AboutSettingsModels.kt").readText()

        // The BuildConfig factory only delegates to the shared normalization seam; the
        // `raw.isNullOrBlank()` branch lives in `fromRawVersionName`, not in the factory entry
        // point, so the factory block is checked for delegation and the seam block for the branch.
        val factoryStart = models.indexOf("fun fromBuildConfig(): AboutVersionInfo")
        assertTrue(factoryStart >= 0)
        val factoryBlock = models.substring(factoryStart, models.indexOf("}", factoryStart) + 1)
        assertTrue(factoryBlock.contains("fromRawVersionName(com.openless.app.BuildConfig.VERSION_NAME)"))

        val seamStart = models.indexOf("internal fun fromRawVersionName(raw: String?): AboutVersionInfo")
        assertTrue(seamStart >= 0)
        val seamEnd = models.indexOf("fun fromBuildConfig", seamStart)
        assertTrue(seamEnd > seamStart)
        val seamBlock = models.substring(seamStart, seamEnd)
        assertTrue(seamBlock.contains("if (raw.isNullOrBlank()) unresolved() else AboutVersionInfo("))

        // The unresolved fallback remains a valid, non-blank, localized label; a real non-blank
        // release string constructs a populated label instead of replacing it with the fallback.
        val fallback = AboutVersionInfo.unresolved()
        assertEquals(MainUiCopy().text("版本不可用", "Version unavailable"), fallback.versionLabel)
        assertEquals(AboutVersionInfo.VERSION_SOURCE_GRADLE_VERSION_NAME, fallback.source)
        val realRelease = AboutVersionInfo(versionLabel = "2.0.3-Beta.4", source = fallback.source)
        assertEquals("2.0.3-Beta.4", realRelease.versionLabel)
        assertNotEquals(fallback.versionLabel, realRelease.versionLabel)

        // The root entry list (SettingsLinks) and the secondary Help/About page (SecondarySettings)
        // both bind the same factory, so the blank-version fallback applies consistently to root and
        // child destinations instead of diverging between them.
        val links = locateAssemblyRoot().resolve("SettingsLinks.kt").readText()
        val secondary = locateAssemblyRoot().resolve("SecondarySettings.kt").readText()
        assertTrue(links.contains("AboutVersionInfo.fromBuildConfig()"))
        assertTrue(secondary.contains("AboutVersionInfo.fromBuildConfig()"))
    }

    @Test
    fun sourceFilesKeepFeatureLayerFreeOfDirectMochiImportsAndNetworkCalls() {
        val root = locateAboutRoot()
        val models = root.resolve("AboutSettingsModels.kt").readText()
        val screen = root.resolve("AboutSettingsScreen.kt").readText()

        listOf(models, screen).forEach { source ->
            assertFalse(source.contains("import ui.feice.mochi"))
            assertFalse(source.contains("http://"))
            assertFalse(source.contains("https://"))
            assertFalse(source.contains("HttpURLConnection"))
            assertFalse(source.contains("Socket("))
        }
        // Version source must cite the packaged versionName; the debug BuildInfo marker
        // must not be promoted to a release version label (comment mentions do not count).
        val modelsCode = models.withoutComments()
        assertTrue(models.contains("VERSION_SOURCE_GRADLE_VERSION_NAME"))
        assertTrue(models.contains("versionName"))
        assertFalse(modelsCode.contains("OpenLessBuildInfo.VERSION"))
    }

    @Test
    fun assemblyWiresEveryAboutEntryAndExposesTheGroupToTheSettingsRoot() {
        val assemblyRoot = locateAssemblyRoot()
        val links = assemblyRoot.resolve("SettingsLinks.kt").readText()
        // Review 6494910473 item 3: multiline source-block assertions must match LF-normalized
        // source so a CRLF checkout does not fail fixed-LF block literals; the function-body
        // constraints themselves are unchanged.
        val secondary = normalizeNewlines(assemblyRoot.resolve("SecondarySettings.kt").readText())
        val frame = assemblyRoot.resolve("AssemblyFrame.kt").readText()
        val shell = assemblyRoot.resolve("../host/ComposeMochiShell.kt").normalize().readText()
        val route = locateRouteRoot().resolve("settings/SettingsRoute.kt").readText()

        assertTrue(links.contains("val aboutLinks: List<SettingsEntry>"))
        AboutSettingsEntry.entries.forEach { entry ->
            assertTrue(links.contains("SettingsEntry.${entry.name}"))
            assertTrue(secondary.contains(entry.name))
        }
        assertTrue(secondary.contains("AboutSettingsPage(entry, close)"))
        // The list ScrollState is hoisted above the detail/list swap so returning from a license
        // detail restores the prior list scroll position instead of rebuilding the list from the
        // top (review 6442881541 item 4); the page-level holder survives the detail dispose.
        val listScrollHolder = secondary.indexOf("val listScroll = rememberScrollState()")
        val shellLevelOpen = secondary.indexOf("ShellLevel(open = selectedLicense != null, push = true,")
        assertTrue(listScrollHolder >= 0)
        assertTrue(shellLevelOpen > listScrollHolder)
        // Every source list screen shares that same hoisted listScroll; the detail pane keeps its
        // own scroll state and must not receive the list holder (review 6453007979 item 3).
        listOf(
            "AboutSettingsEntry.Help -> HelpSettingsScreen",
            "AboutSettingsEntry.ReleaseNotes -> ReleaseNotesSettingsScreen",
            "AboutSettingsEntry.Privacy -> PrivacySettingsScreen",
            "AboutSettingsEntry.Licenses -> LicensesSettingsScreen",
        ).forEach { screenCall ->
            val callStart = secondary.indexOf(screenCall)
            assertTrue(callStart >= 0)
            val parenStart = secondary.indexOf("(", callStart)
            assertTrue(parenStart > callStart)
            // Parse the complete call boundary by matching parentheses instead of taking the
            // first ')', which closes the inner Modifier.fillMaxSize() paren pair before the
            // `scroll = listScroll` argument is reached (review 6455326377 item 2).
            val callBlock = balancedCallBlock(secondary, parenStart)
            assertTrue(callBlock.contains("scroll = listScroll"))
        }
        // Counterexamples: a call without the scroll binding must not match; the balanced parser
        // still closes on the nested Modifier.fillMaxSize() paren pair inside each unbound call.
        listOf(
            "HelpSettingsScreen(Modifier.fillMaxSize())",
            "ReleaseNotesSettingsScreen(\n version = version,\n modifier = Modifier.fillMaxSize(),\n)",
            "PrivacySettingsScreen(modifier = Modifier.fillMaxSize(), licenseLoad = privacyLoad)",
            "LicensesSettingsScreen(attributions = attributions, modifier = Modifier.fillMaxSize())",
        ).forEach { unbound ->
            val block = balancedCallBlock(unbound, unbound.indexOf("("))
            assertFalse(block.contains("scroll = listScroll"))
        }
        val nestedParenPositive = "HelpSettingsScreen(Modifier.fillMaxSize(), scroll = listScroll)"
        assertTrue(
            balancedCallBlock(nestedParenPositive, nestedParenPositive.indexOf("("))
                .contains("scroll = listScroll"),
        )
        val detailBlockStart = secondary.indexOf("val detail = selectedLicense ?: return@ShellLevel")
        val detailChildCall = secondary.indexOf("ChildPage(onBack = ::onDetailBack, popsPage = true)")
        val detailBlock = secondary.substring(detailBlockStart, detailChildCall)
        assertFalse(detailBlock.contains("listScroll"))
        // Detail lifecycle wiring: opening a license commits the selected target; the detail back
        // clears the selection and resets the load state (cancel/commit/return path). The
        // ShellLevel open flag derives from the committed selection, so the retained source
        // subtree and its scroll holder stay alive across the detail open and return.
        assertTrue(secondary.contains("fun openLicense(target: LicenseDetail) {\n        selectedLicense = target\n    }"))
        assertTrue(secondary.contains("fun onDetailBack() {\n        selectedLicense = null\n        licenseLoad = LicenseDetailLoad.Loading\n    }"))
        // Counterexample: a back block that drops the load-state cleanup must not match the
        // retained source, so the normalization above cannot mask a deleted cleanup statement
        // (review 6494910473 item 3).
        assertFalse(secondary.contains("fun onDetailBack() {\n        selectedLicense = null\n    }"))
        // Review 6477740900 item 2: a late retry result must match both the pending target and the
        // generation. Returning to the list invalidates the generation and clears the pending
        // target, so a stale body cannot populate the next detail's shared load before its own
        // effect resumes; the detail title keeps the newly opened target name.
        assertTrue(secondary.contains("if (generation == licenseGeneration && pendingLicenseTarget === target) licenseLoad = result"))
        assertTrue(secondary.contains("licenseGeneration++"))
        assertTrue(secondary.contains("pendingLicenseTarget = null"))
        // Review 6477740900 item 3: packaged reads are bound to the host lifecycle rather than to
        // composition alone. In-flight IO jobs are cancelled and their generations invalidated on
        // ON_STOP/ON_DESTROY; ON_START re-reads only the currently selected target.
        assertTrue(secondary.contains("val lifecycle = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()?.lifecycle"))
        assertTrue(secondary.contains("DisposableEffect(lifecycle)"))
        assertTrue(secondary.contains("Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {"))
        assertTrue(secondary.contains("licenseJob?.cancel()"))
        assertTrue(secondary.contains("privacyJob?.cancel()"))
        assertTrue(secondary.contains("selectedLicense?.let { startLicenseRead(it) }"))
        assertTrue(secondary.contains("if (aboutEntry == AboutSettingsEntry.Privacy) startPrivacyRead()"))
        // The detail destination lives on its own ShellLevel layer above the retained list source:
        // the edge-swipe preview and the commit both return to that list, detail back clears one
        // level only, and the source-layer ChildPage closes the secondary page on a second back.
        // Reduced motion and system back are handled by the same ShellLevel/ShellStage back path;
        // no second edge listener is added (review 6448271822 item 1).
        // The list ChildPage itself sits inside that retained source subtree (review 6450851987 item 1).
        assertTrue(shellLevelOpen >= 0)
        assertTrue(secondary.contains("ChildPage(onBack = close, popsPage = true)"))
        assertTrue(secondary.contains("ChildPage(onBack = ::onDetailBack, popsPage = true)"))
        // The list ChildPage sits inside the retained ShellLevel source subtree, so its toolbar
        // and back registration follow the source foreground LocalFront; the detail ChildPage
        // sits in the destination layer only (review 6450851987 item 1).
        val sourceMarker = secondary.indexOf("source = {")
        val listChild = secondary.indexOf("ChildPage(onBack = close, popsPage = true)")
        val destinationMarker = secondary.indexOf("}) {", sourceMarker)
        val detailChild = secondary.indexOf("ChildPage(onBack = ::onDetailBack, popsPage = true)")
        assertTrue(sourceMarker >= 0 && sourceMarker < listChild)
        assertTrue(listChild < destinationMarker)
        assertTrue(detailChild > destinationMarker)
        // The covered source-layer toolbar row stays composed and measured: while behind the detail
        // layer the row draws no button and exposes no semantics, the spacer still reserves the
        // touch-target height so the list viewport keeps its original height and the retained
        // end-of-list offset is not clamped on return (review 6453007979 item 3).
        // The foreground branch draws the back button; the retained background branch reserves the
        // same touch-target height with the Spacer. While behind the detail layer the source list
        // keeps its viewport height, so the retained end-of-list offset survives preview, cancel,
        // commit and the return to the list (review 6455326377 item 5).
        assertTrue(frame.contains("Row("))
        assertTrue(frame.contains("OpenLessBackButton"))
        assertTrue(frame.contains("Spacer(Modifier.defaultMinSize(minHeight = tokens.spacing.touchTarget))"))
        val elseIndex = frame.indexOf("} else {")
        val spacerIndex = frame.indexOf("Spacer(")
        assertTrue(elseIndex >= 0)
        assertTrue(spacerIndex > elseIndex)
        // Only the retained background `else` branch must stay free of a foreground guard. The
        // frame top legitimately reads `val front = LocalFront.current` (AssemblyFrame.kt:60)
        // before the Row, so the whole prefix before the Spacer must not be inspected; that read
        // belongs to the foreground toolbar setup, not the background branch (review 6461745257
        // item 2). The Spacer must not itself be guarded by another `if (front)`: a second guard
        // would drop the reserved height on the background branch while the source string still
        // matched.
        val backgroundBranch = frame.substring(elseIndex, spacerIndex)
        assertFalse(backgroundBranch.contains("LocalFront.current"))
        assertFalse(backgroundBranch.lastIndexOf("if (front)") > backgroundBranch.lastIndexOf("} else {"))
        // Negative fixture: a background placeholder wrapped in a foreground LocalFront guard must
        // be detected by the branch-scoped check; the current implementation keeps the Spacer in the
        // plain else branch without such a guard.
        val guardedFixture = """
            Row(
                if (front) {
                    OpenLessBackButton {}
                } else {
                    if (LocalFront.current) {
                        Spacer(Modifier.defaultMinSize(minHeight = tokens.spacing.touchTarget))
                    }
                }
            )
        """
        val guardedElse = guardedFixture.indexOf("} else {")
        val guardedSpacer = guardedFixture.indexOf("Spacer(")
        val guardedBranch = guardedFixture.substring(guardedElse, guardedSpacer)
        assertTrue(guardedBranch.contains("LocalFront.current"))
        // The retained source-layer ChildPage (list) and the destination-layer ChildPage (detail)
        // are distinct: the list page keeps its toolbar/spacer height behind the detail layer, while
        // the detail ChildPage owns its own back action and sits above the retained source subtree.
        val listChildPage = secondary.indexOf("ChildPage(onBack = close, popsPage = true)")
        val detailChildPage = secondary.indexOf("ChildPage(onBack = ::onDetailBack, popsPage = true)")
        assertTrue(listChildPage >= 0 && detailChildPage > listChildPage)
        assertTrue(secondary.contains("ShellLevel(open = selectedLicense != null, push = true, source = {"))
        assertTrue(secondary.contains("val detail = selectedLicense ?: return@ShellLevel"))
        // The licenses list renders both the acknowledgment section and the third-party library
        // section, so the end-of-list library rows and their final divider remain part of the
        // retained source list.
        val aboutRoot = locateAboutRoot()
        val licensesScreen = aboutRoot.resolve("AboutSettingsScreen.kt").readText()
        assertTrue(licensesScreen.contains("attributions.acknowledgments.forEachIndexed"))
        assertTrue(licensesScreen.contains("attributions.libraries.forEachIndexed"))
        assertTrue(licensesScreen.contains("index != attributions.libraries.lastIndex"))
        // The single filtered about group lives in the route and opens through the real
        // openSettings callback; the host shell must not render a second unfiltered list.
        assertTrue(route.contains("onOpenAboutEntry"))
        assertFalse(shell.contains("AboutSettingsLinks(openSettings)"))
        // Feedback contact target has no route or real address in the wireframe; it must
        // not be fabricated as an entry here. The existing status Feedback(...) inline call
        // in SecondarySettings is retained and is not a contact route.
        assertFalse(links.contains("Feedback"))
        assertFalse(secondary.contains("SettingsEntry.Feedback"))
    }

    @Test
    fun licenseReadJobIsCancelledOnExitSwitchRetryAndStopAndDedupedOnRestore() {
        val assemblyRoot = locateAssemblyRoot()
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()

        // Review 6480919654: the packaged license read is owned jointly by the current entry and
        // the active lifecycle. A read starts only while the page is foreground; the previous
        // in-flight job is cancelled before a new one launches on switch, retry or the next detail,
        // and the same already-active target is not relaunched on restore.

        // Foreground fence derived from the host lifecycle state.
        assertTrue(secondary.contains("var pageForeground by remember {"))
        assertTrue(secondary.contains(
            "mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true)",
        ))
        assertTrue(secondary.contains("if (!pageForeground) return"))

        // startLicenseRead cancels the prior job before assigning the new one, and skips a second
        // launch when an active job already targets the same detail (ON_START observer + the
        // selectedLicense effect must not each start a read on resume).
        val licenseReadStart = secondary.indexOf("fun startLicenseRead(target: LicenseDetail) {")
        assertTrue(licenseReadStart >= 0)
        val licenseReadBlock = secondary.substring(licenseReadStart, secondary.indexOf("fun startPrivacyRead()"))
        assertTrue(licenseReadBlock.contains("val prior = licenseJob"))
        assertTrue(licenseReadBlock.contains(
            "if (prior != null && prior.isActive && pendingLicenseTarget === target) return",
        ))
        assertTrue(licenseReadBlock.contains("prior?.cancel()"))
        assertTrue(licenseReadBlock.contains("licenseJob = null"))

        // Leaving the detail invalidates and cancels the in-flight job instead of merely bumping the
        // generation, so the cancelled read stops rather than running to finish in the background.
        val effectStart = secondary.indexOf("LaunchedEffect(selectedLicense) {")
        assertTrue(effectStart >= 0)
        val effectBlock = secondary.substring(effectStart, secondary.indexOf("fun openLicense("))
        assertTrue(effectBlock.contains("licenseJob?.cancel()"))
        assertTrue(effectBlock.contains("licenseJob = null"))
        assertTrue(effectBlock.contains("pendingLicenseTarget = null"))

        // ON_STOP/ON_DESTROY clears the foreground fence and cancels both jobs; ON_START restores
        // the fence before re-reading only the currently selected target.
        val stopStart = secondary.indexOf("Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {")
        assertTrue(stopStart >= 0)
        val stopBlock = secondary.substring(stopStart, secondary.indexOf("Lifecycle.Event.ON_START -> {"))
        assertTrue(stopBlock.contains("pageForeground = false"))
        assertTrue(stopBlock.contains("licenseJob?.cancel()"))
        assertTrue(stopBlock.contains("privacyJob?.cancel()"))
        val startStart = secondary.indexOf("Lifecycle.Event.ON_START -> {")
        assertTrue(startStart >= 0)
        val startBlock = secondary.substring(startStart, secondary.indexOf("else -> Unit"))
        assertTrue(startBlock.contains("pageForeground = true"))
        assertTrue(startBlock.contains("selectedLicense?.let { startLicenseRead(it) }"))

        // The privacy read likewise cancels its prior job before relaunching on retry.
        val privacyStart = secondary.indexOf("fun startPrivacyRead() {")
        assertTrue(privacyStart >= 0)
        val privacyBlock = secondary.substring(privacyStart, secondary.indexOf("LaunchedEffect(privacyReader)"))
        assertTrue(privacyBlock.contains("privacyJob?.cancel()"))
        assertTrue(privacyBlock.contains("privacyJob = null"))

        // Positive: the license launch assignment itself stays present; the prior-cancel guard above
        // is what distinguishes this from the overwrite-only pattern.
        assertTrue(secondary.contains("licenseJob = scope.launch {"))

        // Review 6487096840 item 3 / review 6490169077 item 1: the read itself must respond to
        // cancellation, not just the late-result guard. The chunk loop checkpoints this read's own
        // captured IO Job (`readJob`), not the page rememberCoroutineScope: the parent scope stays
        // alive after the sub-task is cancelled, so checking it would let the next chunk read
        // continue. The `use` block still closes the stream on exit; the prior blocking `readText()`
        // call (which cannot observe cancellation mid-read) must not remain. The generation/target
        // guard in the launch block still discards any late body, so a cancelled read cannot
        // overwrite the current detail.
        val readerStart = secondary.indexOf("fun readLicenseBody(target: LicenseDetail, readJob: Job)")
        assertTrue(readerStart >= 0)
        val readerBlock = secondary.substring(readerStart, secondary.indexOf("var privacyLoad by remember"))
        assertTrue(readerBlock.contains("readJob.ensureActive()"))
        assertFalse(readerBlock.contains("scope.ensureActive()"))
        assertTrue(readerBlock.contains("reader.read(buffer)"))
        assertTrue(readerBlock.contains("append(buffer, 0, read)"))
        assertTrue(readerBlock.contains("stream.bufferedReader().use { reader ->"))
        assertFalse(readerBlock.contains("it.readText()"))

        // Each launch captures its own sub-task Job from coroutineContext; the license reader closure
        // receives that Job as the checkpoint argument, and the privacy read does the same.
        val licenseLaunchStart = secondary.indexOf("licenseJob = scope.launch {")
        assertTrue(licenseLaunchStart >= 0)
        val licenseLaunchBlock = secondary.substring(licenseLaunchStart, secondary.indexOf("fun startPrivacyRead()"))
        assertTrue(licenseLaunchBlock.contains("val readJob = requireNotNull(coroutineContext[Job])"))
        assertTrue(licenseLaunchBlock.contains("{ readLicenseBody(it, readJob) }"))
        val privacyLaunchStart = secondary.indexOf("privacyJob = scope.launch {")
        assertTrue(privacyLaunchStart >= 0)
        val privacyLaunchBlock = secondary.substring(privacyLaunchStart, secondary.indexOf("LaunchedEffect(privacyReader)"))
        assertTrue(privacyLaunchBlock.contains("val readJob = requireNotNull(coroutineContext[Job])"))
        // The same launch-level generation and pending-target guard continues to fence late results.
        assertTrue(secondary.contains("if (generation == licenseGeneration && pendingLicenseTarget === target) licenseLoad = result"))
    }

    @Test
    fun chunkedReadReleasesStreamAfterCancelStopsNextChunkAndLateResultCannotOverwriteCurrentTarget() {
        // JVM-level model of the production chunk-loop cancellation contract (review 6491116551
        // follow-up to 6490169077 item 1): cancellation between chunks stops the next read, the
        // closeable stream closes on exit, a late prior-generation result cannot overwrite the
        // current target, and a restored target publishes its own body once. Per-target chunk
        // bodies differ so a successful B publication can be told apart from a stale A body; each
        // read captures its own generation instead of publishing against a fixed generation. The
        // packaged OpenLessAppContext and real coroutine Job run only in the Compose runtime, which
        // this JVM contract suite does not execute.
        val aChunks = listOf("A-first", "A-second", "A-third")
        val bChunks = listOf("B-first", "B-second", "B-third")
        var streamClosed = false
        var aCancelAfterChunks = 1
        var bCancelAfterChunks = Int.MAX_VALUE
        var aChunkReads = 0
        var bChunkReads = 0
        val stream = object : java.io.Closeable {
            override fun close() { streamClosed = true }
        }
        var currentGeneration = 1
        var pendingTarget = "A"
        var published: String? = null
        var publishCount = 0

        fun read(target: String, targetChunks: List<String>) {
            val readGeneration = currentGeneration
            stream.use {
                val text = buildString {
                    targetChunks.forEachIndexed { index, chunk ->
                        val cancelAfter = if (target == "A") aCancelAfterChunks else bCancelAfterChunks
                        if (index >= cancelAfter) throw CancellationException("cancelled")
                        if (target == "A") aChunkReads++ else bChunkReads++
                        append(chunk)
                    }
                }
                // Launch-level generation/target guard: a late result for a prior target or an
                // older generation is discarded instead of overwriting the current detail.
                if (readGeneration == currentGeneration && pendingTarget === target) {
                    published = text
                    publishCount++
                }
            }
        }

        // A captures the original generation (1) before the switch; its read cancels after the
        // first chunk, with the cancellation scoped to A only. The second chunk is never read, the
        // stream still closes on exit, and the partial A body never publishes.
        var staleReadThrew = false
        try {
            read("A", aChunks)
        } catch (_: CancellationException) {
            staleReadThrew = true
        }
        assertTrue(staleReadThrew)
        assertTrue(streamClosed)
        assertEquals(1, aChunkReads)
        assertEquals(0, bChunkReads)
        assertNull(published)
        assertEquals(0, publishCount)

        // Switch to target B and bump the generation; B reads its own distinct body to completion
        // and publishes exactly once, unaffected by A's cancellation threshold.
        currentGeneration = 2
        pendingTarget = "B"
        read("B", bChunks)
        assertEquals(bChunks.size, bChunkReads)
        assertEquals(bChunks.joinToString(""), published)
        assertEquals(1, publishCount)

        // A's late stale result reaches the publish guard after B under its captured original
        // generation 1; the generation/target fence discards it and must not overwrite B's body.
        val staleAGeneration = 1
        val staleABody = aChunks.joinToString("")
        if (staleAGeneration == currentGeneration && pendingTarget === "A") {
            published = staleABody
            publishCount++
        }
        assertEquals(bChunks.joinToString(""), published)
        assertEquals(1, publishCount)
    }

    private fun locateRouteRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate route source root from $cwd")
    }

    private fun String.withoutComments(): String {
        val noBlock = replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        return noBlock.lines().joinToString("\n") { it.substringBefore("//") }
    }

    /**
     * Normalizes CRLF and CR line endings to LF before multiline source-block matching, so the
     * fixed-LF block literals in contract assertions match both an LF and a CRLF checkout; the
     * inspected function bodies and their constraints are not altered (review 6494910473 item 3).
     */
    private fun normalizeNewlines(source: String): String =
        source.replace("\r\n", "\n").replace("\r", "\n")

    @Test
    fun packagedNoticeSeamsMapRealResourceAndAssetAndPrivacyFailureIsNonRetryable() {
        val assemblyRoot = locateAssemblyRoot()
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()
        // Verify the production mapping directly instead of matching a comment substring: each
        // branch must carry its LicenseSource type and the complete packaged path, and the reader
        // seam must open a classLoader resource for Resource sources and an app asset for Asset
        // sources (review 6453007979 item 4). The resolver declarations are `internal` in
        // production (review 6466396432 item 1), so the locator matches the declaration signature
        // without depending on the visibility modifier; a `private` string would resolve to -1.
        val licenseDecl = Regex("(?:private|internal|public|protected)?\\s*fun licenseSource\\(target: LicenseDetail\\)")
            .find(secondary) ?: error("licenseSource declaration not found in SecondarySettings.kt")
        val mappingStart = licenseDecl.range.first
        val predicateDecl = Regex("(?:private|internal|public|protected)?\\s*fun hasPackagedLicenseSource\\(")
            .find(secondary.substring(mappingStart)) ?: error("hasPackagedLicenseSource declaration not found")
        val mappingEnd = mappingStart + predicateDecl.range.first
        assertTrue(mappingStart >= 0 && mappingEnd > mappingStart)
        val mappingBlock = secondary.substring(mappingStart, mappingEnd)
        assertTrue(mappingBlock.contains("normalized.contains(\"materialkolor\")"))
        assertTrue(mappingBlock.contains("normalized.contains(\"material-color\")"))
        assertTrue(mappingBlock.contains(
            "LicenseSource.Resource(\"META-INF/openless-mochi/LICENSE-MaterialKolor.txt\")",
        ))
        assertTrue(mappingBlock.contains("normalized.contains(\"librime\")"))
        assertTrue(mappingBlock.contains("LicenseSource.Asset(\"rime/librime-LICENSE\")"))
        assertTrue(mappingBlock.contains("else -> null"))
        // Pairing guard: each production branch binds its LicenseSource type to the complete
        // packaged path for its own component. The Resource seam serves MaterialKolor only and the
        // Asset seam serves librime only; swapping the two return expressions would still type-check
        // and pair each type with a path, yet would open the other component's notice (review
        // 6458108472 item 3). Parse each branch's condition together with its return expression so a
        // swapped Resource/Asset return cannot pass.
        data class LicenseBranch(val condition: String, val sourceType: String, val path: String)
        val branches = Regex(
            """normalized\.contains\("([^"]+)"\)\s*(?:\|\|\s*normalized\.contains\("([^"]+)"\))?\s*->\s*LicenseSource\.(Resource|Asset)\("([^"]+)"\)""",
        ).findAll(mappingBlock).map { match ->
            val condition = listOfNotNull(match.groupValues[1], match.groupValues[2])
            LicenseBranch(condition.joinToString("|"), match.groupValues[3], match.groupValues[4])
        }.toList()
        assertEquals(2, branches.size)
        val kolorBranch = branches.first { it.condition.contains("materialkolor") || it.condition.contains("material-color") }
        val rimeBranch = branches.first { it.condition.contains("librime") }
        assertEquals("Resource", kolorBranch.sourceType)
        assertEquals("META-INF/openless-mochi/LICENSE-MaterialKolor.txt", kolorBranch.path)
        assertEquals("Asset", rimeBranch.sourceType)
        assertEquals("rime/librime-LICENSE", rimeBranch.path)
        // Cross-pair negatives: the Resource branch must not carry the librime asset path and the
        // Asset branch must not carry the MaterialKolor resource path.
        assertFalse(mappingBlock.contains("LicenseSource.Resource(\"rime/librime-LICENSE\")"))
        assertFalse(mappingBlock.contains("LicenseSource.Asset(\"META-INF/openless-mochi/LICENSE-MaterialKolor.txt\")"))
        assertEquals(2, Regex("LicenseSource\\.(Resource|Asset)\\(").findAll(mappingBlock).count())
        assertTrue(secondary.contains("context.classLoader.getResourceAsStream(source.path)"))
        assertTrue(secondary.contains("context.assets.open(source.path)"))

        // The packaged MaterialKolor resource file ships on disk; the librime asset basename must
        // match the payload staged by app/build.gradle.kts.
        val resourcesRoot = locateAppRoot().resolve("src/main/resources")
        val kolorResource = resourcesRoot.resolve("META-INF/openless-mochi/LICENSE-MaterialKolor.txt")
        assertTrue(Files.exists(kolorResource))
        assertTrue(Files.size(kolorResource) > 0L)
        val gradleFile = locateAppRoot().resolve("build.gradle.kts")
        assertTrue(Files.exists(gradleFile))
        assertTrue(gradleFile.readText().contains("librime-LICENSE"))

        val aboutRoot = locateAboutRoot()
        val screen = aboutRoot.resolve("AboutSettingsScreen.kt").readText()
        // The privacy retry button appears only for retryable failures; a missing packaged policy
        // source renders the unavailable notice without an invalid retry.
        assertTrue(screen.contains("licenseLoad.retryable"))
        val models = aboutRoot.resolve("AboutSettingsModels.kt").readText()
        assertTrue(models.contains("retryable = false"))

        // Runtime coverage through the real production mapping (review 6461745257 item 5): the
        // resolver receives the production hasPackagedLicenseSource predicate, so the test and the
        // production reader share the same licenseSource rule instead of a test-side name matcher.
        // A read failure on the first attempt reaches a retryable Failed state, and a second
        // successful read recovers to Ready for both the Resource-mapped MaterialKolor notice and
        // the Asset-mapped librime notice.
        val attributions = LicenseAttributions.current
        val kolorDetail = attributions.details.first { it.name == "MaterialKolor" }
        val kolorSource = licenseSource(kolorDetail)
        assertNotNull(kolorSource)
        assertTrue(kolorSource is LicenseSource.Resource)
        assertEquals("META-INF/openless-mochi/LICENSE-MaterialKolor.txt", (kolorSource as LicenseSource.Resource).path)
        assertTrue(hasPackagedLicenseSource(kolorDetail))
        var kolorReads = 0
        val kolorFlaky = LicenseDetailLoad.LicenseTextReader {
            kolorReads++
            if (kolorReads == 1) null else "MaterialKolor packaged notice body."
        }
        val kolorFirst = LicenseDetailLoad.resolve(kolorDetail, attributions, kolorFlaky, ::hasPackagedLicenseSource)
        assertTrue(kolorFirst is LicenseDetailLoad.Failed)
        val kolorRecovered = LicenseDetailLoad.resolve(kolorDetail, attributions, kolorFlaky, ::hasPackagedLicenseSource)
        assertTrue(kolorRecovered is LicenseDetailLoad.Ready)
        assertTrue((kolorRecovered as LicenseDetailLoad.Ready).text.contains("MaterialKolor packaged notice body."))

        val rimeDetail = attributions.details.first { it.name == "librime" }
        val rimeSource = licenseSource(rimeDetail)
        assertNotNull(rimeSource)
        assertTrue(rimeSource is LicenseSource.Asset)
        assertEquals("rime/librime-LICENSE", (rimeSource as LicenseSource.Asset).path)
        assertTrue(hasPackagedLicenseSource(rimeDetail))
        var rimeReads = 0
        val rimeFlaky = LicenseDetailLoad.LicenseTextReader {
            rimeReads++
            if (rimeReads == 1) "   " else "librime packaged notice body."
        }
        val rimeFirst = LicenseDetailLoad.resolve(rimeDetail, attributions, rimeFlaky, ::hasPackagedLicenseSource)
        assertTrue(rimeFirst is LicenseDetailLoad.Failed)
        val rimeRecovered = LicenseDetailLoad.resolve(rimeDetail, attributions, rimeFlaky, ::hasPackagedLicenseSource)
        assertTrue(rimeRecovered is LicenseDetailLoad.Ready)
        assertTrue((rimeRecovered as LicenseDetailLoad.Ready).text.contains("librime packaged notice body."))

        // An unmapped recorded library still resolves to a non-retryable unavailable failure; the
        // production predicate reports no packaged source for it, so retry cannot recover the notice.
        val unmappedDetail = attributions.details.first { it.name == "sherpa-onnx" }
        assertFalse(hasPackagedLicenseSource(unmappedDetail))
        val unmapped = LicenseDetailLoad.resolve(
            unmappedDetail,
            attributions,
            LicenseDetailLoad.LicenseTextReader { "ignored" },
            ::hasPackagedLicenseSource,
        )
        assertTrue(unmapped is LicenseDetailLoad.Failed)
        assertFalse((unmapped as LicenseDetailLoad.Failed).retryable)

        val privacyMissing = LicenseDetailLoad.resolvePrivacy(LicenseDetailLoad.LicenseTextReader { null })
        assertTrue(privacyMissing is LicenseDetailLoad.Failed)
        assertFalse((privacyMissing as LicenseDetailLoad.Failed).retryable)
    }

    @Test
    fun testTagsCoverEveryPaneEntryAndTheVersionLabel() {
        val screen = locateAboutRoot().resolve("AboutSettingsScreen.kt").readText()
        AboutSettingsEntry.entries.forEach { entry ->
            assertTrue(screen.contains("pane(AboutSettingsEntry.${entry.name})"))
        }
        assertTrue(screen.contains("AboutSettingsSemantics.VERSION_LABEL"))
    }

    private fun locateAboutRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/routes/about") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate about source root from $cwd")
    }

    private fun locateAssemblyRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/assembly") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate assembly source root from $cwd")
    }

    private fun locateAppRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        val mainDir = generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate app source root from $cwd")
        // app/src/main -> app/src -> app module root: a single parent previously stopped at
        // app/src, leaving app/src/src/main/resources and app/src/build.gradle.kts unresolved
        // (review 6455326377 item 3).
        return mainDir.parent?.parent
            ?: error("Cannot locate app module root from $cwd")
    }

    /**
     * Returns the text inside the parentheses opening at [parenStart], matching paren depth. The
     * scan stops at the closing paren of this call, so an inner `Modifier.fillMaxSize()` paren
     * pair cannot truncate the inspected arguments (review 6455326377 item 2). The inspected call
     * arguments contain no parenthesized text inside comments or string literals.
     */
    private fun balancedCallBlock(source: String, parenStart: Int): String {
        var depth = 1
        var index = parenStart + 1
        while (index < source.length) {
            when (source[index]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return source.substring(parenStart + 1, index)
                }
            }
            index++
        }
        error("Unbalanced parentheses in call at $parenStart")
    }
}
