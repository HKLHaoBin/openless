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
        service.inputMode=OpenLessImeService.InputMode.ENGLISH
        InputMethodService::class.java.getDeclaredField("mStartedInputConnection").apply{isAccessible=true}.set(service,editor)
        InputMethodService::class.java.getDeclaredField("mInputEditorInfo").apply{isAccessible=true}.set(service,EditorInfo().apply{inputType=InputType.TYPE_CLASS_TEXT})
        body(service,editor)
    }
    private fun delete(service:OpenLessImeService,steps:Int,end:Boolean,recall:Boolean=false) =
        OpenLessImeService::class.java.getDeclaredMethod("legacyDeleteGesture",Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(service,steps,end,recall)
    private fun prepareEnglish(service:OpenLessImeService,word:String) {
        val cls=OpenLessImeService::class.java
        cls.getDeclaredField("learningMigrationComplete").apply{isAccessible=true}.setBoolean(service,true)
        (cls.getDeclaredField("englishComposingWord").apply{isAccessible=true}.get(service) as StringBuilder).append(word)
        cls.getDeclaredMethod("updateEnglishCandidates").apply{isAccessible=true}.invoke(service)
    }
    private fun chooseEnglish(service:OpenLessImeService) {
        OpenLessImeService::class.java.getDeclaredMethod("selectEnglishCandidate",String::class.java).apply{isAccessible=true}.invoke(service,"hello")
    }
    @Test fun englishCandidateCannotMigrateToANewCursorOrOnlyMatchAShortSuffix() = fixture("hel xx l") {service,editor ->
        editor.setSelection(3,3);prepareEnglish(service,"hel")
        editor.setSelection(8,8);chooseEnglish(service)
        assertEquals("hel xx l",editor.document.toString())
    }
    @Test fun englishCandidateRejectsChangedDocumentEvenWhenPrefixAndCursorMatch() = fixture("hel tail") {service,editor ->
        editor.setSelection(3,3);prepareEnglish(service,"hel")
        editor.document.replace(4,8,"edit");editor.setSelection(3,3);chooseEnglish(service)
        assertEquals("hel edit",editor.document.toString())
    }
    @Test fun englishCandidateRejectsSelectionAndNewConnection() = fixture("hel") {service,editor ->
        prepareEnglish(service,"hel");editor.setSelection(0,3);chooseEnglish(service)
        assertEquals("hel",editor.document.toString())
        editor.setSelection(3,3);prepareEnglish(service,"hel")
        val next=Editor(service,"hel")
        InputMethodService::class.java.getDeclaredField("mStartedInputConnection").apply{isAccessible=true}.set(service,next)
        chooseEnglish(service);assertEquals("hel",next.document.toString())
    }
    @Test fun anchoredEnglishCandidatePreservesOriginalCapitalization() = fixture("Hel") {service,editor ->
        prepareEnglish(service,"hel");chooseEnglish(service)
        assertEquals("Hello ",editor.document.toString())
    }
    @Test fun anchoredEnglishCandidateReplacesExactlyTheWholePrefix() = fixture("hel") {service,editor ->
        prepareEnglish(service,"hel");chooseEnglish(service)
        assertEquals("hello ",editor.document.toString())
    }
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
    @Test fun serviceToolAdmissionNeverMutatesPersistentNormalEngineConfiguration() = fixture("host") {service,_ ->
        val prefs=service.getSharedPreferences("openless_ime_ui",0)
        prefs.edit().clear().putBoolean("ime_actor_enabled",false).putString("ime_actor_pro","{\"scheme\":\"full\",\"translation\":false}").commit()
        val original=prefs.all.toMap()
        val request=OpenLessImeService::class.java.getDeclaredMethod("requestTypingFeature",String::class.java).apply{isAccessible=true}
        for(tool in listOf("translation","handwriting","polish","traditional")) {
            request.invoke(service,tool)
            assertEquals(tool,original,prefs.all)
        }
    }
    @Test fun cancellingSwipeRestoresAnExistingReversedSelection() = fixture("one two three") {service,editor ->
        editor.setSelection(7,2)
        delete(service,2,false);delete(service,0,true,true)
        assertEquals("one two three",editor.document.toString())
        assertEquals(7,Selection.getSelectionStart(editor.document));assertEquals(2,Selection.getSelectionEnd(editor.document))
    }
    @Test fun emojiThroughRealPanelAndControllerCommitsCompositionBeforeLiteral() = fixture("") {service,editor ->
        val cls=OpenLessImeService::class.java
        val mode=cls.getDeclaredField("latinInputMode").apply{isAccessible=true}
        mode.set(service,mode.type.enumConstants.single{(it as Enum<*>).name=="PINYIN"})
        var input="ni";var commit=""
        val operations=java.util.Collections.synchronizedList(mutableListOf<String>())
        val controller=RimePinyinController(service,request={op,_,_->
            operations+=op
            when(op){"confirm"->{input="";commit="你"};"ack"->commit=""}
            org.json.JSONObject().put("session","fixture").put("input",input).put("preedit",input).put("commit",commit).put("candidates",org.json.JSONArray()).put("revision",1)
        },initialize={},ready={true},engineGeneration={1L})
        cls.getDeclaredField("rimePinyinController\$delegate").apply{isAccessible=true}.set(service,lazyOf(controller))
        val commitMethod=cls.getDeclaredMethod("commitPinyinText",String::class.java).apply{isAccessible=true}
        controller.bindCommit{commitMethod.invoke(service,it) as Boolean}
        cls.getDeclaredMethod("syncPinyinComposingText",String::class.java).apply{isAccessible=true}.invoke(service,"ni")
        val insert=cls.getDeclaredMethod("insertTypingLiteral",String::class.java).apply{isAccessible=true}
        val header=ImeKeyboardHeader(service,ImePalette.resolve(false),View(service),null,{},{},{},{})
        val panel=ImeTypingPanel(service,ImePalette.resolve(false),header,{},{},{false},{},onLiteral={insert.invoke(service,it) as Boolean})
        cls.getDeclaredField("typingPanel").apply{isAccessible=true}.set(service,panel)
        ImeTypingPanel::class.java.getDeclaredMethod("openTool",String::class.java).apply{isAccessible=true}.invoke(panel,"kaomoji")
        fun descendants(v:View):List<View> = listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{descendants(v.getChildAt(it))}else emptyList()
        descendants(panel).single{it.contentDescription=="输入 😀"}.performClick()
        val deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while(editor.document.toString()!="你😀" && System.nanoTime()<deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.yield()
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("你😀",editor.document.toString())
        assertTrue(operations.indexOf("confirm")<operations.indexOf("ack"))
        assertEquals(-1,BaseInputConnection.getComposingSpanStart(editor.document))
        assertTrue(controller.isEmpty())
        controller.shutdown()
    }
    @Test fun restartSameFieldConfirmsVisibleCompositionInsteadOfDeletingIt() = fixture("") {service,editor ->
        val cls=OpenLessImeService::class.java
        val mode=cls.getDeclaredField("latinInputMode").apply{isAccessible=true}
        mode.set(service,mode.type.enumConstants.single{(it as Enum<*>).name=="PINYIN"})
        cls.getDeclaredMethod("syncPinyinComposingText",String::class.java).apply{isAccessible=true}.invoke(service,"nihao")
        val info=service.currentInputEditorInfo
        service.onStartInput(info,true)
        assertEquals("nihao",editor.document.toString())
        assertEquals(-1,BaseInputConnection.getComposingSpanStart(editor.document))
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
