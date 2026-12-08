package com.openless.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StrokePatternExpansionTest {
    private val keys = listOf('h', 's', 'p', 'n', 'z')

    @Test fun plainCodePassesThrough() {
        assertEquals(listOf("hspnz"), expandStrokePattern("hspnz"))
    }

    @Test fun wildcardCoverageIsExhaustiveUpToFour() {
        for (wildcards in 1..4) {
            val codes = expandStrokePattern("*".repeat(wildcards))
            var expected = 1
            repeat(wildcards) { expected *= keys.size }
            assertEquals("$wildcards wildcards", expected, codes.size)
            assertEquals("$wildcards wildcards must not repeat", codes.size, codes.toSet().size)
            assertTrue(
                "$wildcards wildcards must stay wildcards",
                codes.all { code -> code.length == wildcards && code.all { it in keys } },
            )
        }
        assertEquals(
            setOf("hhs", "hss", "hps", "hns", "hzs"),
            expandStrokePattern("h*s").toSet(),
        )
    }

    @Test fun threeWildcardsStillReachTheOnlyMatch() {
        val codes = expandStrokePattern("***phhspnpphs")
        assertEquals(125, codes.size)
        assertTrue("expansion dropped the only match for 新", "nhnphhspnpphs" in codes)
    }

    @Test fun manyWildcardsNeverPinPositionToAStroke() {
        for (wildcards in 5..8) {
            val codes = expandStrokePattern("*".repeat(wildcards))
            assertEquals("$wildcards wildcards", 625, codes.size)
            assertEquals("$wildcards wildcards must not repeat", codes.size, codes.toSet().size)
            for (position in 0 until wildcards) {
                assertEquals(
                    "position $position of $wildcards wildcards",
                    keys.toSet(),
                    codes.mapTo(mutableSetOf()) { it[position] },
                )
            }
        }
    }

    @Test fun wildcardFilteringCoversCodesBeyondTheExpansionSample() {
        val entries = listOf(
            "first" to "hhhhhhhh",
            "later" to "sshhhhhh",
            "exact" to "nhnphhspnpphs",
        )
        assertEquals(
            listOf("first", "later", "exact"),
            filterStrokeEntries("********", entries, 36),
        )
    }

    @Test fun wildcardMatchesAreCollectedBeforeThePresentationLimit() {
        val entries = (0 until 40).map { "candidate$it" to "hhhhhhhh" }
        assertEquals(40, filterStrokeEntries("********", entries, Int.MAX_VALUE).size)
        val ranked = rankStrokeCandidates(entries, "********", listOf("candidate39" to 79.0), Int.MAX_VALUE) { 0L }
        assertEquals(40, ranked.size)
        assertEquals("candidate39", ranked.first())
    }

    @Test fun wildcardResultsArePagedWithoutDroppingTheTail() {
        val entries = (0 until 40).map { "candidate$it" }
        assertEquals(entries.take(36), strokeCandidatePage(entries, 0, 36))
        assertEquals(entries.drop(36), strokeCandidatePage(entries, 1, 36))
        assertEquals(emptyList<String>(), strokeCandidatePage(entries, Int.MAX_VALUE, 36))
    }

    @Test fun nativeCandidatePagesAreCollectedUntilTheBackendSaysStop() {
        val pages = mapOf(
            2 to StrokeCandidatePage(2, listOf("c", "d"), true),
            4 to StrokeCandidatePage(4, listOf("e"), false),
        )
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            collectStrokeCandidatePages(StrokeCandidatePage(0, listOf("a", "b"), true)) { pages.getValue(it) },
        )
        assertTrue(runCatching {
            collectStrokeCandidatePages(StrokeCandidatePage(0, listOf("a", "b"), true)) {
                StrokeCandidatePage(it - 1, listOf("stalled"), true)
            }
        }.isFailure)
        assertTrue(runCatching {
            collectStrokeCandidatePages(StrokeCandidatePage(0, listOf("a", "b"), true)) {
                StrokeCandidatePage(it + 1, listOf("gap"), true)
            }
        }.isFailure)
    }

    @Test fun strokeDictionaryParserRejectsMissingOrMalformedData() {
        assertEquals(
            listOf("你" to "hsp", "好" to "ny"),
            parseStrokeDictionary(sequenceOf("---", "name: stroke", "...", "你\thsp", "好\tny")),
        )
        assertTrue(runCatching {
            parseStrokeDictionary(sequenceOf("---", "name: stroke", "...", "broken"))
        }.isFailure)
        assertTrue(runCatching {
            parseStrokeDictionary(sequenceOf("---", "name: stroke", "...", "坏\tinvalid"))
        }.isFailure)
    }

    @Test fun unavailableStrokeSearchResultIsDistinctFromAnEmptyMatch() {
        assertTrue(!StrokeSearchResult(emptyList()).dictionaryUnavailable)
        assertTrue(StrokeSearchResult(emptyList(), dictionaryUnavailable = true).dictionaryUnavailable)
        assertTrue(StrokeSearchResult(emptyList(), paginationUnavailable = true).paginationUnavailable)
    }

    @Test fun malformedCandidatePagesFailClosed() {
        val missing = org.json.JSONObject().put("candidates", org.json.JSONArray())
        assertTrue(runCatching { parseStrokeCandidatePageOrThrow(missing) }.isFailure)
        val wrongTypes = org.json.JSONObject()
            .put("candidateOffset", 0)
            .put("candidateHasNext", true)
            .put("candidates", org.json.JSONArray().put(4))
        assertTrue(runCatching { parseStrokeCandidatePageOrThrow(wrongTypes) }.isFailure)
    }

    @Test fun learnedStrokeCandidateIsRecoveredWhenNativeRowsOmitIt() {
        val merged = mergeStrokePersonalPicks(
            "hsp",
            listOf("ordinary" to "hsp"),
            listOf("learned" to 79.0),
            listOf("learned" to "hsp", "other" to "hs"),
        )
        assertEquals(listOf("ordinary", "learned"), merged.map { it.first })
    }

    @Test fun staleStrokeAssociationEpochCannotWriteAfterReset() {
        assertTrue(strokeAssociationWriteAllowed(4L, 4L, true))
        assertTrue(!strokeAssociationWriteAllowed(4L, 5L, true))
        assertTrue(!strokeAssociationWriteAllowed(4L, 4L, false))
        assertTrue(strokeAssociationWriteAllowed(4L, 4L, 2L, 2L, true))
        assertTrue(!strokeAssociationWriteAllowed(4L, 4L, 2L, 3L, true))
    }

    @Test fun staleStrokeSearchCannotRenderAfterShutdownOrModeSwitch() {
        assertTrue(strokeSearchResultAllowed(3L, 3L, true))
        assertTrue(!strokeSearchResultAllowed(3L, 4L, true))
        assertTrue(!strokeSearchResultAllowed(3L, 3L, false))
    }

    @Test fun staleStrokePickGenerationCannotWriteAfterLifecycleReset() {
        assertTrue(strokePickWriteAllowed(7L, 7L, true))
        assertTrue(!strokePickWriteAllowed(7L, 8L, true))
        assertTrue(!strokePickWriteAllowed(7L, 7L, false))
        assertTrue(strokePickWriteAllowed(7L, 7L, 2L, 2L, true))
        assertTrue(!strokePickWriteAllowed(7L, 7L, 2L, 3L, true))
    }

    @Test fun malformedAssociationImportsAreRejectedBeforeNormalization() {
        assertEquals(
            mapOf("\u0002天气\u0001预报" to "2,3"),
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("天气\u0001预报" to "2,3")),
        )
        assertTrue(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("\u0001预报" to "1,2"))
        }.isFailure)
        assertTrue(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("天气\u0001预报\u0001额外" to "1,2"))
        }.isFailure)
        assertTrue(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(mapOf("\u0002天气\u0001预报\u0001额外" to "1,2"))
        }.isFailure)
        assertTrue(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(
                mapOf("\u0002${"a".repeat(255)}\u0001字" to "1,2"),
            )
        }.isFailure)
        assertTrue(runCatching {
            StrokeUserFrequency.normalizeAssociationEntries(
                mapOf("天气\u0001预报" to "1,2", "\u0002天气\u0001预报" to "2,3"),
            )
        }.isFailure)
        listOf('\u0000', '\u0004', '\t', '\n', '\r', '\u007f').forEach { control ->
            assertTrue(runCatching {
                StrokeUserFrequency.normalizeAssociationEntries(
                    mapOf("天气${control}\u0001预报" to "1,2"),
                )
            }.isFailure)
            assertTrue(runCatching {
                StrokeUserFrequency.normalizeAssociationEntries(
                    mapOf("天气\u0001预报${control}" to "1,2"),
                )
            }.isFailure)
            assertTrue(runCatching {
                StrokeUserFrequency.normalizeAssociationEntries(
                    mapOf("\u0002天气${control}\u0001预报" to "1,2"),
                )
            }.isFailure)
        }
    }
}
