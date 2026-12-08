package com.openless.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenLessMigrationBundleInstrumentedTest {
    private fun isolatedContext(): Context {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "migration-test-${java.util.UUID.randomUUID()}-"
        return object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = target.getSharedPreferences(prefix + name, mode)
        }
    }

    @Test
    fun failedAndroidWritesCanRestoreEveryStoreAndOptionalField() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE).edit().putString("unrelated", "keep").commit()
        val capture = JSONObject(OpenLessMigrationState.capture(context))
        val before = capture.getJSONObject("value").toString()
        val next = JSONObject(before).apply {
            getJSONObject("preferences").put("locale", "zh-CN").put("themeMode", "dark")
            getJSONObject("strokeFrequency").put("\u0003h\u0001new-word", "1,2")
        }.toString()
        for (stage in listOf("preferences", "strokeFrequency")) {
            val lease = OpenLessMigrationState.acquire(JSONObject(OpenLessMigrationState.capture(context)).getString("revision"))
            try {
                val result = runCatching {
                    OpenLessMigrationState.restore(lease) {
                        OpenLessSettingsExport.replacePortable(context, next) { if (it == stage) error("injected write failure") }
                    }
                }
                assertTrue(result.isFailure)
                OpenLessMigrationState.replace(context, lease, before)
                assertEquals(before, OpenLessMigrationState.captureLocked(context, lease))
                assertFalse(context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE).contains("locale"))
                assertEquals("keep", context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE).getString("unrelated", null))
            } finally { OpenLessMigrationState.finish(lease, false) }
        }
    }

    @Test
    fun writerFenceDefersLearningRejectsSettingsAndDropsOldMirrors() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val captured = JSONObject(OpenLessMigrationState.capture(context))
        val oldMirror = OpenLessMigrationState.mirrorRevision()!!
        val lease = OpenLessMigrationState.acquire(captured.getString("revision"))
        try {
            assertFalse(OpenLessMigrationState.settings { error("must not run") })
            StrokeUserFrequency.associations(context).record("test", "word")
            assertEquals(0, JSONObject(OpenLessMigrationState.captureLocked(context, lease)).getJSONObject("strokeFrequency").length())
            OpenLessMigrationState.replace(context, lease, captured.getJSONObject("value").toString())
        } finally { OpenLessMigrationState.finish(lease, false) }
        assertEquals(1, JSONObject(OpenLessMigrationState.capture(context)).getJSONObject("value").getJSONObject("strokeFrequency").length())
        var oldMirrorApplied = false
        OpenLessMigrationState.mirror(oldMirror) { oldMirrorApplied = true }
        assertFalse(oldMirrorApplied)
        assertTrue(runCatching { OpenLessMigrationState.acquire(captured.getString("revision")) }.isFailure)
    }

    @Test
    fun captureLockedNormalizesLegacyAssociationsBeforeDeferredMigrationRuns() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        context.getSharedPreferences("openless_stroke_frequency", Context.MODE_PRIVATE)
            .edit().putString("天气\u0001预报", "2,10").commit()
        val captured = JSONObject(OpenLessMigrationState.capture(context))
        val lease = OpenLessMigrationState.acquire(captured.getString("revision"))
        try {
            val locked = JSONObject(OpenLessMigrationState.captureLocked(context, lease))
                .getJSONObject("strokeFrequency")
            assertTrue(locked.has("\u0002天气\u0001预报"))
        } finally {
            OpenLessMigrationState.finish(lease, false)
        }
    }

    @Test
    fun keyboardDataExportPartitionsLegacyAssociationsWhileMigrationIsLocked() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        context.getSharedPreferences("openless_stroke_frequency", Context.MODE_PRIVATE)
            .edit().putString("天气\u0001预报", "2,10").commit()
        val snapshot = JSONObject(OpenLessMigrationState.capture(context))
        val lease = OpenLessMigrationState.acquire(snapshot.getString("revision"))
        try {
            val contents = KeyboardDataFile.read(
                KeyboardDataFile.export(
                    context,
                    setOf(KeyboardDataFile.Section.STROKE, KeyboardDataFile.Section.ASSOCIATION),
                ),
            )
            assertTrue(contents.strokeCodes.isEmpty())
            assertEquals("2,10", contents.associations["\u0002天气\u0001预报"])
        } finally {
            OpenLessMigrationState.finish(lease, false)
        }
    }

    @Test
    fun rawStrokeEntriesAreNotRejectedAsAmbiguousLegacyAssociations() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        context.getSharedPreferences("openless_stroke_frequency", Context.MODE_PRIVATE)
            .edit().putString("hsp\u0001王", "2,10").commit()
        assertEquals(1, StrokeUserFrequency.strokeCodes(context).size())
        val snapshot = JSONObject(OpenLessMigrationState.capture(context))
        val lease = OpenLessMigrationState.acquire(snapshot.getString("revision"))
        try {
            val contents = KeyboardDataFile.read(
                KeyboardDataFile.export(
                    context,
                    setOf(KeyboardDataFile.Section.STROKE, KeyboardDataFile.Section.ASSOCIATION),
                ),
            )
            assertEquals("2,10", contents.strokeCodes["hsp\u0001王"])
            assertTrue(contents.associations.isEmpty())
        } finally {
            OpenLessMigrationState.finish(lease, false)
        }
    }

    @Test
    fun deferredLearningRechecksItsFenceBeforeMigrationDrain() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val captured = JSONObject(OpenLessMigrationState.capture(context))
        val lease = OpenLessMigrationState.acquire(captured.getString("revision"))
        var allowed = true
        try {
            StrokeUserFrequency.associations(context).record("keep", "word") { allowed }
            allowed = false
        } finally {
            OpenLessMigrationState.finish(lease, false)
        }
        val value = JSONObject(OpenLessMigrationState.capture(context)).getJSONObject("value")
        assertFalse(value.getJSONObject("strokeFrequency").keys().asSequence().any { it.endsWith("\u0001word") })
    }

    @Test
    fun failedRecoveryKeepsWritersFencedUntilRecoveryFinishes() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val snapshot = JSONObject(OpenLessMigrationState.capture(context))
        val lease = OpenLessMigrationState.acquire(snapshot.getString("revision"))
        OpenLessMigrationState.finish(lease, true)
        assertFalse(OpenLessMigrationState.settings { error("must not run") })
        val recovery = OpenLessMigrationState.acquire("")
        try { OpenLessMigrationState.replace(context, recovery, snapshot.getJSONObject("value").toString()) }
        finally { OpenLessMigrationState.finish(recovery, false) }
        assertTrue(OpenLessMigrationState.settings {})
    }

    @Test
    fun portableSchemaDoesNotCoerceWrongTypesOrAcceptOutdatedLearning() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val valid = JSONObject(OpenLessMigrationState.capture(context)).getJSONObject("value").toString()
        assertTrue(OpenLessSettingsExport.validatePortable(valid))
        for ((key, value) in listOf("hapticEnabled" to "true", "hapticAmplitude" to 0, "hapticAmplitude" to 1.5, "locale" to 1, "themeMode" to "invalid")) {
            val invalid = JSONObject(valid).apply { getJSONObject("preferences").put(key, value) }
            assertFalse(OpenLessSettingsExport.validatePortable(invalid.toString()))
        }
        assertFalse(OpenLessSettingsExport.validatePortable(JSONObject(valid).put("learningPrivacyVersion", 0).toString()))
    }

    @Test
    fun portableSchemaOneLegacyLearningEntriesRejectAmbiguousLegacyKeys() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val before = JSONObject(OpenLessMigrationState.capture(context))
        val current = before.getJSONObject("value")
        val legacy = JSONObject(current.toString()).apply {
            getJSONObject("strokeFrequency").put("天气\u0001预报", "3,20")
        }
        assertTrue(OpenLessSettingsExport.validatePortable(legacy.toString()))
        val ambiguous = JSONObject(current.toString()).apply {
            getJSONObject("strokeFrequency").put("hsp\u0001王", "2,10")
        }
        assertFalse(OpenLessSettingsExport.validatePortable(ambiguous.toString()))
        val lease = OpenLessMigrationState.acquire(before.getString("revision"))
        try {
            OpenLessMigrationState.replace(context, lease, legacy.toString())
        } finally {
            OpenLessMigrationState.finish(lease, false)
        }
        val restored = JSONObject(OpenLessMigrationState.capture(context))
            .getJSONObject("value")
            .getJSONObject("strokeFrequency")
        assertTrue(restored.has("\u0003hsp\u0001王"))
        assertTrue(restored.has("\u0002天气\u0001预报"))
    }

    @Test
    fun packagedStrokeDictionaryIsPresentAndParsable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val count = context.assets.open("rime/stroke.dict.yaml").bufferedReader().useLines {
            parseStrokeDictionary(it).size
        }
        assertTrue("The packaged stroke dictionary must contain real rows", count > 1_000)
    }

    @Test
    fun legacyPinyinEntriesAreAcceptedButNotRestored() {
        val context = isolatedContext()
        OpenLessMigrationState.initialize(context, false)
        val before = JSONObject(OpenLessMigrationState.capture(context))
        assertEquals(0, before.getJSONObject("value").getJSONObject("pinyinLearnedPhrases").length())
        val legacy = JSONObject(before.getJSONObject("value").toString()).apply {
            put("pinyinLearnedPhrases", JSONObject().put("before", "旧词,2"))
        }
        val lease = OpenLessMigrationState.acquire(before.getString("revision"))
        try {
            OpenLessMigrationState.replace(context, lease, legacy.toString())
            assertEquals(0, JSONObject(OpenLessMigrationState.captureLocked(context, lease)).getJSONObject("pinyinLearnedPhrases").length())
        } finally { OpenLessMigrationState.finish(lease, false) }
    }

    @Test
    fun appContextIsAvailableAndSharePolicyIsRedacted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.openless.app", context.packageName)
        assertTrue(OpenLessMigrationBundlePolicy.validateExport("share_redacted", false, null))
    }
}
