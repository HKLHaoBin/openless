package com.openless.app

import android.content.Context
import kotlin.math.exp
import kotlin.math.ln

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

    fun record(context: String, candidate: String) {
        if (candidate.isBlank()) return
        OpenLessMigrationState.learn {
            val entryKey = key(context, candidate)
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
        @Suppress("UNCHECKED_CAST")
        return preferences.all as Map<String, String>
    }

    fun importAll(entries: Map<String, String>) {
        check(OpenLessMigrationState.settings {
            val normalized = normalizedEntries(entries)
            check(preferences.edit().clear().apply { normalized.forEach { (key, value) -> putString(key, value) } }.commit()) { "Stroke learning save failed" }
            cache.invalidate()
            approxSize = normalized.size
        }) { "migration_android_busy" }
    }

    /** Merges [entries] (already checked with [isValidEntry]) into this store: per entry the higher count and the later use win; past the cap the least recently used go. */
    fun mergeAll(entries: Map<String, String>) {
        check(OpenLessMigrationState.settings {
            val normalized = normalizedEntries(entries)
            val current = exportAll()
            check(preferences.edit().apply {
                normalized.forEach { (normalizedKey, value) ->
                    putString(normalizedKey, current[normalizedKey]?.let { mergeStamps(it, value) } ?: value)
                }
            }.commit()) { "Stroke learning save failed" }
            cache.invalidate()
            trimIfNeeded()
        }) { "migration_android_busy" }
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
        if (!associationStore) return entries
        return entries.entries.associate { (key, value) ->
            val normalizedKey = normalizeKey(key)
            check(isValidEntry(normalizedKey, value)) { "Invalid Stroke learning entry" }
            normalizedKey to value
        }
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
        @Volatile private var split = false

        fun strokeCodes(context: Context) = StrokeUserFrequency(context, STROKE_STORE, MAX_STROKE_ENTRIES).also { splitSharedStore(context) }

        fun associations(context: Context) = StrokeUserFrequency(context, ASSOCIATION_STORE, MAX_ASSOCIATION_ENTRIES).also { splitSharedStore(context) }

        fun trimTarget(cap: Int): Int = (cap * TRIM_TO).toInt()

        /** A "context<sep>candidate" -> "count,lastUsedMs" entry as record() writes it. */
        fun isValidEntry(key: String, value: String): Boolean {
            val separator = key.indexOf(SEPARATOR)
            return separator > 0 && separator < key.length - 1 && key.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES &&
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
            if (key.startsWith(ASSOCIATION_PREFIX)) return false
            val separator = key.indexOf(SEPARATOR)
            return separator > 0 && key.substring(0, separator).all { it in "hspnz*" }
        }

        fun isAssociationKey(key: String): Boolean =
            key.startsWith(ASSOCIATION_PREFIX) || !isStrokeCodeKey(key)

        fun exportCombined(context: Context): Map<String, String> =
            strokeCodes(context).exportAll() + associations(context).exportAll()

        fun importCombined(context: Context, entries: Map<String, String>) {
            val (codes, phrases) = entries.entries.partition { isStrokeCodeKey(it.key) }
            strokeCodes(context).importAll(codes.associate { it.toPair() })
            associations(context).importAll(phrases.associate { it.toPair() })
        }

        private fun splitSharedStore(context: Context) {
            if (split) return
            synchronized(this) {
                if (split) return
                split = true
                val app = context.applicationContext
                val marker = app.getSharedPreferences("openless_learning_layout", Context.MODE_PRIVATE)
                if (marker.getBoolean("associations_namespace_v1", false)) return
                OpenLessMigrationState.learn {
                    val stroke = app.getSharedPreferences(STROKE_STORE, Context.MODE_PRIVATE)
                    val legacyStroke = stroke.all.filter { (key, value) -> value is String && !isStrokeCodeKey(key) }
                    val moved = legacyStroke.filter { (key, value) ->
                        isValidEntry("$ASSOCIATION_PREFIX$key", value as String)
                    }
                    val droppedStroke = legacyStroke.keys - moved.keys
                    val target = app.getSharedPreferences(ASSOCIATION_STORE, Context.MODE_PRIVATE)
                    val legacy = target.all.filterKeys { !it.startsWith(ASSOCIATION_PREFIX) }
                    val validLegacy = legacy.filter { (key, value) ->
                        isValidEntry("$ASSOCIATION_PREFIX$key", value as String)
                    }
                    val droppedLegacy = legacy.keys - validLegacy.keys
                    if (moved.isNotEmpty() || droppedStroke.isNotEmpty() || validLegacy.isNotEmpty() || droppedLegacy.isNotEmpty()) {
                        check(target.edit().apply {
                            moved.forEach { (key, value) -> putString("$ASSOCIATION_PREFIX$key", value as String) }
                            validLegacy.forEach { (key, value) ->
                                putString("$ASSOCIATION_PREFIX$key", value as String)
                                remove(key)
                            }
                            droppedLegacy.forEach { remove(it) }
                        }.commit())
                        check(stroke.edit().apply {
                            (moved.keys + droppedStroke).forEach { remove(it) }
                        }.commit())
                    }
                    marker.edit().putBoolean("associations_split", true).putBoolean("associations_namespace_v1", true).apply()
                }
            }
        }
    }
}
