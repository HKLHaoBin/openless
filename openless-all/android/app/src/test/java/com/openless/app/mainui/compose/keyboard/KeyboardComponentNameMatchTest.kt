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
    fun structurallyInvalidRecordsAreDisconnectedBeforeIdentityComparison() {
        // Records the framework still splits but that do not name a valid package/class
        // pair: an empty package (`/.OpenLessImeService`) and a class part carrying an extra
        // separator (`com.openless.app/foo/bar`). They must land in the invalid bucket and
        // reach identity comparison never; the production queryDefault path maps these to
        // Unknown, not Unavailable.
        assertFalse(matchesRegisteredImeComponent("/.OpenLessImeService"))
        assertFalse(matchesRegisteredImeComponent("com.openless.app/foo/bar"))
        assertTrue(
            parseRegisteredImeComponent("/.OpenLessImeService")
                is ImeComponentParseResult.Invalid,
        )
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/foo/bar")
                is ImeComponentParseResult.Invalid,
        )
    }

    @Test
    fun invalidRecordReportsInvalidInsteadOfUnavailableMatch() {
        // A non-empty but structurally invalid record such as `com.openless.app/` must stay
        // in the invalid bucket; the production queryDefault path maps this to Unknown, never
        // to Unavailable, so it is not mixed up with a different keyboard that parsed cleanly.
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/")
                is ImeComponentParseResult.Invalid,
        )
        assertTrue(
            parseRegisteredImeComponent("com.openless.app:OpenLessImeService")
                is ImeComponentParseResult.Invalid,
        )
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/com.openless.app.OpenLessImeService")
                is ImeComponentParseResult.Component,
        )
    }

    @Test
    fun emptyClassSegmentAfterShortNameExpansionIsRejectedBeforeIdentityComparison() {
        // After the framework's short-class expansion, a class part that still ends in a bare
        // dot (`com.openless.app/.`) or that carries an empty segment (`com.openless.app/..OpenLessImeService`)
        // does not name a real class. Such records must land in Invalid and reach the identity
        // predicate never; the production queryDefault path maps them to Unknown, not to a
        // non-default Unavailable record.
        val emptySegmentRecords = listOf(
            "com.openless.app/.",
            "com.openless.app/..OpenLessImeService",
        )
        emptySegmentRecords.forEach { record ->
            assertTrue(
                "$record should be Invalid",
                parseRegisteredImeComponent(record) is ImeComponentParseResult.Invalid,
            )
            assertFalse(matchesRegisteredImeComponent(record))
        }
    }

    @Test
    fun packageOrClassWhitespaceIsRejectedBeforeIdentityComparison() {
        // A class part that is only a space (`com.openless.app/ `) or carries embedded
        // whitespace, and a package part carrying whitespace, must land in Invalid instead of
        // reaching the match predicate; the production queryDefault path maps these to Unknown,
        // not to a non-default Unavailable record.
        val whitespaceRecords = listOf(
            "com.openless.app/ ",
            "com.openless.app/ OpenLessImeService",
            "com.openless.app /com.openless.app.OpenLessImeService",
            "com.openless.app/com.openless.app.OpenLess ImeService",
        )
        whitespaceRecords.forEach { record ->
            assertTrue(
                "$record should be Invalid",
                parseRegisteredImeComponent(record) is ImeComponentParseResult.Invalid,
            )
            assertFalse(matchesRegisteredImeComponent(record))
        }
    }

    @Test
    fun illegalPunctuationInPackageOrClassSegmentIsRejectedBeforeIdentityComparison() {
        // Review item 3: a record such as `com.openless.app/.OpenLessImeService;` carries an
        // illegal character in a class segment. The audit runs before the identity comparison,
        // so these records land in Invalid and the production queryDefault maps them to Unknown;
        // they must not reach the match predicate and be reported as an explicit non-default
        // Unavailable keyboard.
        val illegalRecords = listOf(
            "com.openless.app/.OpenLessImeService;",
            "com.openless.app/com.openless.app.OpenLessImeService;",
            "com.openless.app;/com.openless.app.OpenLessImeService",
            "com.openless.app/com.openless.app.OpenLess@ImeService",
        )
        illegalRecords.forEach { record ->
            assertTrue(
                "$record should be Invalid",
                parseRegisteredImeComponent(record) is ImeComponentParseResult.Invalid,
            )
            assertFalse(matchesRegisteredImeComponent(record))
        }
    }

    @Test
    fun cleanlyParsedForeignComponentIsConnectedButNotInvalid() {
        // A validly flattened component belonging to another keyboard parses to Component;
        // the match predicate rejects it. The production queryDefault path reports such a
        // record as Unavailable (an explicit "no"), not Unknown: cancelling the picker while
        // another keyboard remains the default must not leave the destination guessing. Only
        // structurally invalid records land in Invalid.
        val foreignKeyboard = "com.other.ime/com.other.ime.OtherKeyboard"
        val foreignParsed = parseRegisteredImeComponent(foreignKeyboard)
        assertTrue(foreignParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(foreignKeyboard))

        val mismatchedPackage = "com.other.app/com.openless.app.OpenLessImeService"
        val mismatchedParsed = parseRegisteredImeComponent(mismatchedPackage)
        assertTrue(mismatchedParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(mismatchedPackage))
    }

    @Test
    fun nestedClassNameSegmentParsesAsForeignComponentWithoutMatching() {
        // Review item 2: a nested service such as `com.other.ime/.Outer$KeyboardService`
        // names a valid class through the `$` inner-class separator. It must parse to
        // Component rather than being rejected by the package-only identifier rule, and the
        // match predicate still rejects it because the package and class differ from the
        // registered OpenLess IME.
        val nestedForeign = "com.other.ime/.Outer\$KeyboardService"
        val nestedParsed = parseRegisteredImeComponent(nestedForeign)
        assertTrue(nestedParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(nestedForeign))

        // The `$` separator belongs to the class name only; a `$` inside the package segment
        // stays structurally invalid and must reach the identity comparison never.
        val dollarInPackage = "com.other\$ime/com.other.ime.OtherKeyboard"
        assertTrue(
            parseRegisteredImeComponent(dollarInPackage) is ImeComponentParseResult.Invalid,
        )
        assertFalse(matchesRegisteredImeComponent(dollarInPackage))
    }

    @Test
    fun unicodeClassNameSegmentParsesAsForeignComponentWithoutMatching() {
        // Review item 4: a non-Latin service class such as `com.other.ime/.拼音服务` names a
        // valid class through Unicode identifier characters. It parses to Component rather than
        // being rejected by an ASCII-only class audit, and the match predicate still rejects it
        // because the package and class differ from the registered OpenLess IME.
        val unicodeForeign = "com.other.ime/.拼音服务"
        val unicodeParsed = parseRegisteredImeComponent(unicodeForeign)
        assertTrue(unicodeParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(unicodeForeign))

        // A nested Unicode class keeps the `$` inner-class separator alongside the non-Latin
        // outer/inner names and still parses cleanly as a foreign component.
        val nestedUnicode = "com.other.ime/.拼音\$服务"
        val nestedParsed = parseRegisteredImeComponent(nestedUnicode)
        assertTrue(nestedParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(nestedUnicode))

        // Illegal punctuation in a Unicode class segment still lands in Invalid before the
        // identity comparison; the audit accepts identifier characters only, not symbols.
        val punctuationClass = "com.other.ime/.拼音@服务"
        assertTrue(
            parseRegisteredImeComponent(punctuationClass) is ImeComponentParseResult.Invalid,
        )
        assertFalse(matchesRegisteredImeComponent(punctuationClass))
    }

    @Test
    fun doubledDollarInnerClassSuffixParsesAsForeignComponentWithoutMatching() {
        // Review item 1 (review 6470236728): consecutive `$` characters belong to the class
        // name, e.g. the foreign service `com.other.ime/.Ime$$Service`. Splitting on every `$`
        // must not treat a non-empty anonymous suffix piece as an empty invalid segment; the
        // record parses to Component and the match predicate still rejects this foreign IME.
        val doubledDollarForeign = "com.other.ime/.Ime\$\$Service"
        val doubledDollarParsed = parseRegisteredImeComponent(doubledDollarForeign)
        assertTrue(doubledDollarParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(doubledDollarForeign))

        // A normal nested class and the app's own service still parse cleanly through the same audit.
        val nestedForeign = "com.other.ime/.Outer\$KeyboardService"
        assertTrue(parseRegisteredImeComponent(nestedForeign) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(nestedForeign))
        assertTrue(matchesRegisteredImeComponent("com.openless.app/.OpenLessImeService"))

        // A trailing `$` names the same nested class fragment; the `$` is a legal Java class-name
        // character, not the package/class `/` separator, so the record parses to Component and the
        // match predicate still rejects this foreign IME.
        val trailingDollar = "com.other.ime/.Outer\$"
        assertTrue(parseRegisteredImeComponent(trailingDollar) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(trailingDollar))

        // Review 6482422247 item 2: a segment that leads with `$` and continues with
        // identifier characters (an inner/anonymous class fragment such as `$Outer`) names a
        // real class: it parses to Component and the match predicate still rejects this
        // foreign IME.
        val leadingDollar = "com.other.ime/.\$Outer"
        assertTrue(parseRegisteredImeComponent(leadingDollar) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(leadingDollar))
        val anonymousSuffix = "com.other.ime/.Outer\$1"
        assertTrue(parseRegisteredImeComponent(anonymousSuffix) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(anonymousSuffix))
        // Review 6477740990 item 1: `Outer$$` ends in two `$` characters but the segment
        // still carries letters (`Outer`), so it names a real nested class fragment. It
        // parses to Component rather than Invalid, and the match predicate still rejects
        // this foreign IME; the production queryDefault path maps it to Unavailable, not
        // Unknown.
        val trailingDollarDollar = "com.other.ime/.Outer\$\$"
        assertTrue(parseRegisteredImeComponent(trailingDollarDollar) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(trailingDollarDollar))
        // Review 6485727644 item 1: a `$`-only class fragment after framework expansion
        // (e.g. `com.other.ime/.$`) parses as a foreign Component; the match predicate rejects
        // it and queryDefault maps it to the explicit Unavailable bucket, not Unknown. Empty
        // segments, whitespace, punctuation and doubled/trailing dots still stay Invalid.
        val dollarOnlySegment = "com.other.ime/.$"
        assertTrue(parseRegisteredImeComponent(dollarOnlySegment) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(dollarOnlySegment))
    }

    @Test
    fun currencySymbolIdentifierStartClassNameParsesAsForeignComponentWithoutMatching() {
        // Review 6489390805 item 3: a currency symbol such as `€` (U+20AC) is a legal Java
        // identifier start character. The foreign record `com.other.ime/.€Keyboard` must parse
        // to Component (not Invalid) and reach the explicit Unavailable bucket, while the
        // registered component still matches and a bad record stays Invalid.
        val currencyStart = "com.other.ime/.€Keyboard"
        val currencyParsed = parseRegisteredImeComponent(currencyStart)
        assertTrue(currencyParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(currencyStart))

        val current = "com.openless.app/.OpenLessImeService"
        assertTrue(parseRegisteredImeComponent(current) is ImeComponentParseResult.Component)
        assertTrue(matchesRegisteredImeComponent(current))

        val badValue = "com.openless.app/"
        assertTrue(parseRegisteredImeComponent(badValue) is ImeComponentParseResult.Invalid)
        assertFalse(matchesRegisteredImeComponent(badValue))
    }

    @Test
    fun combiningMarkInClassNameParsesAsForeignComponentWhileCurrentAndBadValueKeepStatesSeparate() {
        // Review item 8: a combining mark such as U+0301 after `e` in `CaféService` is a valid
        // Java identifier continuation character although it is neither \p{L} nor \p{N}. The
        // clean foreign IME must parse to Component (not Invalid), while the current registered
        // IME matches and a structurally broken record stays Invalid; Unknown must not be
        // conflated with an explicit non-default foreign keyboard.
        val combiningMark = "com.other.ime/.Cafe\u0301Service"
        val combiningParsed = parseRegisteredImeComponent(combiningMark)
        assertTrue(combiningParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(combiningMark))

        // Current registered component still matches through its package and class.
        val current = "com.openless.app/.OpenLessImeService"
        assertTrue(parseRegisteredImeComponent(current) is ImeComponentParseResult.Component)
        assertTrue(matchesRegisteredImeComponent(current))

        // Bad record: empty class after the package stays Invalid and must not be reported as
        // an explicit non-default foreign keyboard.
        val badValue = "com.openless.app/"
        assertTrue(parseRegisteredImeComponent(badValue) is ImeComponentParseResult.Invalid)
        assertFalse(matchesRegisteredImeComponent(badValue))
    }

    @Test
    fun packageSegmentLeadingUnderscoreIsInvalidWhileTrailingUnderscoreAndDigitStayValid() {
        // Review 6494009920: a package segment must lead with an ASCII letter; a leading
        // underscore (e.g. `_bad` in `com._bad.ime/.Keyboard`) is not a valid Android package
        // segment, so the record lands in Invalid and reaches the identity comparison never.
        // A trailing underscore and a digit continuation (`good_2`) keep the segment valid;
        // the foreign record parses to Component and reaches the explicit Unavailable bucket.
        val leadingUnderscorePackage = "com._bad.ime/.Keyboard"
        assertTrue(
            parseRegisteredImeComponent(leadingUnderscorePackage) is ImeComponentParseResult.Invalid,
        )
        assertFalse(matchesRegisteredImeComponent(leadingUnderscorePackage))

        val underscoreAndDigitPackage = "com.good_2.ime/.Keyboard"
        val validParsed = parseRegisteredImeComponent(underscoreAndDigitPackage)
        assertTrue(validParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(underscoreAndDigitPackage))

        // The registered component still matches and a structurally broken record stays Invalid.
        assertTrue(matchesRegisteredImeComponent("com.openless.app/.OpenLessImeService"))
        assertTrue(
            parseRegisteredImeComponent("com.openless.app/") is ImeComponentParseResult.Invalid,
        )
    }

    @Test
    fun singleSegmentPackageIsInvalidWhileFrameworkAndroidPackageStaysValid() {
        // Review 6495646451 item 2: an ordinary Android application package carries at least two
        // dot-separated segments. A single-segment package such as `bad` in `bad/.Keyboard` must
        // land in Invalid before identity comparison; the production queryDefault path maps it to
        // Unknown, not an explicit Unavailable verdict. The framework package `android` is the
        // documented single-segment exception and still parses as a Component.
        val singleSegmentPackage = "bad/.Keyboard"
        assertTrue(
            parseRegisteredImeComponent(singleSegmentPackage) is ImeComponentParseResult.Invalid,
        )
        assertFalse(matchesRegisteredImeComponent(singleSegmentPackage))

        val frameworkPackage = "android/.Keyboard"
        val frameworkParsed = parseRegisteredImeComponent(frameworkPackage)
        assertTrue(frameworkParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(frameworkPackage))

        // A normal two-segment foreign package still parses to Component and reaches Unavailable.
        val foreignTwoSegment = "com.other.ime/.OtherKeyboard"
        assertTrue(parseRegisteredImeComponent(foreignTwoSegment) is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(foreignTwoSegment))
    }

    @Test
    fun supplementaryPlaneClassNameParsesAsForeignComponentWhileControlCharacterStaysInvalid() {
        // Review 6491655335 item 3: a supplementary-plane identifier (U+20000, encoded as the
        // surrogate pair D840/DC00) splits into two UTF-16 halves. A code-point audit accepts
        // the pair as a legal foreign class name; the record parses to Component and reaches
        // the explicit foreign bucket instead of being misread as Unknown.
        val supplementaryClass = "com.other.ime/.\uD840\uDC00Keyboard"
        val supplementaryParsed = parseRegisteredImeComponent(supplementaryClass)
        assertTrue(supplementaryParsed is ImeComponentParseResult.Component)
        assertFalse(matchesRegisteredImeComponent(supplementaryClass))

        // A control character (U+0001) appended to an otherwise legal class name is rejected
        // explicitly by the segment audit: the bad record lands in Invalid and never reaches
        // the identity comparison as a valid distinct component.
        val controlClass = "com.other.ime/.Keyboard\u0001"
        val controlParsed = parseRegisteredImeComponent(controlClass)
        assertTrue(controlParsed is ImeComponentParseResult.Invalid)
        assertFalse(matchesRegisteredImeComponent(controlClass))

        // The registered component still matches and a structurally broken record stays Invalid.
        val current = "com.openless.app/.OpenLessImeService"
        assertTrue(parseRegisteredImeComponent(current) is ImeComponentParseResult.Component)
        assertTrue(matchesRegisteredImeComponent(current))
        val badValue = "com.openless.app/"
        assertTrue(parseRegisteredImeComponent(badValue) is ImeComponentParseResult.Invalid)
        assertFalse(matchesRegisteredImeComponent(badValue))
    }
}
