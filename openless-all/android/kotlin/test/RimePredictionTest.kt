package com.openless.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    @Test fun missingPersonalPicksAreAddedAfterNativeCandidates() {
        assertEquals(
            listOf("天", "天气"),
            RimePrediction.rank(
                listOf("天"),
                "",
                listOf("天气" to 79.0),
                candidateUniverse = setOf("天", "天气"),
            ),
        )
    }

    @Test fun unrelatedPersonalPicksAreNotAddedToAnInput() {
        assertEquals(
            listOf("你"),
            RimePrediction.rank(listOf("你"), "", listOf("预报" to 79.0)),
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
        assertEquals(
            rows,
            RimePrediction.promote(rows, emptyMap(), listOf("天气图" to -1.0)),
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
        assertFalse(RimePrediction.shouldLearn("天\u0001气", "预报"))
        assertFalse(RimePrediction.shouldLearn("天气", "预\u0002报"))
        assertFalse(RimePrediction.shouldLearn("天\u0003气", "预报"))
        assertFalse(RimePrediction.shouldLearn("天气", "预\u0003报"))
        listOf('\u0000', '\u0004', '\t', '\n', '\r', '\u007f').forEach { control ->
            assertFalse(RimePrediction.shouldLearn("天${control}气", "预报"))
            assertFalse(RimePrediction.shouldLearn("天气", "预${control}报"))
        }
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

    @Test fun combinedLearningEntriesRequireExplicitStoreNamespaces() {
        StrokeUserFrequency.validateCombinedEntries(
            mapOf(
                "\u0003h\u0001王" to "1,10",
                "\u0002天气\u0001预报" to "2,20",
            ),
        )
        assertFalse(runCatching {
            StrokeUserFrequency.validateCombinedEntries(mapOf("h\u0001王" to "1,10"))
        }.isSuccess)
        assertFalse(runCatching {
            StrokeUserFrequency.validateCombinedEntries(mapOf("天气\u0001预报" to "1,10"))
        }.isSuccess)
        assertFalse(runCatching {
            StrokeUserFrequency.validateCombinedEntries(
                mapOf("\u0003${"hsp\u0001" + "a".repeat(252)}" to "1,10"),
            )
        }.isSuccess)
        assertFalse(runCatching {
            StrokeUserFrequency.validateCombinedEntries(
                mapOf("hsp\u0001王" to "1,10"),
                allowLegacy = true,
            )
        }.isSuccess)
    }

    @Test fun associationImportRejectsLegacyAndCanonicalCollisions() {
        try {
            StrokeUserFrequency.normalizeAssociationEntries(
                mapOf(
                    "ctx\u0001word" to "2,10",
                    "\u0002ctx\u0001word" to "5,7",
                ),
            )
            fail("A mixed legacy/canonical collision must reject the whole import")
        } catch (_: IllegalStateException) {
            // Expected: no learned entry may be silently discarded.
        }
    }

    @Test fun associationImportRejectsLegacyStrokeKeyCollision() {
        assertFalse(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(
                mapOf("hsp\u0001王" to "2,10"),
            )
        }.isSuccess)
    }

    @Test fun associationImportRejectsMalformedContextBeforeAddingNamespace() {
        try {
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("\u0001word" to "1,10"))
            fail("An empty association context must be rejected")
        } catch (_: IllegalStateException) {
            // Expected: the malformed key must not be shifted into the namespace.
        }
    }

    @Test fun associationImportRejectsMalformedCanonicalKeys() {
        try {
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("\u0002\u0001word" to "1,10"))
            fail("A canonical association key with an empty context must be rejected")
        } catch (_: IllegalStateException) {
            // Expected.
        }
    }
}
