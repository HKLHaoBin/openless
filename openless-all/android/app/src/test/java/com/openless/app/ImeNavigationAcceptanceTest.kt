package com.openless.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29], application=Application::class)
class ImeNavigationAcceptanceTest {
    private fun all(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    @Test fun toolsExposeSizeAndPositionAndSlidersPersistAndNotify() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c = owner.get()
            var changes = 0
            val header = ImeKeyboardHeader(c,ImePalette.resolve(false),View(c),null,{},{},{},{})
            val panel = ImeTypingPanel(c,ImePalette.resolve(false),header,{},{},{false},{}, onDimensionsChanged={changes++})
            c.setContentView(panel)
            header.findViewWithTag<View>("ime-toolbar-more").performClick()
            val tools = panel.findViewWithTag<View>("ime-tools-panel")
            all(tools).single { it.contentDescription == "键盘大小与位置" }.performClick()
            assertNotNull(panel.findViewWithTag<View>("ime-position-editor"))
            for ((key,progress,expected) in listOf(Triple("keyboard_height_dp",130,350),Triple("keyboard_raise_dp",40,40),Triple("ime_floating_x",70,70),Triple("ime_floating_y",30,30))) {
                val bar = panel.findViewWithTag<SeekBar>("ime-position-$key")
                val field = SeekBar::class.java.getDeclaredField("mOnSeekBarChangeListener").apply { isAccessible=true }
                val listener = field.get(bar) as SeekBar.OnSeekBarChangeListener
                listener.onProgressChanged(bar,progress,true)
                listener.onStopTrackingTouch(bar)
                assertEquals(expected,c.getSharedPreferences("openless_ime_ui",Context.MODE_PRIVATE).getInt(key,-1))
            }
            assertEquals(4,changes)
            all(panel.findViewWithTag("ime-position-editor")).filterIsInstance<TextView>().single { it.text == "恢复默认" }.performClick()
            assertFalse(c.getSharedPreferences("openless_ime_ui",0).contains("keyboard_height_dp"))
            assertEquals(5,changes)
        }
    }

    @Test fun emojiHasBothBackRoutesEvenFromSymbolsAndWithCandidates() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get()
            val header=ImeKeyboardHeader(c,ImePalette.resolve(false),View(c),null,{},{},{},{})
            val panel=ImeTypingPanel(c,ImePalette.resolve(false),header,{},{},{false},{})
            c.setContentView(panel)
            panel.renderKeyboard(ImeKeyboardLayer.SYMBOLS,ImeTypingLanguage.ENGLISH,ImeLetterCase.LOWER,"Enter",false)
            panel.submitCandidates(listOf(ImeTypingPanel.Candidate("你好",{})),"ni")
            repeat(2) { route ->
                panel.openTool("kaomoji")
                val emoji=panel.findViewWithTag<View>("ime-kaomoji-panel")
                assertNotNull(emoji)
                val more=header.findViewWithTag<View>("ime-toolbar-more")
                assertEquals("收起面板",more.contentDescription)
                assertTrue(more.isShown)
                assertTrue(header.findViewWithTag<View>("ime-toolbar-hide").isShown)
                // No full-width symbol shortcut row may cover the header.
                assertEquals(View.GONE,panel.findViewWithTag<View>("ime-symbol-shortcuts").visibility)
                val back=all(emoji).single { it.contentDescription == "返回" }
                assertTrue(back.isShown)
                if(route==0) more.performClick() else back.performClick()
                assertNull(panel.findViewWithTag<View>("ime-kaomoji-panel"))
                assertEquals("OpenLess 工具",more.contentDescription)
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun squareBrandRendersDarkMarkAndBlueDashNotWhiteWordmarkInBothThemes() {
        Robolectric.buildActivity(Activity::class.java).setup().use { owner ->
            val c=owner.get()
            for(dark in listOf(false,true)) {
                val whiteWordmark=Bitmap.createBitmap(300,60,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                val header=ImeKeyboardHeader(c,ImePalette.resolve(dark),View(c),whiteWordmark,{},{},{},{})
                c.setContentView(header)
                header.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(150,View.MeasureSpec.EXACTLY))
                header.layout(0,0,1080,150)
                val logo=header.findViewWithTag<View>("ime-toolbar-more")
                assertEquals(logo.width,logo.height)
                val rendered=Bitmap.createBitmap(logo.width,logo.height,Bitmap.Config.ARGB_8888)
                logo.draw(Canvas(rendered))
                val pixels=IntArray(logo.width*logo.height)
                rendered.getPixels(pixels,0,logo.width,0,0,logo.width,logo.height)
                assertTrue("dark OpenLess ring",pixels.count { Color.alpha(it)>200 && Color.red(it)<100 && Color.green(it)<110 && Color.blue(it)<130 }>100)
                assertTrue("blue OpenLess dash",pixels.count { Color.alpha(it)>200 && Color.blue(it)>180 && Color.blue(it)>Color.red(it)+50 }>20)
                header.setPanelExpanded(true)
                assertEquals("收起面板",logo.contentDescription)
            }
        }
    }
}
