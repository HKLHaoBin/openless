package com.openless.app.mainui.compose.routes.styles

import androidx.compose.runtime.Immutable
import java.util.Collections
import org.json.JSONArray
import org.json.JSONObject

// Presentation budgets in UTF-16 units. The archive allows 64 KiB each for prompt
// and examples; locally authored packs need not have passed through an archive.
internal const val MAX_STYLE_ROWS = 1024
internal const val MAX_STYLE_ID = 512
internal const val MAX_STYLE_NAME = 512
internal const val MAX_STYLE_DESCRIPTION = 8192
internal const val MAX_STYLE_VERSION = 128
internal const val MAX_STYLE_BODY = 128 * 1024
internal const val MAX_STYLE_EXAMPLES = 1024
internal const val MAX_STYLE_COPY = 64 * 1024
private const val MAX_SNAPSHOT_TEXT = 8 * 1024 * 1024
private const val MAX_SNAPSHOT_EXAMPLES = 8192

@Immutable
data class StyleExample(val title: String?, val input: String, val output: String) {
    init {
        require((title?.length ?: 0) <= MAX_STYLE_BODY)
        require(input.length <= MAX_STYLE_BODY && output.length <= MAX_STYLE_BODY)
        require(input.isNotBlank() || output.isNotBlank())
    }

    override fun toString() = "StyleExample(redacted)"
}

@Immutable
class StyleExamples(values: List<StyleExample>) {
    val entries: List<StyleExample>

    init {
        require(values.size <= MAX_STYLE_EXAMPLES)
        entries = Collections.unmodifiableList(ArrayList(values))
        require(entries.sumOf { (it.title?.length ?: 0) + it.input.length + it.output.length } <= MAX_STYLE_BODY)
    }

    override fun equals(other: Any?) = other is StyleExamples && entries == other.entries
    override fun hashCode() = entries.hashCode()
}

enum class StyleReadFailure { MISSING, INVALID, LIMIT, UNAVAILABLE, TRANSPORT }

private class Rejected(val reason: StyleReadFailure) : Exception()

/** Executed by NativeCommandQueue, not composition or the Activity result callback. */
internal object StyleReadProjection {
    fun decode(value: Any): StyleRoutePage = try {
        read(value)
    } catch (failure: Rejected) {
        throw failure
    } catch (_: Exception) {
        // Android JSONException is checked. Never expose a field or native error string.
        throw Rejected(StyleReadFailure.INVALID)
    }

    fun result(generation: Long, result: Result<StyleRoutePage>): StyleRouteIntent = result.fold(
        onSuccess = { StyleRouteIntent.LoadSucceeded(generation, it) },
        onFailure = {
            StyleRouteIntent.LoadFailed(generation, (it as? Rejected)?.reason ?: StyleReadFailure.TRANSPORT)
        },
    )

    private fun read(value: Any): StyleRoutePage {
        if (value === JSONObject.NULL) throw Rejected(StyleReadFailure.MISSING)
        val rows = value as? JSONArray ?: invalid()
        limit(rows.length() <= MAX_STYLE_ROWS)
        val ids = HashSet<String>()
        val items = ArrayList<StyleRouteItem>()
        var activeSeen = false
        val budget = Budget()
        // Check the suffix too: a hidden duplicate or second active invalidates the snapshot.
        for (index in 0 until rows.length()) {
            val row = rows.opt(index) as? JSONObject ?: invalid()
            val id = budget.text(row, "id", MAX_STYLE_ID)
            require(id.isNotBlank() && ids.add(id))
            val active = row.required("active") as? Boolean ?: invalid()
            require(!active || !activeSeen)
            activeSeen = activeSeen || active
            val item = StyleRouteItem(
                id = id,
                name = budget.text(row, "name", MAX_STYLE_NAME),
                description = budget.text(row, "description", MAX_STYLE_DESCRIPTION),
                enabled = row.required("enabled") as? Boolean ?: invalid(),
                removable = when (budget.text(row, "kind", 16)) {
                    "builtin" -> false
                    "imported" -> true
                    else -> invalid()
                },
                active = active,
                version = if (row.has("version")) budget.text(row, "version", MAX_STYLE_VERSION) else null,
                prompt = if (row.has("prompt")) budget.text(row, "prompt", MAX_STYLE_BODY) else null,
                examples = if (row.has("examples")) budget.examples(row.required("examples")) else null,
            )
            if (index < STYLE_ROUTE_MAX_ITEMS) items.add(item)
        }
        return StyleRoutePage(rows.length(), items)
    }

    private fun JSONObject.required(key: String): Any {
        if (!has(key)) throw Rejected(StyleReadFailure.MISSING)
        return opt(key) ?: invalid()
    }

    private fun invalid(): Nothing = throw Rejected(StyleReadFailure.INVALID)

    private fun limit(allowed: Boolean) {
        if (!allowed) throw Rejected(StyleReadFailure.LIMIT)
    }

    private class Budget {
        var remaining = MAX_SNAPSHOT_TEXT
        var exampleCount = 0

        fun text(row: JSONObject, key: String, max: Int): String {
            val value = row.required(key) as? String ?: invalid()
            limit(value.length <= max && value.length <= remaining)
            remaining -= value.length
            // Never admit a broken surrogate or silently replace it during transfer.
            var index = 0
            while (index < value.length) {
                val c = value[index++]
                if (c.isHighSurrogate()) require(index < value.length && value[index++].isLowSurrogate())
                else require(!c.isLowSurrogate())
            }
            return value
        }

        fun examples(value: Any): StyleExamples {
            val rows = value as? JSONArray ?: invalid()
            limit(rows.length() <= MAX_STYLE_EXAMPLES)
            exampleCount += rows.length()
            limit(exampleCount <= MAX_SNAPSHOT_EXAMPLES)
            val start = remaining
            return StyleExamples(List(rows.length()) { index ->
                val row = rows.opt(index) as? JSONObject ?: invalid()
                val title = if (row.isNull("title")) null else text(row, "title", MAX_STYLE_BODY)
                val input = text(row, "input", MAX_STYLE_BODY)
                val output = text(row, "output", MAX_STYLE_BODY)
                limit(start - remaining <= MAX_STYLE_BODY)
                StyleExample(title, input, output)
            })
        }
    }
}
