package com.openless.app.mainui.compose.routes.about

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.openless.app.mainui.compose.designsystem.OpenLessComponentState
import com.openless.app.mainui.compose.designsystem.OpenLessGlassSurface
import com.openless.app.mainui.compose.designsystem.OpenLessLargeTitlePage
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.screens.MainUiCopy

/** Test tags and accessibility pane titles for the Help & about secondary pages (#74). */
object AboutSettingsSemantics {
    const val ROOT = "routes.about.root"

    fun pane(entry: AboutSettingsEntry): String = "${ROOT}.${entry.routeKey}"
    fun row(entry: AboutSettingsEntry): String = "${ROOT}.row.${entry.routeKey}"
    fun helpTopic(id: String): String = "${ROOT}.help.topic.$id"

    const val VERSION_LABEL = "${ROOT}.version-label"
    const val VERSION_SOURCE = "${ROOT}.version-source"
    const val LICENSE_ACKNOWLEDGMENT = "${ROOT}.license.acknowledgment"
    const val LICENSE_LIBRARY = "${ROOT}.license.library"
    const val LICENSE_DETAIL = "${ROOT}.license.detail"
    const val LICENSE_DETAIL_RETRY = "${ROOT}.license.detail.retry"
    const val LICENSE_DETAIL_MESSAGE = "${ROOT}.license.detail.message"
}

/** Localized static copy shared by the about screens; project names and license clauses stay original. */
private object AboutCopy {
    val acknowledgments: String
        get() = MainUiCopy().text("归属说明", "Acknowledgments")
    val thirdPartyComponents: String
        get() = MainUiCopy().text("第三方组件", "Third-party components")
    fun viewLicense(name: String): String =
        MainUiCopy().text("查看许可：$name", "View license: $name")
    fun openLicense(name: String): String =
        MainUiCopy().text("打开 $name 的许可", "Open license for $name")
    val retry: String
        get() = MainUiCopy().text("重试", "Retry")
    val retryPrivacy: String
        get() = MainUiCopy().text("重试加载隐私政策", "Retry loading privacy policy")
    val retryLicense: String
        get() = MainUiCopy().text("重试加载许可", "Retry loading license")
    val loadingLicense: String
        get() = MainUiCopy().text("正在加载许可…", "Loading license…")
    val loadingPrivacy: String
        get() = MainUiCopy().text("正在加载隐私政策…", "Loading privacy policy…")
    val helpAndAbout: String
        get() = MainUiCopy().text("帮助与关于", "Help & about")
}

/**
 * Help page: three static guidance cards following `renderHelpScreen` in the
 * approved wireframe. No external request, network call or native bridge lives here.
 */
@Composable
internal fun HelpSettingsScreen(
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
) {
    val tokens = OpenLessTheme.tokens
    OpenLessLargeTitlePage(
        title = AboutSettingsEntry.Help.title,
        modifier = modifier.fillMaxSize().testTag(AboutSettingsSemantics.pane(AboutSettingsEntry.Help)),
        scroll = scroll,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            HelpTopic.topics.forEach { topic ->
                OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .padding(tokens.spacing.card)
                            .fillMaxWidth()
                            .testTag(AboutSettingsSemantics.helpTopic(topic.id))
                            .semantics { contentDescription = "${topic.title}; ${topic.body}" },
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.card)) {
                            androidx.compose.foundation.text.BasicText(
                                text = topic.title,
                                style = tokens.typography.subhead,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        androidx.compose.foundation.text.BasicText(
                            text = topic.body,
                            style = tokens.typography.body,
                        )
                    }
                }
            }
        }
    }
}

/** Release notes page. Feature bullets come from the packaged release notes body, not fixed examples. */
@Composable
internal fun ReleaseNotesSettingsScreen(
    version: AboutVersionInfo,
    modifier: Modifier = Modifier,
    featureBullets: List<String> = emptyList(),
    scroll: ScrollState = rememberScrollState(),
) {
    val tokens = OpenLessTheme.tokens
    OpenLessLargeTitlePage(
        title = AboutSettingsEntry.ReleaseNotes.title,
        modifier = modifier.fillMaxSize()
            .testTag(AboutSettingsSemantics.pane(AboutSettingsEntry.ReleaseNotes)),
        scroll = scroll,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
        ) {
            SectionHeader("OpenLess · ${version.versionLabel}")
            if (featureBullets.isNotEmpty()) {
                OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(tokens.spacing.card)) {
                        featureBullets.forEachIndexed { index, bullet ->
                            ReleaseNoteRow(bullet)
                            if (index != featureBullets.lastIndex) SectionDivider()
                        }
                    }
                }
            }
            // The packaged real version label stays visible; the internal Gradle version-name
            // provenance note (`version.source`) is a build-time detail and is not rendered here.
        }
    }
}

/**
 * Privacy page: data-handling statements while the packaged policy body loads. The privacy body
 * arrives through the packaged NOTICE/LICENSE seam; a missing or blank body renders the failure
 * and retry state instead of presenting static summary rows as a verified protocol document.
 */
@Composable
internal fun PrivacySettingsScreen(
    modifier: Modifier = Modifier,
    licenseLoad: LicenseDetailLoad = LicenseDetailLoad.Loading,
    onRetry: () -> Unit = {},
    scroll: ScrollState = rememberScrollState(),
) {
    val tokens = OpenLessTheme.tokens
    OpenLessLargeTitlePage(
        title = AboutSettingsEntry.Privacy.title,
        modifier = modifier.fillMaxSize().testTag(AboutSettingsSemantics.pane(AboutSettingsEntry.Privacy)),
        scroll = scroll,
    ) {
        when (licenseLoad) {
            LicenseDetailLoad.Loading -> androidx.compose.foundation.text.BasicText(
                text = AboutCopy.loadingPrivacy,
                style = tokens.typography.body,
            )
            is LicenseDetailLoad.Ready -> OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(tokens.spacing.card)) {
                    androidx.compose.foundation.text.BasicText(
                        text = licenseLoad.text,
                        style = tokens.typography.body,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            is LicenseDetailLoad.Failed -> Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                androidx.compose.foundation.text.BasicText(
                    text = licenseLoad.message,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(AboutSettingsSemantics.LICENSE_DETAIL_MESSAGE),
                    style = tokens.typography.body,
                )
                // A missing packaged policy source cannot recover on retry; only retryable failures
                // offer the retry button, so the unavailable privacy page never shows an invalid retry.
                if (licenseLoad.retryable) {
                    OpenLessSemanticButton(
                        label = AboutCopy.retry,
                        state = OpenLessComponentState(contentDescription = AboutCopy.retryPrivacy),
                        modifier = Modifier.testTag(AboutSettingsSemantics.LICENSE_DETAIL_RETRY),
                        onClick = onRetry,
                    )
                }
            }
        }
    }
}

/** Licenses page: acknowledgments and third-party component attribution. */
@Composable
internal fun LicensesSettingsScreen(
    attributions: LicenseAttributions,
    onOpenLicense: (LicenseDetail) -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
) {
    val tokens = OpenLessTheme.tokens
    val details = attributions.details
    OpenLessLargeTitlePage(
        title = AboutSettingsEntry.Licenses.title,
        modifier = modifier.fillMaxSize().testTag(AboutSettingsSemantics.pane(AboutSettingsEntry.Licenses)),
        scroll = scroll,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
        ) {
            OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column {
                    SectionHeader(AboutCopy.acknowledgments)
                    attributions.acknowledgments.forEachIndexed { index, item ->
                        val detail = details.first { it.name == item.name }
                        OpenLessListRow(
                            title = item.name,
                            subtitle = item.license,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(AboutSettingsSemantics.LICENSE_ACKNOWLEDGMENT),
                        )
                        OpenLessSemanticButton(
                            label = AboutCopy.viewLicense(item.name),
                            state = OpenLessComponentState(contentDescription = AboutCopy.openLicense(item.name)),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenLicense(detail) },
                        )
                        if (index != attributions.acknowledgments.lastIndex) SectionDivider()
                    }
                }
            }
            OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
                Column {
                    SectionHeader(AboutCopy.thirdPartyComponents)
                    attributions.libraries.forEachIndexed { index, name ->
                        val detail = details.first { it.name == name }
                        OpenLessListRow(
                            title = name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(AboutSettingsSemantics.LICENSE_LIBRARY),
                        )
                        OpenLessSemanticButton(
                            label = AboutCopy.viewLicense(name),
                            state = OpenLessComponentState(contentDescription = AboutCopy.openLicense(name)),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenLicense(detail) },
                        )
                        if (index != attributions.libraries.lastIndex) SectionDivider()
                    }
                }
            }
        }
    }
}

/** License detail pane: load outcome, retry and back live beside the list; text seam stays native-owned. */
@Composable
internal fun LicenseDetailScreen(
    target: LicenseDetail,
    load: LicenseDetailLoad,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    OpenLessLargeTitlePage(
        title = target.name,
        modifier = modifier.fillMaxSize().testTag(AboutSettingsSemantics.LICENSE_DETAIL),
    ) {
        when (load) {
            LicenseDetailLoad.Loading -> androidx.compose.foundation.text.BasicText(
                text = AboutCopy.loadingLicense,
                style = tokens.typography.body,
            )
            is LicenseDetailLoad.Ready -> androidx.compose.foundation.text.BasicText(
                text = load.text,
                modifier = Modifier.fillMaxWidth(),
                style = tokens.typography.body,
            )
            is LicenseDetailLoad.Failed -> Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
            ) {
                androidx.compose.foundation.text.BasicText(
                    text = load.message,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(AboutSettingsSemantics.LICENSE_DETAIL_MESSAGE),
                    style = tokens.typography.body,
                )
                // A recorded attribution without a packaged source seam reports a non-retryable
                // failure; the retry button appears only for failures that a second read can recover.
                if (load.retryable) {
                    OpenLessSemanticButton(
                        label = AboutCopy.retry,
                        state = OpenLessComponentState(contentDescription = AboutCopy.retryLicense),
                        modifier = Modifier.testTag(AboutSettingsSemantics.LICENSE_DETAIL_RETRY),
                        onClick = onRetry,
                    )
                }
            }
        }
    }
}

/** About landing row group rendered inside the settings root page. */
@Composable
internal fun AboutSettingsEntryList(
    open: (AboutSettingsEntry) -> Unit,
    modifier: Modifier = Modifier,
    version: AboutVersionInfo,
    visibleEntries: List<AboutSettingsEntry> = AboutSettingsEntry.entries,
    showVersion: Boolean = true,
) {
    val tokens = OpenLessTheme.tokens
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(AboutSettingsSemantics.ROOT),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.card),
    ) {
        // A filtered query with no matching about entry renders neither the group title nor the
        // version label; the empty "no settings match" state in the root page owns that feedback.
        if (visibleEntries.isEmpty()) return@Column
        SectionHeader(AboutCopy.helpAndAbout)
        OpenLessGlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column {
                visibleEntries.forEachIndexed { index, entry ->
                    OpenLessSemanticButton(
                        label = entry.title,
                        state = OpenLessComponentState(
                            // The internal route key stays in the test tag only; the accessibility
                            // description exposes the visible destination title, not the wire key.
                            contentDescription = entry.title,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(AboutSettingsSemantics.row(entry)),
                        onClick = { open(entry) },
                    )
                    if (index != visibleEntries.lastIndex) SectionDivider()
                }
            }
        }
        if (showVersion) {
            androidx.compose.foundation.text.BasicText(
                text = version.versionLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AboutSettingsSemantics.VERSION_LABEL)
                    .padding(vertical = tokens.spacing.card),
                style = tokens.typography.caption.copy(color = tokens.colors.contentSecondary),
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    val tokens = OpenLessTheme.tokens
    androidx.compose.foundation.text.BasicText(
        text = title,
        style = tokens.typography.subhead,
        modifier = Modifier.padding(horizontal = tokens.spacing.card),
    )
    Spacer(Modifier.height(tokens.spacing.card))
}

@Composable
private fun SectionDivider() {
    val tokens = OpenLessTheme.tokens
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(tokens.colors.divider)
            .padding(horizontal = tokens.spacing.card),
    )
}

@Composable
private fun ReleaseNoteRow(text: String) {
    val tokens = OpenLessTheme.tokens
    androidx.compose.foundation.text.BasicText(
        text = text,
        style = tokens.typography.body,
        modifier = Modifier.fillMaxWidth().padding(vertical = tokens.spacing.card),
    )
}
