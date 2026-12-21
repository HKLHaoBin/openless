package com.openless.app.mainui.compose.keyboard

import android.app.Application
import android.content.Context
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
        assertFalse(record.hapticEnabled)
        assertFalse(record.cloudPinyinEnabled)
        assertFalse(record.publicDictionaryUpdates)
        assertFalse(record.englishSuggestionsEnabled)
    }

    @Test
    fun partiallyMissingKeysStayUnreadable() {
        sharedPrefs().edit().clear().commit()
        sharedPrefs().edit().putBoolean("key_haptic_enabled", true).commit()
        val record = queryRecord()
        assertFalse(record.readable)
        // The stored row value must not be exposed as a readable switch while the record is
        // unreadable; the destination judges the row from the readable flag only.
        assertFalse(record.hapticEnabled)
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
}
