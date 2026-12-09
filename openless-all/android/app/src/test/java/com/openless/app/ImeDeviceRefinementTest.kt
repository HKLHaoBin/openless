package com.openless.app

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,manifest=Config.NONE)
class ImeDeviceRefinementTest {
    private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
    private fun layout(v:View){v.layoutParams?.let{it.width=1080;it.height=900};v.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.EXACTLY));v.layout(0,0,1080,900)}
    private fun event(panel:View,key:View,action:Int,dx:Float=0f,dy:Float=0f){
        val r=Rect(0,0,key.width,key.height);(panel as ViewGroup).offsetDescendantRectToMyCoords(key,r)
        MotionEvent.obtain(10,20,action,r.exactCenterX()+dx,r.exactCenterY()+dy,0).also{panel.dispatchTouchEvent(it);it.recycle()}
    }
    @Test fun exactElevenToolsAndEveryLocalPanelClosesFromLogoWithoutBottomReturn() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();val palette=ImePalette.resolve(false)
            val header=ImeKeyboardHeader(c,palette,View(c),null,{},{},{},{})
            val requests=mutableListOf<String>();var clipboard=0;var voice=0;var scripts=0
            val panel=ImeTypingPanel(c,palette,header,{},{},{false},{},onToolbarVoice={voice++},onClipboard={clipboard++},onRequestFeature={requests+=it;null},onLiteral={true},onToggleScript={scripts++})
            c.setContentView(panel);layout(panel)
            val logo=panel.findViewWithTag<View>("ime-toolbar-more")
            assertEquals(listOf("语音转文字","表情","键盘大小与位置","键盘选择","定制工具栏","剪切板","手写找字","翻译","繁体输入","润色","悬浮键盘","单手模式"),ImeToolbarConfig.tools.values.toList())
            for(id in ImeToolbarConfig.tools.keys) {
                logo.performClick()
                assertEquals(View.VISIBLE,panel.findViewWithTag<View>("ime-tools-panel").visibility)
                val tile=all(panel.findViewWithTag("ime-tools-panel")).single{it.tag=="ime-toolbar-$id"}
                tile.performClick();layout(panel)
                assertNull(panel.findViewWithTag<View>("ime-tools-back"))
                assertFalse(all(panel).filterIsInstance<TextView>().any{it.isShown && it.text.toString().contains("返回键盘")})
                // Navigation callbacks leave this view in place in this fixture.
                if(id !in setOf("voice","clipboard","floating","onehand","traditional")) {
                    assertEquals("收起面板",logo.contentDescription)
                    logo.performClick();assertEquals("OpenLess 工具",logo.contentDescription)
                }
            }
            assertEquals(1,voice);assertEquals(1,clipboard)
            assertEquals(1,scripts)
            assertEquals(setOf("handwriting","translation","polish"),requests.toSet())
        }
    }
    @Test fun toolbarVisibilityAndOrderUpdateImmediatelyAndCandidatesDoNotShrinkGrid() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();val p=ImePalette.resolve(false);val header=ImeKeyboardHeader(c,p,View(c),null,{},{},{},{})
            val panel=ImeTypingPanel(c,p,header,{},{},{false},{})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.PINYIN,ImeLetterCase.SHIFT,"Enter",false);layout(panel)
            val q=panel.findViewWithTag<TextView>("ime-key-letters_r1_c1");assertEquals("q",q.text.toString())
            val oldTop=(q.parent as View).top;val oldHeight=q.height
            panel.submitCandidates(listOf(ImeTypingPanel.Candidate("你好",{})),"nihao");layout(panel)
            assertEquals(oldTop,(q.parent as View).top);assertEquals(oldHeight,q.height)
            assertTrue(panel.findViewWithTag<View>("ime-candidate-strip").parent === header.parent)
            assertEquals(View.INVISIBLE,header.findViewWithTag<View>("ime-toolbar-voice").parent.let{it as View}.visibility)
            panel.submitCandidates(emptyList(),null);layout(panel)
            assertEquals(View.VISIBLE,header.findViewWithTag<View>("ime-toolbar-voice").parent.let{it as View}.visibility)
            panel.findViewWithTag<View>("ime-toolbar-more").performClick()
            all(panel.findViewWithTag("ime-tools-panel")).single{it.tag=="ime-toolbar-customize"}.performClick()
            val check=all(panel).filterIsInstance<CheckBox>().first{it.text=="语音转文字"}
            check.performClick();assertNull(header.findViewWithTag<View>("ime-toolbar-voice"))
            all(panel).filterIsInstance<CheckBox>().first{it.text=="语音转文字"}.performClick();assertNotNull(header.findViewWithTag<View>("ime-toolbar-voice"))
            all(panel).first{it.contentDescription=="语音转文字下移"}.performClick()
            assertEquals("polish",ImeToolbarConfig.order(c.getSharedPreferences("openless_ime_ui",0)).first())
            assertEquals(1f,header.alpha)
        }
    }
    @Test fun repeatSurvivesCandidateRelayoutAndStopsOnReleaseAndCancel() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();var deletes=0;lateinit var panel:ImeTypingPanel
            panel=ImeTypingPanel(c,ImePalette.resolve(false),View(c),{if(it==ImeKeyAction.Backspace){deletes++;panel.submitCandidates(if(deletes%2==0)emptyList() else listOf(ImeTypingPanel.Candidate("候选",{})),null);layout(panel)}},{},{false},{})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.PINYIN,ImeLetterCase.LOWER,"Enter",false);layout(panel)
            val key=panel.findViewWithTag<View>("ime-key-backspace")
            event(panel,key,MotionEvent.ACTION_DOWN);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000));assertTrue("Only $deletes repeat deletions",deletes>=4)
            event(panel,key,MotionEvent.ACTION_UP);val released=deletes
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));assertEquals(released,deletes)
            event(panel,key,MotionEvent.ACTION_DOWN);event(panel,key,MotionEvent.ACTION_CANCEL)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000));assertEquals(released,deletes)
        }
    }
    @Test fun deleteSelectionAndSpaceCursorHaveIndependentGestureOwnership() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();val changes=mutableListOf<Triple<Int,Boolean,Boolean>>();val moves=mutableListOf<Int>();var clear=0;val actions=mutableListOf<ImeKeyAction>()
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),View(c),{actions+=it},{},{false},{},onClearField={clear++},onCursorMove={moves+=it},onDeleteGesture={steps,end,recall->changes+=Triple(steps,end,recall);true})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.PINYIN,ImeLetterCase.LOWER,"Enter",false);layout(panel)
            val key=panel.findViewWithTag<View>("ime-key-backspace")
            event(panel,key,MotionEvent.ACTION_DOWN);event(panel,key,MotionEvent.ACTION_MOVE,-105f);event(panel,key,MotionEvent.ACTION_UP,-105f)
            assertTrue(changes.first().first>1);assertTrue(changes.last().second);assertTrue(actions.isEmpty())
            event(panel,key,MotionEvent.ACTION_DOWN);event(panel,key,MotionEvent.ACTION_MOVE,dy=-75f);event(panel,key,MotionEvent.ACTION_UP,dy=-75f);assertEquals(1,clear)
            val space=panel.findViewWithTag<View>("ime-key-space")
            event(panel,space,MotionEvent.ACTION_DOWN);event(panel,space,MotionEvent.ACTION_MOVE,80f);event(panel,space,MotionEvent.ACTION_MOVE,-35f);event(panel,space,MotionEvent.ACTION_UP,-35f)
            assertTrue(moves.any{it>0});assertTrue(moves.any{it<0});assertTrue(actions.isEmpty())
        }
    }
    @Test fun chineseToolbarVoiceHoldStartsAndReleaseStopsWithoutModeSwitch() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();val p=ImePalette.resolve(false);val header=ImeKeyboardHeader(c,p,View(c),null,{},{},{},{})
            var starts=0;var clicks=0;val ends=mutableListOf<Boolean>()
            val panel=ImeTypingPanel(c,p,header,{},{},{starts++;true},{ends+=it},onToolbarVoice={clicks++})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.PINYIN,ImeLetterCase.LOWER,"Enter",false);layout(panel)
            val voice=header.findViewWithTag<View>("ime-toolbar-voice")
            event(panel,voice,MotionEvent.ACTION_DOWN);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(650));assertEquals(1,starts)
            event(panel,voice,MotionEvent.ACTION_UP);assertEquals(listOf(false),ends);assertEquals(0,clicks)
            event(panel,voice,MotionEvent.ACTION_DOWN);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(650));event(panel,voice,MotionEvent.ACTION_CANCEL)
            assertEquals(listOf(false,true),ends)
        }
    }
}
