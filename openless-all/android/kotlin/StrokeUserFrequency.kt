package com.openless.app

import android.content.Context
import kotlin.math.exp
import kotlin.math.ln

internal fun retainNewestLearningEntries(
    entries: Map<String, String>,
    maxEntries: Int,
): Map<String, String> {
    require(maxEntries > 0)
    if (entries.size <= maxEntries) return entries
    return entries.entries
        .sortedWith { left, right ->
            val leftStamp = FrequencyStampCache.parseStamp(left.value)?.lastUsedMs ?: Long.MIN_VALUE
            val rightStamp = FrequencyStampCache.parseStamp(right.value)?.lastUsedMs ?: Long.MIN_VALUE
            when {
                leftStamp != rightStamp -> rightStamp.compareTo(leftStamp)
                else -> left.key.compareTo(right.key)
            }
        }
        .take(maxEntries)
        .associateTo(linkedMapOf()) { it.key to it.value }
}

/** Local-only preference store tracking per-code and per-context candidate picks. */
internal class StrokeUserFrequency private constructor(context: Context, store: String, private val maxEntries: Int) {
    private val associationStore = store == ASSOCIATION_STORE
    private val preferences = context.applicationContext.getSharedPreferences(store, Context.MODE_PRIVATE)
    private val cache = FrequencyStampCache.of(context, store) { key ->
        contextFromKey(key)
    }

    @Volatile
    private var approxSize = -1

    fun score(context: String, candidate: String, now: Long = System.currentTimeMillis()): Double {
        val stamp = cache.get(key(context, candidate)) ?: return 0.0
        val ageDays = ((now - stamp.lastUsedMs).coerceAtLeast(0L)).toDouble() / MILLIS_PER_DAY
        return ln(1.0 + stamp.count) * COUNT_WEIGHT + exp(-ageDays / RECENCY_HALF_LIFE_DAYS) * RECENCY_WEIGHT
    }

    fun picksFor(context: String, now: Long = System.currentTimeMillis()): List<Pair<String, Double>> =
        cache.keysInGroup(context).map { key ->
            val candidate = key.substring(key.indexOf(SEPARATOR) + SEPARATOR.length)
            candidate to score(context, candidate, now)
        }

    fun record(context: String, candidate: String) =
        record(context, candidate, { true }, null)

    fun record(context: String, candidate: String, allowed: () -> Boolean) =
        record(context, candidate, allowed, null)

    fun record(
        context: String,
        candidate: String,
        allowed: () -> Boolean = { true },
        writeLock: Any? = null,
    ) {
        if (candidate.isBlank()) return
        val entryKey = key(context, candidate)
        if (associationStore) {
            if (!isCanonicalAssociationKey(entryKey)) return
        } else if (!isStrokeStoreKey(entryKey)) {
            return
        }
        OpenLessMigrationState.learnIf(allowed) {
            val write = {
                val isNewEntry = !preferences.contains(entryKey)
                val count = (cache.get(entryKey)?.count ?: 0) + 1
                val now = System.currentTimeMillis()
                preferences.edit().putString(entryKey, "$count,$now").apply()
                cache.put(entryKey, FrequencyStampCache.Stamp(count, now))
                if (isNewEntry) {
                    val size = resolvedSize() + 1
                    approxSize = size
                    if (size > maxEntries) trimIfNeeded()
                }
            }
            if (writeLock == null) {
                write()
            } else {
                synchronized(writeLock) {
                    if (runCatching { allowed() }.getOrDefault(false)) write()
                }
            }
        }
    }

    fun clear() {
        check(OpenLessMigrationState.settings {
            preferences.edit().clear().apply()
            cache.invalidate()
            approxSize = 0
        }) { "migration_android_busy" }
    }

    fun size(): Int = resolvedSize()

    fun capacity(): Int = maxEntries

    fun exportAll(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        preferences.all.forEach { (key, value) ->
            check(value is String) { "Stroke learning entry is not a string" }
            result[key] = value
        }
        return result
    }

    fun importAll(entries: Map<String, String>) {
        check(OpenLessMigrationState.settings {
            val normalized = normalizedEntries(entries)
            val bounded = boundedEntries(normalized)
            check(preferences.edit().clear().apply { bounded.forEach { (key, value) -> putString(key, value) } }.commit()) { "Stroke learning save failed" }
            cache.invalidate()
            approxSize = bounded.size
        }) { "migration_android_busy" }
    }

    /** Merges [entries] (already checked with [isValidEntry]) into this store: per entry the higher count and the later use win; past the cap the least recently used go. */
    fun mergeAll(entries: Map<String, String>) {
        check(OpenLessMigrationState.settings {
            val normalized = normalizedEntries(entries)
            // Normalize the existing store as well as the incoming payload. This
            // prevents a deferred namespace migration from leaving a legacy key
            // beside its canonical twin and silently bypassing merge semantics.
            val current = normalizedEntries(exportAll())
            val merged = linkedMapOf<String, String>().apply {
                putAll(current)
                normalized.forEach { (normalizedKey, value) ->
                    this[normalizedKey] = current[normalizedKey]?.let { mergeStamps(it, value) } ?: value
                }
            }
            val bounded = boundedEntries(merged)
            check(preferences.edit().clear().apply {
                bounded.forEach { (key, value) -> putString(key, value) }
            }.commit()) { "Stroke learning save failed" }
            cache.invalidate()
            approxSize = bounded.size
        }) { "migration_android_busy" }
    }

    private fun boundedEntries(entries: Map<String, String>): Map<String, String> {
        return retainNewestLearningEntries(entries, maxEntries)
    }

    private fun key(context: String, candidate: String) =
        normalizeKey("$context$SEPARATOR$candidate")

    private fun contextFromKey(key: String): String? {
        val separator = key.indexOf(SEPARATOR)
        if (separator <= 0 || separator >= key.length - SEPARATOR.length) return null
        val start = if (associationStore && key.startsWith(ASSOCIATION_PREFIX)) ASSOCIATION_PREFIX.length else 0
        if (start >= separator) return null
        return key.substring(start, separator)
    }

    private fun normalizeKey(key: String): String =
        if (associationStore && !key.startsWith(ASSOCIATION_PREFIX)) "$ASSOCIATION_PREFIX$key" else key

    private fun normalizedEntries(entries: Map<String, String>): Map<String, String> {
        if (!associationStore) {
            entries.forEach { (key, value) ->
                check(isValidStrokeStoreEntry(key, value)) { "Invalid stroke learning entry" }
            }
            return entries
        }
        return normalizeAssociationEntries(entries)
    }

    private fun resolvedSize(): Int {
        val cached = approxSize
        if (cached >= 0) return cached
        val size = preferences.all.size
        approxSize = size
        return size
    }

    private fun trimIfNeeded() {
        val all = preferences.all
        approxSize = all.size
        if (all.size <= maxEntries) return
        val removeCount = all.size - trimTarget(maxEntries)
        val oldest = all.entries
            .sortedBy { it.value.toString().substringAfterLast(',').toLongOrNull() ?: 0L }
            .take(removeCount)
        preferences.edit().apply {
            oldest.forEach { remove(it.key) }
        }.apply()
        approxSize = all.size - oldest.size
    }

    companion object {
        private const val STROKE_STORE = "openless_stroke_frequency"
        private const val ASSOCIATION_STORE = "openless_association_frequency"
        private const val STROKE_PREFIX = "\u0003"
        private const val ASSOCIATION_PREFIX = "\u0002"
        private const val SEPARATOR = "\u0001"
        private const val MAX_ENTRY_BYTES = 256
        private const val MAX_STROKE_ENTRIES = 5000
        private const val MAX_ASSOCIATION_ENTRIES = 10_000
        private const val TRIM_TO = 0.9
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val RECENCY_HALF_LIFE_DAYS = 30.0
        private const val COUNT_WEIGHT = 80.0
        private const val RECENCY_WEIGHT = 24.0
        fun strokeCodes(context: Context): StrokeUserFrequency {
            splitSharedStore(context)
            return StrokeUserFrequency(context, STROKE_STORE, MAX_STROKE_ENTRIES)
        }

        fun associations(context: Context): StrokeUserFrequency {
            splitSharedStore(context)
            return StrokeUserFrequency(context, ASSOCIATION_STORE, MAX_ASSOCIATION_ENTRIES)
        }

        fun trimTarget(cap: Int): Int = (cap * TRIM_TO).toInt()

        /** A "context<sep>candidate" -> "count,lastUsedMs" entry as record() writes it. */
        fun isValidEntry(key: String, value: String): Boolean {
            val separator = key.indexOf(SEPARATOR)
            val context = key.substringBefore(SEPARATOR)
            val candidate = key.substringAfter(SEPARATOR, missingDelimiterValue = "")
            return separator > 0 && separator < key.length - 1 &&
                !context.any { it.code < 0x20 || it.code in 0x7f..0x9f } &&
                !candidate.any { it.code < 0x20 || it.code in 0x7f..0x9f } &&
                key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
                FrequencyStampCache.parseStamp(value)?.let { it.count > 0 && it.lastUsedMs >= 0 } == true
        }

        internal fun isValidAssociationImportEntry(key: String, value: String): Boolean =
            if (key.startsWith(ASSOCIATION_PREFIX)) isValidAssociationEntry(key, value)
            else isValidLegacyAssociationEntry(key, value) && !isStrokeCodeKey(key)

        internal fun normalizeAssociationEntries(entries: Map<String, String>): Map<String, String> {
            val normalized = linkedMapOf<String, String>()
            entries.forEach { (key, value) ->
                val normalizedKey = if (key.startsWith(ASSOCIATION_PREFIX)) {
                    check(isValidAssociationImportEntry(key, value)) { "Invalid Stroke learning entry" }
                    key
                } else {
                    check(isValidAssociationImportEntry(key, value)) { "Invalid Stroke learning entry" }
                    "$ASSOCIATION_PREFIX$key"
                }
                check(normalized.put(normalizedKey, value) == null) {
                    "Duplicate Stroke learning entry after namespace normalization"
                }
            }
            return normalized
        }

        /** Validates both namespaced association entries and stroke-code entries before any store is changed. */
        internal fun validateCombinedEntries(entries: Map<String, String>, allowLegacy: Boolean = false) {
            normalizeCombinedEntries(entries, allowLegacy)
        }

        internal fun isValidStrokeStoreEntry(key: String, value: String): Boolean =
            isStrokeCodeKey(key) && isValidEntry(key, value)

        private fun isValidNamespacedStrokeEntry(key: String, value: String): Boolean =
            key.startsWith(STROKE_PREFIX) &&
                key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
                isValidStrokeStoreEntry(key.removePrefix(STROKE_PREFIX), value)

        private fun isStrokeStoreKey(key: String): Boolean =
            isStrokeCodeKey(key) && key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES

        private fun isValidLegacyAssociationEntry(key: String, value: String): Boolean =
            isValidAssociationPayload(key) &&
                key.toByteArray(Charsets.UTF_8).size + ASSOCIATION_PREFIX.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
                FrequencyStampCache.parseStamp(value)?.let { it.count > 0 && it.lastUsedMs >= 0 } == true

        private fun isValidAssociationPayload(payload: String): Boolean {
            val separator = payload.indexOf(SEPARATOR)
            val context = payload.substringBefore(SEPARATOR)
            val candidate = payload.substringAfter(SEPARATOR, missingDelimiterValue = "")
            return separator > 0 && separator < payload.length - 1 &&
                separator == payload.lastIndexOf(SEPARATOR) &&
                !context.any { it.code < 0x20 || it.code in 0x7f..0x9f } &&
                !candidate.any { it.code < 0x20 || it.code in 0x7f..0x9f } &&
                payload.indexOf(ASSOCIATION_PREFIX) < 0 &&
                payload.indexOf(STROKE_PREFIX) < 0
        }

        private fun isCanonicalAssociationKey(key: String): Boolean =
            key.startsWith(ASSOCIATION_PREFIX) &&
                key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
                isValidAssociationPayload(key.substring(ASSOCIATION_PREFIX.length))

        private fun isValidAssociationEntry(key: String, value: String): Boolean {
            return isCanonicalAssociationKey(key) &&
                key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
                FrequencyStampCache.parseStamp(value)?.let { it.count > 0 && it.lastUsedMs >= 0 } == true
        }

        fun serializedAssociationEntryBytes(context: String, candidate: String): Int =
            "$ASSOCIATION_PREFIX$context$SEPARATOR$candidate".toByteArray(Charsets.UTF_8).size

        fun mergeStamps(a: String, b: String): String {
            val first = checkNotNull(FrequencyStampCache.parseStamp(a))
            val second = checkNotNull(FrequencyStampCache.parseStamp(b))
            return "${maxOf(first.count, second.count)},${maxOf(first.lastUsedMs, second.lastUsedMs)}"
        }

        fun isStrokeCodeKey(key: String): Boolean {
            val separator = key.indexOf(SEPARATOR)
            return separator > 0 && separator < key.length - 1 &&
                separator == key.lastIndexOf(SEPARATOR) &&
                key.substring(0, separator).all { it in "hspnz*" }
        }

        fun isAssociationKey(key: String): Boolean = key.startsWith(ASSOCIATION_PREFIX)

        fun exportCombined(context: Context): Map<String, String> {
            // Read the raw stores directly. splitSharedStore() intentionally defers
            // while a migration lease is held, so the canonical association store
            // may still contain legacy keys during captureLocked().
            val stroke = linkedMapOf<String, String>()
            val associations = linkedMapOf<String, String>()
            fun mergeAssociation(key: String, value: String) {
                val canonical = if (key.startsWith(ASSOCIATION_PREFIX)) {
                    check(isValidAssociationEntry(key, value)) { "Invalid association learning entry" }
                    key
                } else {
                    check(isValidLegacyAssociationEntry(key, value)) { "Invalid association learning entry" }
                    "$ASSOCIATION_PREFIX$key"
                }
                associations[canonical] = associations[canonical]?.let { mergeStamps(it, value) } ?: value
            }
            fun readValue(value: Any?): String = value as? String
                ?: error("Stroke learning entry is not a string")
            context.applicationContext
                .getSharedPreferences(STROKE_STORE, Context.MODE_PRIVATE).all
                .forEach { (key, rawValue) ->
                    val value = readValue(rawValue)
                    when {
                        key.startsWith(ASSOCIATION_PREFIX) -> mergeAssociation(key, value)
                        key.startsWith(STROKE_PREFIX) -> {
                            check(isValidNamespacedStrokeEntry(key, value)) { "Invalid stroke learning entry" }
                            val rawKey = key.removePrefix(STROKE_PREFIX)
                            check(stroke.put(key, value) == null) { "Duplicate stroke learning entry" }
                            check(rawKey.isNotEmpty()) { "Invalid stroke learning entry" }
                        }
                        isValidStrokeStoreEntry(key, value) -> {
                            val namespacedKey = "$STROKE_PREFIX$key"
                            check(stroke.put(namespacedKey, value) == null) { "Duplicate stroke learning entry" }
                        }
                        isValidLegacyAssociationEntry(key, value) -> mergeAssociation(key, value)
                        else -> error("Invalid stroke learning entry")
                    }
                }
            context.applicationContext
                .getSharedPreferences(ASSOCIATION_STORE, Context.MODE_PRIVATE).all
                .forEach { (key, rawValue) -> mergeAssociation(key, readValue(rawValue)) }
            val boundedStroke = retainNewestLearningEntries(stroke, MAX_STROKE_ENTRIES)
            val boundedAssociations = retainNewestLearningEntries(associations, MAX_ASSOCIATION_ENTRIES)
            return linkedMapOf<String, String>().apply {
                putAll(boundedStroke)
                putAll(boundedAssociations)
            }
        }

        /** Returns keyboard-file sections from the same migration-aware snapshot. */
        fun exportKeyboardSections(context: Context): Pair<Map<String, String>, Map<String, String>> {
            val stroke = linkedMapOf<String, String>()
            val associations = linkedMapOf<String, String>()
            exportCombined(context).forEach { (key, value) ->
                when {
                    key.startsWith(STROKE_PREFIX) -> {
                        check(stroke.put(key.removePrefix(STROKE_PREFIX), value) == null) {
                            "Duplicate stroke learning entry"
                        }
                    }
                    key.startsWith(ASSOCIATION_PREFIX) -> {
                        check(associations.put(key, value) == null) {
                            "Duplicate association learning entry"
                        }
                    }
                    else -> error("Invalid combined learning entry")
                }
            }
            return stroke to associations
        }

        fun importCombined(context: Context, entries: Map<String, String>, allowLegacy: Boolean = true) {
            val normalized = normalizeCombinedEntries(entries, allowLegacy)
            strokeCodes(context).importAll(normalized.first)
            associations(context).importAll(normalized.second)
        }

        private fun normalizeCombinedEntries(
            entries: Map<String, String>,
            allowLegacy: Boolean,
        ): Pair<Map<String, String>, Map<String, String>> {
            val codes = linkedMapOf<String, String>()
            val phrases = linkedMapOf<String, String>()
            entries.forEach { (key, value) ->
                when {
                    key.startsWith(STROKE_PREFIX) -> {
                        val rawKey = key.removePrefix(STROKE_PREFIX)
                        check(isValidNamespacedStrokeEntry(key, value)) { "Invalid namespaced stroke entry" }
                        check(codes.put(rawKey, value) == null) { "Duplicate namespaced stroke entry" }
                    }
                    key.startsWith(ASSOCIATION_PREFIX) -> {
                        check(isValidAssociationEntry(key, value)) { "Invalid canonical association entry" }
                        check(phrases.put(key, value) == null) { "Duplicate canonical association entry" }
                    }
                    allowLegacy && isValidStrokeStoreEntry(key, value) && isValidLegacyAssociationEntry(key, value) -> {
                        error("Ambiguous legacy learning entry")
                    }
                    allowLegacy && isValidStrokeStoreEntry(key, value) -> {
                        check(codes.put(key, value) == null) { "Duplicate stroke entry" }
                    }
                    allowLegacy && isValidLegacyAssociationEntry(key, value) -> {
                        val canonical = "$ASSOCIATION_PREFIX$key"
                        check(phrases.put(canonical, value) == null) {
                            "Duplicate association entry after namespace normalization"
                        }
                    }
                    else -> error("Unnamespaced or malformed combined learning entry")
                }
            }
            return codes to phrases
        }

        private fun splitSharedStore(context: Context) {
            synchronized(this) {
                val app = context.applicationContext
                val marker = app.getSharedPreferences("openless_learning_layout", Context.MODE_PRIVATE)
                if (marker.getBoolean("associations_namespace_v1", false)) return
                OpenLessMigrationState.learn {
                    if (marker.getBoolean("associations_namespace_v1", false)) return@learn
                    val stroke = app.getSharedPreferences(STROKE_STORE, Context.MODE_PRIVATE)
                    val sourceEntries = stroke.all
                    val validStroke = linkedMapOf<String, String>()
                    val moved = linkedMapOf<String, String>()
                    val movedCanonical = linkedMapOf<String, String>()
                    sourceEntries.forEach { (key, value) ->
                        when {
                            value !is String -> Unit
                            isValidStrokeStoreEntry(key, value) -> validStroke[key] = value
                            key.startsWith(ASSOCIATION_PREFIX) && isValidAssociationEntry(key, value) -> movedCanonical[key] = value
                            isValidLegacyAssociationEntry(key, value) && !isStrokeCodeKey(key) -> moved[key] = value
                            else -> Unit
                        }
                    }

                    val target = app.getSharedPreferences(ASSOCIATION_STORE, Context.MODE_PRIVATE)
                    val targetEntries = target.all
                    val validCanonical = linkedMapOf<String, String>()
                    val validLegacy = linkedMapOf<String, String>()
                    val droppedLegacy = linkedSetOf<String>()
                    targetEntries.forEach { (key, value) ->
                        if (value !is String) {
                            droppedLegacy += key
                        } else if (key.startsWith(ASSOCIATION_PREFIX)) {
                            if (isValidAssociationEntry(key, value)) validCanonical[key] = value
                            else droppedLegacy += key
                        } else if (isValidLegacyAssociationEntry(key, value)) {
                            validLegacy[key] = value
                        } else {
                            droppedLegacy += key
                        }
                    }

                    val migrated = linkedMapOf<String, String>()
                    fun mergeMigrated(key: String, value: String) {
                        val previous = migrated[key] ?: validCanonical[key]
                        migrated[key] = if (previous == null) value else mergeStamps(previous, value)
                    }
                    moved.forEach { (key, value) ->
                        mergeMigrated("$ASSOCIATION_PREFIX$key", value)
                    }
                    movedCanonical.forEach { (key, value) ->
                        mergeMigrated(key, value)
                    }
                    validLegacy.forEach { (key, value) ->
                        mergeMigrated("$ASSOCIATION_PREFIX$key", value)
                    }

                    val canonicalTarget = linkedMapOf<String, String>().apply {
                        putAll(validCanonical)
                        migrated.forEach { (key, value) -> put(key, value) }
                    }
                    val boundedTarget = retainNewestLearningEntries(canonicalTarget, MAX_ASSOCIATION_ENTRIES)
                    val targetChanged = targetEntries.size != boundedTarget.size ||
                        targetEntries.any { (key, value) -> boundedTarget[key] != value }
                    val boundedStroke = retainNewestLearningEntries(validStroke, MAX_STROKE_ENTRIES)
                    val strokeChanged = sourceEntries.size != boundedStroke.size ||
                        sourceEntries.any { (key, value) -> boundedStroke[key] != value }
                    if (targetChanged || strokeChanged || validLegacy.isNotEmpty() || droppedLegacy.isNotEmpty()) {
                        check(target.edit().clear().apply {
                            boundedTarget.forEach { (key, value) -> putString(key, value) }
                        }.commit())
                        check(stroke.edit().clear().apply {
                            boundedStroke.forEach { (key, value) -> putString(key, value) }
                        }.commit())
                    }
                    marker.edit().putBoolean("associations_split", true)
                        .putBoolean("associations_namespace_v1", true).apply()
                }
            }
        }
    }
}
