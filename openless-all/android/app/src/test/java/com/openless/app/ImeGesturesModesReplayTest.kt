package com.openless.app

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29],application=Application::class,manifest=Config.NONE)
class ImeGesturesModesReplayTest {
    @Test fun numberRowAndToolbarOrderVisibilityAreRealNativeViews(){
        val activity=Robolectric.buildActivity(Activity::class.java).setup()
        try{
            val c=activity.get();val prefs=c.getSharedPreferences("openless_ime_ui",0)
            prefs.edit().putBoolean("ime_number_row",true).putString("ime_toolbar_order","voice,system,kaomoji").putString("ime_toolbar_hidden","kaomoji,settings,numbers,language").commit()
            var voice=0
            val header=ImeKeyboardHeader(c,ImePalette.resolve(false),View(c),null,{},{},{},{})
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),header,{}, {},{false},{},onToolbarVoice={voice++})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.ENGLISH,ImeLetterCase.LOWER,"Enter",false)
            assertNotNull(panel.findViewWithTag<View>("ime-key-top_number_0"));assertNull(header.findViewWithTag<View>("ime-toolbar-kaomoji"))
            val button=panel.findViewWithTag<View>("ime-toolbar-voice");assertEquals(0,(button.parent as android.view.ViewGroup).indexOfChild(button));button.performClick();assertEquals(1,voice)
            prefs.edit().putBoolean("ime_number_row",false).commit();panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.ENGLISH,ImeLetterCase.LOWER,"Enter",false);assertNull(panel.findViewWithTag<View>("ime-key-top_number_0"))
        }finally{activity.pause().stop().destroy()}
    }
    @Test fun clearRequiresReleaseCancelNeverClearsAndModeSwitchCancelsOldPointer(){
        val activity=Robolectric.buildActivity(Activity::class.java).setup()
        try{
            val c=activity.get();val prefs=c.getSharedPreferences("openless_ime_ui",0);prefs.edit().clear().commit()
            var clears=0;val actions=mutableListOf<ImeKeyAction>()
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),View(c),{actions.add(it)}, {},{false},{},onClearField={clears++})
            c.setContentView(panel);panel.renderKeyboard(ImeKeyboardLayer.LETTERS,ImeTypingLanguage.ENGLISH,ImeLetterCase.LOWER,"Enter",false)
            panel.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(900,View.MeasureSpec.EXACTLY));panel.layout(0,0,1080,900)
            var time=10L
            fun touch(id:String,action:Int,dx:Float=0f,dy:Float=0f){val key=panel.findViewWithTag<View>("ime-key-$id");val r=Rect(0,0,key.width,key.height);panel.offsetDescendantRectToMyCoords(key,r);time+=10;val e=MotionEvent.obtain(10,time,action,r.exactCenterX()+dx,r.exactCenterY()+dy,0);panel.dispatchTouchEvent(e);e.recycle()}
            touch("backspace",MotionEvent.ACTION_DOWN);touch("backspace",MotionEvent.ACTION_MOVE,dy=-70f);assertEquals(0,clears);touch("backspace",MotionEvent.ACTION_CANCEL,dy=-70f);assertEquals(0,clears)
            touch("backspace",MotionEvent.ACTION_DOWN);touch("backspace",MotionEvent.ACTION_MOVE,dy=-70f);touch("backspace",MotionEvent.ACTION_UP,dy=-70f);assertEquals(1,clears);assertTrue(actions.isEmpty())
            touch("letters_r1_c1",MotionEvent.ACTION_DOWN);prefs.edit().putString("ime_letter_gesture_mode","SwipeCursor").commit();shadowOf(Looper.getMainLooper()).idle();touch("letters_r1_c1",MotionEvent.ACTION_UP);assertTrue(actions.isEmpty())
        }finally{activity.pause().stop().destroy()}
    }
    @Test fun t9DeleteReleaseClearsOnceAndCancelDoesNotDelete(){
        val activity=Robolectric.buildActivity(Activity::class.java).setup()
        try{
            val c=activity.get();var clears=0;val actions=mutableListOf<ImeKeyAction>()
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),View(c),{actions.add(it)}, {},{false},{},onClearField={clears++})
            c.setContentView(panel);panel.setExperimentalT9(true,emptyList());val delete=panel.findViewWithTag<View>("ime-t9-delete")
            fun touch(action:Int,y:Float){val event=MotionEvent.obtain(10,20,action,20f,y,0);delete.dispatchTouchEvent(event);event.recycle()}
            touch(MotionEvent.ACTION_DOWN,30f);touch(MotionEvent.ACTION_MOVE,-40f);assertEquals(0,clears);touch(MotionEvent.ACTION_CANCEL,-40f);assertEquals(0,clears);assertTrue(actions.isEmpty())
            touch(MotionEvent.ACTION_DOWN,30f);touch(MotionEvent.ACTION_UP,-40f);assertEquals(1,clears);assertTrue(actions.isEmpty())
        }finally{activity.pause().stop().destroy()}
    }
    @Test fun t9DeleteCancelsWhenSecondPointerLiftsFirst() = t9MultiPointerCancel(activeLiftsFirst=false)
    @Test fun t9DeleteCancelsWhenActivePointerLiftsFirst() = t9MultiPointerCancel(activeLiftsFirst=true)
    private fun t9MultiPointerCancel(activeLiftsFirst:Boolean){
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get();var clears=0;var words=0;val actions=mutableListOf<ImeKeyAction>()
            val gestures=mutableListOf<Triple<Int,Boolean,Boolean>>()
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),View(c),{actions.add(it)}, {},{false},{},
                onClearField={clears++},onDeleteWord={words++},onDeleteGesture={steps,finish,cancel->gestures.add(Triple(steps,finish,cancel));true})
            c.setContentView(panel);panel.setExperimentalT9(true,emptyList())
            val delete=panel.findViewWithTag<View>("ime-t9-delete")
            var time=10L
            fun touch(action:Int,ids:List<Int>,x:Float=100f,y:Float=100f){
                val properties=ids.map { id->MotionEvent.PointerProperties().apply{this.id=id;toolType=MotionEvent.TOOL_TYPE_FINGER} }.toTypedArray()
                val coordinates=ids.map { MotionEvent.PointerCoords().apply{this.x=x;this.y=y;pressure=1f;size=1f} }.toTypedArray()
                time+=10
                val event=MotionEvent.obtain(10,time,action,ids.size,properties,coordinates,0,0,1f,1f,0,0,0,0)
                delete.dispatchTouchEvent(event);event.recycle()
            }
            // Cover a pending repeat, a live left-delete preview, and an armed clear.
            for(mode in listOf("hold","swipe","clear")){
                gestures.clear();actions.clear()
                touch(MotionEvent.ACTION_DOWN,listOf(7))
                if(mode=="swipe")touch(MotionEvent.ACTION_MOVE,listOf(7),x=-100f)
                if(mode=="clear")touch(MotionEvent.ACTION_MOVE,listOf(7),y=-100f)
                if(mode=="swipe")assertTrue(gestures.any{!it.second})
                touch(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(7,11))
                if(mode=="swipe")assertEquals(Triple(0,true,true),gestures.last())
                val afterCancel=gestures.toList()
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
                val liftedIndex=if(activeLiftsFirst)0 else 1
                touch(MotionEvent.ACTION_POINTER_UP or (liftedIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),listOf(7,11))
                val remaining=listOf(if(activeLiftsFirst)11 else 7)
                touch(MotionEvent.ACTION_MOVE,remaining,x=-200f)
                touch(MotionEvent.ACTION_MOVE,remaining,y=-200f)
                touch(MotionEvent.ACTION_UP,remaining,y=-200f)
                assertEquals(afterCancel,gestures);assertEquals(0,clears);assertEquals(0,words);assertTrue(actions.isEmpty())
            }
            touch(MotionEvent.ACTION_DOWN,listOf(7));touch(MotionEvent.ACTION_UP,listOf(7))
            assertEquals(listOf(ImeKeyAction.Backspace),actions)
        }
    }
    @Test fun displayBrushNeverChangesRecognitionCoordinatesAndCancelDropsStroke(){
        val activity=Robolectric.buildActivity(Activity::class.java).setup()
        try{
            val c=activity.get();val prefs=c.getSharedPreferences("openless_ime_ui",0)
            val outputs=mutableListOf<List<List<Pair<Float,Float>>>>()
            for(width in listOf(1,8)){
                prefs.edit().putInt("ime_ink_width",width).putInt("ime_ink_color",0xffa33b36.toInt()).putBoolean("ime_ink_fade",true).commit()
                val view=ImeHandwritingView(c){outputs.add(it)};c.setContentView(view);view.layout(0,0,200,100)
                fun touch(action:Int,time:Long,x:Float,y:Float){val e=MotionEvent.obtain(1,time,action,x,y,0);view.dispatchTouchEvent(e);e.recycle()}
                touch(MotionEvent.ACTION_DOWN,10,20f,20f);touch(MotionEvent.ACTION_MOVE,20,100f,50f);touch(MotionEvent.ACTION_UP,100,180f,80f)
                val field=view.javaClass.getDeclaredField("display").apply{isAccessible=true}
                val samples=(field.get(view) as List<*>).first() as List<*>
                val widths=samples.map{sample->sample!!.javaClass.getDeclaredField("width").apply{isAccessible=true}.getFloat(sample)}
                assertTrue(widths.all{it.isFinite()&&it>0});assertNotEquals(widths.first(),widths.last())
                view.draw(Canvas(Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888)))
                touch(MotionEvent.ACTION_DOWN,110,30f,30f);touch(MotionEvent.ACTION_CANCEL,120,40f,40f)
            }
            assertEquals(2,outputs.size);assertEquals(outputs[0],outputs[1]);assertEquals(listOf(.1f to .2f,.5f to .5f,.9f to .8f),outputs[0].single())
        }finally{activity.pause().stop().destroy()}
    }
}
