package com.openless.app

internal object RimePrediction {
    private const val CONTEXT_LENGTH = 8
    private const val MAX_LEARNED_TEXT_CODE_POINTS = 64
    private const val MAX_LEARNED_ENTRY_BYTES = 256
    private const val MAX_MISSING_PERSONAL_CANDIDATES = 64

    fun append(context: String, committed: String): String {
        val text = context + committed
        val count = text.codePointCount(0, text.length)
        return text.substring(text.offsetByCodePoints(0, (count - CONTEXT_LENGTH).coerceAtLeast(0)))
    }

    fun rank(
        rows: List<String>,
        context: String,
        personalPicks: List<Pair<String, Double>> = emptyList(),
        includeMissingPersonal: Boolean = true,
        candidateUniverse: Set<String> = rows.toSet(),
    ): List<String> {
        val candidates = if (includeMissingPersonal) {
            mergePersonalPicks(rows, personalPicks, candidateUniverse)
        } else rows
        if (candidates.isEmpty()) return candidates
        val predictions = if (context.isEmpty()) emptyMap() else runCatching {
            val values = OpenLessRime.request("predict", "", context).getJSONArray("candidates")
            (0 until values.length()).associate { values.getString(it) to it }
        }.getOrDefault(emptyMap())
        return promote(candidates, predictions, personalPicks)
    }

    /** Adds learned continuations that the native candidate page did not return. */
    fun mergePersonalPicks(
        rows: List<String>,
        personalPicks: List<Pair<String, Double>>,
        candidateUniverse: Set<String> = rows.toSet(),
    ): List<String> {
        if (personalPicks.isEmpty()) return rows
        val missing = personalPicks
            .filter { it.second > 0.0 && it.first.isNotBlank() }
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
            .map { it.first }
            .filter(candidateUniverse::contains)
            .distinct()
            .filterNot(rows::contains)
            .take(MAX_MISSING_PERSONAL_CANDIDATES)
        return rows + missing
    }

    /** Keeps the native first candidate, then applies personal and static ranking to the rest. */
    fun promote(
        rows: List<String>,
        predictions: Map<String, Int>,
        personalPicks: List<Pair<String, Double>> = emptyList(),
    ): List<String> {
        if (rows.size <= 1) return rows
        val personalScores = personalPicks.filter { it.second > 0.0 }.toMap()
        val tail = rows.drop(1)
        val learned = tail.withIndex()
            .filter { it.value in personalScores }
            .sortedWith(
                compareByDescending<IndexedValue<String>> { personalScores[it.value] ?: 0.0 }
                    .thenBy { it.index },
            )
            .map { it.value }
        val learnedIndices = tail.withIndex()
            .filter { it.value in personalScores }
            .mapTo(mutableSetOf()) { it.index }
        val predicted = tail.withIndex()
            .filter { it.index !in learnedIndices && it.value in predictions }
            .sortedWith(
                compareBy<IndexedValue<String>> { predictions[it.value] ?: Int.MAX_VALUE }
                    .thenBy { it.index },
            )
            .map { it.value }
        val predictedIndices = tail.withIndex()
            .filter { it.index !in learnedIndices && it.value in predictions }
            .mapTo(mutableSetOf()) { it.index }
        val remaining = tail.withIndex()
            .filterNot { it.index in learnedIndices || it.index in predictedIndices }
            .map { it.value }
        return rows.take(1) + learned + predicted + remaining
    }

    /** Rejects oversized or empty data before it reaches the bounded local association store. */
    fun shouldLearn(context: String, committed: String): Boolean {
        if (context.isEmpty() || committed.isBlank()) return false
        if (context.any { it.code < 0x20 || it.code in 0x7f..0x9f } ||
            committed.any { it.code < 0x20 || it.code in 0x7f..0x9f }
        ) return false
        if (context.codePointCount(0, context.length) > CONTEXT_LENGTH) return false
        if (committed.codePointCount(0, committed.length) > MAX_LEARNED_TEXT_CODE_POINTS) return false
        return StrokeUserFrequency.serializedAssociationEntryBytes(context, committed) <= MAX_LEARNED_ENTRY_BYTES
    }
}
