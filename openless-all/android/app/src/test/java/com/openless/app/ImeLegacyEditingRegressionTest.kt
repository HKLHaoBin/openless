package com.openless.app

import android.app.Application
import android.inputmethodservice.InputMethodService
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.InputType
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,manifest=Config.NONE)
class ImeLegacyEditingRegressionTest {
    private class Editor(service:OpenLessImeService, text:String):BaseInputConnection(View(service),true) {
        val document=SpannableStringBuilder(text).apply{Selection.setSelection(this,length)}
        var partial=false
        override fun getEditable():Editable=document
        override fun getExtractedText(request:ExtractedTextRequest?,flags:Int)=ExtractedText().apply {
            text=document.toString();startOffset=0;partialStartOffset=if(partial)0 else -1;partialEndOffset=-1
            selectionStart=Selection.getSelectionStart(document);selectionEnd=Selection.getSelectionEnd(document)
        }
    }
    private fun fixture(text:String, body:(OpenLessImeService,Editor)->Unit) {
        val service=Robolectric.buildService(OpenLessImeService::class.java).get()
        val editor=Editor(service,text)
        InputMethodService::class.java.getDeclaredField("mStartedInputConnection").apply{isAccessible=true}.set(service,editor)
        InputMethodService::class.java.getDeclaredField("mInputEditorInfo").apply{isAccessible=true}.set(service,EditorInfo().apply{inputType=InputType.TYPE_CLASS_TEXT})
        body(service,editor)
    }
    private fun delete(service:OpenLessImeService,steps:Int,end:Boolean,recall:Boolean=false) =
        OpenLessImeService::class.java.getDeclaredMethod("legacyDeleteGesture",Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(service,steps,end,recall)
    @Test fun swipePreviewsIncreasingSelectionAndOnlyDeletesOnReleaseWithoutActor() = fixture("one two three") {service,editor ->
        assertEquals(true,delete(service,1,false))
        assertEquals("one two three",editor.document.toString())
        assertEquals("three",editor.getSelectedText(0).toString())
        delete(service,2,false);assertEquals("two three",editor.getSelectedText(0).toString())
        delete(service,2,true);assertEquals("one ",editor.document.toString())
    }
    @Test fun cancellingSwipeRestoresCursorWithoutDeletingOrRetainingAnOldAnchor() = fixture("one two three") {service,editor ->
        delete(service,2,false);delete(service,0,true,true)
        assertEquals("one two three",editor.document.toString())
        assertEquals(13,Selection.getSelectionStart(editor.document));assertEquals(13,Selection.getSelectionEnd(editor.document))
        editor.setSelection(3,3);delete(service,1,true)
        assertEquals(" two three",editor.document.toString())
    }
    @Test fun wordSwipeNeverSplitsASupplementaryUnicodeCharacter() = fixture("one 😀") {service,editor ->
        delete(service,1,false);assertEquals("😀",editor.getSelectedText(0).toString())
        delete(service,1,true);assertEquals("one ",editor.document.toString())
    }
    @Test fun lateSwipeReleaseNeverDeletesOrCollapsesSelectionInANewEditor() = fixture("one two three") {service,original ->
        delete(service,2,false)
        val replacement=Editor(service,"keep this").apply{setSelection(1,4)}
        InputMethodService::class.java.getDeclaredField("mStartedInputConnection").apply{isAccessible=true}.set(service,replacement)
        delete(service,2,false);delete(service,2,true)
        assertEquals("keep this",replacement.document.toString())
        assertEquals(1,Selection.getSelectionStart(replacement.document));assertEquals(4,Selection.getSelectionEnd(replacement.document))
        assertEquals("one two three",original.document.toString())
    }
    @Test fun externalDocumentChangeRevokesTheEntireHeldSwipeNotJustItsNextMove() = fixture("one two three") {service,editor ->
        delete(service,1,false);editor.document.append(" changed")
        delete(service,2,false);delete(service,2,true)
        assertEquals("one two three changed",editor.document.toString())
    }
    @Test fun upSwipeClearsFullLegacyFieldButNeverTreatsPartialExtractionAsWholeDocument() = fixture("你好 world") {service,editor ->
        val clear=OpenLessImeService::class.java.getDeclaredMethod("clearTypingField").apply{isAccessible=true}
        editor.partial=true;clear.invoke(service);assertEquals("你好 world",editor.document.toString())
        editor.partial=false;clear.invoke(service);assertEquals("",editor.document.toString())
    }
}
