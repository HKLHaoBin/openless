package com.openless.app.mainui.screens

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeEnhancementContractTest {
    private val processingStages = listOf("acousticEchoCancellation", "noiseReduction", "dereverb", "equalizer", "amplifier", "agc", "vad")

    private fun dspJson(
        equalizerBands: JSONArray = JSONArray(List(10) { 0 }),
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
        .put("equalizerBandsDb", equalizerBands)
        .put("processingOrder", JSONArray(processingStages))
        .put("androidAecEnabled", androidAec)
        .put("androidNoiseSuppressionEnabled", androidNoiseSuppression)
        .put("androidAgcEnabled", androidAgc)

    private fun snapshotJson(equalizerBands: JSONArray = JSONArray(List(10) { 0 })): JSONObject {
        val config = JSONObject()
            .put("enabled", false)
            .put("echoCancellationEnabled", false)
            .put("dsp", dspJson(equalizerBands = equalizerBands))
        return JSONObject()
            .put("schemaVersion", 1)
            .put("revision", 12)
            .put("current", config)
            .put("defaults", config)
            .put("effectiveFrom", "nextCapture")
            .put("softwareDsp", JSONObject().put("state", "available").put("evidence", "core"))
            .put("hardwareEffects", JSONObject()
                .put("aec", JSONObject().put("requested", false).put("state", "disabled")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture"))
                .put("noiseSuppression", JSONObject().put("requested", true).put("state", "notProven")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture"))
                .put("agc", JSONObject().put("requested", false).put("state", "disabled")
                    .put("effectiveFrom", "nextCapture").put("evidence", "capture")))
    }

    private fun dsp(
        equalizerBands: List<Int>,
        processingOrder: List<String>,
        aecMode: String = "off",
        noiseStrength: Int = 80,
    ) = NativeEnhancementDsp(
        aecMode, "rnnoise", noiseStrength, 0, true, 35, 50, 50, false, -50, 0, false, 0,
        equalizerBands, processingOrder, false, false, false,
    )

    @Test fun snapshotDecodesTypedDspDefaultsAndHardwareEvidenceSeparately() {
        val snapshot = NativeScreenData.enhancementSnapshot(snapshotJson())
        assertEquals(12L, snapshot.revision)
        assertEquals("rnnoise", snapshot.current.dsp.noiseReduction)
        assertEquals(10, snapshot.current.dsp.equalizerBandsDb.size)
        assertEquals(NativeEnhancementCapabilityState.AVAILABLE, snapshot.softwareDsp)
        assertEquals("core", snapshot.softwareDspEvidence)
        assertEquals(NativeEnhancementCapabilityState.DISABLED, snapshot.hardwareEffects["aec"]!!.state)
        assertEquals(NativeEnhancementCapabilityState.NOT_PROVEN, snapshot.hardwareEffects["noiseSuppression"]!!.state)
    }

    @Test fun schemaOneSnapshotWithoutSoftwareEvidenceRemainsBackwardCompatible() {
        val legacy = snapshotJson().apply {
            getJSONObject("softwareDsp").remove("evidence")
        }
        val snapshot = NativeScreenData.enhancementSnapshot(legacy)
        assertEquals(1, snapshot.schemaVersion)
        assertEquals(NativeEnhancementCapabilityState.AVAILABLE, snapshot.softwareDsp)
        assertEquals("", snapshot.softwareDspEvidence)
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

    @Test fun equalizerBandsRejectFractionalStringAndOverflowValues() {
        for (invalid in listOf<Any>(1.5, "1", Long.MAX_VALUE)) {
            val bands = JSONArray().put(invalid)
            repeat(9) { bands.put(0) }
            assertTrue(runCatching { NativeScreenData.enhancementSnapshot(snapshotJson(bands)) }.isFailure)
        }
    }

    @Test fun enhancementDspCopiesAndValidatesCallerCollections() {
        val bands = MutableList(10) { 0 }
        val order = processingStages.toMutableList()
        val value = dsp(bands, order)
        bands[0] = 15
        order[0] = "vad"
        assertEquals(0, value.equalizerBandsDb[0])
        assertEquals("acousticEchoCancellation", value.processingOrder[0])
        val serialized = NativeScreenData.enhancementPatch(
            NativeScreenData.enhancementSnapshot(snapshotJson()),
            NativeEnhancementEdits(dsp = value),
        ).getJSONObject("edits").getJSONObject("dsp")
        assertEquals(0, serialized.getJSONArray("equalizerBandsDb").getInt(0))
        assertEquals("acousticEchoCancellation", serialized.getJSONArray("processingOrder").getString(0))
        assertTrue(runCatching { dsp(List(9) { 0 }, processingStages) }.isFailure)
        assertTrue(runCatching { dsp(List(10) { 16 }, processingStages) }.isFailure)
        assertTrue(runCatching { dsp(List(10) { 0 }, processingStages.dropLast(1) + "unknown") }.isFailure)
        assertTrue(runCatching { dsp(List(10) { 0 }, processingStages, aecMode = "legacy") }.isFailure)
        assertTrue(runCatching { dsp(List(10) { 0 }, processingStages, noiseStrength = 101) }.isFailure)
    }

    @Test fun enhancementDspDecodeRequiresStrictBooleansAndExactKeys() {
        val stringBoolean = snapshotJson()
            .getJSONObject("current").getJSONObject("dsp").put("agcEnabled", "false")
        assertTrue(runCatching { NativeScreenData.enhancementSnapshot(stringBoolean) }.isFailure)

        val unknownKey = snapshotJson()
            .getJSONObject("current").getJSONObject("dsp").put("futureField", true)
        assertTrue(runCatching { NativeScreenData.enhancementSnapshot(unknownKey) }.isFailure)
    }

    @Test fun enhancementSnapshotCopiesHardwareEffectsMapAtConstruction() {
        val effects = mutableMapOf(
            "aec" to NativeEnhancementHardwareEffect(
                false, NativeEnhancementCapabilityState.DISABLED, "nextCapture", "capture",
            ),
        )
        val config = NativeEnhancementConfig(false, false, dsp(List(10) { 0 }, processingStages))
        val snapshot = NativeEnhancementSnapshot(1, 12, config, config, "nextCapture", NativeEnhancementCapabilityState.AVAILABLE, effects)
        effects.clear()
        effects["injected"] = NativeEnhancementHardwareEffect(
            true, NativeEnhancementCapabilityState.APPLIED, "now", "caller",
        )
        assertEquals(1, snapshot.hardwareEffects.size)
        assertEquals(NativeEnhancementCapabilityState.DISABLED, snapshot.hardwareEffects["aec"]!!.state)
        assertTrue(runCatching {
            (snapshot.hardwareEffects as MutableMap<String, NativeEnhancementHardwareEffect>)["mutated"] = effects["injected"]!!
        }.isFailure)
    }

    @Test fun mutationRequiresReadbackForAppliedAndKeepsFailureVariantsTyped() {
        val applied = NativeScreenData.enhancementMutation(JSONObject()
            .put("status", "applied").put("snapshot", snapshotJson()))
        assertEquals(NativeEnhancementMutationStatus.APPLIED, applied.status)
        assertEquals(12L, applied.snapshot!!.revision)

        for (status in listOf("failed", "unsupported", "cancelled", "conflict", "rejected")) {
            val mutation=JSONObject().put("status", status).put("reason", status)
            if (status == "conflict") mutation.put("revision", 13)
            val result = NativeScreenData.enhancementMutation(mutation)
            assertEquals(status.uppercase(), result.status.name)
            assertNull(result.snapshot)
            assertEquals(status, result.reason)
            if (status == "conflict") assertEquals(13L, result.revision)
            else assertNull(result.revision)
        }
        assertTrue(runCatching {
            NativeScreenData.enhancementMutation(
                JSONObject().put("status", "conflict").put("revision", -1),
            )
        }.isFailure)
    }

    @Test fun capabilityStatesAreEnumeratedAndUnknownStateIsRejected() {
        for (state in listOf("available", "absent", "disabled", "unavailable", "rejected", "applied", "notProven")) {
            val parsed = NativeScreenData.enhancementSnapshot(
                snapshotJson().put("softwareDsp", JSONObject().put("state", state).put("evidence", "core")),
            )
            val expected = if (state == "notProven") NativeEnhancementCapabilityState.NOT_PROVEN
            else NativeEnhancementCapabilityState.valueOf(state.uppercase())
            assertEquals(expected, parsed.softwareDsp)
        }
        assertTrue(runCatching {
            NativeScreenData.enhancementSnapshot(snapshotJson().put("softwareDsp", JSONObject().put("state", "fabricated").put("evidence", "core")))
        }.isFailure)
    }
}
