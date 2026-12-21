package com.openless.app.mainui.compose.keyboard

import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #72 platform-semantic coverage for the production IME component matching predicate.
 *
 * The predicate [matchesRegisteredImeComponent] lives in the production seam; this test
 * runs under Robolectric so `android.content.ComponentName` parses through its real
 * framework implementation instead of the plain-JVM default-return stub. The comparison
 * logic itself is not duplicated here: every case calls the shared production function.
 * Package and class match case-sensitively; the manifest short class fragment expands to
 * the FQCN, while lowercase fragments, case-mismatched classes, other packages and
 * malformed or unparsable records stay disconnected.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class KeyboardComponentNameMatchTest {

    @Test
    fun fullCanonicalComponentMatches() {
        assertTrue(matchesRegisteredImeComponent("com.openless.app/com.openless.app.OpenLessImeService"))
    }

    @Test
    fun manifestShortClassFragmentExpandsToFqcnAndMatches() {
        assertTrue(matchesRegisteredImeComponent("com.openless.app/.OpenLessImeService"))
    }

    @Test
    fun lowercaseServiceFragmentDoesNotMatch() {
        assertFalse(matchesRegisteredImeComponent("com.openless.app/.openlessimeservice"))
        assertFalse(matchesRegisteredImeComponent("com.openless.app/com.openless.app.openlessimeservice"))
    }

    @Test
    fun caseMismatchedClassIsDisconnected() {
        assertFalse(matchesRegisteredImeComponent("com.openless.app/com.openless.app.OPENLESSIMESERVICE"))
    }

    @Test
    fun differentPackageIsDisconnected() {
        assertFalse(matchesRegisteredImeComponent("com.other.app/com.openless.app.OpenLessImeService"))
    }

    @Test
    fun malformedAndUnparsableRecordsAreDisconnected() {
        assertFalse(matchesRegisteredImeComponent("com.openless.app/"))
        assertFalse(matchesRegisteredImeComponent(""))
        assertFalse(matchesRegisteredImeComponent("com.openless.app:OpenLessImeService"))
    }

    @Test
    fun unparsableRecordReportsParseFailureInsteadOfUnavailableMatch() {
        // A non-empty but unparsable record such as `com.openless.app/` must stay in the
        // parse-failure bucket; the production queryDefault path maps this to Unknown, never
        // to Unavailable, so it is not mixed up with a different keyboard that parsed cleanly.
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/")
                is ImeComponentParseResult.ParseFailure,
        )
        assertTrue(
            parseRegisteredImeComponent("com.openless.app:OpenLessImeService")
                is ImeComponentParseResult.ParseFailure,
        )
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/com.openless.app.OpenLessImeService")
                is ImeComponentParseResult.Component,
        )
    }

    @Test
    fun cleanlyParsedForeignComponentIsConnectedButNotParseFailure() {
        // A validly flattened component belonging to another keyboard parses to Component;
        // the match predicate rejects it. The production queryDefault path reports such a
        // record as Unavailable (an explicit "no"), not Unknown: cancelling the picker while
        // another keyboard remains the default must not leave the destination guessing. Only
        // unparsable records land in ParseFailure.
        val foreignKeyboard = "com.other.ime/com.other.ime.OtherKeyboard"
        val foreignParsed = parseRegisteredImeComponent(foreignKeyboard)
        assertTrue(foreignParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(foreignKeyboard))

        val mismatchedPackage = "com.other.app/com.openless.app.OpenLessImeService"
        val mismatchedParsed = parseRegisteredImeComponent(mismatchedPackage)
        assertTrue(mismatchedParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(mismatchedPackage))
    }
}
