package com.saminmahmud.fluxboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

class LineIconDrawable(
    private val kind: String,
    private val color: Int,
    private val density: Float
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = this@LineIconDrawable.color
        style = Paint.Style.STROKE
        strokeWidth = 1.85f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = this@LineIconDrawable.color
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val s = size / 24f
        canvas.save()
        canvas.translate(b.left + (b.width() - size) / 2f, b.top + (b.height() - size) / 2f)
        paint.strokeWidth = 1.85f * s

        when (kind) {
            "grid" -> {
                canvas.drawRoundRect(RectF(4*s, 4*s, 10.5f*s, 10.5f*s), 1.6f*s, 1.6f*s, paint)
                canvas.drawRoundRect(RectF(13.5f*s, 4*s, 20*s, 10.5f*s), 1.6f*s, 1.6f*s, paint)
                canvas.drawRoundRect(RectF(4*s, 13.5f*s, 10.5f*s, 20*s), 1.6f*s, 1.6f*s, paint)
                canvas.drawRoundRect(RectF(13.5f*s, 13.5f*s, 20*s, 20*s), 1.6f*s, 1.6f*s, paint)
            }
            "close" -> {
                canvas.drawLine(6*s, 6*s, 18*s, 18*s, paint)
                canvas.drawLine(18*s, 6*s, 6*s, 18*s, paint)
            }
            "check" -> {
                val p = Path().apply { moveTo(5*s, 12.5f*s); lineTo(10*s, 17.5f*s); lineTo(19.5f*s, 7*s) }
                canvas.drawPath(p, paint)
            }
            "home" -> {
                val p = Path().apply { moveTo(4*s, 11*s); lineTo(12*s, 4*s); lineTo(20*s, 11*s) }
                canvas.drawPath(p, paint)
                val body = Path().apply {
                    moveTo(6*s, 10.5f*s); lineTo(6*s, 20*s); lineTo(18*s, 20*s); lineTo(18*s, 10.5f*s)
                }
                canvas.drawPath(body, paint)
                canvas.drawLine(10*s, 20*s, 10*s, 14*s, paint)
                canvas.drawLine(14*s, 20*s, 14*s, 14*s, paint)
                canvas.drawLine(10*s, 14*s, 14*s, 14*s, paint)
            }
            "sliders", "settings" -> {
                canvas.drawLine(4*s, 7*s, 20*s, 7*s, paint)
                canvas.drawCircle(9*s, 7*s, 2.1f*s, fillPaint)
                canvas.drawLine(4*s, 12*s, 20*s, 12*s, paint)
                canvas.drawCircle(15.5f*s, 12*s, 2.1f*s, fillPaint)
                canvas.drawLine(4*s, 17*s, 20*s, 17*s, paint)
                canvas.drawCircle(11*s, 17*s, 2.1f*s, fillPaint)
            }
            "clipboard" -> {
                canvas.drawRoundRect(RectF(6*s, 5*s, 18*s, 20*s), 2*s, 2*s, paint)
                canvas.drawRoundRect(RectF(9*s, 3*s, 15*s, 6.5f*s), 1*s, 1*s, paint)
                canvas.drawLine(9*s, 11*s, 15*s, 11*s, paint)
                canvas.drawLine(9*s, 15*s, 13.5f*s, 15*s, paint)
            }
            "theme" -> {
                canvas.drawCircle(12*s, 12*s, 8.2f*s, paint)
                canvas.drawCircle(8.5f*s, 10*s, 1.3f*s, fillPaint)
                canvas.drawCircle(12*s, 7.6f*s, 1.3f*s, fillPaint)
                canvas.drawCircle(15.6f*s, 10.2f*s, 1.3f*s, fillPaint)
                canvas.drawCircle(14.5f*s, 15*s, 1.9f*s, paint)
            }
            "translate" -> {
                canvas.drawLine(4*s, 7*s, 12*s, 7*s, paint)
                canvas.drawLine(8*s, 4.5f*s, 8*s, 7*s, paint)
                val p1 = Path().apply { moveTo(5*s, 13*s); quadTo(8*s, 10*s, 11*s, 7*s) }
                canvas.drawPath(p1, paint)
                canvas.drawLine(6.2f*s, 9.2f*s, 11*s, 13.5f*s, paint)
                val p2 = Path().apply { moveTo(12.5f*s, 19*s); lineTo(16*s, 10*s); lineTo(19.5f*s, 19*s) }
                canvas.drawPath(p2, paint)
                canvas.drawLine(13.8f*s, 16*s, 18.2f*s, 16*s, paint)
            }
            "emoji" -> {
                canvas.drawCircle(12*s, 12*s, 8.5f*s, paint)
                canvas.drawCircle(9*s, 10*s, 1.1f*s, fillPaint)
                canvas.drawCircle(15*s, 10*s, 1.1f*s, fillPaint)
                val smile = RectF(8*s, 9*s, 16*s, 16.5f*s)
                canvas.drawArc(smile, 20f, 140f, false, paint)
            }
            "globe" -> {
                canvas.drawCircle(12*s, 12*s, 8.5f*s, paint)
                canvas.drawOval(RectF(8*s, 3.5f*s, 16*s, 20.5f*s), paint)
                canvas.drawLine(3.8f*s, 12*s, 20.2f*s, 12*s, paint)
            }
            "mic" -> {
                canvas.drawRoundRect(RectF(9*s, 3.5f*s, 15*s, 14*s), 3*s, 3*s, paint)
                val arc = RectF(5.5f*s, 7*s, 18.5f*s, 17.5f*s)
                canvas.drawArc(arc, 0f, 180f, false, paint)
                canvas.drawLine(12*s, 17.5f*s, 12*s, 21*s, paint)
            }
            "pencil" -> {
                val p = Path().apply {
                    moveTo(4*s, 20*s); lineTo(8*s, 19*s); lineTo(19*s, 8*s)
                    lineTo(16*s, 5*s); lineTo(5*s, 16*s); close()
                }
                canvas.drawPath(p, paint)
                canvas.drawLine(13.5f*s, 7.5f*s, 16.5f*s, 10.5f*s, paint)
            }
            "hide" -> {
                val p = Path().apply { moveTo(6*s, 9.5f*s); lineTo(12*s, 15.5f*s); lineTo(18*s, 9.5f*s) }
                canvas.drawPath(p, paint)
            }
            "back" -> {
                val p = Path().apply { moveTo(15*s, 5.5f*s); lineTo(8.5f*s, 12*s); lineTo(15*s, 18.5f*s) }
                canvas.drawPath(p, paint)
            }
            "sticker" -> {
                canvas.drawRoundRect(RectF(4*s, 4*s, 20*s, 20*s), 4*s, 4*s, paint)
                canvas.drawCircle(9*s, 10*s, 1.1f*s, fillPaint)
                canvas.drawCircle(15*s, 10*s, 1.1f*s, fillPaint)
                val sm = RectF(8.5f*s, 10*s, 15.5f*s, 16.5f*s)
                canvas.drawArc(sm, 15f, 150f, false, paint)
            }
            "onehanded" -> {
                canvas.drawRoundRect(RectF(6*s, 3.5f*s, 18*s, 20.5f*s), 2.5f*s, 2.5f*s, paint)
                canvas.drawLine(10*s, 17.5f*s, 14*s, 17.5f*s, paint)
            }
            "textedit" -> {
                canvas.drawLine(12*s, 4*s, 12*s, 20*s, paint)
                canvas.drawLine(8.5f*s, 4*s, 15.5f*s, 4*s, paint)
                canvas.drawLine(8.5f*s, 20*s, 15.5f*s, 20*s, paint)
                val l = Path().apply { moveTo(6*s, 9*s); lineTo(3*s, 12*s); lineTo(6*s, 15*s) }
                val r = Path().apply { moveTo(18*s, 9*s); lineTo(21*s, 12*s); lineTo(18*s, 15*s) }
                canvas.drawPath(l, paint)
                canvas.drawPath(r, paint)
            }
            "undo" -> {
                val p = Path().apply { moveTo(8*s, 6*s); lineTo(4*s, 10*s); lineTo(8*s, 14*s) }
                canvas.drawPath(p, paint)
                val arc = RectF(4*s, 10*s, 19.5f*s, 21*s)
                canvas.drawArc(arc, 180f, 180f, false, paint)
            }
            "info" -> {
                canvas.drawCircle(12*s, 12*s, 8.5f*s, paint)
                canvas.drawLine(12*s, 11*s, 12*s, 16.5f*s, paint)
                canvas.drawCircle(12*s, 7.8f*s, 1f*s, fillPaint)
            }
            "keyboard" -> {
                canvas.drawRoundRect(RectF(2.5f*s, 5.5f*s, 21.5f*s, 18.5f*s), 2.5f*s, 2.5f*s, paint)
                canvas.drawLine(7*s, 15*s, 17*s, 15*s, paint)
                for (x in listOf(6.5f, 10.2f, 13.8f, 17.5f)) {
                    canvas.drawCircle(x*s, 9.5f*s, 0.8f*s, fillPaint)
                    canvas.drawCircle(x*s, 12.2f*s, 0.8f*s, fillPaint)
                }
            }
            "refresh" -> {
                val arc = RectF(4.5f*s, 4.5f*s, 19.5f*s, 19.5f*s)
                canvas.drawArc(arc, -40f, 290f, false, paint)
                val arr = Path().apply { moveTo(19.5f*s, 4.5f*s); lineTo(19.5f*s, 9.5f*s); lineTo(14.5f*s, 9.5f*s) }
                canvas.drawPath(arr, paint)
            }
            "github" -> {
                canvas.drawCircle(12*s, 12*s, 8.5f*s, paint)
                val p = Path().apply {
                    moveTo(9*s, 18.5f*s); lineTo(9*s, 15.5f*s)
                    quadTo(7*s, 15*s, 7*s, 12*s)
                    quadTo(7*s, 9*s, 12*s, 9*s)
                    quadTo(17*s, 9*s, 17*s, 12*s)
                    quadTo(17*s, 15*s, 15*s, 15.5f*s)
                    lineTo(15*s, 18.5f*s)
                }
                canvas.drawPath(p, paint)
            }
            "gif" -> {
                canvas.drawRoundRect(RectF(3*s, 6*s, 21*s, 18*s), 3*s, 3*s, paint)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = paint.color
                    textSize = 7.6f * s
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("GIF", 12*s, 14.8f*s, tp)
            }
            "share" -> {
                canvas.drawCircle(18*s, 6*s, 2.4f*s, paint)
                canvas.drawCircle(6*s, 12*s, 2.4f*s, paint)
                canvas.drawCircle(18*s, 18*s, 2.4f*s, paint)
                canvas.drawLine(8.2f*s, 10.8f*s, 15.8f*s, 7.2f*s, paint)
                canvas.drawLine(8.2f*s, 13.2f*s, 15.8f*s, 16.8f*s, paint)
            }
            "resize" -> {
                canvas.drawRoundRect(RectF(4*s, 5*s, 20*s, 19*s), 2.5f*s, 2.5f*s, paint)
                canvas.drawLine(9*s, 15*s, 15*s, 9*s, paint)
                canvas.drawLine(11.5f*s, 9*s, 15*s, 9*s, paint)
                canvas.drawLine(15*s, 9*s, 15*s, 12.5f*s, paint)
                canvas.drawLine(9*s, 15*s, 12.5f*s, 15*s, paint)
                canvas.drawLine(9*s, 15*s, 9*s, 11.5f*s, paint)
            }
            "floating" -> {
                canvas.drawRoundRect(RectF(3*s, 5*s, 21*s, 19*s), 3*s, 3*s, paint)
                canvas.drawRoundRect(RectF(10*s, 10*s, 18.5f*s, 16.5f*s), 1.8f*s, 1.8f*s, paint)
            }
            "autofill" -> {
                canvas.drawRoundRect(RectF(4*s, 4*s, 20*s, 20*s), 3*s, 3*s, paint)
                canvas.drawLine(8*s, 12*s, 16*s, 12*s, paint)
                canvas.drawLine(12*s, 8*s, 12*s, 16*s, paint)
            }
            "lang" -> {
                canvas.drawCircle(12*s, 12*s, 8.5f*s, paint)
                canvas.drawLine(3.5f*s, 12*s, 20.5f*s, 12*s, paint)
                canvas.drawOval(RectF(8*s, 3.5f*s, 16*s, 20.5f*s), paint)
            }
            "numpad" -> {
                val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paint.color; style = Paint.Style.FILL }
                val cols = listOf(7f, 12f, 17f)
                val rows = listOf(6.5f, 11.5f, 16.5f)
                for (rx in cols) {
                    for (ry in rows) {
                        canvas.drawCircle(rx * s, ry * s, 1.5f * s, fp)
                    }
                }
            }
            "trash" -> {
                canvas.drawLine(4.5f * s, 6.5f * s, 19.5f * s, 6.5f * s, paint)
                canvas.drawRoundRect(RectF(8.5f * s, 3.8f * s, 15.5f * s, 6.5f * s), 1f * s, 1f * s, paint)
                canvas.drawRoundRect(RectF(6.5f * s, 6.5f * s, 17.5f * s, 20f * s), 2f * s, 2f * s, paint)
                canvas.drawLine(10f * s, 10f * s, 10f * s, 16.5f * s, paint)
                canvas.drawLine(14f * s, 10f * s, 14f * s, 16.5f * s, paint)
            }
            "dict" -> {
                canvas.drawRoundRect(RectF(5*s, 4*s, 19*s, 20*s), 2*s, 2*s, paint)
                canvas.drawLine(9*s, 9*s, 15*s, 9*s, paint)
                canvas.drawLine(9*s, 13*s, 15*s, 13*s, paint)
                canvas.drawLine(9*s, 16.5f*s, 12.5f*s, 16.5f*s, paint)
            }
            else -> {
                canvas.drawCircle(12*s, 12*s, 7*s, paint)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; fillPaint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf; fillPaint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object FluxIcons {
    fun get(ctx: Context, kind: String, color: Int): Drawable {
        return LineIconDrawable(kind, color, ctx.resources.displayMetrics.density)
    }
}
