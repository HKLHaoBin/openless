package com.openless.app.mainui.screens

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeEnhancementContractTest {
    private fun dspJson(
        androidAec: Boolean = false,
        androidNoiseSuppression: Boolean = false,
        androidAgc: Boolean = false,
    ) = JSONObject()
        .put("aecMode", "off")
        .put("noiseReduction", "rnnoise")
        .put("noiseStrength", 80)
        .put("gainDb", 0)
        .put("agcEnabled", true)
        .put("agcTarget", 35)
        .put("agcAttack", 50)
        .put("agcDecay", 50)
        .put("vadEnabled", false)
        .put("vadThresholdDb", -50)
        .put("dereverbLevel", 0)
        .put("equalizerEnabled", false)
        .put("equalizerPreampDb", 0)
        .put("equalizerBandsDb", JSONArray(List(10) { 0 }))
        .put("processingOrder", JSONArray(listOf("acousticEchoCancellation", "noiseReduction", "dereverb", "equalizer", "amplifier", "agc", "vad")))
        .put("androidAecEnabled", androidAec)
        .put("androidNoiseSuppressionEnabled", androidNoiseSuppression)
        .put("androidAgcEnabled", androidAgc)

    private fun snapshotJson(): JSONObject {
        val config = JSONObject()
            .put("enabled", false)
            .put("echoCancellationEnabled", false)
            .put("dsp", dspJson())
        return JSONObject()
            .put("schemaVersion", 1)
            .put("revision", 12)
            .put("current", config)
            .put("defaults", config)
            .put("effectiveFrom", "nextCapture")
            .put("softwareDsp", JSONObject().put("state", "available"))
            .put("hardwareEffects", JSONObject()
                .put("aec", JSONObject().put("requested", false).put("state", "disabled")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture"))
                .put("noiseSuppression", JSONObject().put("requested", true).put("state", "notProven")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture"))
                .put("agc", JSONObject().put("requested", false).put("state", "disabled")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture")))
    }

    @Test fun snapshotDecodesTypedDspDefaultsAndHardwareEvidenceSeparately() {
        val snapshot = NativeScreenData.enhancementSnapshot(snapshotJson())
        assertEquals(12L, snapshot.revision)
        assertEquals("rnnoise", snapshot.current.dsp.noiseReduction)
        assertEquals(10, snapshot.current.dsp.equalizerBandsDb.size)
        assertEquals(NativeEnhancementCapabilityState.AVAILABLE, snapshot.softwareDsp)
        assertEquals(NativeEnhancementCapabilityState.DISABLED, snapshot.hardwareEffects["aec"]!!.state)
        assertEquals(NativeEnhancementCapabilityState.NOT_PROVEN, snapshot.hardwareEffects["noiseSuppression"]!!.state)
    }

    @Test fun patchContainsOnlyTypedEditsAndTheSnapshotRevision() {
        val snapshot = NativeScreenData.enhancementSnapshot(snapshotJson())
        val edits = NativeEnhancementEdits(enabled = true, echoCancellationEnabled = false)
        val patch = NativeScreenData.enhancementPatch(snapshot, edits)
        assertEquals(12L, patch.getLong("expectedRevision"))
        assertEquals(true, patch.getJSONObject("edits").getBoolean("enabled"))
        assertFalse(patch.getJSONObject("edits").has("dsp"))
    }

    @Test fun emptyPatchCannotPretendToApply() {
        val snapshot = NativeScreenData.enhancementSnapshot(snapshotJson())
        assertTrue(runCatching { NativeScreenData.enhancementPatch(snapshot, NativeEnhancementEdits()) }.isFailure)
    }

    @Test fun mutationRequiresReadbackForAppliedAndKeepsFailureVariantsTyped() {
        val applied = NativeScreenData.enhancementMutation(JSONObject()
            .put("status", "applied").put("snapshot", snapshotJson()))
        assertEquals(NativeEnhancementMutationStatus.APPLIED, applied.status)
        assertEquals(12L, applied.snapshot!!.revision)

        for (status in listOf("failed", "unsupported", "cancelled", "conflict", "rejected")) {
            val result = NativeScreenData.enhancementMutation(JSONObject().put("status", status).put("reason", status))
            assertEquals(status.uppercase(), result.status.name)
            assertNull(result.snapshot)
            assertEquals(status, result.reason)
        }
    }

    @Test fun capabilityStatesAreEnumeratedAndUnknownStateIsRejected() {
        for (state in listOf("available", "absent", "disabled", "unavailable", "rejected", "applied", "notProven")) {
            val parsed = NativeScreenData.enhancementSnapshot(
                snapshotJson().put("softwareDsp", JSONObject().put("state", state)),
            )
            val expected = if (state == "notProven") NativeEnhancementCapabilityState.NOT_PROVEN
            else NativeEnhancementCapabilityState.valueOf(state.uppercase())
            assertEquals(expected, parsed.softwareDsp)
        }
        assertTrue(runCatching {
            NativeScreenData.enhancementSnapshot(snapshotJson().put("softwareDsp", JSONObject().put("state", "fabricated")))
        }.isFailure)
    }
}
