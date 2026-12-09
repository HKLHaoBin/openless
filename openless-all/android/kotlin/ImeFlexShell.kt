package com.openless.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import kotlin.math.abs

/** One presentation owner for every IME page, including stroke, voice and tool pages.
 * The transparent full-height floating window reserves no editor space; only the
 * actual child rectangle is exposed as touchable by the service.
 */
internal class ImeFlexShell(context: Context, private val content: View) : ViewGroup(context), SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE)
    private val density get() = resources.displayMetrics.density
    private val form get() = ImeKeyboardForm.entries.firstOrNull { it.name == prefs.getString("ime_keyboard_form", "Normal") } ?: ImeKeyboardForm.Normal
    val floating get() = form == ImeKeyboardForm.Floating
    var onBoundsChanged: (() -> Unit)? = null
    private var offsetX = prefs.getInt("ime_floating_x", 50) / 100f
    // Vertical preference is distance ABOVE the bottom, not padding above the keys.
    private var lift = prefs.getInt("ime_floating_y", 0) * density
    private var downX = 0f; private var downY = 0f
    private var originX = 0f; private var originLift = 0f
    private var eligible = false; private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val handControls = android.widget.LinearLayout(context).apply {
        orientation=android.widget.LinearLayout.VERTICAL; tag="ime-shell-onehand-controls"
        fun button(text:String,action:()->Unit) = android.widget.TextView(context).apply {
            this.text=text;gravity=android.view.Gravity.CENTER;setTextColor(ImePalette.resolve(false).text)
            setBackgroundColor(ImePalette.resolve(false).surface);setOnClickListener { action() }
        }
        addView(button("⇄\n切换手位") { prefs.edit().putString("ime_keyboard_form",if(form==ImeKeyboardForm.Right)"Left" else "Right").apply() },android.widget.LinearLayout.LayoutParams(-1,0,1f))
        addView(button("↔\n退出单手") { prefs.edit().putString("ime_keyboard_form","Normal").apply() },android.widget.LinearLayout.LayoutParams(-1,0,1f))
    }
    init { tag = "ime-flex-shell"; addView(content);addView(handControls); clipChildren = false }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); prefs.registerOnSharedPreferenceChangeListener(this) }
    override fun onDetachedFromWindow() { prefs.unregisterOnSharedPreferenceChangeListener(this); eligible=false; dragging=false; super.onDetachedFromWindow() }
    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key in listOf("ime_keyboard_form", "ime_floating_x", "ime_floating_y")) {
            offsetX=prefs.getInt("ime_floating_x",50)/100f; lift=prefs.getInt("ime_floating_y",0)*density
            requestLayout(); onBoundsChanged?.invoke()
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w=MeasureSpec.getSize(widthMeasureSpec)
        val fraction=when(form) { ImeKeyboardForm.Floating -> .80f; ImeKeyboardForm.Left, ImeKeyboardForm.Right -> .78f; else -> 1f }
        val cw=(w*fraction).toInt()
        content.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED))
        val desired=if(floating) (resources.displayMetrics.heightPixels-48*density).toInt().coerceAtLeast(content.measuredHeight) else content.measuredHeight
        val h=resolveSize(desired,heightMeasureSpec)
        if(content.measuredHeight>h)content.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY))
        handControls.visibility=if(form==ImeKeyboardForm.Left || form==ImeKeyboardForm.Right)VISIBLE else GONE
        if(handControls.visibility==VISIBLE)handControls.measure(MeasureSpec.makeMeasureSpec((w-cw).coerceAtLeast(0),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(minOf(h,(160*density).toInt()),MeasureSpec.EXACTLY))
        setMeasuredDimension(w,h)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        val gap=(width-content.measuredWidth).coerceAtLeast(0)
        val x=when(form) { ImeKeyboardForm.Right -> gap; ImeKeyboardForm.Floating -> (gap*offsetX.coerceIn(0f,1f)).toInt(); else -> 0 }
        val room=(height-content.measuredHeight).coerceAtLeast(0)
        lift=lift.coerceIn(0f,room.toFloat())
        val y=if(floating)room-lift.toInt() else 0
        content.layout(x,y,x+content.measuredWidth,y+content.measuredHeight)
        if(handControls.visibility==VISIBLE) {
            val hx=if(form==ImeKeyboardForm.Right)0 else content.right
            val hy=(height-handControls.measuredHeight)/2
            handControls.layout(hx,hy,hx+handControls.measuredWidth,hy+handControls.measuredHeight)
        }
        onBoundsChanged?.invoke()
    }
    fun touchBounds()=Rect(content.left,content.top,content.right,content.bottom)
    private fun toolbarHit(x:Float,y:Float):Boolean {
        fun visit(v:View):Boolean {
            if(v.visibility!=VISIBLE)return false
            if(v is ImeKeyboardHeader) {
                val rect=Rect(0,0,v.width,v.height); offsetDescendantRectToMyCoords(v,rect)
                return rect.contains(x.toInt(),y.toInt())
            }
            return v is ViewGroup && (0 until v.childCount).any { visit(v.getChildAt(it)) }
        }
        return visit(content)
    }
    override fun requestDisallowInterceptTouchEvent(disallowIntercept:Boolean) {
        // Toolbar scrolling/voice children must not steal the floating drag stream.
        if(floating && eligible && disallowIntercept)return
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
    override fun onInterceptTouchEvent(e:MotionEvent):Boolean {
        if(!floating)return false
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { eligible=toolbarHit(e.x,e.y);dragging=false;downX=e.x;downY=e.y;originX=offsetX;originLift=lift }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> { eligible=false;dragging=false }
            MotionEvent.ACTION_MOVE -> if(eligible && (abs(e.x-downX)>slop || abs(e.y-downY)>slop)) { dragging=true;parent?.requestDisallowInterceptTouchEvent(true);return true }
        }
        return dragging
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!dragging)return false
        when(e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                offsetX=(originX+(e.x-downX)/(width-content.width).coerceAtLeast(1)).coerceIn(0f,1f)
                lift=(originLift-(e.y-downY)).coerceIn(0f,(height-content.height).coerceAtLeast(0).toFloat())
                requestLayout()
            }
            MotionEvent.ACTION_UP -> { prefs.edit().putInt("ime_floating_x",(offsetX*100).toInt()).putInt("ime_floating_y",(lift/density).toInt()).apply();dragging=false;eligible=false;parent?.requestDisallowInterceptTouchEvent(false) }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN -> { dragging=false;eligible=false;parent?.requestDisallowInterceptTouchEvent(false) }
        }
        return true
    }
}
