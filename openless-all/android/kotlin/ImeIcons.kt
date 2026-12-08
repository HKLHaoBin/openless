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
    /** Shared 24-unit outline grid for both expanded tools and compact shortcuts. */
    fun tool(canvas: Canvas, paint: Paint, id: String, cx: Float, cy: Float, size: Float) {
        if(id=="voice") { microphone(canvas,paint,cx,cy,size); return }
        if(id=="kaomoji") { smile(canvas,paint,cx,cy,size); return }
        canvas.save(); canvas.translate(cx-size/2,cy-size/2); canvas.scale(size/24,size/24)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1.7f; paint.strokeCap=Paint.Cap.ROUND; paint.strokeJoin=Paint.Join.ROUND
        fun line(x:Float,y:Float,a:Float,b:Float)=canvas.drawLine(x,y,a,b,paint)
        fun box(l:Float,t:Float,r:Float,b:Float)=canvas.drawRoundRect(RectF(l,t,r,b),2f,2f,paint)
        when(id) {
            "clipboard" -> { box(5f,5f,19f,22f); box(9f,2f,15f,7f); line(9f,12f,15f,12f); line(9f,16f,15f,16f) }
            "polish" -> { canvas.drawPath(Path().apply{moveTo(12f,2f);lineTo(15f,9f);lineTo(22f,12f);lineTo(15f,15f);lineTo(12f,22f);lineTo(9f,15f);lineTo(2f,12f);lineTo(9f,9f);close()},paint) }
            "customize", "settings" -> { for(y in listOf(6f,12f,18f))line(3f,y,21f,y); canvas.drawCircle(8f,6f,2f,paint);canvas.drawCircle(16f,12f,2f,paint);canvas.drawCircle(9f,18f,2f,paint) }
            "handwriting" -> { line(4f,20f,7f,14f);line(7f,14f,18f,3f);line(18f,3f,21f,6f);line(21f,6f,10f,17f);line(10f,17f,4f,20f);line(4f,22f,21f,22f) }
            "onehand" -> { box(5f,2f,19f,22f);line(10f,18f,14f,18f);line(12f,7f,8f,11f);line(8f,11f,12f,15f);line(8f,11f,16f,11f) }
            "floating" -> { box(2f,7f,22f,21f);line(8f,3f,16f,3f);line(12f,1f,12f,5f);line(6f,12f,18f,12f);line(7f,16f,17f,16f) }
            "translation", "traditional", "language" -> { line(3f,5f,14f,5f);line(8f,2f,8f,5f);canvas.drawPath(Path().apply{moveTo(12f,5f);quadTo(11f,12f,3f,16f);moveTo(5f,8f);quadTo(8f,13f,13f,15f)},paint);line(14f,21f,18f,10f);line(18f,10f,22f,21f);line(16f,17f,20f,17f) }
            else -> { box(2f,5f,22f,20f);for(y in listOf(9f,13f))for(x in listOf(6f,10f,14f,18f))line(x,y,x+.3f,y);line(8f,17f,16f,17f) }
        }
        paint.style=Paint.Style.FILL; canvas.restore()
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
