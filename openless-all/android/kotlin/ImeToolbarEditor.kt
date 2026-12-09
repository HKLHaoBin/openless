package com.openless.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Pinned occupied slots above a separate, scrollable tool catalogue. */
internal class ImeToolbarEditor(
    context: Context,
    private val palette: ImePalette,
    private val prefs: SharedPreferences,
    private val onClose: () -> Unit = {},
    private val onChanged: () -> Unit,
) : LinearLayout(context) {
    private var selected: String? = null
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun round(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(value: String, size: Float = 12f) = TextView(context).apply {
        this.text = value; textSize = size; setTextColor(palette.text); gravity = Gravity.CENTER
    }
    init { tag = "ime-toolbar-editor"; orientation = VERTICAL; isClickable = true; setBackgroundColor(palette.surface); render() }
    private fun save(visible: List<String>) {
        val rest = ImeToolbarConfig.order(prefs).filterNot { it in visible }
        prefs.edit().putString("ime_toolbar_order", (visible + rest).joinToString(","))
            .putString("ime_toolbar_hidden", (ImeToolbarConfig.labels.keys - visible.toSet()).joinToString(",")).apply()
        onChanged(); render()
    }
    private fun render() {
        val catalogueOffset = findViewWithTag<ScrollView>("ime-toolbar-catalog-scroll")?.scrollY ?: 0
        removeAllViews()
        val visible = ImeToolbarConfig.visible(prefs)
        if (selected !in visible) selected = visible.firstOrNull()
        val slots = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)); tag = "ime-toolbar-slots" }
        visible.forEach { id -> slots.addView(slot(id, id == selected) {
            selected = id; render()
        }, LayoutParams(dp(if (id == "voice") 112 else 54), dp(54)).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        if (visible.size < ImeToolbarConfig.MAX_VISIBLE) slots.addView(text("＋\n添加工具").apply {
            background = round(palette.key, 18)
            setOnClickListener { findViewWithTag<View>("ime-toolbar-catalog")?.requestFocus() }
        }, LayoutParams(dp(64), dp(44)))
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(text("✓", 25f).apply {
            tag = "ime-toolbar-editor-done"; contentDescription = "完成定制工具栏"
            setTextColor(android.graphics.Color.WHITE); background = round(palette.accent, 24)
            setOnClickListener { onClose() }
        }, LayoutParams(dp(44), dp(44)).apply { setMargins(dp(10), 0, dp(2), 0) })
        top.addView(HorizontalScrollView(context).apply {
            tag = "ime-toolbar-slot-scroll"; isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER
            addView(slots)
            addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    v.removeOnLayoutChangeListener(this)
                    slots.findViewWithTag<View>("ime-toolbar-slot-$selected")?.let { tile ->
                        scrollTo((tile.right - width + dp(8)).coerceAtLeast(0), 0)
                    }
                }
            })
        }, LayoutParams(0, dp(64), 1f))
        addView(top, LayoutParams(-1, dp(64)))
        val actions = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun action(title: String, name: String, enabled: Boolean, run: () -> Unit) {
            actions.addView(text(title).apply {
                tag = name; isEnabled = enabled; alpha = if (enabled) 1f else .35f
                contentDescription = "${selected?.let { ImeToolbarConfig.labels[it] }.orEmpty()} $title"
                background = round(palette.key, 12); setOnClickListener { run() }
            }, LayoutParams(0, dp(32), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        val index = visible.indexOf(selected)
        fun move(delta: Int) {
            if (index + delta !in visible.indices) return
            val next = visible.toMutableList(); java.util.Collections.swap(next, index, index + delta); save(next)
        }
        action("← 向前", "ime-toolbar-move-left", index > 0) { move(-1) }
        action("移除", "ime-toolbar-remove", index >= 0) { save(visible.filterNot { it == selected }) }
        action("向后 →", "ime-toolbar-move-right", index >= 0 && index < visible.lastIndex) { move(1) }
        addView(actions, LayoutParams(-1, dp(34)))
        addView(text("已添加 ${visible.size}/${ImeToolbarConfig.MAX_VISIBLE} · 点按槽位排序，点 − 移除", 11f).apply { setTextColor(palette.secondaryText) }, LayoutParams(-1, dp(26)))
        val grid = LinearLayout(context).apply {
            orientation = VERTICAL; tag = "ime-toolbar-catalog"
            background = round(palette.key, 20); setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        ImeToolbarConfig.order(prefs).chunked(4).forEach { group ->
            val row = LinearLayout(context)
            group.forEach { id ->
                val added = id in visible
                row.addView(tile(id, added) {
                    if (added) { selected = id; save(visible.filterNot { it == id }) }
                    else if (visible.size < ImeToolbarConfig.MAX_VISIBLE) { selected = id; save(visible + id) }
                    else announceForAccessibility("工具栏已满，请先移除一项")
                }.apply {
                    isEnabled = added || visible.size < ImeToolbarConfig.MAX_VISIBLE
                    alpha = if (isEnabled) 1f else .45f
                }, LayoutParams(0, dp(88), 1f))
            }
            repeat(4 - group.size) { row.addView(View(context), LayoutParams(0, dp(88), 1f)) }
            grid.addView(row)
        }
        addView(ScrollView(context).apply {
            tag = "ime-toolbar-catalog-scroll"; isFillViewport = true; overScrollMode = OVER_SCROLL_NEVER
            background = round(palette.key, 20); clipToOutline = true; clipToPadding = true
            addView(grid, android.view.ViewGroup.LayoutParams(-1, -2))
            addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    v.removeOnLayoutChangeListener(this); scrollTo(0, catalogueOffset)
                }
            })
        }, LayoutParams(-1, 0, 1f).apply { setMargins(dp(12), 0, dp(12), dp(8)) })
    }
    private fun slot(id: String, active: Boolean, click: () -> Unit): View {
        val title = ImeToolbarConfig.labels.getValue(id)
        return FrameLayout(context).apply {
            tag = "ime-toolbar-slot-$id"; contentDescription = "$title，点按选择排序"; isFocusable = true
            val pill = LinearLayout(context).apply {
                gravity = Gravity.CENTER
                background = round(if (active) androidx.core.graphics.ColorUtils.blendARGB(palette.key, palette.accent, .16f) else palette.key, 24)
                setOnClickListener { click() }
            }
            pill.addView(object : View(context) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(canvas: Canvas) {
                    paint.color = if (active) palette.accent else palette.text
                    ImeIcons.tool(canvas, paint, id, width / 2f, height / 2f, dp(24).toFloat())
                }
            }, LayoutParams(dp(38), dp(44)))
            if (id == "voice") pill.addView(text("语音输入", 12f), LayoutParams(-2, dp(44)).apply { marginEnd = dp(10) })
            addView(pill, FrameLayout.LayoutParams(-1, dp(44), Gravity.CENTER))
            setOnClickListener { click() }
            addView(text("−", 12f).apply {
                tag = "ime-toolbar-delete-$id"; contentDescription = "移除$title"; setTextColor(android.graphics.Color.WHITE)
                background = round(palette.auxiliary, 10)
                setOnClickListener { save(ImeToolbarConfig.visible(prefs).filterNot { it == id }) }
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END))
        }
    }
    private fun tile(id: String, active: Boolean, click: () -> Unit): View {
        val title = ImeToolbarConfig.labels.getValue(id)
        return FrameLayout(context).apply {
            tag = "ime-toolbar-option-$id"
            contentDescription = title + if (active) "，已添加，点按移除" else "，点按添加"
            isFocusable = true; setOnClickListener { click() }
            val column = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(3), dp(5), dp(3), dp(3)) }
            column.addView(object : View(context) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                init { background = round(if (active) androidx.core.graphics.ColorUtils.blendARGB(palette.key, palette.accent, .16f) else palette.surface, 24); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
                override fun onDraw(canvas: Canvas) {
                    paint.color = if (active) palette.accent else palette.text
                    ImeIcons.tool(canvas, paint, id, width / 2f, height / 2f, dp(24).toFloat())
                }
            }, LayoutParams(dp(44), dp(44)))
            column.addView(text(title, 11f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LayoutParams(-1, dp(26)))
            addView(column, FrameLayout.LayoutParams(-1, -1))
            if (active) addView(text("✓").apply { setTextColor(palette.accent) }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END))
        }
    }
}
