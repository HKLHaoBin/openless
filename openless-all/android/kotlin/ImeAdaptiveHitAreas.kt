package com.openless.app

/**
 * Immutable, context-scoped next-key probabilities. The scope token is owned by
 * the IME session and prevents a producer from being reused after the editor,
 * language, or keyboard layer changes.
 */
internal data class ImeNextKeyPrediction(
    val scopeToken: String,
    val probabilities: Map<String, Float>,
    val confidence: Float,
) {
    fun isUsable(): Boolean =
        scopeToken.isNotBlank() &&
            confidence.isFinite() &&
            confidence >= MIN_CONFIDENCE &&
            probabilities.isNotEmpty() &&
            probabilities.values.all { it.isFinite() && it in 0f..1f }

    companion object {
        const val MIN_CONFIDENCE = 0.18f
    }
}

/** One ordered partition entry; hit-testing checks right edges left-to-right. */
internal data class ImeHitArea(
    val keyId: String,
    val left: Float,
    val right: Float,
)

/**
 * Converts per-key probabilities into a deterministic horizontal partition.
 *
 * The key views remain at their original bounds. Only the boundary between two
 * adjacent eligible letter keys moves, and it never crosses either key center.
 * Functional keys therefore retain the existing nearest-center behavior.
 */
internal object ImeAdaptiveHitAreas {
    const val MAX_BOUNDARY_SHIFT_FRACTION = 0.28f

    fun calculate(
        row: List<ImeKeySpec>,
        centers: List<Float>,
        width: Float,
        prediction: ImeNextKeyPrediction?,
    ): List<ImeHitArea> {
        if (row.isEmpty() || row.size != centers.size || !width.isFinite() || width <= 0f) return emptyList()
        if (centers.any { !it.isFinite() } || centers.zipWithNext().any { it.first >= it.second }) return emptyList()

        val boundaries = FloatArray(row.lastIndex) { index ->
            val leftCenter = centers[index]
            val rightCenter = centers[index + 1]
            val staticBoundary = ((leftCenter + rightCenter) / 2f).coerceIn(0f, width)
            if (prediction?.isUsable() != true ||
                !isAdaptiveLetter(row[index]) ||
                !isAdaptiveLetter(row[index + 1])
            ) {
                staticBoundary
            } else {
                val leftScore = prediction.probabilities[row[index].id]?.coerceIn(0f, 1f) ?: 0f
                val rightScore = prediction.probabilities[row[index + 1].id]?.coerceIn(0f, 1f) ?: 0f
                val total = leftScore + rightScore
                if (total <= 0f) {
                    staticBoundary
                } else {
                    val ratio = (leftScore - rightScore) / total
                    val distance = rightCenter - leftCenter
                    val shift = distance * MAX_BOUNDARY_SHIFT_FRACTION * ratio
                    val epsilon = minOf(1f, distance * 0.1f)
                    (staticBoundary + shift)
                        .coerceIn(leftCenter + epsilon, rightCenter - epsilon)
                        .coerceIn(0f, width)
                }
            }
        }

        return row.indices.map { index ->
            ImeHitArea(
                keyId = row[index].id,
                left = if (index == 0) 0f else boundaries[index - 1],
                right = if (index == row.lastIndex) width else boundaries[index],
            )
        }
    }

    private fun isAdaptiveLetter(spec: ImeKeySpec): Boolean {
        val action = spec.action as? ImeKeyAction.Text ?: return false
        return spec.id.startsWith("letters_") &&
            !spec.auxiliary &&
            action.value.length == 1 &&
            action.value[0].isLetter()
    }
}

/**
 * Small local baseline model for the first adaptive-hit-area implementation.
 * It is deliberately static: no text is uploaded and no candidate ordering is
 * reused as a substitute for a per-key probability source.
 */
internal object ImeNextKeyPredictor {
    private val nextLetters = mapOf(
        'a' to "srtnlicbd",
        'b' to "erluai",
        'c' to "ohakeu",
        'd' to "eiaor",
        'e' to "rnatdls",
        'f' to "oiear",
        'g' to "eraio",
        'h' to "eaiou",
        'i' to "nstcmf",
        'j' to "uaoe",
        'k' to "eiao",
        'l' to "eiyoa",
        'm' to "eaio",
        'n' to "gtdes",
        'o' to "nrfulm",
        'p' to "lera",
        'q' to "u",
        'r' to "eaio",
        's' to "tehiac",
        't' to "heior",
        'u' to "nsrlm",
        'v' to "eioa",
        'w' to "eaio",
        'x' to "tp",
        'y' to "oe",
        'z' to "ea",
    )

    fun predict(
        context: String,
        layout: List<List<ImeKeySpec>>,
        scopeToken: String,
    ): ImeNextKeyPrediction? {
        if (scopeToken.isBlank()) return null
        val last = context.trimEnd().lastOrNull()?.lowercaseChar() ?: return null
        val order = nextLetters[last] ?: return null
        val keyIds = layout.flatten().mapNotNull { spec ->
            val action = spec.action as? ImeKeyAction.Text ?: return@mapNotNull null
            if (!spec.id.startsWith("letters_") || action.value.length != 1 || !action.value[0].isLetter()) {
                return@mapNotNull null
            }
            action.value[0].lowercaseChar() to spec.id
        }.toMap()
        val probabilities = order.mapIndexedNotNull { index, letter ->
            keyIds[letter]?.let { keyId ->
                keyId to (1f - index * 0.1f).coerceAtLeast(0.25f)
            }
        }.toMap()
        if (probabilities.isEmpty()) return null
        return ImeNextKeyPrediction(
            scopeToken = scopeToken,
            probabilities = probabilities,
            confidence = if (order.length == 1) 0.72f else 0.78f,
        )
    }
}
