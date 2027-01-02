package com.openless.app.mainui.compose.secondary.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openless.app.mainui.compose.designsystem.OpenLessListRow
import com.openless.app.mainui.compose.designsystem.OpenLessListSection
import com.openless.app.mainui.compose.designsystem.OpenLessSemanticButton
import com.openless.app.mainui.compose.designsystem.OpenLessSwitch
import com.openless.app.mainui.compose.designsystem.OpenLessTheme
import com.openless.app.mainui.screens.NativeEnhancementCapabilityState
import com.openless.app.mainui.screens.NativeEnhancementDsp
import com.openless.app.mainui.screens.NativeEnhancementHardwareEffect
import com.openless.app.mainui.screens.NativeEnhancementMutationStatus
import com.openless.app.mainui.screens.NativeEnhancementSnapshot

@Immutable
sealed interface VoiceEnhancementLoad {
    data object Loading : VoiceEnhancementLoad
    data class Ready(val snapshot: NativeEnhancementSnapshot) : VoiceEnhancementLoad
    data class Error(val message: String) : VoiceEnhancementLoad
}

@Immutable
data class VoiceEnhancementFeedback(
    val status: NativeEnhancementMutationStatus? = null,
    val message: String? = null,
    val uncertain: Boolean = false,
)

@Immutable
data class VoiceEnhancementUiState(
    val load: VoiceEnhancementLoad = VoiceEnhancementLoad.Loading,
    val pending: Boolean = true,
    val feedback: VoiceEnhancementFeedback = VoiceEnhancementFeedback(),
    val pageOwned: Boolean = false,
    val requestGeneration: Long = 0L,
    val liveRequest: VoiceEnhancementLiveRequest? = null,
)

enum class VoiceEnhancementRequestKind {
    LOAD,
    UPDATE,
    RESET,
}

@Immutable
data class VoiceEnhancementLiveRequest(
    val kind: VoiceEnhancementRequestKind,
    val generation: Long,
)

sealed interface VoiceEnhancementIntent {
    data object Retry : VoiceEnhancementIntent
    data class Loaded(
        val generation: Long,
        val snapshot: NativeEnhancementSnapshot,
    ) : VoiceEnhancementIntent
    data class LoadFailed(val generation: Long, val message: String) : VoiceEnhancementIntent
    data class SetEnabled(val enabled: Boolean) : VoiceEnhancementIntent
    data class SetHardwareEffect(val key: String, val enabled: Boolean) : VoiceEnhancementIntent
    data object Reset : VoiceEnhancementIntent
    data class MutationCompleted(
        val generation: Long,
        val mutation: com.openless.app.mainui.screens.NativeEnhancementMutation,
    ) : VoiceEnhancementIntent
    data class MutationFailed(val generation: Long, val message: String) : VoiceEnhancementIntent
    data class PageOwnershipChanged(val owned: Boolean) : VoiceEnhancementIntent
    data object RequestCancelled : VoiceEnhancementIntent
}

sealed interface VoiceEnhancementEffect {
    data class Load(val generation: Long) : VoiceEnhancementEffect
    data class Update(
        val generation: Long,
        val snapshot: NativeEnhancementSnapshot,
        val edits: com.openless.app.mainui.screens.NativeEnhancementEdits,
    ) : VoiceEnhancementEffect
    data class Reset(val generation: Long, val snapshot: NativeEnhancementSnapshot) : VoiceEnhancementEffect
}

private fun NativeEnhancementDsp.withHardwareEffect(key: String, enabled: Boolean): NativeEnhancementDsp =
    NativeEnhancementDsp(
        aecMode, noiseReduction, noiseStrength, gainDb, agcEnabled, agcTarget, agcAttack, agcDecay,
        vadEnabled, vadThresholdDb, dereverbLevel, equalizerEnabled, equalizerPreampDb,
        equalizerBandsDb, processingOrder,
        androidAecEnabled = if (key == "aec") enabled else androidAecEnabled,
        androidNoiseSuppressionEnabled = if (key == "noiseSuppression") enabled else androidNoiseSuppressionEnabled,
        androidAgcEnabled = if (key == "agc") enabled else androidAgcEnabled,
    )

private fun NativeEnhancementHardwareEffect.isEditable(): Boolean =
    state != NativeEnhancementCapabilityState.ABSENT &&
        state != NativeEnhancementCapabilityState.UNAVAILABLE &&
        state != NativeEnhancementCapabilityState.REJECTED

private fun readySnapshot(state: VoiceEnhancementUiState): NativeEnhancementSnapshot? =
    (state.load as? VoiceEnhancementLoad.Ready)?.snapshot

private fun nextEnhancementGeneration(state: VoiceEnhancementUiState): Long {
    check(state.requestGeneration < Long.MAX_VALUE) { "Voice enhancement request generation overflow" }
    return state.requestGeneration + 1L
}

private fun requestEnhancementLoad(
    state: VoiceEnhancementUiState,
    load: VoiceEnhancementLoad = state.load,
    feedback: VoiceEnhancementFeedback = state.feedback,
): VoiceEnhancementReduction {
    val generation = nextEnhancementGeneration(state)
    return VoiceEnhancementReduction(
        state.copy(
            load = load,
            pending = true,
            feedback = feedback,
            requestGeneration = generation,
            liveRequest = VoiceEnhancementLiveRequest(VoiceEnhancementRequestKind.LOAD, generation),
        ),
        VoiceEnhancementEffect.Load(generation),
    )
}

private fun recoverEnhancementLoad(
    state: VoiceEnhancementUiState,
    feedback: VoiceEnhancementFeedback,
): VoiceEnhancementReduction = requestEnhancementLoad(state, feedback = feedback)

private fun recoverAfterFencedRequest(
    state: VoiceEnhancementUiState,
    request: VoiceEnhancementLiveRequest,
): VoiceEnhancementReduction {
    if (state.liveRequest != request) return VoiceEnhancementReduction(state)
    val cleared = state.copy(liveRequest = null)
    return if (cleared.pageOwned && cleared.pending) requestEnhancementLoad(cleared)
    else VoiceEnhancementReduction(cleared)
}

private fun submitEnhancementUpdate(
    state: VoiceEnhancementUiState,
    edits: com.openless.app.mainui.screens.NativeEnhancementEdits,
): VoiceEnhancementReduction {
    val snapshot = readySnapshot(state) ?: return VoiceEnhancementReduction(state)
    if (state.pending) return VoiceEnhancementReduction(state)
    val generation = nextEnhancementGeneration(state)
    return VoiceEnhancementReduction(
        state.copy(
            pending = true,
            feedback = VoiceEnhancementFeedback(),
            requestGeneration = generation,
            liveRequest = VoiceEnhancementLiveRequest(VoiceEnhancementRequestKind.UPDATE, generation),
        ),
        VoiceEnhancementEffect.Update(generation, snapshot, edits),
    )
}

@Immutable
data class VoiceEnhancementReduction(
    val state: VoiceEnhancementUiState,
    val effect: VoiceEnhancementEffect? = null,
)

fun reduceVoiceEnhancement(
    state: VoiceEnhancementUiState,
    intent: VoiceEnhancementIntent,
): VoiceEnhancementReduction = when (intent) {
    VoiceEnhancementIntent.Retry -> requestEnhancementLoad(
        state,
        load = VoiceEnhancementLoad.Loading,
        feedback = VoiceEnhancementFeedback(),
    )
    is VoiceEnhancementIntent.Loaded -> {
        val request = VoiceEnhancementLiveRequest(VoiceEnhancementRequestKind.LOAD, intent.generation)
        when {
            state.liveRequest != request -> VoiceEnhancementReduction(state)
            intent.generation != state.requestGeneration -> recoverAfterFencedRequest(state, request)
            else -> VoiceEnhancementReduction(
                state.copy(
                    load = VoiceEnhancementLoad.Ready(intent.snapshot),
                    pending = false,
                    liveRequest = null,
                ),
            )
        }
    }
    is VoiceEnhancementIntent.LoadFailed -> {
        val request = VoiceEnhancementLiveRequest(VoiceEnhancementRequestKind.LOAD, intent.generation)
        when {
            state.liveRequest != request -> VoiceEnhancementReduction(state)
            intent.generation != state.requestGeneration -> recoverAfterFencedRequest(state, request)
            else -> VoiceEnhancementReduction(
                state.copy(
                    load = VoiceEnhancementLoad.Error(intent.message),
                    pending = false,
                    liveRequest = null,
                    feedback = VoiceEnhancementFeedback(
                        NativeEnhancementMutationStatus.FAILED,
                        intent.message,
                        uncertain = true,
                    ),
                ),
            )
        }
    }
    is VoiceEnhancementIntent.SetEnabled -> submitEnhancementUpdate(
        state, com.openless.app.mainui.screens.NativeEnhancementEdits(enabled = intent.enabled),
    )
    is VoiceEnhancementIntent.SetHardwareEffect -> {
        val snapshot = readySnapshot(state)
        val effect = snapshot?.hardwareEffects?.get(intent.key)
        if (snapshot == null || effect == null || !effect.isEditable()) VoiceEnhancementReduction(state) else submitEnhancementUpdate(
            state,
            com.openless.app.mainui.screens.NativeEnhancementEdits(
                dsp = snapshot.current.dsp.withHardwareEffect(intent.key, intent.enabled),
            ),
        )
    }
    VoiceEnhancementIntent.Reset -> readySnapshot(state)?.let { snapshot ->
        if (state.pending) VoiceEnhancementReduction(state)
        else {
            val generation = nextEnhancementGeneration(state)
            VoiceEnhancementReduction(
                state.copy(
                    pending = true,
                    feedback = VoiceEnhancementFeedback(),
                    requestGeneration = generation,
                    liveRequest = VoiceEnhancementLiveRequest(VoiceEnhancementRequestKind.RESET, generation),
                ),
                VoiceEnhancementEffect.Reset(generation, snapshot),
            )
        }
    } ?: VoiceEnhancementReduction(state)
    is VoiceEnhancementIntent.MutationCompleted -> {
        val request = state.liveRequest?.takeIf {
            it.generation == intent.generation && it.kind != VoiceEnhancementRequestKind.LOAD
        }
        if (request == null) VoiceEnhancementReduction(state)
        else if (intent.generation != state.requestGeneration) recoverAfterFencedRequest(state, request)
        else {
            val mutation = intent.mutation
            if (mutation.status == NativeEnhancementMutationStatus.APPLIED && mutation.snapshot != null) {
                VoiceEnhancementReduction(
                    state.copy(
                        load = VoiceEnhancementLoad.Ready(mutation.snapshot),
                        pending = false,
                        feedback = VoiceEnhancementFeedback(mutation.status),
                        liveRequest = null,
                    ),
                )
            } else {
                recoverEnhancementLoad(
                    state.copy(liveRequest = null),
                    VoiceEnhancementFeedback(mutation.status, mutation.reason, uncertain = true),
                )
            }
        }
    }
    is VoiceEnhancementIntent.MutationFailed -> {
        val request = state.liveRequest?.takeIf {
            it.generation == intent.generation && it.kind != VoiceEnhancementRequestKind.LOAD
        }
        if (request == null) VoiceEnhancementReduction(state)
        else if (intent.generation != state.requestGeneration) recoverAfterFencedRequest(state, request)
        else recoverEnhancementLoad(
            state.copy(liveRequest = null),
            VoiceEnhancementFeedback(
                NativeEnhancementMutationStatus.FAILED,
                intent.message,
                uncertain = true,
            ),
        )
    }
    is VoiceEnhancementIntent.PageOwnershipChanged -> when {
        state.pageOwned == intent.owned -> VoiceEnhancementReduction(state)
        intent.owned -> {
            val ownedState = state.copy(pageOwned = true)
            if (!ownedState.pending || ownedState.liveRequest != null) {
                VoiceEnhancementReduction(ownedState)
            } else requestEnhancementLoad(ownedState)
        }
        else -> VoiceEnhancementReduction(
            state.copy(
                pageOwned = false,
                requestGeneration = nextEnhancementGeneration(state),
            ),
        )
    }
    VoiceEnhancementIntent.RequestCancelled -> if (state.liveRequest == null) {
        VoiceEnhancementReduction(state)
    } else VoiceEnhancementReduction(
        state.copy(
            requestGeneration = nextEnhancementGeneration(state),
            liveRequest = null,
        ),
    )
}

private fun capabilityLabel(state: NativeEnhancementCapabilityState): String = when (state) {
    NativeEnhancementCapabilityState.AVAILABLE -> "Available"
    NativeEnhancementCapabilityState.ABSENT -> "Absent"
    NativeEnhancementCapabilityState.DISABLED -> "Disabled"
    NativeEnhancementCapabilityState.UNAVAILABLE -> "Unavailable"
    NativeEnhancementCapabilityState.REJECTED -> "Rejected"
    NativeEnhancementCapabilityState.APPLIED -> "Applied"
    NativeEnhancementCapabilityState.NOT_PROVEN -> "Not proven until capture readback"
}

@Composable
internal fun VoiceEnhancementScreen(
    state: VoiceEnhancementUiState,
    onIntent: (VoiceEnhancementIntent) -> Unit,
    chinese: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = OpenLessTheme.tokens
    val snapshot = readySnapshot(state)
    val enabled = snapshot != null && !state.pending
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(tokens.spacing.card),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.section),
    ) {
        when (val load = state.load) {
            VoiceEnhancementLoad.Loading -> BasicText(if (chinese) "正在读取语音增强…" else "Reading voice enhancement…")
            is VoiceEnhancementLoad.Error -> {
                BasicText(load.message.ifBlank { if (chinese) "语音增强读取失败" else "Voice enhancement could not be read" })
                OpenLessSemanticButton(
                    label = if (chinese) "重试" else "Retry",
                    onClick = { onIntent(VoiceEnhancementIntent.Retry) },
                )
            }
            is VoiceEnhancementLoad.Ready -> Unit
        }
        snapshot?.let { current ->
            OpenLessListSection(header = if (chinese) "语音增强" else "Voice enhancement") {
                OpenLessListRow(
                    title = if (chinese) "启用增强" else "Enable enhancement",
                    subtitle = "schema ${current.schemaVersion} · revision ${current.revision} · ${current.effectiveFrom}",
                    enabled = enabled,
                    trailing = { OpenLessSwitch(current.current.enabled, enabled) { onIntent(VoiceEnhancementIntent.SetEnabled(it)) } },
                )
                OpenLessListRow(
                    title = if (chinese) "软件处理" else "Software processing",
                    subtitle = "${capabilityLabel(current.softwareDsp)} · ${current.softwareDspEvidence}",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "处理时机" else "Effect timing",
                    subtitle = current.effectiveFrom,
                    enabled = false,
                )
            }
            OpenLessListSection(header = if (chinese) "硬件效果" else "Hardware effects") {
                listOf("aec" to "Acoustic echo cancellation", "noiseSuppression" to "Noise suppression", "agc" to "Automatic gain control").forEach { (key, label) ->
                    val effect = current.hardwareEffects[key]
                    if (effect != null) OpenLessListRow(
                        title = label,
                        subtitle = "${capabilityLabel(effect.state)} · ${effect.effectiveFrom} · ${effect.evidence}",
                        enabled = enabled && effect.isEditable(),
                        trailing = {
                            OpenLessSwitch(effect.requested, enabled && effect.isEditable()) {
                                onIntent(VoiceEnhancementIntent.SetHardwareEffect(key, it))
                            }
                        },
                    )
                }
            }
            OpenLessListSection(header = if (chinese) "软件参数" else "Software parameters") {
                OpenLessListRow(title = "Noise reduction", subtitle = "${current.current.dsp.noiseReduction} · ${current.current.dsp.noiseStrength}", enabled = false)
                OpenLessListRow(title = "Gain", subtitle = "${current.current.dsp.gainDb} dB", enabled = false)
                OpenLessListRow(title = "AGC", subtitle = if (current.current.dsp.agcEnabled) "${current.current.dsp.agcTarget}%" else "Off", enabled = false)
                OpenLessListRow(title = "VAD", subtitle = if (current.current.dsp.vadEnabled) "${current.current.dsp.vadThresholdDb} dB" else "Off", enabled = false)
                OpenLessListRow(title = "Processing order", subtitle = current.current.dsp.processingOrder.joinToString(" → "), enabled = false)
            }
            BasicText(if (chinese) "默认值由原生快照提供；更改在下一次采集生效。" else "Defaults come from the native snapshot; changes apply on the next capture.")
            OpenLessListSection(header = if (chinese) "默认值" else "Defaults") {
                OpenLessListRow(
                    title = if (chinese) "默认启用状态" else "Default enhancement",
                    subtitle = if (current.defaults.enabled) "On" else "Off",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认回声消除" else "Default echo cancellation",
                    subtitle = if (current.defaults.echoCancellationEnabled) "On" else "Off",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认降噪" else "Default noise reduction",
                    subtitle = "${current.defaults.dsp.noiseReduction} · ${current.defaults.dsp.noiseStrength}",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 AEC 模式" else "Default AEC mode",
                    subtitle = current.defaults.dsp.aecMode,
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认增益" else "Default gain",
                    subtitle = "${current.defaults.dsp.gainDb} dB",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 AGC" else "Default AGC",
                    subtitle = if (current.defaults.dsp.agcEnabled) {
                        "On · target ${current.defaults.dsp.agcTarget}% · attack ${current.defaults.dsp.agcAttack} · decay ${current.defaults.dsp.agcDecay}"
                    } else {
                        "Off · attack ${current.defaults.dsp.agcAttack} · decay ${current.defaults.dsp.agcDecay}"
                    },
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 VAD" else "Default VAD",
                    subtitle = if (current.defaults.dsp.vadEnabled) {
                        "On · threshold ${current.defaults.dsp.vadThresholdDb} dB"
                    } else {
                        "Off · threshold ${current.defaults.dsp.vadThresholdDb} dB"
                    },
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认去混响" else "Default dereverb",
                    subtitle = "${current.defaults.dsp.dereverbLevel}%",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认均衡器" else "Default EQ",
                    subtitle = if (current.defaults.dsp.equalizerEnabled) {
                        "On · preamp ${current.defaults.dsp.equalizerPreampDb} dB · bands ${current.defaults.dsp.equalizerBandsDb.joinToString(", ")}"
                    } else {
                        "Off · preamp ${current.defaults.dsp.equalizerPreampDb} dB · bands ${current.defaults.dsp.equalizerBandsDb.joinToString(", ")}"
                    },
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认处理顺序" else "Default processing order",
                    subtitle = current.defaults.dsp.processingOrder.joinToString(" → "),
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 Android AEC" else "Default Android AEC",
                    subtitle = if (current.defaults.dsp.androidAecEnabled) "On" else "Off",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 Android 降噪" else "Default Android noise suppression",
                    subtitle = if (current.defaults.dsp.androidNoiseSuppressionEnabled) "On" else "Off",
                    enabled = false,
                )
                OpenLessListRow(
                    title = if (chinese) "默认 Android AGC" else "Default Android AGC",
                    subtitle = if (current.defaults.dsp.androidAgcEnabled) "On" else "Off",
                    enabled = false,
                )
            }
            if (state.feedback.status != null) {
                BasicText(state.feedback.message?.takeIf { it.isNotBlank() } ?: state.feedback.status.name)
            }
            OpenLessSemanticButton(
                label = if (chinese) "恢复默认值" else "Reset to defaults",
                state = com.openless.app.mainui.compose.designsystem.OpenLessComponentState(enabled = enabled),
                onClick = { onIntent(VoiceEnhancementIntent.Reset) },
            )
        }
    }
}
