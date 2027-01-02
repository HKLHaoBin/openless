package com.openless.app.mainui.compose.assembly

import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.openless.app.OpenLessAppContext
import com.openless.app.mainui.compose.designsystem.OpenLessEmptyState
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.openlessIsChinese
import com.openless.app.mainui.compose.account.AccountSettingsIntent
import com.openless.app.mainui.compose.account.AccountPageActions
import com.openless.app.mainui.compose.account.AccountSettingsScreen
import com.openless.app.mainui.compose.account.AccountPageState
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsIntent
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsScreen
import com.openless.app.mainui.compose.keyboard.KeyboardSettingsState
import com.openless.app.mainui.compose.routes.about.AboutSettingsEntry
import com.openless.app.mainui.compose.routes.about.AboutVersionInfo
import com.openless.app.mainui.compose.routes.about.HelpSettingsScreen
import com.openless.app.mainui.compose.routes.about.LicenseAttributions
import com.openless.app.mainui.compose.routes.about.LicenseDetail
import com.openless.app.mainui.compose.routes.about.LicenseDetailLoad
import com.openless.app.mainui.compose.routes.about.LicenseDetailScreen
import com.openless.app.mainui.compose.routes.about.LicensesSettingsScreen
import com.openless.app.mainui.compose.routes.about.PrivacySettingsScreen
import com.openless.app.mainui.compose.routes.about.ReleaseNotesSettingsScreen
import com.openless.app.mainui.compose.secondary.settings.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

internal enum class PreviewStatus(val message: String) {
    Preview("Voice, keyboard and pipeline previews only. Changes are not applied."),
    ModelUnavailable("Model verification unavailable. Preview not applied."),
    ProviderUnavailable("Provider changes unavailable. Nothing was saved."),
    PermissionGranted("Microphone permission granted. Preview not applied."),
    PermissionDenied("Microphone permission denied. Retry or check system settings."),
    PermissionUnavailable("Cannot request microphone permission. Check system settings."),
}

internal enum class SettingsSurface { Sections, Capture, Editor, Picker }

internal class SettingsSession(modelId: Long, credentialId: Long, surface: SettingsSurface) {
    // Only request fences survive recreation. Never promote a preview to a committed snapshot.
    var state by mutableStateOf(restoreSettingsSecondary(SettingsSecondaryUiState().persisted().copy(
        nextModelCheckRequestId = modelId,
        nextCredentialValidationRequestId = credentialId,
    )))
        private set
    var status by mutableStateOf(PreviewStatus.Preview)

    init {
        // Restore only where the user was, never the contents of the editor.
        if (surface == SettingsSurface.Capture) {
            state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenCaptureMethodPortal).state
        }
        if (surface == SettingsSurface.Editor || surface == SettingsSurface.Picker) {
            state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenProviderConfiguration(null)).state
            if (surface == SettingsSurface.Picker) {
                state = reduceSettingsSecondary(state, SettingsSecondaryIntent.OpenProviderPicker).state
            }
        }
    }

    fun dispatch(intent: SettingsSecondaryIntent, microphone: () -> Unit) {
        val before = state
        val step = reduceSettingsSecondary(before, intent)
        val next = step.state
        // SettingsToast announces a save; only show inline results from these partial capabilities.
        state = when (val effect = step.effect) {
            null -> next
            is SettingsSecondaryEffect.AutoSave -> {
                if (intent is SettingsSecondaryIntent.ToggleProvider) {
                    status = PreviewStatus.ProviderUnavailable
                    before
                } else {
                    status = PreviewStatus.Preview
                    next
                }
            }
            is SettingsSecondaryEffect.DeleteProvider, is SettingsSecondaryEffect.RestoreProvider -> {
                status = PreviewStatus.ProviderUnavailable
                before
            }
            is SettingsSecondaryEffect.CheckVoiceModel -> {
                status = PreviewStatus.ModelUnavailable
                reduceSettingsSecondary(next, SettingsSecondaryIntent.ModelCheckCompleted(
                    effect.request.requestId, effect.request.engine,
                    SettingsSecondaryModelCheckOutcome.Failed("Model check unavailable"),
                )).state
            }
            is SettingsSecondaryEffect.Platform -> when (val request = effect.intent) {
                SettingsSecondaryPlatformIntent.RequestMicrophonePermission -> {
                    microphone()
                    next
                }
                is SettingsSecondaryPlatformIntent.ValidateProviderCredential -> {
                    // Its attached auto-save is conditional on validation, never a storage request here.
                    status = PreviewStatus.ProviderUnavailable
                    reduceSettingsSecondary(next, SettingsSecondaryIntent.CredentialValidationCompleted(
                        request.requestId, request.draft,
                        SettingsSecondaryCredentialOutcome.Rejected("Validation unavailable. Nothing was saved."),
                    )).state
                }
            }
        }.copy(toast = null)
    }
}

internal fun previewStatusMessage(status: PreviewStatus, chinese: Boolean): String = when (status) {
    PreviewStatus.Preview -> if (chinese) "语音、键盘与流水线仅为预览，改动不会生效。" else "Voice, keyboard and pipeline previews only. Changes are not applied."
    PreviewStatus.ModelUnavailable -> if (chinese) "模型校验暂不可用，预览未生效。" else "Model verification unavailable. Preview not applied."
    PreviewStatus.ProviderUnavailable -> if (chinese) "提供方改动暂不可用，未保存任何内容。" else "Provider changes unavailable. Nothing was saved."
    PreviewStatus.PermissionGranted -> if (chinese) "麦克风权限已授予，预览未生效。" else "Microphone permission granted. Preview not applied."
    PreviewStatus.PermissionDenied -> if (chinese) "麦克风权限被拒绝，重试或检查系统设置。" else "Microphone permission denied. Retry or check system settings."
    PreviewStatus.PermissionUnavailable -> if (chinese) "无法申请麦克风权限，请检查系统设置。" else "Cannot request microphone permission. Check system settings."
}

private fun unavailableDestinationTitle(entry: SettingsEntry, languageTag: String?): String =
    settingsEntryTitle(entry, languageTag)

/**
 * Saveable identity for a selected license detail: name and license are stable strings.
 * The saver stores and restores the detail value held inside the MutableState; it does not
 * save the MutableState shell itself, which is what rememberSaveable's stateSaver expects.
 */
private val LicenseDetailSaver = Saver<LicenseDetail?, Any>(
    save = { detail -> detail?.let { listOf(it.name, it.license) } },
    restore = { saved ->
        val fields = saved as? List<*> ?: return@Saver null
        if (fields.size != 2) return@Saver null
        LicenseDetail(fields[0] as String, fields[1] as String)
    },
)

/**
 * Help & about secondary pages for Issue #74. Each page owns its own back action via
 * [ChildPage]; the host's saveable entry selection restores the exact page on return.
 * Content is static presentation data; external links and mail composition remain
 * native-owned and are not opened from Compose.
 */
@Composable
private fun AboutSettingsPage(entry: SettingsEntry, close: () -> Unit) {
    val aboutEntry = when (entry) {
        SettingsEntry.Help -> AboutSettingsEntry.Help
        SettingsEntry.ReleaseNotes -> AboutSettingsEntry.ReleaseNotes
        SettingsEntry.Privacy -> AboutSettingsEntry.Privacy
        SettingsEntry.Licenses -> AboutSettingsEntry.Licenses
        else -> return
    }
    val version = AboutVersionInfo.fromBuildConfig()
    val attributions = LicenseAttributions.current
    // The list-level scroll state is owned above the detail/list swap: opening a license detail
    // disposes the list page, but this holder survives so returning restores the prior list
    // scroll position instead of rebuilding the list from the top. The detail pane keeps its own
    // scroll state.
    val listScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalView.current.findViewTreeOnBackPressedDispatcherOwner()?.lifecycle
    var selectedLicense by rememberSaveable(stateSaver = LicenseDetailSaver) { mutableStateOf<LicenseDetail?>(null) }
    var licenseLoad by remember { mutableStateOf<LicenseDetailLoad>(LicenseDetailLoad.Loading) }
    // Monotonic generation per in-flight read: a result arriving after the detail was closed, the
    // entry switched or a newer retry started is discarded, so a late body cannot overwrite the
    // page currently shown. The pending target identity is matched alongside the generation: a
    // late result for a previously opened attribution must not populate the next detail's shared
    // load state before its own effect resumes.
    var licenseGeneration by remember { mutableStateOf(0) }
    var privacyGeneration by remember { mutableStateOf(0) }
    var licenseJob by remember { mutableStateOf<Job?>(null) }
    var privacyJob by remember { mutableStateOf<Job?>(null) }
    var pendingLicenseTarget by remember { mutableStateOf<LicenseDetail?>(null) }
    // Target whose confirmed Ready body licenseLoad currently holds. Unlike pendingLicenseTarget
    // it survives ON_STOP so a resumed host keeps the retained body instead of resetting it to
    // Loading; the retained Ready text then keeps the detail scroll identity across STOP/START.
    var loadedLicenseTarget by remember { mutableStateOf<LicenseDetail?>(null) }
    // Foreground fence: a packaged read starts only while the page is active. The flag mirrors
    // the host lifecycle, so a composition effect cannot relaunch a read after ON_STOP; the
    // in-flight job itself is cancelled on exit, switch, retry and stop rather than merely
    // invalidated by a generation bump.
    var pageForeground by remember {
        mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true)
    }

    // The chunk loop checkpoints the in-flight IO Job captured for this read, not the page's
    // rememberCoroutineScope: cancelling the sub-task (exit, switch, retry or host stop) must
    // interrupt between chunks even though the parent composition scope stays alive. The `use`
    // block still closes the stream on exit, and the generation/target guard in the launch block
    // discards any late body that escapes cancellation.
    fun readLicenseBody(target: LicenseDetail, readJob: Job): String? {
        val context = OpenLessAppContext.context ?: return null
        val source = licenseSource(target) ?: return null
        return runCatching {
            val stream = when (source) {
                is LicenseSource.Resource -> context.classLoader.getResourceAsStream(source.path)
                is LicenseSource.Asset -> context.assets.open(source.path)
            } ?: return@runCatching null
            stream.bufferedReader().use { reader ->
                buildString {
                    val buffer = CharArray(4096)
                    while (true) {
                        // Check this read's own Job between chunks; the page scope outlives the
                        // cancelled sub-task and cannot serve as the cancellation checkpoint.
                        readJob.ensureActive()
                        val read = reader.read(buffer)
                        if (read < 0) break
                        append(buffer, 0, read)
                    }
                }
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    var privacyLoad by remember { mutableStateOf<LicenseDetailLoad>(LicenseDetailLoad.Loading) }

    // No packaged privacy policy body ships in the Compose seam yet. The reader returns null
    // without opening a fabricated path; resolvePrivacy reports the policy as a non-retryable
    // unavailable notice, so the UI never offers a retry that cannot recover the missing source.
    val privacyReader = remember {
        LicenseDetailLoad.LicenseTextReader { null }
    }

    // Packaged resource/asset reads run on the IO dispatcher instead of the composition thread:
    // a slow read must not block drawing, back navigation or the return gesture. The resolved
    // state is written back on the composition thread and only for the current generation and
    // pending target.
    fun startLicenseRead(target: LicenseDetail) {
        // Only start a read while the page is active and the target is still the selected detail.
        if (!pageForeground) return
        // Review 6497022779: a body already confirmed Ready for this target must survive a host
        // STOP/START. Resetting it to Loading collapses the detail content height, so the retained
        // reading offset cannot be restored; keep the retained Ready text and its scroll identity,
        // and relaunch only for a target still missing a confirmed body (Loading or Failed).
        // Review 6498510174: match by stable identity (name + license), not object reference: a
        // restored LicenseDetail is a new instance, so reference equality would miss the same entry.
        if (licenseLoad is LicenseDetailLoad.Ready && loadedLicenseTarget == target) return
        val prior = licenseJob
        // A second restore for the same already-loaded target must not relaunch; otherwise the
        // ON_START observer and the selectedLicense effect would each start a read on resume.
        if (prior != null && prior.isActive && pendingLicenseTarget == target) return
        // Switching entry, retrying or opening the next attribution cancels the previous in-flight
        // read before the new job launches, so the retained job reference belongs to the active
        // read and ON_STOP cancels the job still running rather than only the latest overwrite.
        prior?.cancel()
        licenseJob = null
        val generation = ++licenseGeneration
        pendingLicenseTarget = target
        licenseLoad = LicenseDetailLoad.Loading
        licenseJob = scope.launch {
            // Capture this sub-task's own Job: the chunk loop checkpoints it instead of the page
            // composition scope, so cancelling the license read stops the in-flight chunk loop.
            val readJob = requireNotNull(coroutineContext[Job])
            val result = withContext(Dispatchers.IO) {
                LicenseDetailLoad.resolve(target, attributions, { readLicenseBody(it, readJob) }, ::hasPackagedLicenseSource)
            }
            if (generation == licenseGeneration && pendingLicenseTarget == target) licenseLoad = result
            if (generation == licenseGeneration && pendingLicenseTarget == target) loadedLicenseTarget = target
        }
    }

    fun startPrivacyRead() {
        if (!pageForeground) return
        // Mirror the license retention contract: a confirmed Ready policy body survives STOP/START
        // instead of being reset to Loading, so the retained policy detail keeps its scroll
        // identity; the privacy target is the single fixed policy entry and needs no target fence.
        if (privacyLoad is LicenseDetailLoad.Ready) return
        privacyJob?.cancel()
        privacyJob = null
        val generation = ++privacyGeneration
        privacyLoad = LicenseDetailLoad.Loading
        privacyJob = scope.launch {
            val readJob = requireNotNull(coroutineContext[Job])
            val result = withContext(Dispatchers.IO) {
                LicenseDetailLoad.resolvePrivacy {
                    readJob.ensureActive()
                    null
                }
            }
            if (generation == privacyGeneration) privacyLoad = result
        }
    }

    LaunchedEffect(privacyReader) {
        startPrivacyRead()
    }

    // Restore a previously selected license across recreation and re-read its body through the
    // same reader; the saved identity alone does not retain the packaged detail text.
    LaunchedEffect(selectedLicense) {
        val target = selectedLicense ?: run {
            // Leaving the detail invalidates and cancels the in-flight read: bump the generation,
            // clear the pending target and cancel the job so a late retry result cannot write back
            // into the shared load state and the cancelled work stops instead of running to finish.
            licenseGeneration++
            pendingLicenseTarget = null
            loadedLicenseTarget = null
            licenseJob?.cancel()
            licenseJob = null
            licenseLoad = LicenseDetailLoad.Loading
            return@LaunchedEffect
        }
        startLicenseRead(target)
    }

    fun openLicense(target: LicenseDetail) {
        selectedLicense = target
    }
    fun retryLicense() {
        val target = selectedLicense ?: return
        startLicenseRead(target)
    }
    fun retryPrivacy() {
        startPrivacyRead()
    }

    // Packaged reads are screen-bound work: the retained composition survives a host stop, so the
    // in-flight IO jobs are cancelled and their generations invalidated on ON_STOP/ON_DESTROY; a
    // late resumed result then fails the generation/target guard and cannot publish. On ON_START
    // only the currently selected target is re-read, never a stale earlier body.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    pageForeground = false
                    licenseJob?.cancel()
                    licenseJob = null
                    privacyJob?.cancel()
                    privacyJob = null
                    licenseGeneration++
                    privacyGeneration++
                    pendingLicenseTarget = null
                }
                Lifecycle.Event.ON_START -> {
                    pageForeground = true
                    selectedLicense?.let { startLicenseRead(it) }
                    if (aboutEntry == AboutSettingsEntry.Privacy) startPrivacyRead()
                }
                else -> Unit
            }
        }
        if (lifecycle != null) lifecycle.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    // Two-level back: the detail destination sits on its own ShellLevel layer above the retained
    // list source, so the edge-swipe preview and the commit both return to the original license
    // list (the retained source layer) instead of exposing the settings root behind the detail.
    // The list-level ChildPage lives inside the retained source subtree, so its toolbar and back
    // registration follow the source's foreground LocalFront: while the detail layer covers it,
    // the source ChildPage draws no second button and registers no back target; when the detail
    // disposes, the source returns to the front and its registration re-runs. Detail back clears
    // only the detail level; the source ChildPage closes the secondary page on a second back. No
    // second edge listener is added: the single ShellStage gesture owns both levels, and reduced
    // motion follows the existing ShellLevel motion branch (review 6450851987 item 1).
    fun onDetailBack() {
        selectedLicense = null
        licenseLoad = LicenseDetailLoad.Loading
    }
    ShellLevel(open = selectedLicense != null, push = true, source = {
        ChildPage(onBack = close, popsPage = true) {
            when (aboutEntry) {
                AboutSettingsEntry.Help -> HelpSettingsScreen(Modifier.fillMaxSize(), scroll = listScroll)
                AboutSettingsEntry.ReleaseNotes -> ReleaseNotesSettingsScreen(
                    version = version,
                    modifier = Modifier.fillMaxSize(),
                    scroll = listScroll,
                )
                AboutSettingsEntry.Privacy -> PrivacySettingsScreen(
                    modifier = Modifier.fillMaxSize(),
                    licenseLoad = privacyLoad,
                    onRetry = ::retryPrivacy,
                    scroll = listScroll,
                )
                AboutSettingsEntry.Licenses -> LicensesSettingsScreen(
                    attributions = attributions,
                    onOpenLicense = ::openLicense,
                    modifier = Modifier.fillMaxSize(),
                    scroll = listScroll,
                )
            }
        }
    }) {
        val detail = selectedLicense ?: return@ShellLevel
        ChildPage(onBack = ::onDetailBack, popsPage = true) {
            LicenseDetailScreen(
                target = detail,
                load = licenseLoad,
                onRetry = ::retryLicense,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Packaged seam carrying a recorded license notice: a classLoader java resource or an app asset. */
internal sealed interface LicenseSource {
    // Nested declarations inside a sealed interface inherit the interface's visibility; Kotlin
    // 2.2.10 rejects an explicit `internal` modifier on a member nested in an interface parent, so
    // the subtypes stay package-visible through the enclosing `internal interface` without a
    // redundant modifier on the data classes themselves.
    data class Resource(val path: String) : LicenseSource
    data class Asset(val path: String) : LicenseSource
}

/**
 * Verifiable packaged mapping from a recorded license attribution to the bundled notice carrying its
 * clauses. Returns null when this attribution has no shipped packaged notice: third-party component
 * clauses remain pending the native NOTICE seam and must not be fabricated in the Compose layer.
 *
 * MaterialKolor (material-color-utilities, MIT) ships its notice as a packaged java resource under
 * `META-INF/openless-mochi/`; librime ships its staged license as the generated `rime/librime-LICENSE`
 * app asset checked by `app/build.gradle.kts`. sherpa-onnx, onnxruntime, rime-ice, SymSpell,
 * pinyin-simp, marisa-trie, yaml-cpp, leveldb, opencc and rapidjson have no shipped Compose-readable
 * notice yet; they resolve to a non-retryable unavailable failure instead of a blank or synthesized body.
 */
internal fun licenseSource(target: LicenseDetail): LicenseSource? {
    val normalized = target.textKey
    return when {
        normalized.contains("materialkolor") || normalized.contains("material-color") ->
            LicenseSource.Resource("META-INF/openless-mochi/LICENSE-MaterialKolor.txt")
        normalized.contains("librime") ->
            LicenseSource.Asset("rime/librime-LICENSE")
        else -> null
    }
}

/** True when the attribution maps to a shipped packaged resource or app asset carrying its notice. */
internal fun hasPackagedLicenseSource(target: LicenseDetail): Boolean = licenseSource(target) != null

/**
 * Settings pages owned by later settings issues have no implementation at the pinned
 * base. The typed destination still pushes, owns its own back action and reports the
 * gap truthfully instead of showing an empty search result or a fake success state.
 */
@Composable
private fun UnavailableSettingsDestination(entry: SettingsEntry, message: String, close: () -> Unit, languageTag: String? = null) {
    ChildPage(onBack = close, popsPage = true) {
        OpenLessEmptyState(
            title = unavailableDestinationTitle(entry, languageTag),
            message = message,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SecondarySettings(
    entry: SettingsEntry,
    keyboardState: KeyboardSettingsState,
    onKeyboardIntent: (KeyboardSettingsIntent) -> Unit,
    accountState: AccountPageState,
    accountActive: Boolean,
    onAccountIntent: (AccountSettingsIntent) -> Unit,
    returnToViews: () -> Unit,
    close: () -> Unit,
    languageTag: String? = null,
    enhancementState: VoiceEnhancementUiState = VoiceEnhancementUiState(),
    onEnhancementIntent: (VoiceEnhancementIntent) -> Unit = {},
    onEnhancementOpenChanged: (Boolean) -> Unit = {},
) {
    // Resolve the preview language before the unavailable-page early return so the
    // placeholder destination title and description follow the same locale as the
    // editable secondary settings instead of bypassing the language choice.
    val chinese = openlessIsChinese(languageTag)
    val entryGroup = when (entry) {
        SettingsEntry.Voice -> SettingsSecondarySectionGroup.VOICE
        SettingsEntry.Keyboard -> SettingsSecondarySectionGroup.KEYBOARD
        SettingsEntry.Developer -> SettingsSecondarySectionGroup.DEVELOPER
        SettingsEntry.Typing, SettingsEntry.Installation, SettingsEntry.Account,
        SettingsEntry.Help, SettingsEntry.ReleaseNotes, SettingsEntry.Privacy, SettingsEntry.Licenses ->
            SettingsSecondarySectionGroup.OTHER
    }
    if (entry == SettingsEntry.Typing || entry == SettingsEntry.Installation) {
        ChildPage(onBack = close, popsPage = true) {
            KeyboardSettingsScreen(
                state = keyboardState,
                onIntent = onKeyboardIntent,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    if (entry == SettingsEntry.Account) {
        val page = accountState.copy(interfaceLanguageTag = languageTag)
        val active = accountActive && LocalFront.current
        ChildPage(
            onBack = close,
            popsPage = true,
            actions = {
                AccountPageActions(settingsEntryTitle(entry, languageTag), chinese, active && !page.openingMigration) {
                    onAccountIntent(AccountSettingsIntent.Refresh)
                }
            },
        ) {
            AccountSettingsScreen(
                state = page,
                active = active,
                onIntent = onAccountIntent,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    val unavailableMessage = settingsDestinationUnavailableMessage(entry)
    if (unavailableMessage != null) {
        UnavailableSettingsDestination(entry, unavailableMessage, close, languageTag)
        return
    }
    if (SettingsEntry.aboutLinks.contains(entry)) {
        AboutSettingsPage(entry, close)
        return
    }
    var enhancementOpen by rememberSaveable(entry) { mutableStateOf(false) }
    val latestEnhancementOpenChanged = rememberUpdatedState(onEnhancementOpenChanged)
    LaunchedEffect(entry, enhancementOpen) {
        if (entry == SettingsEntry.Voice) {
            latestEnhancementOpenChanged.value(enhancementOpen)
        }
    }
    DisposableEffect(entry) {
        onDispose {
            if (entry == SettingsEntry.Voice) latestEnhancementOpenChanged.value(false)
        }
    }
    fun setEnhancementOpen(open: Boolean) {
        if (enhancementOpen == open) return
        enhancementOpen = open
        onEnhancementOpenChanged(open)
    }
    if (entry == SettingsEntry.Voice && enhancementOpen) {
        ChildPage(onBack = { setEnhancementOpen(false) }, popsPage = true) {
            VoiceEnhancementScreen(
                state = enhancementState,
                onIntent = onEnhancementIntent,
                chinese = chinese,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }
    var modelId by rememberSaveable { mutableLongStateOf(0L) }
    var credentialId by rememberSaveable { mutableLongStateOf(0L) }
    // The seed query uses the stable locale-independent locator instead of the localized title:
    // entering Voice, Keyboard or Developer keeps the target section visible under both zh and en,
    // because section keywords in SettingsSecondaryModels.kt match stable English tokens only.
    // The displayed title stays the localized row label; the shared bounded search contract and
    // provider matching are unchanged.
    var query by remember(entry) { mutableStateOf(settingsEntryLocator(entry)) }
    var surface by rememberSaveable { mutableStateOf(SettingsSurface.Sections) }
    val session = remember { SettingsSession(modelId, credentialId, surface) }
    val microphone = rememberMicrophoneRequest { session.status = it }
    fun send(intent: SettingsSecondaryIntent) {
        session.dispatch(intent, microphone)
        surface = when (session.state.overlay) {
            SettingsSecondaryOverlay.None -> SettingsSurface.Sections
            SettingsSecondaryOverlay.CaptureMethodPortal -> SettingsSurface.Capture
            is SettingsSecondaryOverlay.ProviderConfiguration -> SettingsSurface.Editor
            is SettingsSecondaryOverlay.ProviderPickerPortal -> SettingsSurface.Picker
        }
        modelId = session.state.nextModelCheckRequestId
        credentialId = session.state.nextCredentialValidationRequestId
    }
    // The explicit candidate is debug-only. Keep rollback one level below Developer,
    // separate from both the product chrome and the host's failure recovery.
    var renderer by rememberSaveable(entry) { mutableStateOf(false) }
    val developer = entry == SettingsEntry.Developer
    val overlay = session.state.isOverlayOpen
    val clearQuery = query != settingsEntryLocator(entry) && query.isNotEmpty()
    ShellLevel(open = developer && renderer && !overlay, push = true, source = {
        ChildPage(
            onBack = {
                when {
                    session.state.overlay is SettingsSecondaryOverlay.ProviderPickerPortal ->
                        send(SettingsSecondaryIntent.CancelProviderPicker)
                    session.state.isOverlayOpen -> send(SettingsSecondaryIntent.CloseOverlay)
                    clearQuery -> query = settingsEntryLocator(entry)
                    else -> close()
                }
            },
            popsPage = !overlay && !clearQuery,
            actions = {
                if (developer && !overlay) {
                    OpenLessSemanticButton(
                        label = if (chinese) "调试渲染器" else "Debug renderer",
                        onClick = { renderer = true },
                    )
                }
            },
        ) {
            Feedback(previewStatusMessage(session.status, chinese))
            SettingsSecondaryScreen(
                state = session.state,
                group = entryGroup,
                query = query,
                onQueryChange = { query = settingsSecondaryBoundedQuery(it) },
                onIntent = ::send,
                onOpenEnhancement = {
                    setEnhancementOpen(true)
                    onEnhancementIntent(VoiceEnhancementIntent.Retry)
                },
                chinese = chinese,
                modifier = Modifier.weight(1f),
            )
        }
    }) {
        ChildPage(onBack = { renderer = false }, popsPage = true) {
            OpenLessSemanticButton(
                label = if (chinese) "返回视图" else "Return to Views",
                onClick = returnToViews,
            )
        }
    }
}
