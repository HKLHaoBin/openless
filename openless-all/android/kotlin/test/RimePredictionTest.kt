package com.openless.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RimePredictionTest {
    @Test fun movesOnlyExistingCandidatesAndPreservesDefault() {
        val rows = listOf("抱", "爆", "報", "报", "宝")
        assertEquals(listOf("抱", "报", "爆", "報", "宝"),
            RimePrediction.promote(rows, mapOf("报" to 0, "预报" to 1)))
    }

    @Test fun contextKeepsEightWholeCodePoints() {
        assertEquals("𠀀一二三四五六七", RimePrediction.append("天气𠀀一二三四五六", "七"))
    }

    @Test fun personalPicksOutrankStaticPredictionsAfterTheNativeDefault() {
        val rows = listOf("天", "天气预报", "天气图", "天气形势")
        assertEquals(
            listOf("天", "天气图", "天气预报", "天气形势"),
            RimePrediction.promote(
                rows,
                mapOf("天气预报" to 0, "天气形势" to 1, "天气图" to 2),
                listOf("天气图" to 79.0),
            ),
        )
    }

    @Test fun personalRankingIsStableAndIgnoresCandidatesNotOnScreen() {
        val rows = listOf("天", "天气预报", "天气图", "天气形势")
        assertEquals(
            rows,
            RimePrediction.promote(rows, emptyMap(), listOf("天气" to 999.0)),
        )
        assertEquals(
            listOf("天", "天气图", "天气形势", "天气预报"),
            RimePrediction.promote(
                rows,
                emptyMap(),
                listOf("天气形势" to 79.0, "天气图" to 79.0),
            ),
        )
    }

    @Test fun personalRankingSeesCandidatesBeyondTheDisplayLimit() {
        val rows = listOf("天") + (0 until 40).map { "候选$it" }
        assertEquals(
            "候选39",
            RimePrediction.promote(rows, emptyMap(), listOf("候选39" to 79.0)).drop(1).first(),
        )
    }

    @Test fun learningDataIsBoundedAndRequiresARealContext() {
        assertTrue(RimePrediction.shouldLearn("天气", "预报"))
        assertFalse(RimePrediction.shouldLearn("", "预报"))
        assertFalse(RimePrediction.shouldLearn("天气", " "))
        assertFalse(RimePrediction.shouldLearn("天气天气天气天气天气天气天气天气天气", "预报"))
    }

    @Test fun learningDataBudgetIncludesSerializedAssociationKey() {
        assertFalse(RimePrediction.shouldLearn("😀".repeat(8), "😀".repeat(56)))
    }

    @Test fun namespacedAssociationKeysAreNotStrokeCodes() {
        assertFalse(StrokeUserFrequency.isStrokeCodeKey("\u0002h\u0001s"))
        assertTrue(StrokeUserFrequency.isAssociationKey("\u0002h\u0001s"))
        assertFalse(StrokeUserFrequency.isAssociationKey("h\u0001王"))
    }
}
