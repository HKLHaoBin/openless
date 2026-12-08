package com.openless.app

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE, application = Application::class)
class ImeClipboardDictionaryStateTest {
    private fun all(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()
    @Test fun failedLookupIsUnknownNotAnOfferToAddANonexistentWord() {
        val context = RuntimeEnvironment.getApplication()
        val panel = ImeClipboardPanel(context, ImePalette.resolve(false), View(context), true, {}, {})
        for ((state, label) in listOf(null to "Dictionary status unknown; retry", false to "Add word", true to "Remove word")) {
            val item = ImeClipboardPanel.Item("word", false, state, {}, {}, {}, {})
            panel.render(1, true, false, "ALL", listOf(item), emptyList())
            val action = all(panel).filterIsInstance<TextView>().single { it.tag == "ime-clip-dictionary-0" }
            assertEquals(label, action.text.toString())
        }
    }
}
