package com.openless.app.mainui.compose.keyboard

import android.app.Application
import android.content.Context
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
