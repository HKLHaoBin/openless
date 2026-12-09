package com.openless.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Owns the actual interactive rectangle for every IME page. Floating size is
 * independent of docked height; corner grips overlay the content, never extend it. */
internal class ImeFlexShell(context: Context, private val content: View) : ViewGroup(context), SharedPreferences.OnSharedPreferenceChangeListener {
    private val prefs = context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE)
    private val density get() = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).toInt()
    private val form get() = ImeKeyboardForm.entries.firstOrNull { it.name == prefs.getString("ime_keyboard_form", "Normal") } ?: ImeKeyboardForm.Normal
    val floating get() = form == ImeKeyboardForm.Floating
    var onBoundsChanged: (() -> Unit)? = null
    private var offsetX = prefs.getInt("ime_floating_x", 50) / 100f
    private var lift = prefs.getInt("ime_floating_y", 0) * density
    private var floatingWidth = prefs.getInt("ime_floating_width_dp", 0)
    private var floatingHeight = prefs.getInt("ime_floating_height_dp", 0)
    private var downX = 0f; private var downY = 0f
    private var originX = 0f; private var originLift = 0f
    private var originBounds = Rect()
    private var eligible = false; private var dragging = false
    private var resizing = false
    private var resizeLeft = false
    private var resizeTop = false
    private var resizeBounds: Rect? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val palette get() = ImePalette.resolve(when (prefs.getString("theme_mode", null)) {
        "dark" -> true
        "light" -> false
        else -> resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_NO
    })
    private val corners = listOf("top-left", "top-right", "bottom-left", "bottom-right").mapIndexed { index, name ->
        TextView(context).apply {
            tag = "ime-resize-$name"
            text = listOf("⌜", "⌝", "⌞", "⌟")[index]
            textSize = 18f; gravity = android.view.Gravity.CENTER
            contentDescription = "拖动${listOf("左上", "右上", "左下", "右下")[index]}角调整键盘大小"
        }
    }
    private val handControls = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; tag = "ime-shell-onehand-controls"
        fun button(text: String, action: () -> Unit) = TextView(context).apply {
            this.text = text; gravity = android.view.Gravity.CENTER
            setTextColor(palette.text); setBackgroundColor(palette.surface); setOnClickListener { action() }
        }
        addView(button("⇄\n切换手位") { prefs.edit().putString("ime_keyboard_form", if (form == ImeKeyboardForm.Right) "Left" else "Right").apply() }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(button("↔\n退出单手") { prefs.edit().putString("ime_keyboard_form", "Normal").apply() }, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    init { tag = "ime-flex-shell"; addView(content); addView(handControls); corners.forEach { addView(it) }; clipChildren = true }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); prefs.registerOnSharedPreferenceChangeListener(this) }
    override fun onDetachedFromWindow() { prefs.unregisterOnSharedPreferenceChangeListener(this); finishGesture(false); super.onDetachedFromWindow() }
    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == "ime_keyboard_form" || key?.startsWith("ime_floating_") == true) {
            offsetX = prefs.getInt("ime_floating_x", 50) / 100f
            lift = prefs.getInt("ime_floating_y", 0) * density
            floatingWidth = prefs.getInt("ime_floating_width_dp", 0)
            floatingHeight = prefs.getInt("ime_floating_height_dp", 0)
            requestLayout(); onBoundsChanged?.invoke()
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) resources.displayMetrics.heightPixels - dp(48) else MeasureSpec.getSize(heightMeasureSpec)
        val cw = when (form) {
            ImeKeyboardForm.Floating -> (resizeBounds?.width() ?: if (floatingWidth > 0) dp(floatingWidth) else (w * .8f).toInt()).coerceIn(minOf(w, dp(240)), w)
            ImeKeyboardForm.Left, ImeKeyboardForm.Right -> (w * .78f).toInt()
            else -> w
        }
        val maxHeight = available.coerceAtLeast(1)
        val chosenHeight = resizeBounds?.height() ?: if (floatingHeight > 0) dp(floatingHeight) else 0
        val heightSpec = if (floating && chosenHeight > 0) MeasureSpec.makeMeasureSpec(chosenHeight.coerceIn(minOf(dp(220), maxHeight), minOf(dp(520), maxHeight)), MeasureSpec.EXACTLY) else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        content.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), heightSpec)
        if (content.measuredHeight > maxHeight) content.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.EXACTLY))
        val h = resolveSize(if (floating) available else content.measuredHeight, heightMeasureSpec)
        corners.forEach {
            it.visibility = if (floating) VISIBLE else GONE
            it.setTextColor(palette.accent)
            it.measure(MeasureSpec.makeMeasureSpec(dp(24), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(24), MeasureSpec.EXACTLY))
        }
        handControls.visibility = if (form == ImeKeyboardForm.Left || form == ImeKeyboardForm.Right) VISIBLE else GONE
        if (handControls.visibility == VISIBLE) handControls.measure(MeasureSpec.makeMeasureSpec((w - cw).coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(minOf(h, dp(160)), MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val gap = (width - content.measuredWidth).coerceAtLeast(0)
        val room = (height - content.measuredHeight).coerceAtLeast(0)
        lift = lift.coerceIn(0f, room.toFloat())
        val x = when (form) { ImeKeyboardForm.Right -> gap; ImeKeyboardForm.Floating -> resizeBounds?.left?.coerceIn(0, gap) ?: (gap * offsetX.coerceIn(0f, 1f)).toInt(); else -> 0 }
        val y = if (floating) resizeBounds?.top?.coerceIn(0, room) ?: (room - lift.toInt()) else 0
        content.layout(x, y, x + content.measuredWidth, y + content.measuredHeight)
        if (floating) corners.forEachIndexed { index, grip ->
            val gx = if (index % 2 == 0) content.left else content.right - grip.measuredWidth
            val gy = if (index < 2) content.top else content.bottom - grip.measuredHeight
            grip.layout(gx, gy, gx + grip.measuredWidth, gy + grip.measuredHeight)
        }
        if (handControls.visibility == VISIBLE) {
            val hx = if (form == ImeKeyboardForm.Right) 0 else content.right
            val hy = (height - handControls.measuredHeight) / 2
            handControls.layout(hx, hy, hx + handControls.measuredWidth, hy + handControls.measuredHeight)
        }
        onBoundsChanged?.invoke()
    }
    fun touchBounds() = Rect(content.left, content.top, content.right, content.bottom)
    private fun toolbarHit(x: Float, y: Float): Boolean {
        fun visit(v: View): Boolean {
            if (v.visibility != VISIBLE) return false
            if (v is ImeKeyboardHeader) {
                val rect = Rect(0, 0, v.width, v.height); offsetDescendantRectToMyCoords(v, rect)
                return rect.contains(x.toInt(), y.toInt())
            }
            return v is ViewGroup && (0 until v.childCount).any { visit(v.getChildAt(it)) }
        }
        return visit(content)
    }
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (floating && eligible && disallowIntercept) return
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!floating) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resizing = corners.any { e.x >= it.left && e.x < it.right && e.y >= it.top && e.y < it.bottom }
                eligible = resizing || toolbarHit(e.x, e.y); dragging = false
                resizeLeft = e.x < (content.left + content.right) / 2f
                resizeTop = e.y < (content.top + content.bottom) / 2f
                downX = e.x; downY = e.y; originX = offsetX; originLift = lift
                originBounds = Rect(content.left, content.top, content.right, content.bottom)
                if (resizing) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); return true }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> finishGesture(true)
            MotionEvent.ACTION_MOVE -> if (eligible && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true); return true }
        }
        return dragging
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (resizing) {
                    val dx = (e.x - downX).toInt(); val dy = (e.y - downY).toInt()
                    val maxW = if (resizeLeft) originBounds.right else width - originBounds.left
                    val newW = (originBounds.width() + if (resizeLeft) -dx else dx).coerceIn(minOf(dp(240), maxW), maxW)
                    val maxH = (if (resizeTop) originBounds.bottom else height - originBounds.top).coerceAtLeast(1)
                    val newH = (originBounds.height() + if (resizeTop) -dy else dy).coerceIn(minOf(dp(220), maxH), minOf(dp(520), maxH))
                    val x = if (resizeLeft) originBounds.right - newW else originBounds.left
                    val y = if (resizeTop) originBounds.bottom - newH else originBounds.top
                    resizeBounds = Rect(x, y, x + newW, y + newH)
                } else {
                    offsetX = (originX + (e.x - downX) / (width - content.width).coerceAtLeast(1)).coerceIn(0f, 1f)
                    lift = (originLift - (e.y - downY)).coerceIn(0f, (height - content.height).coerceAtLeast(0).toFloat())
                }
                requestLayout()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> finishGesture(true)
        }
        return true
    }
    private fun finishGesture(persist: Boolean) {
        if (dragging && persist) {
            resizeBounds?.let {
                floatingWidth = (it.width() / density).toInt(); floatingHeight = (it.height() / density).toInt()
                offsetX = it.left.toFloat() / (width - it.width()).coerceAtLeast(1)
                lift = (height - it.bottom).coerceAtLeast(0).toFloat()
            }
            prefs.edit().putInt("ime_floating_width_dp", floatingWidth).putInt("ime_floating_height_dp", floatingHeight)
                .putInt("ime_floating_x", (offsetX * 100).toInt()).putInt("ime_floating_y", (lift / density).toInt()).apply()
        }
        resizeBounds = null; dragging = false; eligible = false; resizing = false
        parent?.requestDisallowInterceptTouchEvent(false)
        requestLayout()
    }
}
