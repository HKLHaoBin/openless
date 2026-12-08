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

    @Test fun unknownSelectionCallbackDoesNotInvalidatePendingPinyinMutation() = instrumentation.runOnMainSync {
        val (service, _) = editor("draft")
        val connection = service.currentInputConnection
        setField(service, "pinyinMutationPending", true)
        setField(service, "pinyinMutationConnection", connection)
        setField(service, "pinyinMutationSessionEpoch", 0L)
        setField(service, "pinyinMutationSelection", null)
        setField(service, "pinyinMutationEditorWriteActive", false)
        service.onUpdateSelection(-1, -1, -1, -1, -1, -1)
        assertTrue(getField<Boolean>(service, "pinyinMutationPending"))
        assertEquals(connection, getField<InputConnection>(service, "pinyinMutationConnection"))
    }

    @Test fun queuedOlderPinyinFenceKeepsSameKnownEditorTarget() = instrumentation.runOnMainSync {
        val (service, _) = editor("draft")
        val connection = service.currentInputConnection
        setField(service, "pinyinMutationGeneration", 2L)
        setField(service, "pinyinMutationPending", true)
        setField(service, "pinyinMutationConnection", connection)
        setField(service, "pinyinMutationSessionEpoch", 0L)
        setField(service, "pinyinMutationSelection", 5)
        setField(service, "pinyinMutationBeforeContext", "draft")
        val method = OpenLessImeService::class.java.getDeclaredMethod("pinyinEditorFence", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val fence = method.invoke(service, 1L) as Function0<*>
        assertTrue(fence.invoke() as Boolean)
    }

    @Test fun opaquePinyinFenceRejectsChangedTextContext() = instrumentation.runOnMainSync {
        val (service, edit) = editor("draft", reportsPosition = false)
        val connection = service.currentInputConnection
        setField(service, "pinyinMutationPending", true)
        setField(service, "pinyinMutationConnection", connection)
        setField(service, "pinyinMutationSessionEpoch", 0L)
        setField(service, "pinyinMutationSelection", null)
        setField(service, "pinyinMutationBeforeContext", "draft")
        edit.setText("other")
        edit.setSelection(edit.length())
        val method = OpenLessImeService::class.java.getDeclaredMethod("pinyinEditorFence", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val fence = method.invoke(service, 1L) as Function0<*>
        assertFalse(fence.invoke() as Boolean)
        assertFalse(getField<Boolean>(service, "pinyinMutationPending"))
    }

    @Test fun opaquePinyinFenceRejectsCachedSelectionWithoutPosition() = instrumentation.runOnMainSync {
        val (service, _) = editor("draft", reportsPosition = false)
        val connection = service.currentInputConnection
        setField(service, "pinyinMutationPending", true)
        setField(service, "pinyinMutationConnection", connection)
        setField(service, "pinyinMutationSessionEpoch", 0L)
        setField(service, "pinyinMutationSelection", 5)
        setField(service, "pinyinMutationBeforeContext", "draft")
        val method = OpenLessImeService::class.java.getDeclaredMethod("pinyinEditorFence", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val fence = method.invoke(service, 1L) as Function0<*>
        assertFalse(fence.invoke() as Boolean)
        assertFalse(getField<Boolean>(service, "pinyinMutationPending"))
    }

    @Test fun positionOpaquePinyinCandidateBindingFailsClosed() =
        instrumentation.runOnMainSync {
            val (service, _) = editor("draft", reportsPosition = false)
            val connection = service.currentInputConnection
            setField(service, "pinyinMutationGeneration", 7L)
            setField(service, "sessionEpoch", 0L)
            setField(service, "pinyinMutationPending", false)
            setField(service, "pinyinComposingActive", true)
            setField(service, "pinyinComposingConnection", connection)
            setField(service, "pinyinComposingSelection", null)
            setField(service, "pinyinAdaptiveContextValid", false)
            val bindingClass = Class.forName("com.openless.app.OpenLessImeService\$PinyinCandidateBinding")
            val constructor = bindingClass.declaredConstructors.single().apply { isAccessible = true }
            val binding = constructor.newInstance(7L, 0L, connection, null, "draft")
            val method = OpenLessImeService::class.java
                .getDeclaredMethod("isCurrentPinyinCandidateBinding", bindingClass)
                .apply { isAccessible = true }
            assertFalse(method.invoke(service, binding) as Boolean)
        }

    @Test fun unknownEnglishCandidateAnchorFailsClosed() = instrumentation.runOnMainSync {
        val (service, _) = editor("draft")
        val connection = service.currentInputConnection
        getField<StringBuilder>(service, "englishComposingWord").append("draft")
        val bindingClass = Class.forName("com.openless.app.OpenLessImeService\$EnglishCandidateBinding")
        val constructor = bindingClass.declaredConstructors.single().apply { isAccessible = true }
        val binding = constructor.newInstance(0L, 0L, connection, null, "draft", "draft")
        val method = OpenLessImeService::class.java
            .getDeclaredMethod("isCurrentEnglishCandidateBinding", bindingClass)
            .apply { isAccessible = true }
        assertFalse(method.invoke(service, binding) as Boolean)
    }

    @Test fun negativeExtractedStartOffsetFailsClosedForPinyinFence() = instrumentation.runOnMainSync {
        val (service, edit) = editor("draft")
        val connection = object : InputConnectionWrapper(connection(edit, true), false) {
            override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
                super.getExtractedText(request, flags)?.apply { startOffset = -1 }
        }
        setField(service, "draftConnection", connection)
        setField(service, "pinyinMutationPending", true)
        setField(service, "pinyinMutationConnection", connection)
        setField(service, "pinyinMutationSessionEpoch", 0L)
        // A negative startOffset must never be folded into a plausible absolute caret.
        // With the old arithmetic, startOffset=-1 and selectionStart=5 became 4.
        setField(service, "pinyinMutationSelection", 4)
        setField(service, "pinyinMutationBeforeContext", "draft")
        val method = OpenLessImeService::class.java
            .getDeclaredMethod("pinyinEditorFence", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val fence = method.invoke(service, 1L) as Function0<*>
        assertFalse(fence.invoke() as Boolean)
        assertFalse(getField<Boolean>(service, "pinyinMutationPending"))
    }

    @Test fun falseDeleteThatMutatesIsReconciledBeforeCandidateAbort() =
        instrumentation.runOnMainSync {
            val (service, edit) = editor("afoo")
            edit.setSelection(edit.length())
            val connection = object : InputConnectionWrapper(connection(edit, true), false) {
                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    super.deleteSurroundingText(beforeLength, afterLength)
                    return false
                }
            }
            assertFalse(connection.deleteSurroundingText(3, 0))
            val method = OpenLessImeService::class.java.getDeclaredMethod(
                "reconcileEnglishCandidateDeleteRejection",
                InputConnection::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val reconciled = method.invoke(service, connection, "foo", "afoo", "a", 1, 4) as Boolean
            assertTrue(reconciled)
            assertEquals("afoo", edit.text.toString())
            assertEquals(4, edit.selectionStart)
            assertEquals(4, edit.selectionEnd)
        }

    @Test fun failedCandidateRollbackRestoresTypedPrefixOnlyAfterVerifiedResidual() =
        instrumentation.runOnMainSync {
            val (service, edit) = editor("a")
            edit.setSelection(edit.length())
            val method = OpenLessImeService::class.java.getDeclaredMethod(
                "restoreEnglishCandidateEdit",
                InputConnection::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val connection = service.currentInputConnection
            val restored = method.invoke(service, connection, "foo", "foobar ", "afoo", "a", 1, 4) as Boolean
            assertTrue(restored)
            assertEquals("afoo", edit.text.toString())
        }

    @Test fun failedCandidateRollbackRefusesWrongCaret() = instrumentation.runOnMainSync {
        val (service, edit) = editor("a")
        edit.setSelection(edit.length())
        val method = OpenLessImeService::class.java.getDeclaredMethod(
            "restoreEnglishCandidateEdit",
            InputConnection::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val connection = object : InputConnectionWrapper(connection(edit, true), false) {
            override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
                super.getExtractedText(request, flags)?.apply {
                    selectionStart += 1
                    selectionEnd += 1
                }
        }
        val restored = method.invoke(service, connection, "foo", "foobar ", "afoo", "a", 0, 1) as Boolean
        assertFalse(restored)
        assertEquals("a", edit.text.toString())
    }

    private fun editor(text: String, reportsPosition: Boolean = true): Pair<OpenLessImeService, EditText> {
        val service = OpenLessImeService()
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", android.content.Context::class.java)
            .apply { isAccessible = true }.invoke(service, instrumentation.targetContext)
        service.inputMode = OpenLessImeService.InputMode.ENGLISH
        val edit = EditText(instrumentation.targetContext).apply {
            setText(text)
            setSelection(length())
        }
        setField(service, "draftEdit", edit)
        setField(service, "draftConnection", connection(edit, reportsPosition))
        return service to edit
    }

    private fun connection(edit: EditText, reportsPosition: Boolean): InputConnection = object : BaseInputConnection(edit, true) {
        override fun getEditable(): Editable = edit.text
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            if (!reportsPosition) return null
            return ExtractedText().apply {
                text = edit.text.toString()
                startOffset = 0
                selectionStart = edit.selectionStart
                selectionEnd = edit.selectionEnd
            }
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

    @Suppress("UNCHECKED_CAST")
    private fun <T> getField(service: OpenLessImeService, name: String): T =
        OpenLessImeService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service) as T

    private fun call(service: OpenLessImeService, name: String, vararg args: String) {
        OpenLessImeService::class.java.getDeclaredMethod(name, *args.map { String::class.java }.toTypedArray())
            .apply { isAccessible = true }.invoke(service, *args)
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
