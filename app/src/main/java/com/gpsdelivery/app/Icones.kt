package com.gpsdelivery.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Ícones simples desenhados no código (sem imagens nem bibliotecas). */
object Icones {

    /** Olho (satélites visíveis). Centro (cx, cy), tamanho s. */
    fun olho(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.11f
        val w = s * 0.48f
        val h = s * 0.30f
        val path = Path()
        path.moveTo(cx - w, cy)
        path.quadTo(cx, cy - h * 2f, cx + w, cy)
        path.quadTo(cx, cy + h * 2f, cx - w, cy)
        path.close()
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        c.drawCircle(cx, cy, s * 0.15f, p)
    }

    /** Barras de sinal (satélites em uso). */
    fun barras(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        p.style = Paint.Style.FILL
        val bw = s * 0.16f
        val gap = s * 0.08f
        val base = cy + s * 0.42f
        val left = cx - (4 * bw + 3 * gap) / 2f
        for (i in 0 until 4) {
            val x = left + i * (bw + gap)
            val top = base - s * (0.30f + 0.18f * i)
            c.drawRoundRect(RectF(x, top, x + bw, base), bw * 0.3f, bw * 0.3f, p)
        }
    }

    /** Pino de localização. */
    fun pino(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint, furo: Int) {
        p.style = Paint.Style.FILL
        val r = s * 0.30f
        val top = cy - s * 0.14f
        val path = Path()
        path.addCircle(cx, top, r, Path.Direction.CW)
        path.moveTo(cx - r * 0.92f, top + r * 0.4f)
        path.lineTo(cx, cy + s * 0.48f)
        path.lineTo(cx + r * 0.92f, top + r * 0.4f)
        path.close()
        c.drawPath(path, p)
        val cor = p.color
        p.color = furo
        c.drawCircle(cx, top, r * 0.42f, p)
        p.color = cor
    }

    /** Relógio. */
    fun relogio(c: Canvas, cx: Float, cy: Float, s: Float, p: Paint) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.10f
        p.strokeCap = Paint.Cap.ROUND
        c.drawCircle(cx, cy, s * 0.42f, p)
        c.drawLine(cx, cy, cx, cy - s * 0.24f, p)
        c.drawLine(cx, cy, cx + s * 0.18f, cy + s * 0.08f, p)
        p.style = Paint.Style.FILL
    }

    /** Ícone como Drawable, para usar dentro de textos. */
    class Desenho(
        private val tipo: Int,
        cor: Int,
        private val furo: Int
    ) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cor }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()).toFloat()
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            when (tipo) {
                OLHO -> olho(canvas, cx, cy, s, p)
                BARRAS -> barras(canvas, cx, cy, s, p)
                PINO -> pino(canvas, cx, cy, s, p, furo)
                else -> relogio(canvas, cx, cy, s, p)
            }
        }

        override fun setAlpha(alpha: Int) {
            p.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            p.colorFilter = colorFilter
        }

        @Deprecated("Exigido pela classe Drawable")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    const val OLHO = 0
    const val BARRAS = 1
    const val PINO = 2
    const val RELOGIO = 3
}
