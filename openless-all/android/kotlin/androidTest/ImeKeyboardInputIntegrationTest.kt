package com.openless.app

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Real bundled Rime + native actor + EditableInputConnection, not a dictionary mock. */
@RunWith(AndroidJUnit4::class)
class ImeKeyboardInputIntegrationTest {
    @Test fun allLocalKeyboardsDecodeChooseCommitAndSwitchWithoutExperimentConsent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("ime-keyboard-input-test", 0)
        prefs.edit().clear().commit()
        val owner = ImeWriterOwner()
        lateinit var edit: EditText
        lateinit var port: AndroidImeLivePort
        instrumentation.runOnMainSync {
            edit = EditText(context).apply { inputType = InputType.TYPE_CLASS_TEXT; setText(""); setSelection(0) }
            port = AndroidImeLivePort(requireNotNull(edit.onCreateInputConnection(EditorInfo())), "8513", { true }, { true })
            assertNotNull(port.readNow())
        }
        var expected = ""
        try {
            // Return to each engine after unrelated layouts, including handwriting/T9.
            for (id in listOf("pinyin26", "pinyin9", "wubi", "double", "handwriting", "english", "stroke", "double", "pinyin26", "handwriting", "pinyin9", "wubi")) {
                assertFalse(owner.blocked)
                if (id == "stroke") {
                    val repository = StrokeInputRepository(context)
                    try {
                        val result = LinkedBlockingQueue<List<String>>()
                        repository.searchAsync("h", "") { result.offer(it) }
                        val candidates = requireNotNull(result.poll(30, TimeUnit.SECONDS))
                        assertTrue(candidates.toString(), "一" in candidates)
                        instrumentation.runOnMainSync { edit.onCreateInputConnection(EditorInfo())!!.commitText("一", 1) }
                        expected += "一"
                    } finally { repository.shutdown() }
                } else {
                    ImeKeyboardModeConfig.activate(prefs, id)
                    assertFalse(prefs.getBoolean("ime_actor_enabled", false))
                    assertFalse(prefs.getBoolean("ime_actor_learning", false))
                    val config = ImeKeyboardModeConfig.sessionConfig(prefs)
                    val decoder = ImeLiveRimeDecoder(context, id != "english", config.optString("scheme", "full"))
                    val views = LinkedBlockingQueue<Pair<String, List<ImeLiveRow>>>()
                    val model = ImeLiveSession(OpenLessNative::nativeImeActorLiveCall, port, decoder,
                        { raw, rows, _ -> views.offer(raw to rows) }, {}, english = id == "english", proConfig = config.toString(), writerOwner = owner)
                    fun await(predicate: (Pair<String, List<ImeLiveRow>>) -> Boolean): Pair<String, List<ImeLiveRow>> {
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40)
                        var last: Pair<String, List<ImeLiveRow>>? = null
                        while (System.nanoTime() < deadline) {
                            val next = views.poll(100, TimeUnit.MILLISECONDS) ?: continue
                            last = next
                            if (predicate(next)) return next
                        }
                        error("$id candidate timeout: $last; blocked=${model.blocked}")
                    }
                    try {
                        model.start(JSONObject().put("dataset", "11").put("replica", "auto")
                            .put("asset_dir", File(context.filesDir, "ime-native-assets-v1").absolutePath).toString()) { OpenLessRime.prepareNativeLexicon(context) }
                        await { it.first.isEmpty() }
                        val word = when (id) { "wubi" -> "你"; "handwriting" -> "一"; "english" -> "hello"; else -> "你好" }
                        if (id == "handwriting") model.recognizeInk(listOf(listOf(.1f to .5f, .9f to .5f)))
                        else model.input(when (id) { "wubi" -> "wqiy"; "double" -> "nihc"; "pinyin9" -> "64426"; "english" -> "hello"; else -> "nihao" })
                        val rows = if (id == "pinyin9") {
                            // T9 is ambiguous: do not assume a particular word is on page one.
                            val syllables = await { it.second.any { row -> row.id == "t9:ni" } }.second
                            val syllable = syllables.first { it.id == "t9:ni" }
                            model.selectT9(syllable)
                            var page = await { it.second.any { row -> row.id == "t9:ni" && row.revision != syllable.revision } }.second
                            var attempts = 0
                            while (page.none { it.text == word } && attempts++ < 20) {
                                val next = page.firstOrNull { it.id.startsWith("page:") && it.text.contains("下一页") }
                                    ?: error("$id no next page: $page")
                                val number = next.id.substringAfter(":").toInt()
                                model.showPage(number)
                                page = await { state -> state.second.any { it.id == "page:${number - 1}" && it.text.contains("上一页") } }.second
                            }
                            page
                        } else await { it.second.any { row -> row.text == word } }.second
                        assertFalse(model.blocked)
                        model.choose(rows.first { it.text == word })
                        await { it.first.isEmpty() }
                        expected += word
                        instrumentation.runOnMainSync { assertEquals("commit $id", expected, edit.text.toString()) }
                        // Deliberately leave an unconfirmed draft; mode retirement discards it.
                        model.input("x"); await { it.first == "x" }
                    } finally { owner.retire(model).get(10, TimeUnit.SECONDS); decoder.close() }
                }
                instrumentation.runOnMainSync { assertEquals("after switch $id", expected, edit.text.toString()) }
            }
        } finally { prefs.edit().clear().commit() }
    }
}
