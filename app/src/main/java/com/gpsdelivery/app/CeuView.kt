package com.gpsdelivery.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.location.GnssStatus
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Mapa do céu: onde estão os satélites que o celular vê agora.
 * Centro = bem em cima da cabeça; borda = horizonte. Norte para cima.
 * Verde = usado na posição; cinza = visto, mas não usado. Bolinha maior = sinal mais forte.
 * Anel laranja = satélite na frequência L5/E5a.
 */
class CeuView(context: Context, private val laranja: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        color = Color.rgb(220, 220, 220)
    }
    private val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 120, 120)
        textSize = 12f * d
        textAlign = Paint.Align.CENTER
    }
    private val ponto = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = laranja
    }
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 9f * d
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - 18f * d
        linha.color = if (Tema.noite) Color.rgb(80, 80, 80) else Color.rgb(220, 220, 220)

        // Anéis: horizonte, 30° e 60° de altura
        canvas.drawCircle(cx, cy, r, linha)
        canvas.drawCircle(cx, cy, r * 2f / 3f, linha)
        canvas.drawCircle(cx, cy, r / 3f, linha)
        canvas.drawLine(cx - r, cy, cx + r, cy, linha)
        canvas.drawLine(cx, cy - r, cx, cy + r, linha)
        canvas.drawText("N", cx, cy - r - 5f * d, texto)
        canvas.drawText("S", cx, cy + r + 14f * d, texto)
        canvas.drawText("L", cx + r + 9f * d, cy + 4f * d, texto)
        canvas.drawText("O", cx - r - 9f * d, cy + 4f * d, texto)

        for (s in GpsState.satelites) {
            if (s.elevacao < 0f) continue
            val dist = r * (90f - s.elevacao) / 90f
            val a = Math.toRadians(s.azimute.toDouble())
            val x = cx + dist * sin(a).toFloat()
            val y = cy - dist * cos(a).toFloat()
            val raio = (4f + (s.sinal.coerceIn(10f, 45f) - 10f) / 35f * 6f) * d
            ponto.color = if (s.emUso) Color.rgb(0, 160, 50) else Color.rgb(170, 170, 170)
            canvas.drawCircle(x, y, raio, ponto)
            if (s.l5) canvas.drawCircle(x, y, raio + 3f * d, anel)
            canvas.drawText(sigla(s.sistema), x, y + 3f * d, letra)
        }
    }

    private fun sigla(sistema: Int) = when (sistema) {
        GnssStatus.CONSTELLATION_GPS -> "G"
        GnssStatus.CONSTELLATION_GLONASS -> "R"
        GnssStatus.CONSTELLATION_GALILEO -> "E"
        GnssStatus.CONSTELLATION_BEIDOU -> "C"
        GnssStatus.CONSTELLATION_QZSS -> "J"
        GnssStatus.CONSTELLATION_SBAS -> "S"
        else -> ""
    }
}
