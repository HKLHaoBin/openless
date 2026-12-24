package com.openless.app.mainui.compose.keyboard

import android.app.Application
import android.content.Context
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #72 production-query and page-mapping coverage for the default-IME record.
 *
 * The existing [KeyboardComponentNameMatchTest] exercises parsing, the comparison predicate and
 * source strings only. This suite goes through the production seam: [AndroidKeyboardCapabilityPort]
 * reads `Settings.Secure.DEFAULT_INPUT_METHOD`, parses the record, and the resulting
 * [AvailabilityState] is mapped into [KeyboardSettingsState] through the production
 * `applyCapability` reduction, so enabled and default states stay separate.
 *
 * Covered records: the app's long canonical component, the manifest short-class fragment, another
 * valid IME, a null/blank record, a structurally bad string, a read failure (secure settings
 * unavailable), and the post-cancel refresh after a foreign keyboard remains the default.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class KeyboardDefaultQueryMappingTest {

    private fun port(): AndroidKeyboardCapabilityPort =
        AndroidKeyboardCapabilityPort(RuntimeEnvironment.application)

    /**
     * Review item 4: a secure-settings read that throws a [SecurityException] reaches the real
     * [AndroidKeyboardCapabilityPort.queryDefault] path through the overridable read seam. The
     * surrounding `runCatching` keeps the default slot Unknown; the enabled slot keeps its own
     * independent query result instead of being filled with Unknown by the default failure.
     */
    private class ThrowingSecureDefaultPort(context: Context) : AndroidKeyboardCapabilityPort(context) {
        override fun readSecureDefaultId(): String? {
            throw SecurityException("fixture secure settings permission denied")
        }
    }

    private fun secureDefault(): String? = Settings.Secure.getString(
        RuntimeEnvironment.application.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD,
    )

    private fun setSecureDefault(record: String?) {
        Settings.Secure.putString(
            RuntimeEnvironment.application.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD,
            record,
        )
    }

    private fun mappedDefaultState(query: AvailabilityState): KeyboardSettingsState =
        KeyboardSettingsState().applyCapability(AvailabilityState.Unknown, query)

    @Test
    fun appCanonicalLongComponentMapsToAvailableDefault() {
        setSecureDefault("com.openless.app/com.openless.app.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
        val mapped = mappedDefaultState(port().queryDefault())
        // Enabled and default are independent records: this query proves only the default slot.
        assertEquals(AvailabilityState.Unknown, mapped.keyboard.enabled)
        assertEquals(AvailabilityState.Available, mapped.keyboard.default)
    }

    @Test
    fun manifestShortClassFragmentMapsToAvailableDefault() {
        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
        val mapped = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Available, mapped.keyboard.default)
        assertEquals(AvailabilityState.Unknown, mapped.keyboard.enabled)
    }

    @Test
    fun otherValidImeMapsToUnavailableDefaultNotUnknown() {
        setSecureDefault("com.other.ime/com.other.ime.OtherKeyboard")
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())
        val mapped = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, mapped.keyboard.default)
        // A foreign keyboard is an explicit "no" for this app; it must not read as Unknown.
        assertFalse(mapped.keyboard.default == AvailabilityState.Unknown)
    }

    @Test
    fun singleSegmentBadPackageReportsUnknownInsteadOfExplicitUnavailable() {
        // Review 6495646451 item 2: a record with a single-segment bad package (`bad/.Keyboard`)
        // must map to Unknown rather than the explicit Unavailable bucket. A clean foreign IME
        // stays Unavailable and the registered own service stays Available; the three states
        // remain separate through the production queryDefault path.
        setSecureDefault("bad/.Keyboard")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())

        setSecureDefault("com.other.ime/com.other.ime.OtherKeyboard")
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
    }

    @Test
    fun nullAndBlankRecordsMapToUnknownDefault() {
        setSecureDefault(null)
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
        setSecureDefault("   ")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
    }

    @Test
    fun structurallyBadStringsMapToUnknownDefault() {
        val badRecords = listOf(
            "com.openless.app/",
            "/.OpenLessImeService",
            "com.openless.app/foo/bar",
            "com.openless.app:OpenLessImeService",
            "com.openless.app/.",
            "com.openless.app/..OpenLessImeService",
            "com.openless.app/.OpenLessImeService;",
            "com.openless.app/com.openless.app.OpenLessImeService;",
            "com.openless.app;/com.openless.app.OpenLessImeService",
            "com.openless.app/com.openless.app.OpenLess@ImeService",
            "com.other\$ime/com.other.ime.OtherKeyboard",
            "bad/.Keyboard",
            "",
        )
        badRecords.forEach { record ->
            setSecureDefault(record)
            assertEquals(
                "Bad record should stay Unknown: $record",
                AvailabilityState.Unknown,
                port().queryDefault(),
            )
        }
    }

    @Test
    fun queryDefaultReportsUnknownYesAndNoThroughPageReduction() {
        // Unknown: no stored record, so neither Available nor Unavailable may be claimed.
        setSecureDefault(null)
        val unknownQuery = port().queryDefault()
        assertEquals(AvailabilityState.Unknown, unknownQuery)
        val unknownMapped = mappedDefaultState(unknownQuery)
        assertEquals(AvailabilityState.Unknown, unknownMapped.keyboard.default)

        // Yes: the app's own canonical component parses cleanly and matches the registered IME.
        setSecureDefault("com.openless.app/com.openless.app.OpenLessImeService")
        val yesQuery = port().queryDefault()
        assertEquals(AvailabilityState.Available, yesQuery)
        val yesMapped = mappedDefaultState(yesQuery)
        assertEquals(AvailabilityState.Available, yesMapped.keyboard.default)

        // No: a cleanly parsed foreign keyboard reports an explicit Unavailable, not Unknown.
        setSecureDefault("com.other.ime/com.other.ime.OtherKeyboard")
        val noQuery = port().queryDefault()
        assertEquals(AvailabilityState.Unavailable, noQuery)
        val noMapped = mappedDefaultState(noQuery)
        assertEquals(AvailabilityState.Unavailable, noMapped.keyboard.default)
        assertFalse(noMapped.keyboard.default == AvailabilityState.Unknown)
    }

    @Test
    fun postCancelRefreshKeepsForeignDefaultExplicitlyUnavailable() {
        // Simulating the picker cancel flow: another IME remains the registered default. A
        // fresh production query after the cancel maps the retained foreign record through
        // the same capability reduction; the enabled slot is untouched and stays separate.
        setSecureDefault("com.other.ime/com.other.ime.OtherKeyboard")
        val beforeCancelRefresh = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, beforeCancelRefresh.keyboard.default)
        assertEquals(AvailabilityState.Unknown, beforeCancelRefresh.keyboard.enabled)

        val refreshed = mappedDefaultState(port().queryDefault())
        assertEquals(beforeCancelRefresh.keyboard.default, refreshed.keyboard.default)
        assertEquals(beforeCancelRefresh.keyboard.enabled, refreshed.keyboard.enabled)
    }

    @Test
    fun missingSecureSettingsRecordDoesNotClaimAvailableOrUnavailable() {
        // No record has been written: the seam still reports Unknown rather than inferring a
        // saved on/off state from an empty request.
        setSecureDefault(null)
        val query = port().queryDefault()
        assertEquals(AvailabilityState.Unknown, query)
        assertFalse(query == AvailabilityState.Available)
        assertFalse(query == AvailabilityState.Unavailable)
    }

    @Test
    fun pickerCancelReturnClearsBusyAndKeepsEnabledSeparateFromDefault() {
        // Production-boundary flow: initiate the picker, cancel, and return to the app. The
        // launch reduction arms busy with the picker action; the return reduction clears busy
        // and the pending action and emits the requery effect. A fresh production query then
        // projects onto the returned state through the production `applyCapability` reduction,
        // rather than mapping a hand-built null record onto a new state. The retained foreign
        // keyboard stays the explicit default, the enabled slot keeps its own independent
        // record, and the two never substitute for each other.
        setSecureDefault("com.other.ime/com.other.ime.OtherKeyboard")
        val initial = KeyboardSettingsState()

        val launched = reduceKeyboardSettings(initial, KeyboardSettingsIntent.ChooseDefaultKeyboard)
        assertTrue(launched.state.keyboard.openingSystemSettings)
        assertEquals(KeyboardSettingsIntent.ChooseDefaultKeyboard, launched.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.ChooseDefaultKeyboard, launched.effect)

        val returned = reduceKeyboardSettings(launched.state, KeyboardSettingsIntent.SystemSettingsReturned)
        assertFalse(returned.state.keyboard.openingSystemSettings)
        assertNull(returned.state.keyboard.pendingAction)
        assertEquals(KeyboardSettingsEffect.QueryState, returned.effect)

        // Requery through the production seam and project onto the returned state: the foreign
        // default survives the cancel/return refresh, while the enabled slot remains Unknown
        // until its own seam replies.
        val freshDefault = port().queryDefault()
        val projected = returned.state.applyCapability(returned.state.keyboard.enabled, freshDefault)
        assertEquals(AvailabilityState.Unavailable, projected.keyboard.default)
        assertEquals(AvailabilityState.Unknown, projected.keyboard.enabled)
        assertNotEquals(AvailabilityState.Available, projected.keyboard.enabled)

        // A missing/unreadable default record maps back to Unknown through the same production
        // reduction; it must not fill the enabled slot or stand in for the default record.
        setSecureDefault(null)
        val unknownDefault = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unknown, unknownDefault.keyboard.default)
        assertEquals(AvailabilityState.Unknown, unknownDefault.keyboard.enabled)
    }

    @Test
    fun unicodeForeignClassNameStaysExplicitlyUnavailableThroughProductionQuery() {
        // Review item 4: a non-Latin foreign service class parses cleanly through the production
        // queryDefault path and reports Unavailable (an explicit "no") rather than Unknown, so
        // cancelling the picker while another Unicode-class keyboard remains the default does
        // not leave the destination guessing.
        setSecureDefault("com.other.ime/.拼音服务")
        val query = port().queryDefault()
        assertEquals(AvailabilityState.Unavailable, query)
        val mapped = mappedDefaultState(query)
        assertEquals(AvailabilityState.Unavailable, mapped.keyboard.default)
    }

    @Test
    fun nestedForeignComponentStaysExplicitlyUnavailableThroughProductionQuery() {
        // Review item 2: a nested-class foreign IME parses cleanly and reports Unavailable
        // (an explicit "no") rather than Unknown, matching the other clean foreign records.
        setSecureDefault("com.other.ime/.Outer\$KeyboardService")
        val query = port().queryDefault()
        assertEquals(AvailabilityState.Unavailable, query)
        val mapped = mappedDefaultState(query)
        assertEquals(AvailabilityState.Unavailable, mapped.keyboard.default)
    }

    @Test
    fun doubledDollarNestedClassStaysExplicitlyUnavailableThroughProductionQuery() {
        // Review item 1 (review 6470236728): the doubled-`$` foreign service parses through
        // the production queryDefault seam and reports Unavailable (an explicit "no") rather
        // than Unknown, so cancelling the picker while that keyboard remains the default does
        // not leave the destination guessing. A clean current-app record matches, and a bad
        // record stays Unknown.
        setSecureDefault("com.other.ime/.Ime\$\$Service")
        val foreignQuery = port().queryDefault()
        assertEquals(AvailabilityState.Unavailable, foreignQuery)
        val foreignMapped = mappedDefaultState(foreignQuery)
        assertEquals(AvailabilityState.Unavailable, foreignMapped.keyboard.default)
        assertFalse(foreignMapped.keyboard.default == AvailabilityState.Unknown)

        // Normal nested-class foreign IME through the same production seam.
        setSecureDefault("com.other.ime/.Outer\$KeyboardService")
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        // The app's own registered service maps to Available through queryDefault.
        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())

        // A structurally bad record stays Unknown instead of an explicit foreign default.
        setSecureDefault("com.openless.app/")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
    }

    @Test
    fun dollarClassNameSegmentsCoverNoYesUnknownThroughProductionQueryDefault() {
        // Review 6472659243 item 1: the production queryDefault path distinguishes the component
        // `/` separator from the legal `$` class-name character. A foreign nested service with a
        // trailing `$` and a doubled `$` segment parse cleanly and report Unavailable (an explicit
        // "no"); the app's own registered service reports Available (Yes); null/blank and bad
        // records stay Unknown.
        val trailingDollarForeign = "com.other.ime/.Outer\$"
        setSecureDefault(trailingDollarForeign)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        val doubledDollarForeign = "com.other.ime/.Ime\$\$Service"
        setSecureDefault(doubledDollarForeign)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        // Review 6475213595 item 1: a leading `$` segment after short-fragment expansion is a
        // legal inner/anonymous class fragment, so this foreign IME parses cleanly and reports
        // Unavailable (an explicit "no") instead of Unknown; a `$`-only segment still fails the
        // structural audit and maps to Unknown.
        val leadingDollarRecord = "com.other.ime/.\$Outer"
        setSecureDefault(leadingDollarRecord)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        val anonymousSuffixRecord = "com.other.ime/.Outer\$1"
        setSecureDefault(anonymousSuffixRecord)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        // Review 6477740990 item 1: `Outer$$` still carries letters, so the foreign IME
        // parses cleanly through queryDefault and reports Unavailable (an explicit "no")
        // rather than Unknown.
        val trailingDollarDollarRecord = "com.other.ime/.Outer\$\$"
        setSecureDefault(trailingDollarDollarRecord)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        // Review 6485727644 item 1: a `$`-only class fragment after framework expansion parses
        // as a foreign Component, so the record reaches the explicit Unavailable bucket rather
        // than Unknown. The app's own record reports Available, and null/blank/empty-class
        // records stay Unknown, keeping the app/foreign/query-failure three states separate.
        val dollarOnlySegmentRecord = "com.other.ime/.$"
        setSecureDefault(dollarOnlySegmentRecord)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())

        setSecureDefault(null)
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
        setSecureDefault("   ")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
        setSecureDefault("com.openless.app/")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
    }

    @Test
    fun leadingAndDollarOnlyForeignImeReportUnavailableAfterCancelRefresh() {
        // Review 6485727644 item 1: a leading-`$` inner/anonymous class fragment and a
        // `$`-only expanded class fragment are both legal foreign class segments; each parses
        // cleanly and reports Unavailable after the picker cancel/return refresh. The app's
        // own record reports Available, keeping the app/foreign/query-failure states separate
        // through the production queryDefault seam.
        val leadingDollarForeign = "com.other.ime/.\$Outer"
        setSecureDefault(leadingDollarForeign)
        val beforeCancelRefresh = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, beforeCancelRefresh.keyboard.default)
        assertEquals(AvailabilityState.Unknown, beforeCancelRefresh.keyboard.enabled)

        val refreshed = mappedDefaultState(port().queryDefault())
        assertEquals(beforeCancelRefresh.keyboard.default, refreshed.keyboard.default)
        assertEquals(beforeCancelRefresh.keyboard.enabled, refreshed.keyboard.enabled)

        // The `$`-only expanded foreign record parses to Component and reports Unavailable;
        // it must not be conflated with an Invalid/Unknown query-failure record.
        setSecureDefault("com.other.ime/.$")
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
    }

    @Test
    fun currencySymbolStartForeignImeReportsUnavailableAfterCancelRefresh() {
        // Review 6489390805 item 3: a currency-symbol identifier start (`€`, U+20AC) in a
        // foreign class name parses cleanly through the production queryDefault seam and reports
        // Unavailable after the cancel/return refresh; the app record stays Available and the
        // bad record stays Unknown.
        val currencyStart = "com.other.ime/.€Keyboard"
        setSecureDefault(currencyStart)
        val beforeRefresh = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, beforeRefresh.keyboard.default)
        assertEquals(AvailabilityState.Unknown, beforeRefresh.keyboard.enabled)

        val refreshed = mappedDefaultState(port().queryDefault())
        assertEquals(beforeRefresh.keyboard.default, refreshed.keyboard.default)
        assertEquals(beforeRefresh.keyboard.enabled, refreshed.keyboard.enabled)

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
        setSecureDefault("com.openless.app/")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
    }

    @Test
    fun packageSegmentLeadingUnderscoreStaysUnknownWhileUnderscoreDigitForeignStaysUnavailable() {
        // Review 6494009920: a package segment leading with an underscore (`com._bad.ime/.Keyboard`)
        // is a structurally invalid record; the production queryDefault path maps it to Unknown,
        // not to an explicit non-default Unavailable keyboard. A segment that continues with an
        // underscore and a digit (`com.good_2.ime/.Keyboard`) stays a valid foreign IME and maps
        // to Unavailable; the app's own registered service maps to Available.
        val leadingUnderscorePackage = "com._bad.ime/.Keyboard"
        setSecureDefault(leadingUnderscorePackage)
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
        val unknownMapped = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unknown, unknownMapped.keyboard.default)

        val underscoreDigitPackage = "com.good_2.ime/.Keyboard"
        setSecureDefault(underscoreDigitPackage)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())
        val foreignMapped = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, foreignMapped.keyboard.default)
        assertFalse(foreignMapped.keyboard.default == AvailabilityState.Unknown)

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
    }

    @Test
    fun supplementaryPlaneForeignImeReportsUnavailableWhileControlCharRecordStaysUnknown() {
        // Review 6491655335 item 3: a supplementary-plane foreign class (U+20000 surrogate
        // pair) parses cleanly through the production queryDefault seam and reports Unavailable
        // (an explicit "no"); a class name carrying a control character (U+0001) is a bad
        // record and stays Unknown instead of being treated as a valid other keyboard.
        val supplementaryForeign = "com.other.ime/.\uD840\uDC00Keyboard"
        setSecureDefault(supplementaryForeign)
        assertEquals(AvailabilityState.Unavailable, port().queryDefault())
        val supplementaryMapped = mappedDefaultState(port().queryDefault())
        assertEquals(AvailabilityState.Unavailable, supplementaryMapped.keyboard.default)

        val controlRecord = "com.other.ime/.Keyboard\u0001"
        setSecureDefault(controlRecord)
        assertEquals(AvailabilityState.Unknown, port().queryDefault())

        setSecureDefault("com.openless.app/.OpenLessImeService")
        assertEquals(AvailabilityState.Available, port().queryDefault())
        setSecureDefault("com.openless.app/")
        assertEquals(AvailabilityState.Unknown, port().queryDefault())
    }

    @Test
    fun secureSettingsSecurityExceptionKeepsDefaultUnknownAndEnabledIndependent() {
        // Review item 4: the injected SecurityException goes through the production queryDefault
        // seam instead of a hand-built null record. The default slot maps to Unknown; the
        // enabled slot retains its own query result and is not overwritten by the default failure.
        val throwingPort = ThrowingSecureDefaultPort(RuntimeEnvironment.application)
        assertEquals(AvailabilityState.Unknown, throwingPort.queryDefault())
        val enabledQuery = throwingPort.queryEnabled()
        val mapped = KeyboardSettingsState().applyCapability(enabledQuery, throwingPort.queryDefault())
        assertEquals(AvailabilityState.Unknown, mapped.keyboard.default)
        assertEquals(enabledQuery, mapped.keyboard.enabled)
    }
}
