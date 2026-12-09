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
    private val bitmap: Bitmap?,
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
    private val brandIcon = runCatching { context.packageManager.getApplicationIcon(context.applicationInfo) }.getOrNull()
    private var toolsPopup: android.widget.PopupWindow? = null
    private var expanded = false
    private var logo: TextView? = null
    private val shortcuts = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    var onToolbarAction: ((String) -> Unit)? = null
    fun setCandidatesActive(value:Boolean) {
        shortcuts.visibility=if(value)INVISIBLE else VISIBLE
        findViewWithTag<View>("ime-toolbar-hide")?.visibility=if(value)INVISIBLE else VISIBLE
    }
    fun setPanelExpanded(value: Boolean) {
        expanded = value
        logo?.contentDescription = if (value) "收起面板" else "OpenLess 工具"
        logo?.invalidate()
    }
    fun refreshToolbar() {
        cancelVoiceHold?.invoke()
        shortcuts.removeAllViews()
        val prefs = context.getSharedPreferences("openless_ime_ui", Context.MODE_PRIVATE)
        ImeToolbarConfig.visible(prefs).forEach { id ->
            shortcuts.addView(roundButton(when(id) { "voice" -> "♩ 语音输入"; "kaomoji" -> "☺"; "translation" -> "文ᴬ"; "polish" -> "✧"; "settings" -> "⚙"; "numbers" -> "123"; "language" -> "中英"; "clipboard" -> "▣"; "modes", "system" -> "⌨"; "floating" -> "▱"; "onehand" -> "◧"; "handwriting" -> "✎"; "traditional" -> "繁"; else -> "⋯" }, ImeToolbarConfig.labels.getValue(id)) {
                onToolbarAction?.invoke(id) ?: when(id) { "voice" -> onVoice(); "translation" -> onTranslation?.invoke(); "polish" -> onAi?.invoke(); else -> Unit }
            }.apply { tag = "ime-toolbar-$id" }, LayoutParams(dp(if(id=="voice")96 else 34), dp(32)).apply {marginStart=dp(6)})
        }
        requestLayout()
    }
    private var cancelVoiceHold: (() -> Unit)? = null
    fun bindVoiceHold(start: () -> Boolean, end: (Boolean) -> Unit) {
        cancelVoiceHold?.invoke()
        val voice = shortcuts.findViewWithTag<View>("ime-toolbar-voice") ?: return
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var held = false; var started = false; var y = 0f
        var pointer = MotionEvent.INVALID_POINTER_ID
        val hold = Runnable { if(pointer != MotionEvent.INVALID_POINTER_ID && voice.isAttachedToWindow && voice.isShown) { held = true; started = start() } }
        fun cancel() {
            handler.removeCallbacks(hold)
            pointer = MotionEvent.INVALID_POINTER_ID
            held = true
            val wasStarted = started; started = false
            voice.parent?.requestDisallowInterceptTouchEvent(false)
            if(wasStarted) end(true)
        }
        cancelVoiceHold = ::cancel
        voice.setOnTouchListener { view, event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { cancel(); pointer=event.getPointerId(0); held=false; started=false; y=event.rawY; view.parent?.requestDisallowInterceptTouchEvent(true); handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
                MotionEvent.ACTION_UP -> { handler.removeCallbacks(hold); val valid=pointer==event.getPointerId(0) && event.pointerCount==1; pointer=MotionEvent.INVALID_POINTER_ID; val wasStarted=started; started=false; if(wasStarted)end(!valid || y-event.rawY>dp(48)) else if(valid && !held)view.performClick(); view.parent?.requestDisallowInterceptTouchEvent(false) }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> cancel()
                MotionEvent.ACTION_MOVE -> if(event.pointerCount!=1 || event.findPointerIndex(pointer)<0)cancel()
            }
            true
        }
    }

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
                    if (expanded) ImeIcons.chevron(canvas, iconPaint, width/2f, height/2f, width*.52f)
                    else {
                        val bounds = android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat())
                        val radius = minOf(width, height) * .22f
                        val save = canvas.save()
                        canvas.clipPath(android.graphics.Path().apply { addRoundRect(bounds, radius, radius, android.graphics.Path.Direction.CW) })
                        // OEM launcher masks can be circles/squircles. Draw the original
                        // layers inside our own rounded square, not the launcher mask.
                        val adaptive = brandIcon as? android.graphics.drawable.AdaptiveIconDrawable
                        if(adaptive != null) {
                            listOfNotNull(adaptive.background, adaptive.foreground).forEach { layer ->
                                layer.setBounds(0,0,width,height); layer.draw(canvas)
                            }
                        } else if(bitmap != null) canvas.drawBitmap(bitmap, null, bounds, iconPaint)
                        else if(brandIcon != null) { brandIcon.setBounds(0,0,width,height); brandIcon.draw(canvas) }
                        else { iconPaint.textSize = width*.6f; iconPaint.textAlign = android.graphics.Paint.Align.CENTER; canvas.drawText("O", width/2f, height*.72f, iconPaint) }
                        canvas.restoreToCount(save)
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
        setTextColor(palette.text)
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
        }.apply {
            tag = "ime-toolbar-more"; setTextColor(palette.accent)
            background = GradientDrawable().apply { cornerRadius=dp(7).toFloat(); setColor(palette.key) }
        }
        toolsPopup = android.widget.PopupWindow(menu, dp(310), LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
        }
        logo = menuButton
        addView(menuButton, LayoutParams(dp(30), dp(30)))
        indicator = View(context).apply {
            visibility = GONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        }
        addView(indicator, LayoutParams(0, 0))
        addView(android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled=false; addView(shortcuts, ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.MATCH_PARENT))
        }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(12) })
        refreshToolbar()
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
        for (i in 0 until shortcuts.childCount) (shortcuts.getChildAt(i) as? TextView)?.apply {
            (layoutParams as LayoutParams).apply {width=((if(tag=="ime-toolbar-voice")256 else 90)*scale).toInt();height=(90*scale).toInt();marginStart=(22*scale).toInt()}
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (if(tag=="ime-toolbar-voice")37f else 43f)*scale)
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
                // Horizontal gestures belong to the scrollable toolbar, not mode switching.
                gesture.begin(event.x, event.y, horizontal = false, down = true)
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
        cancelVoiceHold?.invoke()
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
        if (visibility != VISIBLE) { cancelInteractions() }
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
