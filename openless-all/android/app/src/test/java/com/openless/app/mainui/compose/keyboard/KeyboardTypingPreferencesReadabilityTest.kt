package com.openless.app.mainui.compose.keyboard

import android.app.Application
import android.content.Context
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #72 readability coverage for the mirrored typing-preference record.
 *
 * The store has no documented default-value basis for a missing key: an empty store and a
 * store missing some keys must report [TypingPreferenceRecord.readable] = false instead of
 * filling fallback booleans into a readable record. Only a store carrying all four keys is
 * readable, with the real stored values.
 *
 * The raw stored boolean and the UI unknown state are kept separate: while the record is
 * unreadable the destination judges the row from the readable flag only; the raw value still
 * mirrors what the native store holds, but it must not be exposed as a readable switch state.
 * A failing read seam returns an unreadable record whose raw booleans are non-committal, never
 * a default that pretends to be the user's setting. The failure is injected through the
 * production read boundary (a boolean row stored under a non-boolean type) and mapped through
 * the production preference reduction, so deleting the production exception handling would
 * fail these assertions instead of passing on a shared fallback constant.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class KeyboardTypingPreferencesReadabilityTest {

    private val storeName = "openless_ime_ui"

    private fun sharedPrefs() =
        RuntimeEnvironment.application.getSharedPreferences(storeName, Context.MODE_PRIVATE)

    private fun queryRecord(): TypingPreferenceRecord =
        AndroidKeyboardCapabilityPort(RuntimeEnvironment.application).queryTypingPreferences()

    private fun mappedState(record: TypingPreferenceRecord): KeyboardSettingsState =
        KeyboardSettingsState().applyTypingPreferences(
            hapticEnabled = record.hapticEnabled,
            cloudPinyinEnabled = record.cloudPinyinEnabled,
            publicDictionaryUpdates = record.publicDictionaryUpdates,
            englishSuggestionsEnabled = record.englishSuggestionsEnabled,
            available = record.readable,
            hapticReadability = record.hapticReadability,
            cloudPinyinReadability = record.cloudPinyinReadability,
            publicDictionaryReadability = record.publicDictionaryReadability,
            englishSuggestionsReadability = record.englishSuggestionsReadability,
        )

    private fun mappedAvailability(record: TypingPreferenceRecord): PreferenceAvailability =
        mappedState(record).typing.availability

    @Test
    fun emptyStoreIsUnreadableWithoutFallbackFilling() {
        sharedPrefs().edit().clear().commit()
        val record = queryRecord()
        assertFalse(record.readable)
        // Unreadable raw booleans are non-committal; the destination renders the unknown label
        // instead of treating these as a readable on/off switch.
        assertFalse(record.hapticEnabled)
        assertFalse(record.cloudPinyinEnabled)
        assertFalse(record.publicDictionaryUpdates)
        assertFalse(record.englishSuggestionsEnabled)
        assertEquals(PreferenceAvailability.Unavailable, mappedAvailability(record))
    }

    @Test
    fun partiallyMissingKeysStayUnreadableWhileRawStoredValueIsPreserved() {
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit().putBoolean("key_haptic_enabled", true).commit()
        val record = queryRecord()
        assertFalse(record.readable)
        // The single stored row keeps its real raw value for the native mirror; the record is
        // still unreadable, so the destination must not render this raw boolean as a readable
        // switch state. The UI unknown state and the raw stored value are distinct here.
        assertTrue(record.hapticEnabled)
        assertEquals(PreferenceAvailability.Unavailable, mappedAvailability(record))
        // The readable row keeps its own per-field readability in the mapped state; the
        // missing sibling rows stay MissingKey and non-operable rather than sharing the row's state.
        val state = mappedState(record).typing
        assertEquals(PreferenceFieldReadability.Readable, state.hapticReadability)
        assertTrue(state.hapticRowReadable)
        assertEquals(PreferenceFieldReadability.MissingKey, state.cloudPinyinReadability)
        assertFalse(state.cloudPinyinRowReadable)
    }

    @Test
    fun allKeysPresentIsReadableAndStoredFalseIsDistinctFromUnreadable() {
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit()
            .putBoolean("key_haptic_enabled", true)
            .putBoolean("cloud_pinyin_enabled", false)
            .putBoolean("public_dictionary_updates", true)
            .putBoolean("english_suggestions_enabled", false)
            .commit()
        val record = queryRecord()
        assertTrue(record.readable)
        assertTrue(record.hapticEnabled)
        // A normal stored false reads back as a readable row; it must not be confused with an
        // unreadable record whose switch state is withheld.
        assertFalse(record.cloudPinyinEnabled)
        assertTrue(record.publicDictionaryUpdates)
        assertFalse(record.englishSuggestionsEnabled)
        assertEquals(PreferenceAvailability.Readable, mappedAvailability(record))
    }

    @Test
    fun typeMismatchThroughProductionReadBoundaryMapsToUnavailableNotClosedOffSwitch() {
        sharedPrefs().edit().clear().commit()
        // A non-boolean stored under a boolean row key fails the production getBoolean read
        // inside the port's runCatching boundary. The returned record must map to
        // Unavailable through the production preference reduction, not to a readable switch
        // stuck in the off/closed state.
        sharedPrefs().edit().putString("key_haptic_enabled", "not-a-boolean").commit()
        val record = queryRecord()
        assertFalse(record.readable)
        assertEquals(PreferenceAvailability.Unavailable, mappedAvailability(record))
        // The mismatched field is classified ReadFailed; the absent remaining fields stay
        // MissingKey. Raw fallback booleans are non-committal and must not impersonate a
        // stored setting.
        assertEquals(PreferenceFieldReadability.ReadFailed, record.hapticReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.cloudPinyinReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.publicDictionaryReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.englishSuggestionsReadability)
        assertFalse(record.hapticEnabled)
        assertFalse(record.cloudPinyinEnabled)
        assertFalse(record.publicDictionaryUpdates)
        assertFalse(record.englishSuggestionsEnabled)
        // The per-field classification survives the production reduction into the row state;
        // the mismatched row is ReadFailed and non-operable, the absent rows stay MissingKey.
        val state = mappedState(record).typing
        assertEquals(PreferenceFieldReadability.ReadFailed, state.hapticReadability)
        assertFalse(state.hapticRowReadable)
        assertEquals(PreferenceFieldReadability.MissingKey, state.cloudPinyinReadability)
    }

    @Test
    fun mixedWrongTypeNormalFalseAndMissingKeysKeepRawEvidenceAndNeighborReadability() {
        // Review item 6 mixed store: one wrong-type row, one normal stored false, and two missing
        // keys coexist in the same record. The production port keeps the raw false on the neighbor
        // readable row, classifies the wrong-type row ReadFailed and the absent rows MissingKey;
        // the reduction exposes the readable neighbor row while the failed row stays non-operable.
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit()
            .putString("key_haptic_enabled", "not-a-boolean")
            .putBoolean("cloud_pinyin_enabled", false)
            .commit()
        val record = queryRecord()
        assertFalse(record.readable)
        assertEquals(PreferenceFieldReadability.ReadFailed, record.hapticReadability)
        assertEquals(PreferenceFieldReadability.Readable, record.cloudPinyinReadability)
        assertFalse(record.cloudPinyinEnabled)
        assertEquals(PreferenceFieldReadability.MissingKey, record.publicDictionaryReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.englishSuggestionsReadability)

        val state = mappedState(record).typing
        assertEquals(PreferenceFieldReadability.Readable, state.cloudPinyinReadability)
        assertTrue(state.cloudPinyinRowReadable)
        assertFalse(state.hapticRowReadable)
        assertEquals(PreferenceFieldReadability.MissingKey, state.publicDictionaryReadability)

        // Review 6466435407 item 5: the production read boundary must not rewrite the stored
        // evidence. The wrong-type record keeps its raw String, the normal false keeps its
        // boolean, and the absent keys are still absent after the read; the port never coerces
        // or persists the mismatched row.
        val stored = sharedPrefs()
        assertEquals("not-a-boolean", stored.getString("key_haptic_enabled", null))
        assertTrue(stored.contains("cloud_pinyin_enabled"))
        assertFalse(stored.getBoolean("cloud_pinyin_enabled", true))
        assertFalse(stored.contains("public_dictionary_updates"))
        assertFalse(stored.contains("english_suggestions_enabled"))
    }

    @Test
    fun wrongTypeHapticFalseCloudAndMissingKeysReachNoticeBoundaryWithoutRewritingStore() {
        // Review 6472659243 item 4: a wrong-type vibration row, a normal stored-false cloud pinyin
        // row, and a missing sibling key coexist in the same store. The production read boundary
        // classifies the failed row ReadFailed and the readable neighbor Readable; the recoverable
        // notice is consumed at the Activity page-creation boundary, where the safeBoolean reads
        // populate the mismatch list ahead of the Toast branch. The raw neighbor values and the
        // absent keys survive the read unchanged. Activity creation, page opening and Toast render
        // are not executed here (native lifecycle gap tracked separately); this regression pins the
        // source boundary and the stored evidence instead.
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit()
            .putString("key_haptic_enabled", "not-a-boolean")
            .putBoolean("cloud_pinyin_enabled", false)
            .commit()
        val record = queryRecord()
        assertFalse(record.readable)
        assertEquals(PreferenceFieldReadability.ReadFailed, record.hapticReadability)
        assertEquals(PreferenceFieldReadability.Readable, record.cloudPinyinReadability)
        assertFalse(record.cloudPinyinEnabled)
        assertEquals(PreferenceFieldReadability.MissingKey, record.publicDictionaryReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.englishSuggestionsReadability)

        // The read never coerces or persists the mismatched row: the wrong-type String keeps its
        // raw value, the neighbor false keeps its boolean, and the missing keys stay absent.
        val stored = sharedPrefs()
        assertEquals("not-a-boolean", stored.getString("key_haptic_enabled", null))
        assertTrue(stored.contains("cloud_pinyin_enabled"))
        assertFalse(stored.getBoolean("cloud_pinyin_enabled", true))
        assertFalse(stored.contains("public_dictionary_updates"))
        assertFalse(stored.contains("english_suggestions_enabled"))

        val activity = locateActivitySource().readText()
        // The notice branch fires only after the mismatch list recorded its wrong-type key; the
        // add(key) call precedes the branch in source order, and the helper never edits the store.
        assertTrue(activity.indexOf("mismatchedBooleanKeys.add(key)") <
            activity.indexOf("if (mismatchedBooleanKeys.isNotEmpty())"))
        val noticeBlock = activity
            .substringAfter("if (mismatchedBooleanKeys.isNotEmpty())")
            .substringBefore("WindowCompat.getInsetsController")
        assertTrue(noticeBlock.contains("Toast.makeText("))
        assertTrue(noticeBlock.contains(".show()"))
        assertTrue(noticeBlock.indexOf(".show()") > noticeBlock.indexOf("Toast.makeText("))
        val helperBody = activity.substringAfter("private fun safeBoolean").substringBefore("private val englishUi")
        assertFalse(helperBody.contains("edit()"))
        assertFalse(helperBody.contains("putBoolean"))
        assertFalse(Regex("mismatchedBooleanKeys\\.clear\\(\\)").containsMatchIn(activity))
    }

    @Test
    fun noticeBoundaryReachesPageConsumptionForWrongTypeHapticFalseCloudAndMissingKeys() {
        // Review 6475213595 item 5: the earlier readability tests checked the stored record
        // before page creation and searched the Toast source string; this case pins the
        // page-creation / notice-consumption boundary instead. The notice must be reachable
        // only when the vibration row is wrong-typed, the cloud-pinyin row is a normal stored
        // false, and a sibling key is missing; the neighbor row's stored value and the absent
        // keys survive the read unchanged. Activity creation, Toast render and on-device
        // behavior are not executed here (native lifecycle gap tracked separately); this
        // regression asserts the production read classification, the Activity source boundary
        // ordering, and the stored evidence, not an observed repeated execution or a dropped
        // notice.
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit()
            .putString("key_haptic_enabled", "not-a-boolean")
            .putBoolean("cloud_pinyin_enabled", false)
            .commit()
        val record = queryRecord()
        assertFalse(record.readable)
        assertEquals(PreferenceFieldReadability.ReadFailed, record.hapticReadability)
        assertEquals(PreferenceFieldReadability.Readable, record.cloudPinyinReadability)
        assertFalse(record.cloudPinyinEnabled)
        assertEquals(PreferenceFieldReadability.MissingKey, record.publicDictionaryReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.englishSuggestionsReadability)

        // The neighbor readable row keeps its raw false; the missing sibling keys stay absent,
        // and the wrong-type String keeps its raw value after the read boundary returns.
        val storedBeforeActivity = sharedPrefs()
        assertEquals("not-a-boolean", storedBeforeActivity.getString("key_haptic_enabled", null))
        assertTrue(storedBeforeActivity.contains("cloud_pinyin_enabled"))
        assertFalse(storedBeforeActivity.getBoolean("cloud_pinyin_enabled", true))
        assertFalse(storedBeforeActivity.contains("public_dictionary_updates"))
        assertFalse(storedBeforeActivity.contains("english_suggestions_enabled"))

        val activity = locateActivitySource().readText()
        // Page creation (buildContent() safeBoolean reads that populate the mismatch list)
        // runs ahead of the notice branch; the notice fires only after at least one mismatched
        // key was recorded, and the helper never edits the store.
        val contentBuildIndex = activity.indexOf("setContentView(buildContent())")
        val noticeIndex = activity.indexOf("if (mismatchedBooleanKeys.isNotEmpty())")
        assertTrue(contentBuildIndex in 0 until noticeIndex)
        assertTrue(activity.indexOf("mismatchedBooleanKeys.add(key)") < noticeIndex)
        val noticeBlock = activity
            .substringAfter("if (mismatchedBooleanKeys.isNotEmpty())")
            .substringBefore("WindowCompat.getInsetsController")
        assertTrue(noticeBlock.contains("Toast.makeText("))
        assertTrue(noticeBlock.contains(".show()"))
        assertTrue(noticeBlock.indexOf(".show()") > noticeBlock.indexOf("Toast.makeText("))
        val helperBody = activity.substringAfter("private fun safeBoolean").substringBefore("private val englishUi")
        assertFalse(helperBody.contains("edit()"))
        assertFalse(helperBody.contains("putBoolean"))
        assertFalse(Regex("mismatchedBooleanKeys\\.clear\\(\\)").containsMatchIn(activity))

        // The stored evidence is unchanged after the read boundary: the neighbor false, the
        // absent keys, and the wrong-type String are still exactly as stored before any page
        // creation would run.
        val storedAfterRead = sharedPrefs()
        assertEquals("not-a-boolean", storedAfterRead.getString("key_haptic_enabled", null))
        assertTrue(storedAfterRead.contains("cloud_pinyin_enabled"))
        assertFalse(storedAfterRead.getBoolean("cloud_pinyin_enabled", true))
        assertFalse(storedAfterRead.contains("public_dictionary_updates"))
        assertFalse(storedAfterRead.contains("english_suggestions_enabled"))
    }

    @Test
    fun nativeSettingsActivityReadsMirrorRowsThroughSafeBooleanAndNeverRewritesStoredType() {
        // Review item 6 source-contract guard: the native settings Activity reads every mirrored
        // boolean row through `safeBoolean`, which catches a mismatched/failing read outside the
        // Compose launch-site runCatching and falls back to the supplied default. The stored
        // value is never rewritten from the Activity, so a wrong-type mixed with a normal false
        // and a missing key keeps its raw stored evidence instead of being coerced to a boolean.
        val activityPath = locateActivitySource()
        assertTrue("Activity source must exist and be readable: $activityPath", Files.isRegularFile(activityPath))
        assertTrue("Activity source must not be empty: $activityPath", Files.size(activityPath) > 0)
        val activity = activityPath.readText()

        val rowKeys = listOf(
            "key_haptic_enabled",
            "cloud_pinyin_enabled",
            "public_dictionary_updates",
            "english_suggestions_enabled",
        )
        rowKeys.forEach { key ->
            assertTrue("$key must read through safeBoolean", activity.contains("safeBoolean(\"$key\""))
            // Each row's own write listener persists only its mirrored key; a listener writing a
            // different mirrored key would corrupt the neighbor row's stored evidence.
            assertTrue(
                "$key listener must persist its own key",
                Regex("putBoolean\\(\"$key\"").containsMatchIn(activity),
            )
        }
        // A direct unguarded getBoolean for a mirrored row would throw at page creation for a
        // wrong-type store; the guard keeps every mirrored row on the safe helper.
        assertFalse(Regex("prefs\\.getBoolean\\(\"(?:${rowKeys.joinToString("|")})\"").containsMatchIn(activity))
        // The mismatched record is only listed for the recoverable notice; the stored preference
        // is not rewritten, and a missing key keeps its normal default openable entry.
        assertTrue(activity.contains("mismatchedBooleanKeys.add(key)"))
        assertTrue(activity.contains("fun safeBoolean(key: String, defaultValue: Boolean): Boolean = try {"))
        // The notice appears only when at least one mismatched key was recorded, and carries both
        // localized strings; deleting this block would leave the mixed-store failure silent.
        assertTrue(activity.contains("if (mismatchedBooleanKeys.isNotEmpty())"))
        // Review 6466435407 item 5: the notice is consumed at the Activity page-creation
        // boundary: buildContent() (the safeBoolean reads that populate the mismatch list)
        // runs before the notice branch. If the list were cleared ahead of this branch the
        // ordering assertion would still pass but the mixed wrong-type store would stay silent.
        val contentBuildIndex = activity.indexOf("setContentView(buildContent())")
        val noticeIndex = activity.indexOf("if (mismatchedBooleanKeys.isNotEmpty())")
        assertTrue(contentBuildIndex in 0 until noticeIndex)
        assertTrue(activity.substring(noticeIndex).contains("mismatchedBooleanKeys"))
        val noticeBlock = activity
            .substringAfter("if (mismatchedBooleanKeys.isNotEmpty())")
            .substringBefore("WindowCompat.getInsetsController")
        assertTrue(noticeBlock.contains("Toast.makeText("))
        assertTrue(noticeBlock.contains(".show()"))
        assertTrue(noticeBlock.indexOf(".show()") > noticeBlock.indexOf("Toast.makeText("))
        assertTrue(activity.contains("部分键盘偏好读取类型不匹配"))
        assertTrue(activity.contains("Some keyboard preferences have a mismatched stored type"))
        // The helper itself never edits or writes a preference; only the row listeners persist.
        val helperBody = activity.substringAfter("private fun safeBoolean").substringBefore("private val englishUi")
        assertFalse(helperBody.contains("edit()"))
        assertFalse(helperBody.contains("putBoolean"))
        // Review 6470236728 item 4: the mismatch list starts empty at its field declaration,
        // ahead of the safeBoolean reads and the onCreate page creation, and it is never cleared
        // between those reads and the notice judgment. Clearing it before the notice branch
        // would silence the mixed wrong-type notice even though the source-order checks above
        // still pass; the stored preferences are rewritten only by each row's own listener.
        val listDeclared = activity.indexOf("private val mismatchedBooleanKeys = mutableListOf<String>()")
        val safeBooleanStart = activity.indexOf("private fun safeBoolean")
        val onCreateStart = activity.indexOf("override fun onCreate")
        assertTrue(listDeclared in 0 until safeBooleanStart)
        assertTrue(listDeclared in 0 until onCreateStart)
        assertFalse(Regex("mismatchedBooleanKeys\\.clear\\(\\)").containsMatchIn(activity))
        // Review item 8: the notice block runs only after safeBoolean has recorded its mismatched
        // keys. The `add(key)` call sits ahead of the notice branch in source order; a notice
        // built before the mismatch list was populated (or a helper that rewrote the stored value)
        // would leave the mixed wrong-type store silent and break this ordering contract.
        assertTrue(activity.indexOf("mismatchedBooleanKeys.add(key)") <
            activity.indexOf("if (mismatchedBooleanKeys.isNotEmpty())"))
        // Each mirrored row still opens through the safe default read: a wrong-type entry falls
        // back to its default, a normal false value stays false, and a missing key opens at its
        // supplied default; the stored record is left for the row listener's own write only.
        val rowDefaults = mapOf(
            "key_haptic_enabled" to "true",
            "cloud_pinyin_enabled" to "false",
            "public_dictionary_updates" to "true",
            "english_suggestions_enabled" to "true",
        )
        rowDefaults.forEach { (key, fallback) ->
            assertTrue(
                "$key must read safeBoolean with the $fallback fallback",
                activity.contains("safeBoolean(\"$key\", $fallback)"),
            )
            // The listener persists only its own mirrored key; the neighbor row's stored value
            // is never rewritten from this row's switch callback.
            assertTrue(Regex("putBoolean\\(\"$key\"").containsMatchIn(activity))
        }
    }

    private fun locateKeyboardRoot(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return generateSequence(cwd) { it.parent }
            .map { it.resolve("app/src/main/java/com/openless/app/mainui/compose/keyboard") }
            .firstOrNull { Files.isDirectory(it) }
            ?: error("Cannot locate keyboard compose source root from $cwd")
    }

    /**
     * Locates the Android module root (the directory holding `app/build.gradle.kts`), not the
     * package directory reached by walking up from `compose/keyboard`. The native Activity lives
     * at `<android-root>/kotlin/OpenLessKeyboardSettingsActivity.kt`, a sibling of the `app`
     * module, so resolving `kotlin/...` from the package directory would miss the real target.
     */
    private fun locateActivitySource(): Path {
        val cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()
        val androidRoot = generateSequence(cwd) { it.parent }
            .firstOrNull { Files.isRegularFile(it.resolve("app/build.gradle.kts")) }
            ?: error("Cannot locate Android module root (app/build.gradle.kts) from $cwd")
        return androidRoot.resolve("kotlin/OpenLessKeyboardSettingsActivity.kt")
    }

    @Test
    fun singleStoredTrueAndFalseKeepTheirRawValueWhileRecordStaysUnreadable() {
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit().putBoolean("cloud_pinyin_enabled", false).commit()
        val record = queryRecord()
        assertFalse(record.readable)
        assertFalse(record.cloudPinyinEnabled)
        assertEquals(PreferenceFieldReadability.Readable, record.cloudPinyinReadability)
        assertEquals(PreferenceFieldReadability.MissingKey, record.hapticReadability)

        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit().putBoolean("public_dictionary_updates", true).commit()
        val trueRecord = queryRecord()
        assertFalse(trueRecord.readable)
        assertTrue(trueRecord.publicDictionaryUpdates)
        assertEquals(PreferenceFieldReadability.Readable, trueRecord.publicDictionaryReadability)
    }
}
