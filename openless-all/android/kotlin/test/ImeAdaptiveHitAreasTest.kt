package com.openless.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeAdaptiveHitAreasTest {
    private val row = ImeKeyboardLayouts.rows(
        ImeKeyboardLayer.LETTERS,
        ImeTypingLanguage.ENGLISH,
        ImeLetterCase.LOWER,
        "Return",
    ).first()
    private val centers = row.indices.map { 10f + it * 10f }

    @Test
    fun emptyLowConfidenceAndInvalidPredictionsUseStaticBoundaries() {
        val static = ImeAdaptiveHitAreas.calculate(row, centers, 100f, null)
        val empty = ImeAdaptiveHitAreas.calculate(
            row,
            centers,
            100f,
            ImeNextKeyPrediction("scope", emptyMap(), 1f),
        )
        val low = ImeAdaptiveHitAreas.calculate(
            row,
            centers,
            100f,
            ImeNextKeyPrediction("scope", mapOf(row[1].id to 1f), 0.01f),
        )
        val invalid = ImeAdaptiveHitAreas.calculate(
            row,
            centers,
            100f,
            ImeNextKeyPrediction("scope", mapOf(row[1].id to Float.NaN), 1f),
        )
        assertEquals(static, empty)
        assertEquals(static, low)
        assertEquals(static, invalid)
    }

    @Test
    fun highProbabilityLetterExpandsAgainstAdjacentLetters() {
        val static = ImeAdaptiveHitAreas.calculate(row, centers, 100f, null)
        val adaptive = ImeAdaptiveHitAreas.calculate(
            row,
            centers,
            100f,
            ImeNextKeyPrediction("scope", mapOf(row[1].id to 1f), 1f),
        )
        assertTrue(adaptive[0].right < static[0].right)
        assertTrue(adaptive[1].right > static[1].right)
        assertNotEquals(static[0].right, adaptive[0].right)
    }

    @Test
    fun intervalsAreOrderedDisjointAndKeepEveryCenterReachable() {
        val prediction = ImeNextKeyPrediction(
            "scope",
            row.mapIndexed { index, key -> key.id to if (index % 2 == 0) 1f else 0.1f }.toMap(),
            1f,
        )
        val areas = ImeAdaptiveHitAreas.calculate(row, centers, 100f, prediction)
        assertEquals(0f, areas.first().left, 0f)
        assertEquals(100f, areas.last().right, 0f)
        areas.zipWithNext().forEach { (left, right) ->
            assertTrue(left.right <= right.left)
        }
        areas.forEachIndexed { index, area ->
            assertTrue(centers[index] >= area.left)
            assertTrue(centers[index] <= area.right)
        }
    }

    @Test
    fun functionalKeyBoundariesRemainStatic() {
        val thirdRow = ImeKeyboardLayouts.rows(
            ImeKeyboardLayer.LETTERS,
            ImeTypingLanguage.ENGLISH,
            ImeLetterCase.LOWER,
            "Return",
        ).last()
        val thirdCenters = thirdRow.indices.map { 10f + it * 10f }
        val static = ImeAdaptiveHitAreas.calculate(thirdRow, thirdCenters, 100f, null)
        val adaptive = ImeAdaptiveHitAreas.calculate(
            thirdRow,
            thirdCenters,
            100f,
            ImeNextKeyPrediction(
                "scope",
                thirdRow.filter { it.id.startsWith("letters_") }.associate { it.id to 1f },
                1f,
            ),
        )
        assertEquals(static[0].right, adaptive[0].right, 0f)
        assertEquals(static.last().left, adaptive.last().left, 0f)
        assertFalse(thirdRow.first().id.startsWith("letters_"))
    }

    @Test
    fun predictorUsesStablePhysicalIdsAcrossShift() {
        val lower = ImeKeyboardLayouts.rows(
            ImeKeyboardLayer.LETTERS,
            ImeTypingLanguage.ENGLISH,
            ImeLetterCase.LOWER,
            "Return",
        )
        val shifted = ImeKeyboardLayouts.rows(
            ImeKeyboardLayer.LETTERS,
            ImeTypingLanguage.ENGLISH,
            ImeLetterCase.SHIFT,
            "Return",
        )
        val lowerPrediction = ImeNextKeyPredictor.predict("q", lower, "lower")
        val shiftedPrediction = ImeNextKeyPredictor.predict("q", shifted, "shifted")
        assertTrue(lowerPrediction != null)
        assertTrue(shiftedPrediction != null)
        assertTrue(shiftedPrediction!!.probabilities.containsKey("letters_r1_c7"))
        assertEquals(lowerPrediction!!.probabilities.keys, shiftedPrediction.probabilities.keys)
        assertFalse(ImeNextKeyPredictor.predict("1", lower, "numeric") != null)
    }
}
