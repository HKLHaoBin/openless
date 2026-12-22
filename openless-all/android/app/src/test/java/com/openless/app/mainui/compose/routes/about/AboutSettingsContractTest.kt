package com.openless.app.mainui.compose.routes.about

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.openless.app.mainui.screens.MainUiCopy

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
        val version = AboutVersionInfo.unresolved
        assertEquals(AboutVersionInfo.UNRESOLVED_VERSION, version.versionLabel)
        assertTrue(version.source.isNotBlank())
        assertNotNull(version.source)
        assertFalse(version.versionLabel.isBlank())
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
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()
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
        assertTrue(secondary.contains("val listScroll = rememberScrollState()"))
        assertTrue(secondary.contains("scroll = listScroll"))
        // The detail destination lives on its own ShellLevel layer above the retained list source:
        // the edge-swipe preview and the commit both return to that list, detail back clears one
        // level only, and the source-layer ChildPage closes the secondary page on a second back.
        // Reduced motion and system back are handled by the same ShellLevel/ShellStage back path;
        // no second edge listener is added (review 6448271822 item 1).
        // The list ChildPage itself sits inside that retained source subtree (review 6450851987 item 1).
        assertTrue(secondary.contains("ShellLevel(open = selectedLicense != null, push = true,"))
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

    @Test
    fun packagedNoticeSeamsMapRealResourceAndAssetAndPrivacyFailureIsNonRetryable() {
        val assemblyRoot = locateAssemblyRoot()
        val secondary = assemblyRoot.resolve("SecondarySettings.kt").readText()
        // MaterialKolor notice reads from the packaged META-INF java resource; librime reads the
        // staged rime/librime-LICENSE app asset verified by app/build.gradle.kts.
        assertTrue(secondary.contains("META-INF/openless-mochi/LICENSE-MaterialKolor.txt"))
        assertTrue(secondary.contains("rime/librime-LICENSE"))

        val aboutRoot = locateAboutRoot()
        val screen = aboutRoot.resolve("AboutSettingsScreen.kt").readText()
        // The privacy retry button appears only for retryable failures; a missing packaged policy
        // source renders the unavailable notice without an invalid retry.
        assertTrue(screen.contains("licenseLoad.retryable"))
        val models = aboutRoot.resolve("AboutSettingsModels.kt").readText()
        assertTrue(models.contains("retryable = false"))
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
}
