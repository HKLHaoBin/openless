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
 * unreadable the destination judges the row from the [TypingPreferenceRecord.readable] flag
 * only; the raw value still mirrors what the native store holds, but it must not be exposed as
 * a readable switch state. A failing read seam returns an unreadable record whose raw booleans
 * are non-committal, never a default that pretends to be the user's setting.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class KeyboardTypingPreferencesReadabilityTest {

    private val storeName = "openless_ime_ui"

    private fun sharedPrefs() =
        RuntimeEnvironment.application.getSharedPreferences(storeName, Context.MODE_PRIVATE)

    private fun queryRecord(): TypingPreferenceRecord =
        AndroidKeyboardCapabilityPort(RuntimeEnvironment.application).queryTypingPreferences()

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
    }

    @Test
    fun allKeysPresentIsReadableWithStoredValues() {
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
        assertFalse(record.cloudPinyinEnabled)
        assertTrue(record.publicDictionaryUpdates)
        assertFalse(record.englishSuggestionsEnabled)
    }

    @Test
    fun readFailureReturnsUnreadableRecordWithoutDefaultImpersonation() {
        // A seam read failure (the production path wraps the query in runCatching and falls
        // back to the shared fallback record) must stay unreadable; its raw booleans are
        // non-committal and must not be mistaken for a stored user setting.
        val fallback = QueryTypingPreferencesFallback.record
        assertFalse(fallback.readable)
        assertFalse(fallback.hapticEnabled)
        assertFalse(fallback.cloudPinyinEnabled)
        assertFalse(fallback.publicDictionaryUpdates)
        assertFalse(fallback.englishSuggestionsEnabled)
        assertEquals(PreferenceAvailability.Unavailable, availabilityOf(fallback))
    }

    private fun availabilityOf(record: TypingPreferenceRecord): PreferenceAvailability =
        if (record.readable) PreferenceAvailability.Readable else PreferenceAvailability.Unavailable
}
