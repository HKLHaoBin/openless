package com.openless.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

internal class ImeKeyboardHeader(
    context: Context,
    private val palette: ImePalette,
    modeBar: View,
    bitmap: Bitmap?,
    onSettings: () -> Unit,
    onKeyboardSettings: () -> Unit,
    private val onModeStep: (Int) -> Unit,
    private val onHide: () -> Unit,
    private val onVoice: () -> Unit = {},
) : LinearLayout(context) {
    val indicator: View
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val gesture = ImeGestureSession(touchSlop)
    private var dispatchGeneration = 0L
    private var pulse: ObjectAnimator? = null
    private var ready = true

    var onTools: (() -> Unit)? = null
    var onAi: (() -> Unit)? = null
    var onTranslation: (() -> Unit)? = null
    private var toolsPopup: android.widget.PopupWindow? = null

    private fun roundButton(symbol: String, description: String, action: () -> Unit) = object : TextView(context) {
        private val iconPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: android.graphics.Canvas) {
            iconPaint.color = currentTextColor
            when {
                symbol.startsWith("♩") -> {
                    val scale = width / 256f
                    ImeIcons.microphone(canvas, iconPaint, 42f * scale, height / 2f, 45f * scale)
                    iconPaint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    iconPaint.textSize = textSize
                    canvas.drawText("语音输入", 77f * scale, height/2f-(iconPaint.fontMetrics.ascent+iconPaint.fontMetrics.descent)/2f, iconPaint)
                }
                symbol == "⌄" -> ImeIcons.chevron(canvas, iconPaint, width/2f, height/2f, width*.52f)
                symbol == "⌘" -> {
                    val unit = width * .12f
                    for (row in 0..2) for (column in 0..2) {
                        val left = width*.27f + column*unit*1.5f
                        val top = height*.27f + row*unit*1.5f
                        canvas.drawRoundRect(left, top, left+unit, top+unit, unit*.2f, unit*.2f, iconPaint)
                    }
                }
                else -> super.onDraw(canvas)
            }
        }
    }.apply {
        text = symbol
        textSize = 23f
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextColor(palette.secondaryText)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(palette.key) }
        contentDescription = description
        isFocusable = true
        setOnClickListener { action() }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(22), dp(8), dp(22), dp(8))
        tag = "ime-compact-toolbar"
        // Modes remain available on demand, never as a permanent second header row.
        val menu = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(palette.surface) }
            addView(modeBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
            addView(TextView(context).apply {
                text = "输入法设置"; textSize = 16f; gravity = Gravity.CENTER; setTextColor(palette.text)
                setOnClickListener { toolsPopup?.dismiss(); onKeyboardSettings() }
                setOnLongClickListener { toolsPopup?.dismiss(); onSettings(); true }
            }, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        }
        val menuButton = roundButton("⌘", "键盘工具 / Keyboard tools") {
            if (onTools != null) onTools?.invoke() else showModeMenu()
        }.apply { tag = "ime-toolbar-more"; setTextColor(palette.accent) }
        toolsPopup = android.widget.PopupWindow(menu, dp(310), LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
        }
        addView(menuButton, LayoutParams(dp(30), dp(30)))
        indicator = View(context).apply {
            visibility = GONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        }
        addView(indicator, LayoutParams(0, 0))
        addView(View(context), LayoutParams(0, 1, 1f))
        addView(roundButton("♩ 语音输入", "语音输入 / Voice input", onVoice).apply {
            tag = "ime-toolbar-voice"; textSize = 15f; setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(palette.key) }
        }, LayoutParams(dp(88), dp(30)))
        addView(roundButton("✧", "AI 面板") { onAi?.invoke() ?: onKeyboardSettings() }, LayoutParams(dp(30), dp(30)).apply { marginStart = dp(10) })
        addView(roundButton("文ᴬ", "翻译输入") { onTranslation?.invoke() ?: onKeyboardSettings() }.apply { textSize = 15f }, LayoutParams(dp(30), dp(30)).apply { marginStart = dp(10) })
        addView(roundButton("⌄", "收起键盘 / Hide keyboard", onHide).apply { tag = "ime-toolbar-hide" }, LayoutParams(dp(30), dp(30)).apply { marginStart = dp(10) })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val scale = View.MeasureSpec.getSize(widthMeasureSpec) / 1080f
        setPadding((68 * scale).toInt(), 0, (68 * scale).toInt(), 0)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val params = child.layoutParams as LayoutParams
            if (child is TextView) {
                params.width = ((if (child.tag == "ime-toolbar-voice") 256 else 90) * scale).toInt()
                params.height = (90 * scale).toInt()
                params.marginStart = (if (i > 3) 36 * scale else 0f).toInt()
                child.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (if (child.tag == "ime-toolbar-voice") 37f else 48f) * scale)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun showModeMenu() {
        if (isAttachedToWindow) toolsPopup?.showAsDropDown(this)
    }

    fun renderLink(color: Int, healthy: Boolean) {
        ready = healthy
        (indicator.background as GradientDrawable).apply {
            setColor(color)
            setStroke(if (Color.luminance(color) > 0.75 && Color.luminance(palette.surface) > 0.5) dp(1) else 0, palette.separator)
        }
        pulse?.duration = if (ready) 1800L else 900L
        ensurePulse()
    }

    private fun ensurePulse() {
        if (indicator.visibility != VISIBLE || !isAttachedToWindow || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
            pulse?.cancel()
            pulse = null
            indicator.alpha = 1f
            return
        }
        if (pulse?.isRunning == true) return
        pulse = ObjectAnimator.ofFloat(indicator, View.ALPHA, 1f, 0.4f).apply {
            duration = if (ready) 1800L else 900L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancelInteractions()
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ++dispatchGeneration
                gesture.begin(event.x, event.y, horizontal = true, down = true)
            }
            MotionEvent.ACTION_MOVE -> if (gesture.move(event.x, event.y) != ImeGestureSession.Axis.NONE) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
        }
        return gesture.axis != ImeGestureSession.Axis.NONE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancelInteractions()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> gesture.move(event.x, event.y)
            MotionEvent.ACTION_UP -> {
                val direction = gesture.release(event.x, event.y, maxOf(width / 3f, touchSlop), dp(100).toFloat())
                val generation = dispatchGeneration
                post {
                    if (generation == dispatchGeneration && isAttachedToWindow && isShown) {
                        when (direction) {
                            ImeGestureSession.Direction.LEFT -> onModeStep(1)
                            ImeGestureSession.Direction.RIGHT -> onModeStep(-1)
                            ImeGestureSession.Direction.DOWN -> onHide()
                            else -> Unit
                        }
                    }
                }
            }
        }
        return true
    }

    fun cancelInteractions() {
        ++dispatchGeneration
        toolsPopup?.dismiss()
        gesture.cancel()
        pulse?.cancel()
        pulse = null
        indicator.alpha = 1f
        fun cancel(view: View) {
            view.isPressed = false
            view.cancelPendingInputEvents()
            view.cancelLongPress()
            if (view is ViewGroup) for (index in 0 until view.childCount) cancel(view.getChildAt(index))
        }
        cancel(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensurePulse()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) { pulse?.cancel(); pulse = null }
        else if (isAttachedToWindow) ensurePulse()
    }

    override fun onDetachedFromWindow() {
        cancelInteractions()
        pulse?.cancel()
        pulse = null
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
