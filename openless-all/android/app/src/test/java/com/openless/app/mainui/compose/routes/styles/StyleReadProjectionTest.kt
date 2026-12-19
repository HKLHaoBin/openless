package com.openless.app.mainui.compose.routes.styles

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StyleReadProjectionTest {
    private fun pack(id: String = "one", active: Boolean = false) = JSONObject()
        .put("id", id).put("name", "风格 $id").put("description", "summary")
        .put("kind", "imported").put("enabled", true).put("active", active)
        .put("prompt", "  完整\n正文 🌱  ").put("selectionPrompt", "other").put("version", "1.0")
        .put("examples", JSONArray()
            .put(JSONObject().put("title", JSONObject.NULL).put("input", "first").put("output", ""))
            .put(JSONObject().put("title", "second").put("input", "").put("output", "last")))

    private fun load(rows: Any): StyleRouteState {
        val start = reduceStyleRoute(StyleRouteState.initial(), StyleRouteIntent.Refresh)
        val generation = (start.effect as StyleRouteEffect.Load).generation
        val intent = StyleReadProjection.result(generation, runCatching { StyleReadProjection.decode(rows) })
        return reduceStyleRoute(start.state, intent).state
    }

    private fun open(row: JSONObject = pack()): StyleRouteState {
        val state = load(JSONArray().put(row))
        return reduceStyleRoute(state, StyleRouteIntent.Open("one", state.requestGeneration)).state
    }

    @Test fun typedAdmissionPreservesAuthoredFieldsAndOrderWithoutAliasing() {
        val row = pack(active = true)
        val state = open(row)
        row.put("prompt", "changed").getJSONArray("examples").getJSONObject(0).put("input", "mutated")
        val item = requireNotNull(state.detail)
        assertEquals("one", state.activeStyleId)
        assertEquals("  完整\n正文 🌱  ", item.prompt)
        assertEquals("1.0", item.version)
        val entries = requireNotNull(item.examples).entries
        assertEquals(listOf(StyleExample(null, "first", ""), StyleExample("second", "", "last")), entries)
        val values = entries.toMutableList()
        val snapshot = StyleExamples(values)
        values.clear()
        assertEquals(entries, snapshot.entries)
        assertThrows(UnsupportedOperationException::class.java) { (entries as MutableList<*>).clear() }
        val items = mutableListOf(item)
        val page = StyleRoutePage(1, items)
        items.clear()
        assertSame(item, page.items.single())
        assertFalse(state.toString().contains("正文"))
        assertFalse(item.toString().contains("正文"))
    }

    @Test fun noCoercionNoAmbiguousKeysEvenOutsideTheVisiblePrefix() {
        val invalid = StyleRouteContent.Error(StyleReadFailure.INVALID)
        for ((field, value) in listOf("id" to 1, "name" to JSONObject.NULL, "active" to "false",
            "enabled" to 1, "description" to 9, "version" to 1, "kind" to "unknown", "id" to "  ",
            "prompt" to JSONObject.NULL, "examples" to JSONObject(), "name" to "\uD800")) {
            assertEquals(field, invalid, load(JSONArray().put(pack().put(field, value))).content)
        }
        for (field in listOf("title", "input", "output")) {
            val row = pack()
            row.getJSONArray("examples").getJSONObject(0).put(field, 1)
            assertEquals(invalid, load(JSONArray().put(row)).content)
        }
        val rows = JSONArray()
        repeat(STYLE_ROUTE_MAX_ITEMS) { rows.put(pack("$it")) }
        rows.put(pack("outside", true))
        val state = load(rows)
        assertTrue((state.content as StyleRouteContent.Ready).page.hasMore)
        assertNull(state.activeStyleId)
        assertNull(reduceStyleRoute(state, StyleRouteIntent.Open("outside", 1)).state.detail)
        rows.put(pack("other", true))
        assertEquals(invalid, load(rows).content)
        rows.put(STYLE_ROUTE_MAX_ITEMS + 1, pack("0"))
        assertEquals(invalid, load(rows).content)
        val first = state.visibleItems.first()
        assertThrows(IllegalArgumentException::class.java) { StyleRoutePage(2, listOf(first, first)) }
        assertThrows(IllegalArgumentException::class.java) {
            StyleRoutePage(2, listOf(first.copy(active = true), first.copy(id = "b", active = true)))
        }
    }

    @Test fun overBudgetIsNotATransportFailureAndOnlyTheLatterCanRetry() {
        val rows = JSONArray()
        repeat(MAX_STYLE_ROWS + 1) { rows.put(JSONObject.NULL) }
        val examples = JSONArray()
        repeat(MAX_STYLE_EXAMPLES + 1) { examples.put(JSONObject.NULL) }
        val oversized = "a".repeat(MAX_STYLE_BODY + 1)
        for (input in listOf(rows, JSONArray().put(pack().put("prompt", oversized)),
            JSONArray().put(pack().put("examples", examples)),
            JSONArray().put(pack("a".repeat(MAX_STYLE_ID + 1))))) {
            val rejected = load(input)
            assertEquals(StyleRouteContent.Error(StyleReadFailure.LIMIT), rejected.content)
            assertNull(reduceStyleRoute(rejected, StyleRouteIntent.Retry).effect)
        }
        val error = StyleReadProjection.result(0, Result.failure(IllegalStateException("unavailable")))
        val failed = reduceStyleRoute(StyleRouteState.initial(), error).state
        assertEquals(StyleRouteContent.Error(StyleReadFailure.TRANSPORT), failed.content)
        assertEquals(StyleRouteEffect.Load(1), reduceStyleRoute(failed, StyleRouteIntent.Retry).effect)
        assertTrue(load(JSONArray()).content is StyleRouteContent.Empty)
    }

    @Test fun missingEmptyAndOversizedSectionsNeverFallBackToSummaryOrPartialCopy() {
        val absent = open(pack().apply { remove("prompt"); remove("examples"); remove("version") })
        assertNull(absent.detail!!.version)
        assertNull(absent.detail!!.examples)
        assertNull(absent.detail!!.prompt)
        val large = open(pack().put("prompt", "文".repeat(MAX_STYLE_COPY + 1)))
        val blank = open(pack().put("prompt", "   ").put("examples", JSONArray()))
        val examples = reduceStyleRoute(blank, StyleRouteIntent.Switch(blank.reader!!, StylePart.EXAMPLES)).state
        for (state in listOf(absent, large, blank, examples)) {
            val result = reduceStyleRoute(state, StyleRouteIntent.Copy(state.reader!!))
            assertNull(result.effect)
            assertEquals(if (state === large) StyleCopyNotice.TOO_LARGE else StyleCopyNotice.EMPTY, result.state.copyNotice)
        }
    }

    @Test fun combinedBudgetsAndExactCopyBoundaryAreIndependentOfPreview() {
        val maxBody = "a".repeat(MAX_STYLE_BODY)
        val oversizedExample = JSONObject().put("input", maxBody).put("output", "b")
        val row = pack().put("examples", JSONArray().put(oversizedExample))
        assertEquals(StyleRouteContent.Error(StyleReadFailure.LIMIT), load(JSONArray().put(row)).content)
        val rows = JSONArray()
        repeat(65) { rows.put(pack("row$it").put("prompt", maxBody)) }
        assertEquals(StyleRouteContent.Error(StyleReadFailure.LIMIT), load(rows).content)
        val exact = "字".repeat(MAX_STYLE_COPY)
        val state = open(pack().put("prompt", exact))
        val pending = reduceStyleRoute(state, StyleRouteIntent.Copy(state.reader!!))
        val result = submitStyleCopy(pending.state, pending.effect as StyleRouteEffect.Copy) { it == exact }
        assertTrue(result.submitted)
    }

    @Test fun hostWriterReceivesTheExactContentOnceAndStaleRequestsCannotReplay() {
        val state = open(pack(active = true))
        val click = StyleRouteIntent.Copy(state.reader!!)
        val pending = reduceStyleRoute(state, click)
        val request = pending.effect as StyleRouteEffect.Copy
        assertNull(reduceStyleRoute(pending.state, click).effect)
        val writes = mutableListOf<String>()
        val done = submitStyleCopy(pending.state, request, writes::add)
        val settled = reduceStyleRoute(pending.state, done).state
        assertEquals(StyleCopyNotice.SUBMITTED, settled.copyNotice)
        assertFalse(submitStyleCopy(settled, request, writes::add).submitted)
        assertNull(reduceStyleRoute(settled, click).effect)
        val examples = reduceStyleRoute(settled, StyleRouteIntent.Switch(settled.reader!!, StylePart.EXAMPLES)).state
        assertNull(examples.copyNotice)
        val next = reduceStyleRoute(examples, StyleRouteIntent.Copy(examples.reader!!))
        assertTrue(submitStyleCopy(next.state, next.effect as StyleRouteEffect.Copy, writes::add).submitted)
        assertEquals(listOf("  完整\n正文 🌱  ", "first\n\n\nsecond\n\nlast"), writes)
        assertEquals("one", next.state.activeStyleId)
    }

    @Test fun closeSwitchFilterRefreshRestoreAndFailureAllFenceLateResults() {
        val state = open()
        val reader = state.reader!!
        val pending = reduceStyleRoute(state, StyleRouteIntent.Copy(reader))
        val request = pending.effect as StyleRouteEffect.Copy
        for (intent in listOf(StyleRouteIntent.Close(reader.session), StyleRouteIntent.Refresh,
            StyleRouteIntent.SearchChanged("missing"), StyleRouteIntent.Switch(reader, StylePart.EXAMPLES),
            StyleRouteIntent.Restore("", false, "one"))) {
            val invalidated = reduceStyleRoute(pending.state, intent).state
            assertNull(invalidated.pendingCopy)
            if (intent !is StyleRouteIntent.Switch) assertNull(invalidated.detail)
            submitStyleCopy(invalidated, request) { throw AssertionError("stale write") }
            assertEquals(invalidated, reduceStyleRoute(invalidated, StyleRouteIntent.CopyFinished(request, true)).state)
        }
        val closed = reduceStyleRoute(state, StyleRouteIntent.Close(reader.session)).state
        val again = reduceStyleRoute(closed, StyleRouteIntent.Open("one", closed.requestGeneration)).state
        assertNull(reduceStyleRoute(again, StyleRouteIntent.Copy(reader)).effect)
        assertEquals(again, reduceStyleRoute(again, StyleRouteIntent.Close(reader.session)).state)
        for (failure in listOf(submitStyleCopy(pending.state, request) { false },
            submitStyleCopy(pending.state, request) { throw SecurityException() })) {
            val failed = reduceStyleRoute(pending.state, failure).state
            assertEquals(StyleCopyNotice.FAILED, failed.copyNotice)
            assertSame(state.detail, failed.detail)
            assertNull(failed.pendingCopy)
            assertTrue(reduceStyleRoute(failed, StyleRouteIntent.Copy(failed.reader!!)).effect is StyleRouteEffect.Copy)
        }
    }
}
