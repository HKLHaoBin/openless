package com.openless.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** A live, non-typing overlay on the docked keys, like the reference adjustment sheet.
 * Raw screen coordinates keep a drag stable while the IME itself moves/resizes. */
internal class ImeDockedPositionEditor(
    context: Context,
    private val prefs: SharedPreferences,
    private val onPreview: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()
    private val originalHeight = prefs.getInt("keyboard_height_dp", 300)
    private val originalRaise = prefs.getInt("keyboard_raise_dp", 0)
    private val hadHeight = prefs.contains("keyboard_height_dp")
    private val hadRaise = prefs.contains("keyboard_raise_dp")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = dp(2).toFloat() }
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 12f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var downY = 0f
    private var startHeight = 300
    private var startRaise = 0
    init {
        tag = "ime-position-editor"
        setWillNotDraw(false)
        setBackgroundColor(0x99000000.toInt())
        isClickable = true
        val top = handle("ime-position-height", "上下拖动调整键盘高度", true)
        addView(top, LayoutParams(-1, dp(32), Gravity.TOP))
        val bottom = handle("ime-position-raise", "上下拖动调整底部抬高", false)
        addView(bottom, LayoutParams(-1, dp(32), Gravity.BOTTOM))
        addView(status, LayoutParams(-1, dp(32), Gravity.TOP).apply { topMargin = dp(30) })
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun action(symbol: String, title: String, id: String, run: () -> Unit) {
            actions.addView(TextView(context).apply {
                text = "$symbol\n$title"; textSize = 22f; gravity = Gravity.CENTER
                setTextColor(Color.WHITE); contentDescription = title; tag = id
                isFocusable = true; setOnClickListener { run() }
            }, LinearLayout.LayoutParams(0, dp(88), 1f))
        }
        action("↶", "重置", "ime-position-reset") {
            prefs.edit().remove("keyboard_height_dp").remove("keyboard_raise_dp").apply()
            preview()
        }
        action("×", "取消", "ime-position-cancel") {
            prefs.edit().apply {
                if (hadHeight) putInt("keyboard_height_dp", originalHeight) else remove("keyboard_height_dp")
                if (hadRaise) putInt("keyboard_raise_dp", originalRaise) else remove("keyboard_raise_dp")
            }.apply()
            onPreview(); onClose()
        }
        action("✓", "确定", "ime-position-confirm") { onClose() }
        addView(actions, LayoutParams(-1, dp(88), Gravity.CENTER).apply { leftMargin = dp(24); rightMargin = dp(24) })
        updateStatus()
    }
    private fun updateStatus() {
        status.text = "高度 ${OpenLessImeService.panelHeightDp(context)} · 底部抬高 ${OpenLessImeService.raiseHeightDp(context)}\n拖动顶部调高度 · 拖动底部移动位置"
    }
    private fun preview() { updateStatus(); onPreview(); invalidate() }
    private fun handle(id: String, description: String, height: Boolean) = View(context).apply {
        tag = id; contentDescription = description
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    startHeight = OpenLessImeService.panelHeightDp(context)
                    startRaise = OpenLessImeService.raiseHeightDp(context)
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = ((downY - event.rawY) / density).toInt()
                    if (height) prefs.edit().putInt("keyboard_height_dp", (startHeight + delta).coerceIn(220, 420)).apply()
                    else prefs.edit().putInt("keyboard_raise_dp", (startRaise + delta).coerceIn(0, 120)).apply()
                    preview()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
            }
            true
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (y in listOf(dp(10), height - dp(18))) {
            repeat(3) { i -> canvas.drawLine(width / 2f - dp(16), (y + dp(i * 3)).toFloat(), width / 2f + dp(16), (y + dp(i * 3)).toFloat(), paint) }
        }
        for (x in listOf(dp(10), width - dp(16))) {
            repeat(3) { i -> canvas.drawLine((x + dp(i * 3)).toFloat(), height / 2f - dp(14), (x + dp(i * 3)).toFloat(), height / 2f + dp(14), paint) }
        }
    }
}
