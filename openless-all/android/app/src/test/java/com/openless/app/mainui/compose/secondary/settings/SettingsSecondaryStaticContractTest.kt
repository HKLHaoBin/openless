package com.openless.app.mainui.compose.secondary.settings

import com.openless.app.mainui.compose.assembly.SettingsEntry
import com.openless.app.mainui.compose.assembly.settingsEntryLocator
import com.openless.app.mainui.compose.designsystem.OpenLessMochiAdapter
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.readText
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSecondaryStaticContractTest {
    @Test
    fun staticContractMatchesDesignAcceptance() {
        val contract = SettingsSecondaryStaticContract()
        assertEquals(68f, contract.portalZIndex, 0f)
        assertEquals(66f, contract.pickerZIndex, 0f)
        assertEquals(4, contract.keyboardFeedbackStepCount)
        assertEquals(7, contract.keyboardHeightStepCount)
        assertEquals(32, contract.sheetCornerRadiusDp)
        assertTrue(contract.sheetMasksUnderlyingPage)
        assertFalse(contract.toastBlocksPointerInput)
        assertTrue(OpenLessMochiAdapter.PINNED_SOURCE_REVISION == "944f888b2a0567a5ad758286e6c94992fd98a67f")
    }

    @Test
    fun sourcesShareOneBoundedQueryOneScopeImportAndOneIdentityAdmission() {
        val root = locateSettingsRoot()
        val models = root.resolve("SettingsSecondaryModels.kt").readText()
        val screen = root.resolve("SettingsSecondaryScreen.kt").readText()

        assertTrue(models.contains("val apiKey: ProviderApiKey? = null"))
        assertTrue(models.contains("data class SetProviderApiKey(val value: ProviderApiKey)"))
        assertFalse(models.contains("data class SetProviderApiKey(val value: String)"))
        assertTrue(models.contains("copy(apiKey = intent.value, validationMessage = null)"))
        assertTrue(models.contains("override fun toString(): String = SETTINGS_SECONDARY_REDACTED_CREDENTIAL"))
        assertFalse(models.contains("override fun toString(): String = value"))
        assertTrue(models.contains("internal fun revealForCredentialAdapter(): String"))
        assertTrue(models.contains("internal fun redactFrom(message: String): String"))
        assertTrue(models.contains("result.replace(value, SETTINGS_SECONDARY_REDACTED_CREDENTIAL, ignoreCase = true)"))
        assertTrue(models.contains("credential?.isEchoedIn(withoutSecrets) == true"))
        assertTrue(models.contains("(assignment || hints.any())"))
        assertTrue(models.contains("boundedValidationMessage(outcome.message, pending.credential)"))
        assertTrue(models.contains("credential?.redactFrom(value) ?: value"))
        assertTrue(models.contains("SETTINGS_SECONDARY_REDACTED_CREDENTIAL = \"<redacted-credential>\""))
        assertTrue(models.contains("SETTINGS_SECONDARY_CREDENTIAL_LABEL_PATTERN"))
        assertTrue(models.contains("SETTINGS_SECONDARY_LONG_OPAQUE_TOKEN_PATTERN"))
        assertFalse(models.contains("toast = boundedValidationMessage(outcome.message)"))
        assertTrue(screen.contains("val text = input.takeCodePoints(ProviderApiKey.MAX_LENGTH)"))
        assertTrue(screen.contains("val edit = ProviderApiKey.fromInput(text)"))
        assertTrue(screen.contains("SetProviderApiKey(current.edit)"))
        assertFalse(screen.contains("SetProviderApiKey(boundedInput)"))
        assertTrue(models.contains("internal fun String.takeCodePoints"))
        assertTrue(models.contains("admitProviderId(outcome.providerId"))
        assertTrue(models.contains("data class RestoreProvider("))
        assertTrue(models.contains("Provider identity does not match the provider being edited."))
        assertTrue(models.contains("A provider with this identity already exists."))
        assertTrue(models.contains("require(!saving || pendingCredentialValidation != null)"))
        assertTrue(models.contains("next.copy(saving = next.pendingCredentialValidation != null)"))
        assertTrue(models.contains("voice.copy(model = voice.model.copy(checking = false))"))
        assertTrue(models.contains("internal fun settingsSecondarySectionMatches("))
        assertTrue(screen.contains("import androidx.compose.foundation.layout.BoxScope"))
        assertTrue(screen.contains("import androidx.compose.ui.semantics.password"))
        assertTrue(screen.contains("contentDescription = if (chinese) \"提供商名称\" else \"Provider name\""))
        assertTrue(screen.contains("contentDescription = if (chinese) \"API 密钥\" else \"Provider API key\""))
        assertTrue(screen.contains("busy = validationPending"))
        assertTrue(screen.contains("val boundedQuery = settingsSecondaryBoundedQuery(query)"))
        assertTrue(screen.contains("query = boundedQuery"))
        assertFalse(screen.contains("val normalizedQuery = query.trim()"))
        assertTrue(screen.contains("settingsSecondarySectionMatches("))
        assertTrue(screen.contains("val searchActive = !normalizedQuery.isBlank()"))
        assertTrue(screen.contains("val visibleProviders = if (searchActive) {"))
        assertTrue(models.contains("internal fun settingsSecondaryProviderMatches("))
        assertTrue(screen.contains("settingsSecondaryProviderMatches(it.name, normalizedQuery)"))
        assertFalse(screen.contains("settingsSecondaryNormalizedQuery(it.name).contains(normalizedQuery)"))
        assertFalse(screen.contains("normalizedQuery.isBlank() || developerMatches"))
        assertTrue(screen.contains("if (developerMatches || visibleProviders.isNotEmpty())"))
        assertFalse(screen.contains("any { it in normalizedQuery }"))
        assertTrue(screen.contains("tokens.spacing.card"))
        assertFalse(screen.contains("tokens.spacing.control"))
    }

    @Test
    fun restoredSettingsPersistAndRestoreMonotonicRequestIdentity() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()

        assertTrue(models.contains("val nextModelCheckRequestId: Long = 0"))
        assertTrue(models.contains("val nextCredentialValidationRequestId: Long = 0"))
        assertTrue(models.contains("fun restoreSettingsSecondary(persisted: SettingsSecondaryPersistedState)"))
        assertTrue(models.contains("nextModelCheckRequestId = persisted.nextModelCheckRequestId"))
        assertTrue(models.contains("nextCredentialValidationRequestId = persisted.nextCredentialValidationRequestId"))
        assertTrue(models.contains("nextModelCheckRequestId = nextModelCheckRequestId"))
        assertTrue(models.contains("nextCredentialValidationRequestId = nextCredentialValidationRequestId"))
        assertTrue(models.contains("data class CheckVoiceModel("))
        assertTrue(models.contains("val autoSave: AutoSave"))
        assertTrue(models.contains("val autoSave: AutoSave?"))
        assertTrue(models.contains("autoSave = SettingsSecondaryEffect.AutoSave(next.persisted())"))
        assertTrue(models.contains("val credential: ProviderApiKey"))
    }

    @Test
    fun voiceSearchKeywordsCoverVisibleControlsWithoutChangingProviderFiltering() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()

        val voiceSource = screen
            .substringAfter("val voiceMatches = queryIsBlank && group == SettingsSecondarySectionGroup.VOICE ||", "")
            .substringBefore("val keyboardMatches = queryIsBlank && group == SettingsSecondarySectionGroup.KEYBOARD ||", "")
        val keywords = Regex("\"([^\"]+)\"").findAll(
            voiceSource.substringAfter("listOf(").substringBefore(")"),
        ).map { it.groupValues[1] }.toList()
        listOf(
            "voice",
            "engine",
            "model",
            "system",
            "system voice",
            "dictus",
            "dictusengine",
            "whisper",
            "microphone",
            "capture",
            "check model",
            "microphone permission",
            "hold to speak",
            "tap to toggle",
            "automatic",
        ).forEach { keyword ->
            assertTrue("Voice search must include visible term: $keyword", keywords.contains(keyword))
        }
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("check mod"), keywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("permission"), keywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("hold"), keywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("tap"), keywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("automatic"), keywords))

        val sectionQuery = settingsSecondaryNormalizedQuery("check model")
        assertTrue(settingsSecondarySectionMatches(sectionQuery, keywords))
        assertFalse(settingsSecondaryProviderMatches("Cloud", sectionQuery))
        assertTrue(settingsSecondaryProviderMatches("Check Model Cloud", sectionQuery))
        assertTrue(screen.contains("val searchActive = !normalizedQuery.isBlank()"))
        assertTrue(screen.contains("val visibleProviders = if (searchActive) {"))
        assertTrue(screen.contains("settingsSecondaryProviderMatches(it.name, normalizedQuery)"))
        assertTrue(screen.contains("if (developerMatches || visibleProviders.isNotEmpty())"))
    }

    @Test
    fun validationGuardsDescriptorsBeforeReplacingValuesAndBothStatesSnapshotProviders() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        val validation = models.substringAfter("private fun boundedValidationMessage(")
        assertTrue(validation.substringBefore("val withoutSecrets").contains("for (hint in hints)"))
        assertTrue(validation.contains("!SAFE_LABELED_FEEDBACK.matches(withoutSecrets)"))
        assertTrue(models.contains("val snapshot = ArrayList(source)"))
        assertTrue(models.contains("return java.util.Collections.unmodifiableList(snapshot)"))
        listOf("SettingsSecondaryPersistedState", "SettingsSecondaryUiState").forEach { name ->
            val state = models.substringAfter("class $name", "").substringBefore("\n}")
            assertTrue(state.contains("val providers: List<ProviderUi> = snapshotProviders(providers)"))
            assertTrue(state.contains("providers: List<ProviderUi> = this.providers"))
        }
    }

    @Test
    fun allBackgroundControlsRespectThePortalBoundary() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val page = screen.substringBefore("state.toast?.let")
        assertTrue(page.contains("if (state.isOverlayOpen) invisibleToUser()"))
        assertTrue(page.contains(".onPreviewKeyEvent { state.isOverlayOpen }"))
        assertTrue(page.contains(".verticalScroll(rememberScrollState(), enabled = !state.isOverlayOpen)"))
        assertTrue(page.substringAfter("OpenLessSearchField(").contains("enabled = !state.isOverlayOpen"))
        val sections = screen.substringAfter("private fun VoiceSettingsSection(")
            .substringBefore("private fun SettingsSecondarySection(")
        val buttons = sections.split("OpenLessSemanticButton(").drop(1)
        assertTrue(buttons.isNotEmpty())
        buttons.forEach { button ->
            val component = button.substringBefore("onClick =").substringAfter("OpenLessComponentState(", "").trimStart()
            assertTrue(component.startsWith("enabled = !state.isOverlayOpen,") || component.startsWith("enabled = enabled,"))
        }
        assertTrue(sections.contains("ProviderRow(provider, !state.isOverlayOpen, onIntent, onRequestDelete, chinese)"))
        assertTrue(sections.contains("val enabled = !state.isOverlayOpen"))
        listOf(
            "VoicePositionRow(",
            "KeyboardHeightRow(",
            "FeedbackTierRow(",
            "KeySoundRow(",
        ).forEach { row -> assertTrue(sections.contains(row)) }
        assertFalse(screen.substringAfter("private fun BoxScope.CaptureMethodPortal").contains("!state.isOverlayOpen"))
    }

    @Test
    fun previewRendersRealKeyboardLayoutAndMarksItselfNonInteractive() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        // The preview body ends before ModeCapsule; the KeyCap implementation is declared after
        // ModeCapsule, so it must be sliced from the full screen rather than the preview-only span.
        val preview = screen.substringAfter("private fun DictusKeyboardPreview(").substringBefore("private fun ModeCapsule(")
        assertTrue(preview.contains("KeyboardHeight.previewRowHeightDp"))
        assertTrue(preview.contains("voiceButtonPosition == DictusVoiceButtonPosition.TOP_BAR"))
        assertTrue(preview.contains("qwertyuiop"))
        assertTrue(preview.contains("asdfghjkl"))
        assertTrue(preview.contains("zxcvbnm"))
        assertTrue(preview.contains("non-interactive, not applied to the input method"))
        assertFalse(preview.contains("clickable("))
        // The microphone renders in the top bar or the bottom-right key area depending on the
        // persisted position; both branches belong to the non-interactive preview only.
        assertTrue(preview.contains("if (!micInTopBar) MicrophoneKeyCap("))
        // Space and return weights follow the microphone placement per the wireframe: top-bar mic
        // keeps 4.45 / 2.2; bottom-right mic switches to 3.5 / 1.95, with visible key names.
        assertTrue(preview.contains("AuxiliaryCap(\"空格\", weight = if (micInTopBar) 4.45f else 3.5f"))
        assertTrue(preview.contains("AuxiliaryCap(\"换行\", weight = if (micInTopBar) 2.2f else 1.95f"))
        // Letter caps carry the same design-system surface and corner radius as auxiliary caps;
        // row height still comes from the height percentage rather than a fixed dp.
        val letterCap = screen.substringAfter("private fun RowScope.KeyCap(").substringBefore("private fun RowScope.AuxiliaryCap(")
        assertTrue(letterCap.contains("tokens.colors.surfaceMuted, tokens.shapes.control"))
        assertTrue(letterCap.contains(".height(rowHeight)"))
        assertFalse(letterCap.contains(".height(24.dp)"))
    }

    @Test
    fun previewTopBarRendersMicDoubleRingOrCollapseKeyAndDefaultModeLabel() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        // Top-bar microphone double ring (blue bordered halo around the filled blue mic ring);
        // the bottom-right placement shows the collapse key instead of an empty spacer.
        assertTrue(screen.contains("private fun RoundMicrophoneHalo()"))
        assertTrue(screen.contains("private fun HideCollapsePill()"))
        assertTrue(screen.contains("if (micInTopBar) RoundMicrophoneHalo() else HideCollapsePill()"))
        // Feature screens consume the glyph through the OpenLess design-system public facade;
        // the `designsystem.mochi` adapter import stays confined to the designsystem directory.
        assertTrue(screen.contains("OpenLessFixedGlyph(\"mic\""))
        assertTrue(screen.contains("OpenLessFixedGlyph(\"panel-bottom-close\""))
        assertFalse(screen.contains("designsystem.mochi.PosterGlyph"))
        // Mode capsule falls back to the wireframe default 口语精简 when no active style is bound.
        assertTrue(screen.contains("private const val KEYBOARD_PREVIEW_MODE_LABEL = \"口语精简\""))
        assertFalse(screen.contains("KEYBOARD_PREVIEW_MODE_LABEL = \"Voice style\""))
        // Canonical English labels keep their fixed stable values; zhLabel backs the Chinese
        // display and search copy, while stableId never translates.
        assertEquals("Top bar", DictusVoiceButtonPosition.TOP_BAR.label)
        assertEquals("Bottom right", DictusVoiceButtonPosition.BOTTOM_RIGHT.label)
        assertEquals("顶栏", DictusVoiceButtonPosition.TOP_BAR.zhLabel)
        assertEquals("右下角", DictusVoiceButtonPosition.BOTTOM_RIGHT.zhLabel)
        assertEquals("top-bar", DictusVoiceButtonPosition.TOP_BAR.stableId)
        assertEquals("bottom-right", DictusVoiceButtonPosition.BOTTOM_RIGHT.stableId)
    }

    @Test
    fun previewUsesFullNonCompactSpecAndPositionGuardSuppressesCancelledRelease() {
        val root = locateSettingsRoot()
        val screen = root.resolve("SettingsSecondaryScreen.kt").readText()
        val models = root.resolve("SettingsSecondaryModels.kt").readText()

        // Full (compact=false) wireframe top bar: a 56x39 halo around a 47x31 ring; the compact
        // 38x25 / 31x19 boxes must not remain in the preview.
        assertTrue(screen.contains(".size(56.dp, 39.dp)"))
        assertTrue(screen.contains(".size(47.dp, 31.dp)"))
        assertFalse(screen.contains(".size(38.dp, 25.dp)"))
        assertFalse(screen.contains(".size(31.dp, 19.dp)"))
        // Both microphone keys render the full-size 15 dp glyph; the compact 10 dp mic glyph is gone.
        assertEquals(2, Regex("OpenLessFixedGlyph\\(\"mic\", 15\\.dp").findAll(screen).count())
        assertFalse(screen.contains("OpenLessFixedGlyph(\"mic\", 10.dp"))
        // Mode capsule carries the sparkles glyph and a chevron-down glyph instead of a text caret.
        assertTrue(screen.contains("OpenLessFixedGlyph(\"sparkles\", 12.dp"))
        assertTrue(screen.contains("OpenLessFixedGlyph(\"chevron-down\", 10.dp"))
        assertFalse(screen.contains("BasicText(\"▾\""))
        // Language key uses the globe glyph; the ◎ text cap is removed.
        assertTrue(screen.contains("OpenLessFixedGlyph(\"globe\", 15.dp"))
        assertFalse(screen.contains("AuxiliaryCap(\"◎\""))
        // Collapse pill uses the wireframe panel-close glyph at the full 14 dp size.
        assertTrue(screen.contains("OpenLessFixedGlyph(\"panel-bottom-close\", 14.dp"))

        // Position guard: commit only a segment differing from both the current selection and the
        // last accepted index; the accepted index locks across the press/release cycle.
        val row = screen.substringAfter("private fun VoicePositionRow(").substringBefore("private fun KeyboardHeightRow(")
        assertTrue(row.contains("if (target == value || index == acceptedIndex.value) return@onSelect"))
        assertTrue(row.contains("acceptedIndex.value = index"))
        // No second pointer/gesture layer is introduced in the row; the pinned control library is untouched.
        assertFalse(row.contains("pointerInput("))
        assertFalse(row.contains("detectTapGestures("))

        // Reducer seam: a release for the already-selected position leaves state unchanged with no
        // AutoSave effect; the changeAndSave path runs only for a genuine different position.
        val positionBranch = models.substringAfter("is SettingsSecondaryIntent.SetVoiceButtonPosition ->", "")
            .substringBefore("is SettingsSecondaryIntent.SetVibration ->")
        assertTrue(positionBranch.contains("if (intent.position == state.keyboard.voiceButtonPosition)"))
        assertTrue(positionBranch.contains("SettingsSecondaryReduction(state)"))
        assertFalse(positionBranch.trimStart().startsWith("state.changeAndSave("))
    }

    @Test
    fun screenKeepsBothMutableStateImportsForProviderFieldAndPositionState() {
        val root = locateSettingsRoot()
        val screen = root.resolve("SettingsSecondaryScreen.kt").readText()
        // Review 6486979911 item 1: the screen calls both mutableIntStateOf (acceptedIndex, the
        // keyboard position state) and mutableStateOf (the provider edit field); both runtime
        // imports must resolve, otherwise compilation fails at either call site.
        assertTrue(screen.contains("import androidx.compose.runtime.mutableIntStateOf"))
        assertTrue(screen.contains("import androidx.compose.runtime.mutableStateOf"))
        assertTrue(screen.contains("remember(value) { mutableIntStateOf("))
        assertTrue(screen.contains("mutableStateOf<ProviderInput?>(null)"))
    }

    @Test
    fun previewRowHeightUsesHalfUpRoundingNotTruncation() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        assertTrue(models.contains("(34f * ratio).roundToInt().coerceAtLeast(20)"))
        assertFalse(models.contains("(34f * ratio).toInt()"))
        // 90% and 120% must round to 31 and 41 dp rather than truncating to 30 and 40.
        assertEquals(31, KeyboardHeight.previewRowHeightDp(90))
        assertEquals(41, KeyboardHeight.previewRowHeightDp(120))
    }

    @Test
    fun longToastReservesAnIndependentActionRowBeforeMeasuringText() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val toast = screen.substringAfter("private fun BoxScope.SettingsToast(").substringBefore("private fun CloseOverlayButton")
        val message = toast.substringAfter("Column(", "").substringBefore("Row(")
        assertTrue(message.contains("BasicText("))
        assertTrue(message.contains("Modifier.weight(1f, fill = false)"))
        assertTrue(message.contains("maxLines = 2"))
        assertTrue(message.contains("overflow = TextOverflow.Ellipsis"))
        val actions = toast.substringAfter("Row(", "")
        assertTrue(actions.contains("Modifier.weight(1f).testTag(SettingsSecondarySemantics.UNDO_DELETE)"))
        assertTrue(actions.contains("Modifier.weight(1f).testTag(SettingsSecondarySemantics.DISMISS_TOAST)"))
        assertTrue(actions.contains("onClick = onUndo"))
        assertTrue(actions.contains("onClick = onDismiss"))
        assertFalse(actions.contains("BasicText("))
        assertTrue(toast.contains("contentDescription = if (chinese) \"已保存通知\" else \"Saved notification\""))
        assertTrue(actions.contains("if (chinese) \"撤销\" else \"Undo\""))
        assertTrue(actions.contains("if (chinese) \"关闭\" else \"Dismiss\""))
        assertTrue(screen.contains("private fun settingsSecondaryToastMessage(message: String, chinese: Boolean): String"))
    }

    @Test
    fun finalIdentityCheckPrecedesProviderPublication() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        val accepted = models.substringAfter("is SettingsSecondaryCredentialOutcome.Accepted ->", "")
        val beforeRow = accepted.substringBefore("val provider = ProviderUi(", "")
        val guard = beforeRow.substringAfter("admitProviderId(stableProviderId(draft))", "")
            .substringAfter("pending.credential.isEchoedIn(id)", "")
        assertTrue(guard.contains("pending.credential.isEchoedIn(draft.name)"))
        assertTrue(guard.contains("return rejectProviderIdentity("))
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        // Provider rows render inside the grouped per-kind retained-row loop (retainedRows.forEach),
        // not a flat state.providers.forEach; the real call passes the five ProviderRow arguments.
        assertTrue(screen.contains("retainedRows.forEach { provider ->"))
        assertTrue(screen.substringAfter("retainedRows.forEach { provider ->", "").contains("ProviderRow(provider, !state.isOverlayOpen, onIntent, onRequestDelete, chinese)"))
        assertTrue(screen.contains("testTag(SettingsSecondarySemantics.provider(provider.id))"))
        assertFalse(beforeRow.contains("SettingsSecondaryEffect.AutoSave("))
    }

    @Test
    fun developerPipelineKeepsPerModeStableIdsProviderContainerAnimationAndPolishBoundary() {
        val root = locateSettingsRoot()
        val screen = root.resolve("SettingsSecondaryScreen.kt").readText()
        val semantics = root.resolve("SettingsSecondarySemantics.kt").readText()
        val models = root.resolve("SettingsSecondaryModels.kt").readText()

        // DEV-01 item 1: the provider's frozen identity (providerGroup -> kind) and displaySection
        // preserve the real capability in every pipeline; an ASR record stays ASR instead of being
        // folded into OMNI. displaySection returns null for the group the active pipeline does not
        // apply, so that section is omitted; the multimodal empty-state caption still appears on an
        // ASR-only list.
        assertTrue(models.contains("internal fun ProviderUi.providerGroup("))
        assertTrue(models.contains("internal fun ProviderUi.providerGroup(@Suppress(\"UNUSED_PARAMETER\") pipeline: PipelineMode): ProviderKind = kind"))
        assertTrue(models.contains("internal fun ProviderUi.displaySection(pipeline: PipelineMode): ProviderKind?"))
        assertTrue(models.contains("PipelineMode.TRADITIONAL -> if (kind == ProviderKind.OMNI) null else kind"))
        assertTrue(models.contains("PipelineMode.MULTIMODAL -> if (kind == ProviderKind.ASR) null else kind"))
        assertTrue(screen.contains("val rows = visibleProviders.filter { it.displaySection(state.pipeline) == kind }"))
        assertFalse(models.contains("kind == ProviderKind.ASR && pipeline == PipelineMode.MULTIMODAL -> ProviderKind.OMNI"))
        assertFalse(models.contains("if (kind == ProviderKind.ASR) ProviderKind.OMNI else kind"))

        // DEV-01 item 2: each pipeline segment owns an independent semantics node (its own Tab role,
        // selected state, disabled marker and stableId testTag) bound to the operable segment under
        // the shared PIPELINE control tag. The node's onClick commits the same mode the control's
        // pointer selection commits; keyboard activation (Enter, NumPadEnter, Spacebar, D-pad center)
        // reuses that same commit path, and a disabled segment never commits. No second gesture source
        // is attached to the overlay Row. Rows are retained through an AnimatedVisibility exit so a
        // middle/last row removal or pipeline-switch change settles after the exit; reduced motion
        // zeroes the enter/exit duration. Captions split the search no-match hint, the configured-
        // empty multimodal state and the independent OMNI direct-audio note.
        assertTrue(semantics.contains("fun pipelineMode(mode: String): String = \"\$PIPELINE.mode.\$mode\""))
        assertTrue(screen.contains("Row(Modifier.matchParentSize().selectableGroup())"))
        assertTrue(screen.contains("testTag(SettingsSecondarySemantics.pipelineMode(mode.stableId))"))
        assertTrue(screen.contains("role = Role.Tab"))
        assertTrue(screen.contains("selected = index == acceptedModeIndex.value"))
        assertTrue(screen.contains("val commitMode: (Int) -> Unit"))
        assertTrue(screen.contains("if (!enabled) disabled()"))
        assertTrue(screen.contains("if (enabled) commitMode(index)"))
        assertTrue(screen.contains(".focusable(enabled = enabled)"))
        assertTrue(screen.contains(".onFocusChanged {"))
        assertTrue(screen.contains(".onKeyEvent { event ->"))
        assertTrue(screen.contains("Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter ->"))
        assertTrue(screen.contains("armed = null"))
        assertTrue(screen.contains("if (!event.nativeKeyEvent.isCanceled) commitMode(index)"))
        assertTrue(screen.contains("visibleProviders: List<ProviderUi>,"))
        assertTrue(screen.contains("searchActive: Boolean,"))
        assertTrue(screen.contains("searchActive,"))
        assertFalse(screen.contains("state.copy(providers = visibleProviders)"))
        assertTrue(screen.contains(".animateContentSize(animationSpec = providersAnimationSpec)"))
        assertTrue(screen.contains("val providersAnimationSpec: FiniteAnimationSpec<IntSize>"))
        assertTrue(screen.contains("tween<IntSize>(durationMillis = 0)"))
        assertTrue(screen.contains("tokens.motion.reduced"))
        assertTrue(screen.contains("val providerMotionMillis = if (tokens.motion.reduced) 0 else tokens.motion.panelMillis"))
        assertTrue(screen.contains("val providerEnter = fadeIn(tween(durationMillis = providerMotionMillis))"))
        assertTrue(screen.contains("val providerExit = fadeOut(tween(durationMillis = providerMotionMillis))"))
        assertTrue(screen.contains("var retainedProviders by remember { mutableStateOf<List<ProviderUi>>(emptyList()) }"))
        assertTrue(screen.contains("AnimatedVisibility("))
        assertTrue(screen.contains("visible = rows.any { it.id == provider.id }"))
        assertTrue(screen.contains("key(provider.id)"))
        assertTrue(screen.contains("val multimodalRows = state.providers.filter {"))
        assertTrue(screen.contains("it.displaySection(state.pipeline) == ProviderKind.OMNI"))
        assertTrue(screen.contains("if (searchActive && visibleProviders.isEmpty()) {"))
        assertTrue(screen.contains("No providers match this search."))
        assertTrue(screen.contains("Multimodal providers process speech input directly."))

        // Review item 3: auto-polish capability gap is marked explicitly as disabled; the row
        // emits no intent, no save and no persisted state. The frozen UiState still has no polish
        // field or switch intent in the models layer.
        assertTrue(semantics.contains("const val POLISH = \"\$DEVELOPER_SECTION.polish\""))
        assertTrue(screen.contains("testTag(SettingsSecondarySemantics.POLISH)"))
        assertTrue(screen.contains("enabled = false,"))
        assertFalse(models.contains("val polish"))
        assertFalse(models.contains("Polish"))
        assertFalse(screen.contains("SettingsSecondaryIntent.SetPolish"))
        assertFalse(screen.contains("SettingsSecondaryIntent.TogglePolish"))
    }

    @Test
    fun configurationActionsShareTheScrollableImeSafeViewport() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val sheet = screen.substringAfter("private fun BoxScope.ProviderConfigurationSheet(", "")
            .substringBefore("private fun BoxScope.SettingsPortalSurface(")
        assertTrue(sheet.contains("SettingsPortalSurface(SettingsSecondarySemantics.PROVIDER_CONFIG, high = true, chinese = chinese)"))
        val feedback = sheet.substringAfter("SettingsSecondarySemantics.PROVIDER_VALIDATION", "").substringBefore("Row(")
        assertTrue(feedback.contains("maxLines = 3"))
        assertTrue(feedback.contains("overflow = TextOverflow.Ellipsis"))
        val actions = sheet.substringAfter("Row(", "")
        assertTrue(actions.contains("SettingsSecondaryIntent.CloseOverlay"))
        assertTrue(actions.contains("SettingsSecondaryIntent.ValidateProvider"))
        assertTrue(actions.contains("enabled = !validationPending"))
        assertTrue(sheet.contains("mutableStateOf<ProviderInput?>(null)"))
        assertTrue(sheet.contains("value = field?.text.orEmpty()"))
        assertTrue(sheet.contains("field = current"))
        assertTrue(sheet.contains("password()"))
        assertTrue(sheet.contains("visualTransformation = PasswordVisualTransformation()"))
        assertFalse(screen.contains("rememberSaveable"))
        assertFalse(screen.contains("revealForCredentialAdapter"))
        assertTrue(actions.contains("enabled = !validationPending && draft.hasCurrentEdit(field?.edit)"))
        assertTrue(actions.contains("if (!validationPending && draft.hasCurrentEdit(field?.edit))"))
        val portal = screen.substringAfter("private fun BoxScope.SettingsPortalSurface(", "")
            .substringBefore("private fun BoxScope.SettingsToast(")
        assertTrue(portal.contains(".imePadding()"))
        assertFalse(portal.contains("if (high) Modifier.imePadding()"))
        assertTrue(portal.contains("contentDescription = if (chinese) \"底层设置已隐藏\" else \"Underlying settings hidden\""))
        assertTrue(portal.contains("if (high) \"提供商配置面板\" else \"设置门户菜单\""))
        assertTrue(portal.contains("val viewport = Modifier.verticalScroll(rememberScrollState())"))
        assertTrue(portal.substringAfter(".then(viewport)", "").contains("content()"))
    }

    @Test
    fun retryAndCompletedNegativeHaveDifferentModelLabels() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val model = screen.substringBefore("SettingsSecondarySemantics.MODEL_CHECK")
        assertTrue(model.contains("state.voice.model.retryableFailure -> \"Retry model check\""))
        assertTrue(model.contains("state.voice.model.checked -> \"Model unavailable\""))
        assertTrue(model.contains("state.voice.model.available -> \"Model ready\""))
        assertTrue(model.contains("busy = state.voice.model.checking"))
    }

    @Test
    fun tierAndPositionLabelsOnlyExtendKeyboardSearch() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val keyboard = screen.substringAfter("val keyboardMatches = queryIsBlank && group == SettingsSecondarySectionGroup.KEYBOARD ||", "")
            .substringBefore("val developerMatches")
        assertTrue(screen.contains("VOICE_BUTTON_POSITION_LABEL_ZH"))
        assertTrue(screen.contains("VOICE_BUTTON_POSITION_LABEL"))
        // The selected-position row renders the localized display label from the upstream row model;
        // the stable English label stays the search match keyword source.
        assertTrue(screen.contains("it.displayLabel(copy.chinese)"))
        assertTrue(keyboard.contains("settingsSecondaryNormalizedQuery(VOICE_BUTTON_POSITION_LABEL)"))
        assertTrue(keyboard.contains("settingsSecondaryNormalizedQuery(VOICE_BUTTON_POSITION_LABEL_ZH)"))
        assertEquals("Voice button position", VOICE_BUTTON_POSITION_LABEL)
        assertEquals("语音按键位置", VOICE_BUTTON_POSITION_LABEL_ZH)
        assertTrue(keyboard.contains("DictusHapticLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) }"))
        assertTrue(keyboard.contains("DictusVolumeLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) }"))
        assertTrue(keyboard.contains("DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.label) }"))
        assertTrue(keyboard.contains("DictusHapticLevel.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) }"))
        assertTrue(keyboard.contains("DictusVolumeLevel.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) }"))
        assertTrue(keyboard.contains("DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) }"))
        val positions = DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.label) }
        assertEquals(listOf("top bar", "bottom right"), positions)
        val zhPositions = DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.zhLabel) }
        assertEquals(listOf("顶栏", "右下角"), zhPositions)
        val labels = DictusHapticLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
            DictusVolumeLevel.entries.map { settingsSecondaryNormalizedQuery(it.label) } +
            positions
        assertTrue(settingsSecondarySectionMatches("light", labels))
        labels.forEach { label ->
            assertTrue(settingsSecondarySectionMatches(label, labels))
            assertFalse(settingsSecondaryProviderMatches("Cloud", label))
            assertTrue(settingsSecondaryProviderMatches("Cloud $label", label))
        }
        assertFalse(settingsSecondarySectionMatches("cloud", labels))
        assertTrue(screen.contains("settingsSecondaryProviderMatches(it.name, normalizedQuery)"))

        // The stable entry locators seed the section match: Typing and Installation locators
        // appear in the keyboard-section keyword list, while Voice and Developer keep their
        // own sections. The provider match contract above is unchanged.
        assertTrue(keyboard.contains("\"typing\""))
        assertTrue(keyboard.contains("\"installation\""))
        assertTrue(settingsSecondarySectionMatches(
            settingsSecondaryNormalizedQuery("typing"),
            listOf("typing", "installation"),
        ))
        assertTrue(settingsSecondarySectionMatches(
            settingsSecondaryNormalizedQuery("installation"),
            listOf("typing", "installation"),
        ))
        assertTrue(settingsSecondarySectionMatches(
            settingsSecondaryNormalizedQuery("voice"),
            listOf("voice"),
        ))
        assertTrue(settingsSecondarySectionMatches(
            settingsSecondaryNormalizedQuery("developer"),
            listOf("developer"),
        ))

        // Review item 7: the real entry seeds the query from the stable locale-independent
        // locator rather than the localized title; Voice, Keyboard/Typing/Installation and
        // Developer each keep their own section after the initial seed, after clearing the
        // query and after typing then returning to the locator. Matching runs the shared
        // production matcher on the entry locator tokens under both languages, so a rollback
        // to the localized title would drop the target group under one locale.
        listOf(
            SettingsEntry.Voice to listOf("voice"),
            SettingsEntry.Keyboard to listOf("keyboard", "typing", "installation"),
            SettingsEntry.Typing to listOf("keyboard", "typing", "installation"),
            SettingsEntry.Installation to listOf("keyboard", "typing", "installation"),
            SettingsEntry.Developer to listOf("developer"),
        ).forEach { (entry, keywords) ->
            val locator = settingsEntryLocator(entry)
            // Initial seed: the locator token matches its own section.
            assertTrue(
                settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(locator), keywords),
            )
            // Clearing to blank returns to the unfiltered section list.
            assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(""), keywords))
            // Typing a short prefix and returning to the locator still matches the section.
            assertTrue(
                settingsSecondarySectionMatches(
                    settingsSecondaryNormalizedQuery("$locator extra"),
                    keywords,
                ),
            )
            assertTrue(
                settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(locator), keywords),
            )
            // The localized title must not be used as the seed query: it differs from the
            // stable locator under zh and en, and a title-seeded match would depend on the
            // translated label appearing in the stable keyword list.
            assertNotEquals(locator, SettingsEntry.titleFor(entry, Locale("zh", "CN")))
            assertNotEquals(locator, SettingsEntry.titleFor(entry, Locale("en", "US")))
        }

        // Canonical English tier labels remain pinned; display labels switch by interface language.
        assertEquals(
            DictusHapticLevel.entries.map { it.label },
            DictusHapticLevel.entries.map { it.displayLabel(chinese = false) },
        )
        assertEquals(
            DictusVolumeLevel.entries.map { it.label },
            DictusVolumeLevel.entries.map { it.displayLabel(chinese = false) },
        )
        assertEquals(
            DictusHapticLevel.entries.map { it.zhLabel },
            DictusHapticLevel.entries.map { it.displayLabel(chinese = true) },
        )
        assertEquals(
            DictusVolumeLevel.entries.map { it.zhLabel },
            DictusVolumeLevel.entries.map { it.displayLabel(chinese = true) },
        )
        // Each feedback tier row exposes four clickable labelled controls; every tier carries its
        // own read-screen name, and the preview mode capsule announces its explicit default mode.
        assertTrue(screen.contains("tierLabels = DictusHapticLevel.entries.map { it.displayLabel(copy.chinese) }"))
        assertTrue(screen.contains("tierLabels = DictusVolumeLevel.entries.map { it.displayLabel(copy.chinese) }"))
        assertTrue(screen.contains("contentDescription = \"\$accessibilityPrefix: \$tierLabel\""))
        assertTrue(screen.contains("contentDescription = \"\$modePrefix: \$modeLabel\""))
        // The preview non-interactive notice and the mode capsule read out follow the active
        // interface language; neither the English nor the Chinese copy is pinned to the other.
        assertTrue(screen.contains("val previewCopy = SettingsSecondaryCopy(settingsSecondaryChinese())"))
        assertTrue(screen.contains("contentDescription = previewCopy.previewDescription"))
        assertTrue(screen.contains("ModeCapsule(KEYBOARD_PREVIEW_MODE_LABEL, previewCopy.chinese)"))
        // Visible Chinese control titles are searchable from this section; English control names
        // remain covered by the English keywords above.
        val keyboardKeywords = listOf(
            "键盘", "键盘高度", "震动", "按键音", "音量", "重置", "语音按键位置",
        )
        listOf("\"键盘\"", "\"键盘高度\"", "\"震动\"", "\"按键音\"", "\"音量\"", "\"重置\"", "\"语音按键位置\"")
            .forEach { keyword -> assertTrue("Keyboard search must include $keyword", keyboard.contains(keyword)) }
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("键盘高度"), keyboardKeywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("按键音"), keyboardKeywords))
        assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("重置"), keyboardKeywords))
        assertFalse(settingsSecondaryProviderMatches("Cloud", settingsSecondaryNormalizedQuery("震动")))
    }

    @Test
    fun pickerAndCaptureCancelRemainInsideTheScrollablePortal() {
        val screen = locateSettingsRoot().resolve("SettingsSecondaryScreen.kt").readText()
        val capture = screen.substringAfter("private fun BoxScope.CaptureMethodPortal(", "")
            .substringBefore("private fun BoxScope.ProviderPickerPortal(")
        val picker = screen.substringAfter("private fun BoxScope.ProviderPickerPortal(", "")
            .substringBefore("private fun BoxScope.ProviderConfigurationSheet(")
        assertTrue(capture.substringAfter("SettingsPortalSurface(SettingsSecondarySemantics.CAPTURE_METHOD_PORTAL, chinese = chinese)", "")
            .contains("CloseOverlayButton(onIntent, chinese)"))
        assertTrue(picker.substringAfter("SettingsPortalSurface(SettingsSecondarySemantics.PROVIDER_PICKER, chinese = chinese)", "")
            .contains("SettingsSecondaryIntent.CancelProviderPicker"))
        val portal = screen.substringAfter("private fun BoxScope.SettingsPortalSurface(", "")
            .substringBefore("private fun BoxScope.SettingsToast(")
        assertTrue(portal.substringAfter(".imePadding()", "")
            .substringAfter("val viewport = Modifier.verticalScroll(rememberScrollState())", "")
            .substringAfter(".then(viewport)", "").contains("content()"))
    }

    @Test
    fun engineChangeUsesToastOwnershipNotNotificationText() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        val selection = models.substringAfter("is SettingsSecondaryIntent.SelectVoiceEngine ->", "")
            .substringBefore("SettingsSecondaryIntent.CheckVoiceModel ->")
        assertTrue(selection.contains("engineChanged && state.modelToast"))
        assertTrue(selection.contains("state.copy(toast = null)"))
        assertTrue(models.contains("if (preserveNewerProviderRemoval) next else next.withModelToast(feedback)"))
        assertTrue(models.contains("if (preserveNewerProviderRemoval) next else next.withModelToast(message)"))
    }

    @Test
    fun echoAndRejectionChecksShareFullCaseMappingsAndClosedRetryGrammar() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        assertTrue(models.contains("internal fun revealForCredentialAdapter(): String = value"))
        assertTrue(models.contains("Normalizer.normalize(text, Normalizer.Form.NFD)"))
        assertTrue(models.contains("Normalizer.normalize(decomposed.lowercase().uppercase(), Normalizer.Form.NFD)"))
        assertTrue(models.contains("uppercase(DOT_LOCALE) == lower.uppercase(DOT_LOCALE)"))
        assertTrue(models.contains("mapped.filterIndexed { index, _ -> index !in optional }"))
        assertTrue(models.contains("evidence.codePointCount(0, evidence.length) < MIN_LENGTH / 2"))
        assertTrue(models.contains("when (Character.getType(point))"))
        assertTrue(models.contains("expandedFirst(text: String): String = folded(text.uppercase())"))
        assertTrue(models.contains("setOf(folded(text), expandedFirst(text))"))
        val guard = models.substringAfter("private fun containsForm(", "").substringBefore("internal fun redactFrom")
        assertTrue(guard.contains("val fields = comparisonForms(text)"))
        assertTrue(guard.contains("fields.any { field -> targets.any { target -> field.contains(target) } }"))
        val beforeBases = guard.substringBefore("val needle = bases(target)")
        assertTrue(beforeBases.contains("val projectedFields = fields.map(::withoutDots)"))
        assertTrue(beforeBases.contains("val projectedTargets = targets.mapNotNull(::dotlessTarget)"))
        assertTrue(beforeBases.contains("projectedTargets.any { key -> projectedFields.any { it.contains(key) } }"))
        val projection = guard.substringAfter("for (target in targets)", "")
        assertTrue(projection.contains("val needle = bases(target)"))
        assertTrue(projection.contains("for (field in fields)"))
        assertFalse(projection.contains("needle.codePointCount(0, needle.length) > 1"))
        assertTrue(projection.contains("if (hasMarkedSpan(field, target, needle)) return true"))
        assertTrue(projection.contains("val minimumDots = dots - optionalDots(target).size"))
        assertTrue(projection.contains("if (foundDots - optionalCount > dots && !outerRun) break"))
        assertTrue(projection.contains("needle.codePointAt(matched) != point"))
        assertTrue(projection.contains("if (count <= (required[point] ?: 0))"))
        assertTrue(projection.contains("matched == needle.length && remaining == 0 && foundDots >= minimumDots"))
        assertFalse(projection.contains("field.length - haystack.length"))
        assertFalse(projection.contains("MIN_LENGTH"))
        val matcher = models.substringAfter("private fun matchingSpans(").substringBefore("internal fun isEchoedIn")
        assertFalse(matcher.contains("bases("))
        assertTrue(models.contains("if (!isMark(point)) append(mapped, index, next)"))
        assertTrue(models.contains("containsForm(text, targets) || echoSpans(text, targets)?.isEmpty() != true"))
        assertTrue(models.contains("val targets = comparisonForms(value)"))
        assertTrue(models.contains("val spans = echoSpans(message, targets) ?: return VALIDATION_FALLBACK"))
        assertTrue(models.contains("matchingSpans(text, target, ::folded) ?: return null"))
        assertTrue(models.contains("matchingSpans(text, target, ::expandedFirst) ?: return null"))
        assertTrue(models.contains("weight(fold(text.substring(index, next)))"))
        assertTrue(models.contains("start = text.offsetByCodePoints(start, 1)"))
        assertTrue(models.contains("budget -= candidate - start"))
        assertTrue(models.contains("if (budget < 0) return null"))
        assertTrue(models.contains("val expected = dotlessTarget(target)"))
        assertTrue(models.contains("val mapped = fold(text.substring(start, candidate))"))
        assertTrue(models.contains("mapped == target || (expected != null && withoutDots(mapped) == expected)"))
        assertTrue(models.contains("if (span.first < copied) return VALIDATION_FALLBACK"))
        assertTrue(models.contains("if (containsForm(result, targets)) return VALIDATION_FALLBACK"))
        assertTrue(models.contains("if (isEchoedIn(redacted)) VALIDATION_FALLBACK"))
        assertTrue(models.contains("[0-9]{1,8} ?(?:ms|milliseconds?)"))
        assertTrue(models.contains("[0-9]{1,3} ?(?:s|sec|seconds?|min|minutes?|hours?)"))
        assertTrue(models.contains("hints.none() && SAFE_NETWORK_RETRY.matches(redacted)"))
        assertTrue(models.contains("val safeNetworkRetry = closedRetry && withoutSecrets == redacted"))
        assertTrue(models.contains("!safeNetworkRetry && !SAFE_LABELED_FEEDBACK.matches(withoutSecrets)"))
    }

    @Test
    fun admissionBoundsPrecedeScanningAndFallbackSelection() {
        val models = locateSettingsRoot().resolve("SettingsSecondaryModels.kt").readText()
        val row = models.substringAfter("data class ProviderUi(", "").substringBefore("\n}")
        val idLimit = row.indexOf("require(id.length <= 2 * SETTINGS_SECONDARY_MAX_PROVIDER_ID_CODE_POINTS)")
        val nameLimit = row.indexOf("require(name.length <= 2 * SETTINGS_SECONDARY_MAX_PROVIDER_NAME_CODE_POINTS)")
        assertTrue(idLimit >= 0 && nameLimit >= 0)
        val boundsEnd = maxOf(idLimit, nameLimit)
        for (scan in listOf(".isNotBlank(", ".isBlank(", ".trim(", ".codePointCount(")) {
            assertTrue(row.indexOf(scan) == -1 || row.indexOf(scan) > boundsEnd)
        }
        for (field in listOf("id", "name")) {
            assertTrue(row.indexOf("$field.isNotBlank()") > boundsEnd)
            assertTrue(row.indexOf("$field.codePointCount(0, $field.length)") > boundsEnd)
        }
        val admission = models.substringAfter("internal fun admitProviderId(", "").substringBefore("\n}")
        val ceiling = admission.indexOf("id.length > 2 * SETTINGS_SECONDARY_MAX_PROVIDER_ID_CODE_POINTS")
        val count = admission.indexOf("id.codePointCount(0, id.length)")
        assertTrue(ceiling >= 0 && count > ceiling)
        assertTrue(admission.indexOf("id.isBlank()") > count && admission.indexOf("id.trim()") > count)
        val prefix = models.substringAfter("internal fun String.takeCodePoints(", "").substringBefore("\n}")
        assertFalse(prefix.contains("codePointCount"))
        assertTrue(prefix.contains("repeat(maxCodePoints)"))
        assertTrue(models.contains("value?.takeCodePoints(SETTINGS_SECONDARY_MAX_VALIDATION_MESSAGE_CODE_POINTS)?.takeUnless { it.isBlank() }"))
        assertTrue(models.contains("return boundedCompletedModelCheckMessage(value) ?: fallback"))
    }

    @Test
    fun secondaryScreenReceivesEffectiveLanguageAndLocalizesVoiceKeyboardCopy() {
        val root = locateSettingsRoot()
        val screen = root.resolve("SettingsSecondaryScreen.kt").readText()
        val models = root.resolve("SettingsSecondaryModels.kt").readText()
        val assembly = root.resolve("../assembly/SecondarySettings.kt").readText()

        // The resolved preview language reaches the actual screen, not only the
        // unavailable outer destination.
        assertTrue(assembly.contains("chinese = chinese,"))
        assertTrue(screen.contains("chinese: Boolean,"))

        // Screen title and search placeholder / accessibility description bilingual.
        assertTrue(screen.contains("if (chinese) \"设置\" else \"Settings\""))
        assertTrue(screen.contains("if (chinese) \"搜索设置\" else \"Search settings\""))

        // Voice section: section title, engine, model, microphone and capture labels
        // together with their accessibility descriptions.
        listOf(
            "语音", "语音引擎",
            "正在检查模型…", "重试模型检查", "模型就绪", "模型不可用", "检查模型",
            "检查语音模型", "麦克风权限", "请求麦克风权限", "采集：", "采集方式",
        ).forEach { assertTrue("Voice copy missing: $it", screen.contains(it)) }

        // Keyboard section: title, height, button position, vibration, volume and reset.
        listOf(
            "键盘", "键盘高度", "语音按钮位置", "震动", "音量", "重置键盘", "重置键盘设置",
        ).forEach { assertTrue("Keyboard copy missing: $it", screen.contains(it)) }

        // Display-only localized enum labels live in the models helpers; the stable
        // English label stays the search match keyword source, so section filtering and
        // provider matching are untouched.
        listOf(
            "系统语音", "按住说话", "点按切换", "自动", "左", "右", "低", "中", "高", "最高",
        ).forEach { assertTrue("Localized enum label missing: $it", models.contains(it)) }
        assertTrue(models.contains("internal fun VoiceEngine.localizedLabel(chinese: Boolean)"))
        assertTrue(models.contains("internal fun CaptureMethod.localizedLabel(chinese: Boolean)"))
        assertTrue(models.contains("internal fun DictusVoiceButtonPosition.localizedLabel(chinese: Boolean)"))
        assertTrue(models.contains("internal fun DictusSnapLevel.localizedLabel(chinese: Boolean)"))
        assertEquals("Voice button position", VOICE_BUTTON_POSITION_LABEL)
        assertEquals(
            listOf("left", "right"),
            DictusVoiceButtonPosition.entries.map { settingsSecondaryNormalizedQuery(it.label) },
        )
    fun secondaryReturnRestoresLocatorSeedForVoiceKeyboardDeveloperInBothLocales() {
        // Review item 7: the seed and the back-assignment live in the real SecondarySettings
        // Composable, not in a test-assembled keyword list. On back press, an active overlay is
        // closed first; otherwise a non-empty edited query resets to the stable entry locator,
        // so the section list returns to the entry's own group after typing then returning.
        val root = locateSettingsRoot()
        val secondary = root.resolve("../../assembly/SecondarySettings.kt").readText()
        assertTrue(secondary.contains("var query by remember(entry) { mutableStateOf(settingsEntryLocator(entry)) }"))
        assertTrue(secondary.contains("val clearQuery = query != settingsEntryLocator(entry) && query.isNotEmpty()"))
        assertTrue(secondary.contains("clearQuery -> query = settingsEntryLocator(entry)"))

        listOf(
            SettingsEntry.Voice to listOf("voice"),
            SettingsEntry.Keyboard to listOf("keyboard", "typing", "installation"),
            SettingsEntry.Developer to listOf("developer"),
        ).forEach { (entry, keywords) ->
            val locator = settingsEntryLocator(entry)
            listOf(Locale("zh", "CN"), Locale("en", "US")).forEach { locale ->
                // The localized title must not be used as the seed query: it differs from the
                // stable locator under zh and en, and a title-seeded match would depend on the
                // translated label appearing in the stable keyword list.
                assertNotEquals(locator, SettingsEntry.titleFor(entry, locale))
            }
            // Initial seed, blank clear, typed prefix, and the return-restored locator all match
            // the entry's own section through the shared production matcher.
            assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(locator), keywords))
            assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(""), keywords))
            assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery("$locator extra"), keywords))
            assertTrue(settingsSecondarySectionMatches(settingsSecondaryNormalizedQuery(locator), keywords))
        }
    }

    private fun locateSettingsRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/secondary/settings") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate settings secondary source root from $cwd")
    }
}
