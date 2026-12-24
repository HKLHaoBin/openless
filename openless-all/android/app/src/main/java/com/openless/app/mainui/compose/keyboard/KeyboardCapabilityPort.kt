package com.openless.app.mainui.compose.keyboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.openless.app.OpenLessKeyboardSettingsActivity

/**
 * Native platform seam for #72. The Compose layer receives immutable
 * [AvailabilityState] records; this adapter owns the Android framework calls,
 * the `Context`, and any activity-result lifecycle. A query that throws or
 * returns an unreadable record reports [AvailabilityState.Unknown] instead of
 * guessing enabled/default.
 */
interface KeyboardCapabilityPort {
    /** Query whether the OpenLess IME is enabled for this user. */
    fun queryEnabled(): AvailabilityState

    /** Query whether the OpenLess IME is the current default input method. */
    fun queryDefault(): AvailabilityState

    /** Read the typing preferences mirrored from the existing native keyboard settings store. */
    fun queryTypingPreferences(): TypingPreferenceRecord

    /**
     * Launch the system input-method settings portal. Returns `false` when the
     * portal cannot be launched; the caller keeps the previous capability record.
     */
    fun openSystemSettings(): Boolean

    /** Launch the system input-method picker so OpenLess can be selected as the default keyboard. */
    fun openDefaultKeyboardPicker(): Boolean

    /** Launch the existing native keyboard settings Activity. */
    fun openKeyboardSettingsActivity(): Boolean
}

/**
 * Per-field readability for one mirrored typing preference. [Readable] means the native store
 * carried this key and the boolean read succeeded; [MissingKey] means the key is absent;
 * [ReadFailed] means the stored value could not be read (wrong type or an exception). A missing
 * key or a failed read never impersonates a saved boolean through a default value.
 */
enum class PreferenceFieldReadability {
    /** Key present and the boolean read succeeded. */
    Readable,

    /** Key absent from the native store; no saved evidence for this row. */
    MissingKey,

    /** Read threw or returned a wrong type; the raw value is withheld rather than defaulted. */
    ReadFailed,
}

/**
 * Immutable mirror of the native keyboard settings store. The record-level [readable] stays true
 * only when every mirrored field read as [PreferenceFieldReadability.Readable]; each field keeps
 * its own readability so an empty table, a single true/false row, an all-key store and a
 * wrong-type read are distinguished instead of collapsing to one unreadable boolean fallback.
 */
data class TypingPreferenceRecord(
    val hapticEnabled: Boolean,
    val cloudPinyinEnabled: Boolean,
    val publicDictionaryUpdates: Boolean,
    val englishSuggestionsEnabled: Boolean,
    val readable: Boolean,
    val hapticReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val cloudPinyinReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val publicDictionaryReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
    val englishSuggestionsReadability: PreferenceFieldReadability = PreferenceFieldReadability.MissingKey,
)

/**
 * Shared fallback record when the preference store read throws. It stays unreadable with
 * non-committal raw booleans so a read failure never impersonates a stored user setting;
 * the destination renders the unknown label rather than a default on/off switch.
 */
internal object QueryTypingPreferencesFallback {
    val record: TypingPreferenceRecord = TypingPreferenceRecord(
        hapticEnabled = false,
        cloudPinyinEnabled = false,
        publicDictionaryUpdates = false,
        englishSuggestionsEnabled = false,
        readable = false,
        hapticReadability = PreferenceFieldReadability.ReadFailed,
        cloudPinyinReadability = PreferenceFieldReadability.ReadFailed,
        publicDictionaryReadability = PreferenceFieldReadability.ReadFailed,
        englishSuggestionsReadability = PreferenceFieldReadability.ReadFailed,
    )
}

/**
 * IME identity derived from the registered `OpenLessImeService` component. The
 * enabled/default comparison matches the service package and exact class; label or
 * subtype text must not decide capability.
 */
private const val IME_SERVICE_PACKAGE = "com.openless.app"
private const val IME_SERVICE_CLASS = "com.openless.app.OpenLessImeService"
private const val KEYBOARD_PREFS_STORE = "openless_ime_ui"

/**
 * Result of validating a flattened IME component record from the secure settings store.
 * [Component] means the record passed structural validation: it carries a non-empty package
 * and a single-class-name class part with no embedded extra separator; the package/class
 * equality check runs as a separate step afterwards, so a structurally valid component
 * belonging to another keyboard stays a [Component] and is rejected by the match predicate
 * instead of being mixed into the invalid bucket. [Invalid] means the record could not be
 * structurally accepted (blank, no package, no class, or a class part carrying an extra
 * slash); the identity comparison must not run and the capability stays
 * [AvailabilityState.Unknown] instead of being reported as unavailable.
 */
internal sealed interface ImeComponentParseResult {
    data object Invalid : ImeComponentParseResult
    data class Component(val packageName: String, val className: String) : ImeComponentParseResult
}

/**
 * Production structural-validation path for a flattened IME component record. This function
 * owns only structural validity; it never decides whether the component belongs to OpenLess.
 * Framework parsing via [ComponentName.unflattenFromString] is the first gate; a structural
 * audit then rejects records the framework still splits but that do not name a single
 * package/class pair: an empty package (e.g. `/.OpenLessImeService`), a class part that
 * carries an extra separator (e.g. `com.openless.app/foo/bar`), or a package/class part that
 * contains illegal whitespace (e.g. `com.openless.app/ `). Package and class are
 * compared exactly, case-sensitively, in [componentMatchesRegisteredIme] after validation;
 * the manifest short class fragment `.OpenLessImeService` expands to the FQCN and matches,
 * while a lowercase fragment, a case-mismatched class, another package, or an invalid record
 * does not. Kept as a single shared function so platform-semantic tests exercise this exact
 * path without duplicating the comparison logic.
 */
internal fun parseRegisteredImeComponent(flatId: String): ImeComponentParseResult {
    val component = ComponentName.unflattenFromString(flatId)
        ?: return ImeComponentParseResult.Invalid
    val packageName = component.packageName
    val className = component.className
    // Structural audit on top of the framework split: a flattened component must name one
    // non-empty package and one non-empty class segment with no embedded extra slash. The
    // framework's short-class expansion (`.<Class>`) prepends the package, so a class part
    // that still ends in a bare dot (`com.openless.app/.`) or carries an empty segment after
    // the expansion (`com.openless.app/..OpenLessImeService`) does not name a real class and
    // must be rejected before identity comparison. Records such as `/.OpenLessImeService`
    // (empty package) and `com.openless.app/foo/bar` (class part carries an additional
    // separator) parse through the framework but are not a valid package/class pair, so they
    // land in [Invalid] rather than reaching identity comparison.
    if (packageName.isEmpty() || className.isEmpty() || className.contains('/') ||
        packageName.contains(Regex("\\s")) || className.contains(Regex("\\s")) ||
        className.endsWith('.') || className.contains("..") ||
        !validPackageName(packageName) ||
        !validClassName(className, allowLeadingDot = true)
    ) {
        return ImeComponentParseResult.Invalid
    }
    return ImeComponentParseResult.Component(
        packageName = packageName,
        className = className,
    )
}

/**
 * Package-name segment audit before the identity comparison. A valid package part carries
 * only identifier characters and dots; nested-class `$` separators belong to the class name
 * only and must never appear in a package segment. Illegal punctuation (for example the
 * trailing semicolon in `com.openless.app/.OpenLessImeService;`) or any non-identifier
 * character lands in [ImeComponentParseResult.Invalid], so such a record maps to Unknown
 * instead of reaching the match predicate and being reported as an explicit non-default
 * Unavailable keyboard.
 */
private fun validPackageName(part: String): Boolean {
    if (part.isEmpty()) return false
    // A regular Android application package names at least two dot-separated segments; a
    // record carrying a single-segment package (e.g. `bad/.Keyboard`) must be rejected before
    // identity comparison instead of falling through to an explicit Unavailable verdict. The
    // framework package `android` is the documented single-segment exception and stays valid.
    // Independent class-name segments are audited separately by [validClassName] and are not
    // tightened by this package rule.
    val segments = part.split('.')
    if (segments.size < 2 && part != "android") return false
    val segment = Regex("[A-Za-z][A-Za-z0-9_]*")
    return segments.all { segment.matches(it) }
}

/**
 * Class-name segment audit, kept separate from the package audit: a class may name a
 * nested service such as `com.other.ime/.Outer$KeyboardService`, where `$` separates the
 * outer and inner class names. The manifest short-class fragment may keep its leading dot;
 * every dot segment still splits into identifier-only outer/inner pieces. Class names may
 * also carry Unicode identifier characters (for example a localized service class such as
 * `com.other.ime/.拼音服务`), so the audit accepts Unicode identifier parts while still
 * rejecting punctuation, whitespace and empty segments.
 *
 * A `$` is a legal Java identifier character inside a class fragment (anonymous and inner
 * classes use names such as `Outer$1` or `Outer$Inner`), so it may lead a dot segment after
 * the framework expands the short class fragment; a segment that consists only of `$`
 * characters still fails the audit because it names no real class.
 */
private fun validClassName(part: String, allowLeadingDot: Boolean): Boolean {
    val body = if (allowLeadingDot && part.startsWith('.')) part.substring(1) else part
    if (body.isEmpty()) return false
    // Unicode letter/number class-name segments: an external service may use a non-Latin
    // class name such as `拼音服务`; empty segments, whitespace and punctuation remain
    // rejected by the dot split and match checks below.
    // Identifier continuation characters also include Unicode combining marks (for example
    // U+0301 after `e` in `CaféService`), which are neither \p{L} nor \p{N} but are valid
    // Java identifier continuation characters; leading characters stay a letter/number/underscore.
    // A `$` belongs to the class name itself: it appears between nested classes (`Outer$Inner`),
    // at the end of a nested service fragment (`Outer$`), inside an anonymous suffix
    // (`Outer$1`) and inside a doubled-separator foreign record (`Ime$$Service`), so it is
    // accepted as an identifier continuation character rather than split into an empty nesting
    // level. The `/` separator splits package from class; the `$` character inside a class
    // segment never acts as that separator.
    // Review 6489390805 item 3: the segment audit follows Java identifier start/part
    // semantics, so a currency-symbol identifier start such as the `€` in `com.other.ime/.€Keyboard`
    // is accepted instead of being rejected as a non-letter. `$` (nested/anonymous class
    // separator), Unicode letters, digits, underscores and combining marks stay valid;
    // empty segments, whitespace and illegal punctuation remain Invalid. The `/` separator
    // splits package from class; the `$` character inside a class segment never acts as it.
    return body.split('.').all { dotSegment ->
        // Review 6485727644 item 1: a `$`-only class fragment (the framework-expanded short
        // class such as `com.other.ime/.$`) names a legal nested/anonymous inner class piece
        // and parses to Component so the foreign record reaches the explicit Unavailable
        // bucket. Empty segments, whitespace, punctuation, doubled dots and trailing dots
        // still fail the identifier match and stay Invalid; the package audit rejects `$`
        // separately.
        dotSegment.isNotEmpty() && validClassIdentifierSegment(dotSegment)
    }
}

/**
 * Single class-name segment audit against Java identifier rules: the first character must
 * be a Java identifier start (letter, underscore, `$`, or a currency symbol such as `€`),
 * and every following character must be a Java identifier part. Empty segments and illegal
 * punctuation/whitespace are rejected by the caller before this check; the package audit
 * keeps `$` out of package segments.
 */
private fun validClassIdentifierSegment(segment: String): Boolean {
    if (segment.isEmpty()) return false
    // Audit the segment by Unicode code point, not by UTF-16 Char: a supplementary identifier
    // (for example the character U+20000 in `.𠀀Keyboard`) splits into two surrogate halves,
    // and a Char-level scan would reject the pair as if it were a malformed record. Control
    // characters are rejected explicitly: a trailing U+0001 is neither whitespace nor a Java
    // identifier part, so a class record carrying it must land in Invalid instead of being
    // treated as a valid distinct component.
    val codePoints = segment.codePoints().toArray()
    if (!Character.isJavaIdentifierStart(codePoints[0])) return false
    for (index in 1 until codePoints.size) {
        val codePoint = codePoints[index]
        if (Character.isISOControl(codePoint) || !Character.isJavaIdentifierPart(codePoint)) return false
    }
    return true
}

/**
 * Equality check for an already parsed component: the registered package and exact class
 * must match; the manifest short class fragment expands to the FQCN and matches as well.
 */
internal fun componentMatchesRegisteredIme(component: ImeComponentParseResult.Component): Boolean {
    val shortClassName = IME_SERVICE_CLASS.substringAfterLast('.')
    return component.packageName == IME_SERVICE_PACKAGE &&
        (component.className == IME_SERVICE_CLASS || component.className == ".$shortClassName")
}

/**
 * Production matching predicate retained for existing callers/platform tests; delegates to
 * [parseRegisteredImeComponent] and [componentMatchesRegisteredIme] so the comparison is
 * not duplicated. A cleanly parsed foreign component parses to [Component] but does not match.
 */
internal fun matchesRegisteredImeComponent(flatId: String): Boolean =
    when (val result = parseRegisteredImeComponent(flatId)) {
        is ImeComponentParseResult.Invalid -> false
        is ImeComponentParseResult.Component -> componentMatchesRegisteredIme(result)
    }

/**
 * Default constructor used by the host when no seam substitution is needed. The
 * retained [Context] is used only for framework service lookups; it is never
 * passed into Compose state.
 */
internal open class AndroidKeyboardCapabilityPort(
    private val context: Context,
) : KeyboardCapabilityPort {

    private val inputMethodManager: InputMethodManager?
        get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    override fun queryEnabled(): AvailabilityState = runCatching {
        val manager = inputMethodManager ?: return AvailabilityState.Unknown
        val enabledIds = manager.enabledInputMethodList.orEmpty()
        enabledIds.any { info ->
            info.packageName == IME_SERVICE_PACKAGE && info.serviceName == IME_SERVICE_CLASS
        }.toAvailability()
    }.getOrDefault(AvailabilityState.Unknown)

    /**
     * Secure-settings read isolated behind an overridable seam so a contract test can inject a
     * [SecurityException] through the real [queryDefault] path; the production read itself is
     * unchanged and still runs inside the surrounding [runCatching] fallback.
     */
    internal open fun readSecureDefaultId(): String? = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD,
    )

    override fun queryDefault(): AvailabilityState = runCatching {
        val defaultId = readSecureDefaultId()
        when {
            // No stored default record: there is no evidence either way, so keep Unknown
            // rather than reporting Unavailable.
            defaultId.isNullOrBlank() -> AvailabilityState.Unknown
            else -> {
                // Parse the record through the framework first; package and class are
                // compared as a separate step afterwards. A malformed record such as
                // `com.openless.app/`, `/.OpenLessImeService` (empty package) or
                // `com.openless.app/foo/bar` (extra class-part separator) reports Unknown,
                // not Unavailable, so it is not mixed up with a different keyboard that
                // resolved cleanly. A cleanly parsed component belonging to another keyboard
                // reports Unavailable (an explicit "no") rather than Unknown: cancelling the
                // picker while another keyboard remains the default must not leave this
                // destination guessing. The manifest registers the service by its short class
                // name, so a flattened id carrying `.OpenLessImeService` expands to the full
                // class name and matches; a lowercase service fragment such as
                // `.openlessimeservice` must not be accepted.
                when (val result = parseRegisteredImeComponent(defaultId)) {
                    is ImeComponentParseResult.Invalid -> AvailabilityState.Unknown
                    is ImeComponentParseResult.Component ->
                        if (componentMatchesRegisteredIme(result)) {
                            AvailabilityState.Available
                        } else {
                            AvailabilityState.Unavailable
                        }
                }
            }
        }
    }.getOrDefault(AvailabilityState.Unknown)

    override fun queryTypingPreferences(): TypingPreferenceRecord = runCatching {
        val prefs = context.getSharedPreferences(KEYBOARD_PREFS_STORE, Context.MODE_PRIVATE)
        val preferenceKeys = listOf(
            "key_haptic_enabled",
            "cloud_pinyin_enabled",
            "public_dictionary_updates",
            "english_suggestions_enabled",
        )
        // Readability requires real stored evidence for every mirrored row: this store has
        // no documented default-value basis for a missing key, so an empty store or a store
        // missing some keys reports Unavailable instead of filling fallback booleans into a
        // readable record. Each field is classified separately: a missing key stays
        // MissingKey, a wrong-type or throwing read stays ReadFailed, and only a present
        // successfully read boolean is Readable. The boolean fields below mirror the real
        // stored values while the record is readable; whenever `readable` is false the
        // destination judges the row from the readable flag only and never treats these raw
        // booleans as a readable switch state.
        data class Field(val value: Boolean, val readability: PreferenceFieldReadability)

        fun readField(key: String): Field = when {
            !prefs.contains(key) -> Field(false, PreferenceFieldReadability.MissingKey)
            else -> runCatching { prefs.getBoolean(key, false) }
                .fold(
                    onSuccess = { stored -> Field(stored, PreferenceFieldReadability.Readable) },
                    onFailure = { Field(false, PreferenceFieldReadability.ReadFailed) },
                )
        }

        val fields = preferenceKeys.map(::readField)
        val haptic = fields[0]
        val cloudPinyin = fields[1]
        val publicDictionary = fields[2]
        val englishSuggestions = fields[3]
        TypingPreferenceRecord(
            hapticEnabled = haptic.value,
            cloudPinyinEnabled = cloudPinyin.value,
            publicDictionaryUpdates = publicDictionary.value,
            englishSuggestionsEnabled = englishSuggestions.value,
            readable = fields.all { it.readability == PreferenceFieldReadability.Readable },
            hapticReadability = haptic.readability,
            cloudPinyinReadability = cloudPinyin.readability,
            publicDictionaryReadability = publicDictionary.readability,
            englishSuggestionsReadability = englishSuggestions.readability,
        )
    }.getOrDefault(QueryTypingPreferencesFallback.record)

    override fun openSystemSettings(): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    override fun openDefaultKeyboardPicker(): Boolean = runCatching {
        // The system IME picker is opened through the InputMethodManager framework entry
        // (`showInputMethodPicker()`), never through a picker Activity intent. Showing the
        // picker reports only that the dialog opened; it does not mark OpenLess as the
        // default keyboard. The manager service lookup can itself return null; a missing
        // manager or a thrown framework call reports false so the host retains the previous
        // capability record and surfaces the retryable error.
        val manager = inputMethodManager ?: return false
        manager.showInputMethodPicker()
        true
    }.getOrDefault(false)

    override fun openKeyboardSettingsActivity(): Boolean = runCatching {
        val intent = Intent(context, OpenLessKeyboardSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.packageManager.resolveActivity(intent, 0) ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun Boolean.toAvailability(): AvailabilityState =
        if (this) AvailabilityState.Available else AvailabilityState.Unavailable
}
