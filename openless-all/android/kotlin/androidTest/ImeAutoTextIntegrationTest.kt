package com.openless.app

import android.content.ContextWrapper
import android.text.Editable
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ImeAutoTextIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun candidateSpaceDoesNotFollowCaretMoves() = instrumentation.runOnMainSync {
        val (service, edit) = editor("old new ")
        armCandidateSpace(service)
        edit.setSelection(4)
        service.onUpdateSelection(8, 8, 4, 4, -1, -1)
        call(service, "commitEnglishChar", ",")
        val changedUnrelatedSpace = edit.text.toString() == "old, new "
        probe("P1", "H1", changedUnrelatedSpace)
        assertFalse(changedUnrelatedSpace)
        assertEquals("old ,new ", edit.text.toString())
    }

    @Test fun doubleSpaceDoesNotFollowCaretMoves() = instrumentation.runOnMainSync {
        val (service, edit) = editor("one two ")
        edit.setSelection(3)
        call(service, "commitEnglishSpace")
        edit.setSelection(edit.length())
        service.onUpdateSelection(4, 4, 9, 9, -1, -1)
        call(service, "commitEnglishSpace")
        val changedUnrelatedSpace = edit.text.toString().endsWith("two. ")
        probe("P2", "H2", changedUnrelatedSpace)
        assertFalse(changedUnrelatedSpace)
        assertEquals("one  two  ", edit.text.toString())
    }

    @Test fun candidatePunctuationAndOwnSelectionUpdatesStillWork() = instrumentation.runOnMainSync {
        val (service, edit) = editor("word ")
        armCandidateSpace(service)
        service.onUpdateSelection(4, 4, 5, 5, -1, -1)
        call(service, "commitEnglishChar", "?")
        service.onUpdateSelection(5, 5, 6, 6, -1, -1)
        call(service, "commitEnglishChar", "!")
        assertEquals("word?! ", edit.text.toString())
    }

    @Test fun consecutiveSpacesStillMakeOneFullStop() = instrumentation.runOnMainSync {
        val (service, edit) = editor("word")
        call(service, "commitEnglishSpace")
        service.onUpdateSelection(4, 4, 5, 5, -1, -1)
        call(service, "commitEnglishSpace")
        assertEquals("word. ", edit.text.toString())
        call(service, "commitEnglishSpace")
        assertEquals("word.  ", edit.text.toString())
    }

    @Test fun rejectedEnglishSpaceReplacementClearsStaleComposingWord() = instrumentation.runOnMainSync {
        val (service, edit) = editor("word")
        val rejectingConnection = object : InputConnectionWrapper(connection(edit, true), false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = false
        }
        setField(service, "draftConnection", rejectingConnection)
        (getField(service, "englishComposingWord") as StringBuilder).append("word")

        call(service, "commitEnglishSpace")

        assertEquals("word", edit.text.toString())
        assertEquals("", getField(service, "englishComposingWord").toString())
    }

    @Test fun selectedTextAndUnknownPositionsDoNotDeleteNeighboringSpaces() = instrumentation.runOnMainSync {
        val (service, edit) = editor("a word ")
        armCandidateSpace(service)
        edit.setSelection(2, 6)
        call(service, "commitEnglishChar", ",")
        assertEquals("a , ", edit.text.toString())
        val (unknownService, unknownEdit) = editor("word ", reportsPosition = false)
        armCandidateSpace(unknownService)
        call(unknownService, "commitEnglishChar", ",")
        assertEquals("word ,", unknownEdit.text.toString())
        call(unknownService, "commitEnglishSpace")
        call(unknownService, "commitEnglishSpace")
        assertEquals("word ,  ", unknownEdit.text.toString())
    }

    @Test fun replacingTheInputConnectionDropsTheOldCandidateSpace() = instrumentation.runOnMainSync {
        val (service, edit) = editor("word ")
        armCandidateSpace(service)
        setField(service, "draftConnection", connection(edit, true))
        call(service, "commitEnglishChar", ",")
        assertEquals("word ,", edit.text.toString())
    }

    @Test fun pinyinEditorBackspaceDropsDeletedAssociationContext() {
        lateinit var controller: RimePinyinController
        var controllerCreated = false
        lateinit var edit: EditText
        val deleted = CountDownLatch(1)
        instrumentation.targetContext.getSharedPreferences("openless_ime_ui", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("public_dictionary_updates", false).commit()
        OpenLessRime.initialize(instrumentation.targetContext)
        try {
            instrumentation.runOnMainSync {
                val (service, field) = editor("天气预")
                edit = field
                setField(service, "latinInputMode", OpenLessImeService.LatinInputMode.PINYIN)
                controller = OpenLessImeService::class.java.getDeclaredMethod("getRimePinyinController")
                    .apply { isAccessible = true }.invoke(service) as RimePinyinController
                controllerCreated = true
                controller.setLearningAllowed(true)
                controller.recordCommittedText("天气")
                controller.recordCommittedText("预")
                setField(service, "draftConnection", object : InputConnectionWrapper(connection(edit, true), false) {
                    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                        val result = super.deleteSurroundingText(beforeLength, afterLength)
                        deleted.countDown()
                        return result
                    }
                    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                        val result = super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
                        deleted.countDown()
                        return result
                    }
                })
                call(service, "englishDeleteBackward")
            }
            assertTrue("Empty-encoding Backspace must reach the editor", deleted.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertEquals("天气", edit.text.toString())
                assertEquals("", controller.associationContext())
            }
        } finally {
            instrumentation.runOnMainSync { if (controllerCreated) controller.shutdown() }
        }
    }

    @Test fun deleteAllBeforeCursorCanBeUndoneAtTheOriginalCaret() = instrumentation.runOnMainSync {
        val (service, edit) = editor("prefix target suffix")
        val caret = "prefix target".length
        edit.setSelection(caret)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals(" suffix", edit.text.toString())

        call(service, "handleTypingUndoDelete")
        assertEquals("prefix target suffix", edit.text.toString())
        assertEquals(caret, edit.selectionStart)
        assertEquals(caret, edit.selectionEnd)
    }

    @Test fun deleteAllBeforeCursorUsesTheDirectEditableWhenExtractedTextIsUnavailable() = instrumentation.runOnMainSync {
        val (service, edit) = editor("prefix suffix", reportsPosition = false)
        val caret = "prefix".length
        edit.setSelection(caret)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals(" suffix", edit.text.toString())

        call(service, "handleTypingUndoDelete")
        assertEquals("prefix suffix", edit.text.toString())
        assertEquals(caret, edit.selectionStart)
        assertEquals(caret, edit.selectionEnd)
    }

    @Test fun deleteAllBeforeCursorUsesValidatedExtractedTextWithoutEditableAccess() = instrumentation.runOnMainSync {
        val service = OpenLessImeService()
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(service, instrumentation.targetContext)
        service.inputMode = OpenLessImeService.InputMode.ENGLISH
        val edit = EditText(instrumentation.targetContext).apply {
            setText("prefix suffix")
            setSelection("prefix".length)
        }
        val connection = object : android.view.inputmethod.InputConnectionWrapper(
            object : android.view.inputmethod.BaseInputConnection(edit, true) {
                override fun getEditable(): Editable = edit.text
            }, false,
        ) {
            override fun getExtractedText(
                request: android.view.inputmethod.ExtractedTextRequest?,
                flags: Int,
            ) = ExtractedText().apply {
                text = edit.text.toString()
                startOffset = 0
                partialStartOffset = -1
                partialEndOffset = -1
                selectionStart = edit.selectionStart
                selectionEnd = edit.selectionEnd
            }
        }
        setField(service, "draftEdit", edit)
        setField(service, "draftConnection", connection)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals(" suffix", edit.text.toString())
    }

    @Test fun unavailableExtractedTextStillHonorsARealSelection() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abcdef", reportsPosition = false, reportsSelection = false)
        edit.setSelection(2, 5)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals("abf", edit.text.toString())
    }

    @Test fun deleteAllBeforeCursorInLargeDocumentCanBeUndone() = instrumentation.runOnMainSync {
        val original = "p".repeat(100) + "s".repeat(70_000)
        val (service, edit) = editor(original)
        edit.setSelection(100)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals("s".repeat(70_000), edit.text.toString())

        call(service, "handleTypingUndoDelete")
        assertEquals(original, edit.text.toString())
        assertEquals(100, edit.selectionStart)
        assertEquals(100, edit.selectionEnd)
    }

    @Test fun selectedDeleteAwayFromCaretInLargeDocumentCanBeUndone() = instrumentation.runOnMainSync {
        val original = "a".repeat(70_000) + "XYZ" + "b".repeat(100)
        val (service, edit) = editor(original)
        edit.setSelection(70_000, 70_003)
        call(service, "deleteBackward")
        assertEquals("a".repeat(70_000) + "b".repeat(100), edit.text.toString())

        call(service, "handleTypingUndoDelete")
        assertEquals(original, edit.text.toString())
        assertEquals(70_000, edit.selectionStart)
        assertEquals(70_003, edit.selectionEnd)
    }

    @Test fun ordinaryBackspaceUsesARealSelectionWhenSelectedTextIsUnavailable() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abcdef", reportsPosition = false, reportsSelection = false)
        edit.setSelection(2, 5)
        call(service, "deleteBackward")
        assertEquals("abf", edit.text.toString())
    }

    @Test fun wordSwipeUsesARealSelectionWhenSelectedTextIsUnavailable() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abcdef", reportsPosition = false, reportsSelection = false)
        edit.setSelection(2, 5)
        call(service, "handleTypingDeleteWord")
        assertEquals("abf", edit.text.toString())
    }

    @Test fun unknownSelectionFailsClosedForDeleteAllBeforeCursor() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abcdef", reportsPosition = false, reportsSelection = false)
        setField(service, "draftConnection", object : InputConnectionWrapper(
            connection(edit, reportsPosition = false, reportsSelection = false), false,
        ) {})
        edit.setSelection(2, 5)
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals("abcdef", edit.text.toString())
    }

    @Test fun deleteUndoIsInvalidatedByAnExternalCaretMove() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        edit.setSelection(3)
        call(service, "deleteBackward")
        assertEquals("ab", edit.text.toString())

        edit.setSelection(1)
        service.onUpdateSelection(2, 2, 1, 1, -1, -1)
        call(service, "handleTypingUndoDelete")
        assertEquals("ab", edit.text.toString())
        assertEquals(1, edit.selectionStart)
        assertEquals(1, edit.selectionEnd)
    }

    @Test fun selectedDeleteUndoRestoresTheOriginalSelection() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abcdef")
        edit.setSelection(2, 5)
        call(service, "deleteBackward")
        assertEquals("abf", edit.text.toString())

        call(service, "handleTypingUndoDelete")
        assertEquals("abcdef", edit.text.toString())
        assertEquals(2, edit.selectionStart)
        assertEquals(5, edit.selectionEnd)
    }

    @Test fun noOpBackspaceAtTheStartPreservesDeleteUndo() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        call(service, "handleTypingDeleteAllBeforeCursor")
        assertEquals("", edit.text.toString())

        call(service, "deleteBackward")
        call(service, "handleTypingUndoDelete")
        assertEquals("abc", edit.text.toString())
        assertEquals(3, edit.selectionStart)
        assertEquals(3, edit.selectionEnd)
    }

    @Test fun nonEditingShiftActionPreservesDeleteUndo() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        call(service, "deleteBackward")
        assertEquals("ab", edit.text.toString())

        callKeyAction(service, ImeKeyAction.Shift)
        call(service, "handleTypingUndoDelete")
        assertEquals("abc", edit.text.toString())
    }

    @Test fun clipboardHistoryPasteInvalidatesDeleteUndo() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        call(service, "deleteBackward")
        assertEquals("ab", edit.text.toString())

        call(service, "pasteClipboardHistory", "z")
        call(service, "handleTypingUndoDelete")
        assertEquals("abz", edit.text.toString())
    }

    @Test fun successfulClipboardHistoryPasteDismissesStaleQuickChip() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        call(service, "offerClipboardQuickChip", "1234")
        call(service, "pasteClipboardHistory", "z")

        val payload = OpenLessImeService::class.java.getDeclaredField("quickChipPayload")
            .apply { isAccessible = true }.get(service)
        assertTrue(payload == null)
        assertEquals("abcz", edit.text.toString())
    }

    @Test fun successfulContextMenuPasteDismissesStaleQuickChip() = instrumentation.runOnMainSync {
        val (service, edit) = editor("abc")
        val pasteConnection = object : InputConnectionWrapper(connection(edit, true), false) {
            override fun performContextMenuAction(id: Int): Boolean {
                if (id == android.R.id.paste) super.commitText("z", 1)
                return true
            }
        }
        setField(service, "draftConnection", pasteConnection)
        call(service, "offerClipboardQuickChip", "1234")
        call(service, "pasteClipboardContextMenu")

        val payload = OpenLessImeService::class.java.getDeclaredField("quickChipPayload")
            .apply { isAccessible = true }.get(service)
        assertTrue(payload == null)
        assertEquals("abcz", edit.text.toString())
    }

    private fun editor(
        text: String,
        reportsPosition: Boolean = true,
        reportsSelection: Boolean = true,
    ): Pair<OpenLessImeService, EditText> {
        val service = OpenLessImeService()
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(service, instrumentation.targetContext)
        service.inputMode = OpenLessImeService.InputMode.ENGLISH
        val edit = EditText(instrumentation.targetContext).apply {
            setText(text)
            setSelection(length())
        }
        setField(service, "draftEdit", edit)
        setField(service, "draftConnection", connection(edit, reportsPosition, reportsSelection))
        return service to edit
    }

    private fun connection(
        edit: EditText,
        reportsPosition: Boolean,
        reportsSelection: Boolean = true,
    ): InputConnection = object : BaseInputConnection(edit, true) {
        override fun getEditable(): Editable = edit.text
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            if (!reportsPosition) return null
            return ExtractedText().apply {
                text = edit.text.toString()
                startOffset = 0
                partialStartOffset = -1
                partialEndOffset = -1
                selectionStart = edit.selectionStart
                selectionEnd = edit.selectionEnd
            }
        }
        override fun getSelectedText(flags: Int): CharSequence? {
            if (!reportsSelection) return null
            return super.getSelectedText(flags)
        }
    }

    private fun armCandidateSpace(service: OpenLessImeService) {
        val anchor = OpenLessImeService::class.java.getDeclaredMethod("englishEditAnchor", InputConnection::class.java)
            .apply { isAccessible = true }.invoke(service, service.currentInputConnection)
        setField(service, "englishAutoSpace", anchor)
    }

    private fun setField(service: OpenLessImeService, name: String, value: Any?) {
        OpenLessImeService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun getField(service: OpenLessImeService, name: String): Any =
        OpenLessImeService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(service: OpenLessImeService, name: String, vararg args: String) {
        val parameterTypes = args.map { String::class.java }.toTypedArray()
        val method = OpenLessImeService::class.java.declaredMethods.firstOrNull {
            (it.name == name || it.name.startsWith(name + "\$")) && it.parameterTypes.contentEquals(parameterTypes)
        } ?: error("No method $name with ${parameterTypes.size} parameters")
        method.apply { isAccessible = true }.invoke(service, *args)
    }

    private fun callKeyAction(service: OpenLessImeService, action: ImeKeyAction) {
        val method = OpenLessImeService::class.java.declaredMethods.firstOrNull {
            (it.name == "handleTypingAction" || it.name.startsWith("handleTypingAction" + "\$")) &&
                it.parameterTypes.size == 1 && it.parameterTypes[0] == ImeKeyAction::class.java
        } ?: error("No handleTypingAction method")
        method.apply { isAccessible = true }.invoke(service, action)
    }

    private fun probe(id: String, hypothesis: String, observed: Boolean) {
        val record = JSONObject().apply {
            put("schema", "diagnosing-bugs.v1")
            put("session_id", "a5809584")
            put("run_id", "ime1230-fixed")
            put("probe_id", id)
            put("hypothesis_ids", org.json.JSONArray(listOf(hypothesis)))
            put("event", "regression_boundary")
            put("outcome", if (observed) "bug_observed" else "bug_absent")
            put("safe", JSONObject().put("matched", observed))
        }
        android.util.Log.i("Ime1230Evidence", record.toString())
        synchronized(ImeAutoTextIntegrationTest::class.java) {
            java.io.File(instrumentation.targetContext.filesDir, "ime1230-a5809584.ndjson")
                .appendText("$record\n")
        }
    }
}
