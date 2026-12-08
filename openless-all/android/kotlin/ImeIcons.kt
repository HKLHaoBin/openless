package com.openless.app

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Density-independent outline glyphs; no font-dependent microphone or chevron fallback. */
internal object ImeIcons {
    fun microphone(canvas: Canvas, paint: Paint, cx: Float, cy: Float, size: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * .085f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawRoundRect(RectF(cx-size*.16f, cy-size*.43f, cx+size*.16f, cy+size*.12f), size*.16f, size*.16f, paint)
        canvas.drawArc(RectF(cx-size*.30f, cy-size*.25f, cx+size*.30f, cy+size*.28f), 0f, 180f, false, paint)
        canvas.drawLine(cx-size*.30f, cy-size*.06f, cx-size*.30f, cy, paint)
        canvas.drawLine(cx+size*.30f, cy-size*.06f, cx+size*.30f, cy, paint)
        canvas.drawLine(cx, cy+size*.28f, cx, cy+size*.46f, paint)
        paint.style = Paint.Style.FILL
    }
    fun smile(canvas: Canvas, paint: Paint, cx: Float, cy: Float, size: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * .075f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(cx, cy, size * .42f, paint)
        canvas.drawArc(RectF(cx-size*.24f,cy-size*.16f,cx+size*.24f,cy+size*.25f), 10f, 160f, false, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx-size*.15f, cy-size*.14f, size*.045f, paint)
        canvas.drawCircle(cx+size*.15f, cy-size*.14f, size*.045f, paint)
    }
    fun chevron(canvas: Canvas, paint: Paint, cx: Float, cy: Float, size: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * .09f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(Path().apply { moveTo(cx-size*.3f,cy-size*.12f); lineTo(cx,cy+size*.17f); lineTo(cx+size*.3f,cy-size*.12f) }, paint)
        paint.style = Paint.Style.FILL
    }
}
