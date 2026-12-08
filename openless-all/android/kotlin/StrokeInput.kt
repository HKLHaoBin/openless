package com.openless.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal class StrokeDictionaryUnavailableException(cause: Throwable? = null) :
    IllegalStateException("Stroke dictionary asset unavailable", cause)

internal class StrokeCandidatePaginationException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

internal data class StrokeSearchResult(
    val candidates: List<String>,
    val dictionaryUnavailable: Boolean = false,
    val paginationUnavailable: Boolean = false,
)

internal data class StrokeCandidatePage(
    val offset: Int,
    val candidates: List<String>,
    val hasNext: Boolean,
)

internal fun parseStrokeCandidatePage(state: JSONObject): StrokeCandidatePage {
    val rawOffset = state.get("candidateOffset")
    val rawHasNext = state.get("candidateHasNext")
    val rows = state.get("candidates")
    require(rows is org.json.JSONArray) { "Invalid candidate page" }
    return parseStrokeCandidatePageFields(
        rawOffset,
        rawHasNext,
        (0 until rows.length()).map { rows.get(it) },
    )
}

/** Parses page fields without requiring Android's JSONObject runtime. */
internal fun parseStrokeCandidatePageFields(
    rawOffset: Any?,
    rawHasNext: Any?,
    rawCandidates: List<Any?>?,
): StrokeCandidatePage {
    val offset = when (rawOffset) {
        is Int -> rawOffset
        is Long -> rawOffset.toInt().also {
            require(rawOffset >= Int.MIN_VALUE.toLong() && rawOffset <= Int.MAX_VALUE.toLong())
        }
        else -> error("Invalid candidate offset type")
    }
    require(rawHasNext is Boolean) { "Invalid candidate continuation flag" }
    require(rawCandidates != null) { "Invalid candidate page" }
    val candidates = rawCandidates.map { candidate ->
        require(candidate is String && candidate.isNotEmpty()) { "Invalid candidate value" }
        candidate
    }
    return StrokeCandidatePage(offset, candidates, rawHasNext)
}

internal fun parseStrokeCandidatePageOrThrow(state: JSONObject): StrokeCandidatePage =
    try {
        parseStrokeCandidatePage(state)
    } catch (error: StrokeCandidatePaginationException) {
        throw error
    } catch (error: Throwable) {
        throw StrokeCandidatePaginationException("Malformed candidate page", error)
    }

internal fun collectStrokeCandidatePages(
    initial: StrokeCandidatePage,
    fetch: (Int) -> StrokeCandidatePage,
): List<String> {
    if (initial.offset != 0) throw StrokeCandidatePaginationException("Invalid initial candidate offset")
    val result = initial.candidates.toMutableList()
    val initialEnd = initial.offset.toLong() + initial.candidates.size.toLong()
    if (initialEnd > Int.MAX_VALUE.toLong()) {
        throw StrokeCandidatePaginationException("Initial candidate offset overflow")
    }
    if (initial.hasNext && initial.candidates.isEmpty()) {
        throw StrokeCandidatePaginationException("Empty candidate page with continuation")
    }
    var page = initial
    val requestedOffsets = mutableSetOf<Int>()
    while (page.hasNext) {
        if (page.candidates.isEmpty()) {
            throw StrokeCandidatePaginationException("Empty candidate page with continuation")
        }
        val nextOffsetLong = page.offset.toLong() + page.candidates.size.toLong()
        if (nextOffsetLong > Int.MAX_VALUE.toLong()) {
            throw StrokeCandidatePaginationException("Candidate offset overflow")
        }
        val nextOffset = nextOffsetLong.toInt()
        if (!requestedOffsets.add(nextOffset)) {
            throw StrokeCandidatePaginationException("Repeated candidate offset")
        }
        val next = fetch(nextOffset)
        // The backend must honor the exact requested offset. Accepting a gap
        // would silently drop candidates between the two pages.
        if (next.candidates.isEmpty() || next.offset != nextOffset) {
            throw StrokeCandidatePaginationException("Candidate page offset mismatch")
        }
        val nextEndLong = next.offset.toLong() + next.candidates.size.toLong()
        if (nextEndLong <= nextOffsetLong || nextEndLong > Int.MAX_VALUE.toLong()) {
            throw StrokeCandidatePaginationException("Candidate page offset stalled or overflowed")
        }
        result += next.candidates
        page = next
    }
    return result
}

internal fun parseStrokeDictionary(lines: Sequence<String>): List<Pair<String, String>> {
    var dataStarted = false
    val entries = mutableListOf<Pair<String, String>>()
    lines.forEach { sourceLine ->
        val line = sourceLine.removePrefix("\uFEFF")
        val trimmed = line.trim()
        if (!dataStarted) {
            if (trimmed == "...") dataStarted = true
            return@forEach
        }
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
        val fields = line.split('\t', limit = 2)
        require(fields.size == 2 && fields[0].isNotEmpty() && fields[1].isNotEmpty()) {
            "Malformed stroke dictionary row"
        }
        require(fields[1].all { it in "hspnz" }) { "Malformed stroke dictionary code" }
        entries += fields[0] to fields[1]
    }
    require(dataStarted && entries.isNotEmpty()) { "Stroke dictionary asset unavailable" }
    return entries
}

/** Five-stroke lookup backed by Rime's stroke schema with host-side wildcard and pick ranking. */
internal class StrokeInputRepository(context: Context) {
    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "openless-stroke-query").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    private val builtInEntries = listOf(
        "你" to "psh", "好" to "ny", "我" to "psh", "是" to "hs", "的" to "p", "不" to "h",
        "了" to "z", "在" to "sh", "人" to "p", "有" to "h", "这" to "z", "个" to "p",
        "上" to "hs", "中" to "s", "国" to "s", "大" to "h", "为" to "n", "来" to "h",
    )

    private val userFrequency by lazy { StrokeUserFrequency.strokeCodes(appContext) }
    private val associationFrequency by lazy { StrokeUserFrequency.associations(appContext) }

    private var session = ""
    private var sessionGeneration = -1L
    private val loading = Any()
    private val wildcardLoading = Any()
    private var strokeEntries: List<Pair<String, String>>? = null
    private val queryEpoch = AtomicInteger(0)

    fun preloadAsync() {
        submit { runCatching { ensureSession() } }
    }

    fun searchAsync(
        pattern: String,
        predictionContext: String,
        learningAllowed: () -> Boolean,
        callback: (StrokeSearchResult) -> Unit,
    ) {
        val epoch = queryEpoch.incrementAndGet()
        submit {
            val learningAllowedNow = runCatching { learningAllowed() }.getOrDefault(false)
            val associationEnabled = learningAllowedNow && OpenLessAndroidPreferences.strokeAssociationEnabled(appContext)
            val context = if (associationEnabled) predictionContext else ""
            val personalPicks = if (context.isNotEmpty()) associationFrequency.picksFor(context) else emptyList()
            var dictionaryUnavailable = false
            var paginationUnavailable = false
            val result = if (pattern.isEmpty()) emptyList() else runCatching {
                rankWithUserPicks(pattern, queryRime(pattern), personalPicks)
            }.getOrElse { failure ->
                if (failure is StrokeDictionaryUnavailableException) {
                    // A bounded fallback would silently omit valid wildcard matches;
                    // report the unavailable dictionary instead of pretending the result is complete.
                    dictionaryUnavailable = true
                    return@getOrElse emptyList()
                }
                if (failure is StrokeCandidatePaginationException) {
                    paginationUnavailable = true
                    return@getOrElse emptyList()
                }
                android.util.Log.w("OpenLessStroke", "rime stroke query failed: ${failure.javaClass.simpleName}")
                val fallback = if ('*' in pattern) emptyList() else fallbackCandidates(pattern)
                rankWithUserPicks(pattern, fallback, personalPicks)
            }
            main.post {
                if (epoch == queryEpoch.get()) {
                    callback(StrokeSearchResult(result, dictionaryUnavailable, paginationUnavailable))
                }
            }
        }
    }

    fun recordPick(
        pattern: String,
        candidate: String,
        wasTop: Boolean,
        learningAllowed: () -> Boolean,
        writeLock: Any? = null,
    ) {
        submit {
            val allowed = {
                runCatching { learningAllowed() }.getOrDefault(false) &&
                    OpenLessAndroidPreferences.strokeUsageEnabled(appContext)
            }
            if (allowed() && shouldRecordStrokePick(wasTop, userFrequency.score(pattern, candidate) > 0.0)) {
                userFrequency.record(pattern, candidate, allowed, writeLock)
            }
        }
    }

    fun recordAssociation(context: String, candidate: String, allowed: () -> Boolean, writeLock: Any? = null) {
        if (!RimePrediction.shouldLearn(context, candidate)) return
        submit {
            if (runCatching { allowed() }.getOrDefault(false)) {
                runCatching { associationFrequency.record(context, candidate, allowed, writeLock) }
            }
        }
    }

    fun shutdown() {
        queryEpoch.incrementAndGet()
        submit {
            if (session.isNotEmpty()) {
                runCatching { RimeTaskQueue.run { OpenLessRime.request("destroy", session) } }
            }
            session = ""
        }
        executor.shutdown()
    }

    private fun submit(task: () -> Unit) {
        runCatching { executor.execute(Runnable { task() }) }
    }

    private fun ensureSession() {
        if (session.isNotEmpty() && sessionGeneration == OpenLessRime.sessionGeneration) return
        synchronized(loading) {
            if (session.isNotEmpty() && sessionGeneration == OpenLessRime.sessionGeneration) return
            OpenLessRime.initialize(appContext)
            val created = OpenLessRime.createSession("stroke")
            session = created.first
            sessionGeneration = created.second
        }
    }

    private fun queryRime(pattern: String): List<String> {
        if ('*' in pattern) return wildcardCandidates(pattern)
        return RimeTaskQueue.run {
            ensureSession()
            queryCode(pattern)
        }
    }

    private fun wildcardCandidates(pattern: String): List<String> = synchronized(wildcardLoading) {
        val entries = allStrokeEntries()
        if (entries.isEmpty()) {
            throw IllegalStateException("Stroke dictionary asset unavailable")
        }
        // Do not sample the dictionary before ranking. The presentation limit
        // belongs to rankStrokeCandidates, otherwise a learned match that
        // appears after the first 36 dictionary rows can never be promoted.
        filterStrokeEntries(pattern, entries, Int.MAX_VALUE)
    }

    private fun queryCode(code: String): List<String> {
        OpenLessRime.request("clear", session)
        for (stroke in code) {
            if (stroke !in STROKE_KEYS) return emptyList()
            OpenLessRime.request("key", session, stroke.code.toString())
        }
        var state = OpenLessRime.request("candidates", session)
        val revision = state.optLong("revision")
        val first = parseStrokeCandidatePageOrThrow(state)
        return collectStrokeCandidatePages(first) { offset ->
            try {
                state = OpenLessRime.request("candidates", session, "$offset@$revision")
                parseStrokeCandidatePageOrThrow(state)
            } catch (error: StrokeCandidatePaginationException) {
                throw error
            } catch (error: Throwable) {
                throw StrokeCandidatePaginationException("Candidate continuation request failed", error)
            }
        }
    }

    private fun rankWithUserPicks(
        pattern: String,
        candidates: List<String>,
        personalPicks: List<Pair<String, Double>> = emptyList(),
    ): List<String> {
        val learnedPicks = (userFrequency.picksFor(pattern) + personalPicks)
            .groupBy { it.first }
            .map { (candidate, scores) -> candidate to scores.maxOf { it.second } }
        val dictionaryEntries = if (learnedPicks.isEmpty()) {
            emptyList()
        } else {
            runCatching { allStrokeEntries() }.getOrDefault(emptyList())
        }
        val entries = mergeStrokePersonalPicks(
            pattern,
            candidates.map { it to pattern },
            learnedPicks,
            dictionaryEntries,
        )
        val limit = if ('*' in pattern) Int.MAX_VALUE else MAX_CANDIDATES
        return rankStrokeCandidates(entries, pattern, learnedPicks, limit) { 0L }
    }

    private fun allStrokeEntries(): List<Pair<String, String>> = synchronized(wildcardLoading) {
        if (strokeEntries == null) {
            strokeEntries = try {
                appContext.assets.open("rime/stroke.dict.yaml").bufferedReader().useLines(::parseStrokeDictionary)
            } catch (error: Throwable) {
                throw StrokeDictionaryUnavailableException(error)
            }
        }
        strokeEntries.orEmpty().also {
            if (it.isEmpty()) throw StrokeDictionaryUnavailableException()
        }
    }

    private fun fallbackCandidates(pattern: String): List<String> =
        builtInEntries.filter { strokeCodeMatches(pattern, it.second) }.map { it.first }

    private companion object {
        const val MAX_CANDIDATES = 36
    }
}

internal fun filterStrokeEntries(
    pattern: String,
    entries: List<Pair<String, String>>,
    limit: Int,
): List<String> {
    if (limit <= 0) return emptyList()
    val merged = LinkedHashSet<String>()
    for ((character, code) in entries) {
        if (strokeCodeMatches(pattern, code)) {
            merged += character
            if (merged.size >= limit) break
        }
    }
    return merged.toList()
}

internal fun mergeStrokePersonalPicks(
    pattern: String,
    candidates: List<Pair<String, String>>,
    personalPicks: List<Pair<String, Double>>,
    dictionaryEntries: List<Pair<String, String>>,
): List<Pair<String, String>> {
    if (personalPicks.isEmpty() || dictionaryEntries.isEmpty()) return candidates
    val available = candidates.mapTo(mutableSetOf()) { it.first }
    val learned = personalPicks
        .filter { it.second > 0.0 && it.first !in available }
        .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
        .mapNotNull { pick ->
            dictionaryEntries.firstOrNull { it.first == pick.first && strokeCodeMatches(pattern, it.second) }
        }
    val uniqueLearned = learned.filter { available.add(it.first) }
    return candidates + uniqueLearned
}

private val STROKE_KEYS = listOf('h', 's', 'p', 'n', 'z')

private const val MAX_EXHAUSTIVE_WILDCARDS = 4

/** Expands wildcard `*` patterns into concrete stroke codes (exhaustive up to 4 wildcards). */
internal fun expandStrokePattern(pattern: String): List<String> {
    val wildcards = pattern.count { it == '*' }
    if (wildcards == 0) return listOf(pattern)
    val expanded = minOf(wildcards, MAX_EXHAUSTIVE_WILDCARDS)
    var combinations = 1
    repeat(expanded) { combinations *= STROKE_KEYS.size }
    return List(combinations) { combination -> concreteStrokeCode(pattern, expanded, combination) }
}

/** Builds one concrete stroke code for [combination] across the expanded wildcards. */
private fun concreteStrokeCode(pattern: String, expanded: Int, combination: Int): String {
    val code = StringBuilder(pattern.length)
    var remaining = combination
    var seen = 0
    for (stroke in pattern) {
        if (stroke != '*') {
            code.append(stroke)
            continue
        }
        if (seen < expanded) {
            var divisor = 1
            repeat(expanded - seen - 1) { divisor *= STROKE_KEYS.size }
            code.append(STROKE_KEYS[(remaining / divisor) % STROKE_KEYS.size])
            remaining %= divisor
        } else {
            code.append(STROKE_KEYS[combination % STROKE_KEYS.size])
        }
        seen++
    }
    return code.toString()
}

internal fun strokeCodeMatches(pattern: String, code: String): Boolean {
    if (pattern.length > code.length) return false
    return pattern.indices.all { index -> pattern[index] == '*' || pattern[index] == code[index] }
}

/** Ranks matching candidates by personal picks first, then remaining Rime entries up to [limit]. */
internal fun rankStrokeCandidates(
    entries: List<Pair<String, String>>,
    pattern: String,
    picks: List<Pair<String, Double>>,
    limit: Int,
    frequencyOf: (String) -> Long,
): List<String> {
    val result = LinkedHashSet<String>()
    val available = entries.mapTo(mutableSetOf()) { it.first }
    picks.filter { it.second > 0.0 && it.first in available }
        .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenByDescending { frequencyOf(it.first) })
        .forEach { if (result.size < limit) result += it.first }
    for ((char, code) in entries) {
        if (result.size >= limit) break
        if (char !in result && strokeCodeMatches(pattern, code)) result += char
    }
    return result.toList()
}

internal fun shouldRecordStrokePick(wasTop: Boolean, alreadyLearned: Boolean): Boolean = !wasTop || alreadyLearned
